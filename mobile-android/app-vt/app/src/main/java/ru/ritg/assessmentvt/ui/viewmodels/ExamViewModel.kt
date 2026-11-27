package ru.ritg.assessmentvt.ui.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.ritg.assessmentvt.data.local.AttemptDao
import ru.ritg.assessmentvt.data.local.AttemptEntity
import ru.ritg.assessmentvt.data.local.DialogLog
import ru.ritg.assessmentvt.data.local.DialogLogDao
import ru.ritg.assessmentvt.data.local.SessionManager
import ru.ritg.assessmentvt.data.local.SubjectDao
import ru.ritg.assessmentvt.data.model.ExamState
import ru.ritg.assessmentvt.data.model.Question
import ru.ritg.assessmentvt.data.repository.AnswerEvaluator
import ru.ritg.assessmentvt.data.repository.EvaluationResult
import javax.inject.Inject

@HiltViewModel
class ExamViewModel @Inject constructor(
    private val logDao: DialogLogDao,
    private val evaluator: AnswerEvaluator,
    private val subjectDao: SubjectDao, // Внедряем SubjectDao для получения вопросов из БД
    private val attemptDao: AttemptDao,
    private val sessionManager: SessionManager
) : ViewModel() {

    private val _state = MutableStateFlow(ExamState())
    val state: StateFlow<ExamState> = _state.asStateFlow()

    private val _evaluationState = MutableStateFlow<EvaluationResult?>(null)
    val evaluationState: StateFlow<EvaluationResult?> = _evaluationState

    private val _isEvaluating = MutableStateFlow(false)
    val isEvaluating: StateFlow<Boolean> = _isEvaluating.asStateFlow()

    private var timerJob: Job? = null
    private var currentDisciplineId: String = ""
    private var examStartedAt: Long = System.currentTimeMillis()
    private var isFinishing = false

    // Оценки ИИ по вопросам текущей попытки: questionId -> результат
    private val evaluations = mutableMapOf<String, EvaluationResult>()

    fun loadExam(disciplineId: String) {
        currentDisciplineId = disciplineId
        examStartedAt = System.currentTimeMillis()
        isFinishing = false
        evaluations.clear()
        _evaluationState.value = null
        _state.value = ExamState(isLoading = true)

        viewModelScope.launch {
            try {
                val subjectId = disciplineId.toIntOrNull() ?: 0
                val subject = subjectDao.getSubjectById(subjectId)

                // Загружаем вопросы из БД по ID предмета
                val dbQuestions = subjectDao.getQuestionsForSubject(subjectId)

                // Конвертируем QuestionEntity в Question для UI
                val allQuestions = dbQuestions.map {
                    Question(id = it.id.toString(), text = it.text, maxScore = it.maxScore)
                }

                // Если админ задал количество вопросов — берём случайную выборку, иначе все
                val questionsCount = subject?.questionsCount ?: 0
                val questions = if (questionsCount in 1..allQuestions.size) {
                    allQuestions.shuffled().take(questionsCount)
                } else {
                    allQuestions.shuffled()
                }

                // Лимит времени берём из предмета, 20 минут — запасной вариант
                val timeLimitMinutes = (subject?.timeLimitMinutes ?: 20).coerceAtLeast(1)

                _state.value = ExamState(
                    questions = questions,
                    timeLeftSeconds = timeLimitMinutes * 60,
                    isLoading = false,
                    disciplineTitle = subject?.title ?: ""
                )
                if (questions.isNotEmpty()) {
                    startTimer()
                }
            } catch (e: Exception) {
                _state.value = ExamState(isLoading = false)
            }
        }
    }

    private fun startTimer() {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (_state.value.timeLeftSeconds > 0 && !_state.value.isFinished) {
                delay(1000L)
                _state.update { it.copy(timeLeftSeconds = it.timeLeftSeconds - 1) }
            }
            if (_state.value.timeLeftSeconds <= 0) {
                finishExam()
            }
        }
    }

    fun updateAnswer(text: String) {
        val currentQuestion = _state.value.questions.getOrNull(_state.value.currentQuestionIndex) ?: return
        _state.update {
            it.copy(answers = it.answers + (currentQuestion.id to text))
        }
        // Ответ изменился — старая оценка ИИ больше не актуальна
        evaluations.remove(currentQuestion.id)
        _evaluationState.value = null
    }

    fun checkCurrentAnswer() {
        val currentQuestion = _state.value.questions.getOrNull(_state.value.currentQuestionIndex) ?: return
        val answer = _state.value.answers[currentQuestion.id] ?: ""

        if (answer.isBlank()) return

        viewModelScope.launch {
            _isEvaluating.value = true
            _evaluationState.value = null

            val result = evaluator.evaluate(currentQuestion, answer)
            evaluations[currentQuestion.id] = result

            _evaluationState.value = result
            _isEvaluating.value = false
        }
    }

    fun nextQuestion() {
        val currentIndex = _state.value.currentQuestionIndex
        if (currentIndex < _state.value.questions.size - 1) {
            _state.update { it.copy(currentQuestionIndex = currentIndex + 1) }
            _evaluationState.value = null
        }
    }

    fun skipQuestion() {
        nextQuestion()
    }

    fun goToQuestion(index: Int) {
        _state.update { it.copy(currentQuestionIndex = index) }
        _evaluationState.value = null
    }

    fun finishExam() {
        val snapshot = _state.value
        if (isFinishing || snapshot.isFinished || snapshot.isLoading || snapshot.questions.isEmpty()) return
        isFinishing = true

        timerJob?.cancel()
        viewModelScope.launch {
            try {
                val userId = sessionManager.userId.first().coerceAtLeast(0)
                val answers = snapshot.answers

                // Логируем диалог: вопрос + ответ пользователя (в т.ч. пропущенные)
                snapshot.questions.forEach { question ->
                    val log = DialogLog(
                        userId = userId,
                        disciplineId = currentDisciplineId,
                        questionId = question.id,
                        questionText = question.text,
                        userAnswer = answers[question.id] ?: "(Нет ответа)"
                    )
                    logDao.insertLog(log)
                }

                // Считаем реальный результат попытки по оценкам ИИ
                val maxScore = snapshot.questions.sumOf { it.maxScore }.coerceAtLeast(1)
                val earnedScore = snapshot.questions.sumOf { question ->
                    evaluations[question.id]?.score ?: 0
                }
                val score = (earnedScore * 100) / maxScore

                attemptDao.insertAttempt(
                    AttemptEntity(
                        userId = userId,
                        disciplineId = currentDisciplineId.toIntOrNull() ?: 0,
                        score = score,
                        questionsTotal = snapshot.questions.size,
                        questionsAnswered = answers.values.count { it.isNotBlank() },
                        startedAt = examStartedAt
                    )
                )

                _state.update { it.copy(isFinished = true, score = score) }
            } finally {
                isFinishing = false
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
    }
}
