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
import ru.ritg.assessmentvt.data.ai.AiModelRegistry
import ru.ritg.assessmentvt.data.ai.AiSettingsRepository
import ru.ritg.assessmentvt.data.ai.QuestionPointsCodec
import ru.ritg.assessmentvt.data.ai.ReviewPointsCodec
import ru.ritg.assessmentvt.data.local.AnswerReviewDao
import ru.ritg.assessmentvt.data.local.AnswerReviewEntity
import ru.ritg.assessmentvt.data.local.AttemptDao
import ru.ritg.assessmentvt.data.local.AttemptEntity
import ru.ritg.assessmentvt.data.local.DialogLog
import ru.ritg.assessmentvt.data.local.DialogLogDao
import ru.ritg.assessmentvt.data.local.SessionManager
import ru.ritg.assessmentvt.data.local.SubjectDao
import ru.ritg.assessmentvt.data.model.ExamState
import ru.ritg.assessmentvt.data.model.Question
import ru.ritg.assessmentvt.data.model.QuestionResult
import ru.ritg.assessmentvt.data.repository.EvaluationResult
import javax.inject.Inject
import kotlin.math.roundToInt

@HiltViewModel
class ExamViewModel @Inject constructor(
    private val logDao: DialogLogDao,
    private val subjectDao: SubjectDao, // Внедряем SubjectDao для получения вопросов из БД
    private val attemptDao: AttemptDao,
    private val answerReviewDao: AnswerReviewDao,
    private val sessionManager: SessionManager,
    private val aiSettingsRepository: AiSettingsRepository,
    private val aiModelRegistry: AiModelRegistry
) : ViewModel() {

    private val _state = MutableStateFlow(ExamState())
    val state: StateFlow<ExamState> = _state.asStateFlow()

    private var timerJob: Job? = null
    private var currentDisciplineId: String = ""
    private var examStartedAt: Long = System.currentTimeMillis()
    private var isFinishing = false

    fun loadExam(disciplineId: String) {
        currentDisciplineId = disciplineId
        examStartedAt = System.currentTimeMillis()
        isFinishing = false
        _state.value = ExamState(isLoading = true)

        viewModelScope.launch {
            try {
                val subjectId = disciplineId.toIntOrNull() ?: 0
                val subject = subjectDao.getSubjectById(subjectId)

                // Загружаем вопросы из БД по ID предмета
                val dbQuestions = subjectDao.getQuestionsForSubject(subjectId)

                // Конвертируем QuestionEntity в Question для UI
                val allQuestions = dbQuestions.map {
                    Question(
                        id = it.id.toString(),
                        text = it.text,
                        maxScore = it.maxScore,
                        points = QuestionPointsCodec.decode(it.pointsJson)
                    )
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
    }

    fun nextQuestion() {
        val currentIndex = _state.value.currentQuestionIndex
        if (currentIndex < _state.value.questions.size - 1) {
            _state.update { it.copy(currentQuestionIndex = currentIndex + 1) }
        }
    }

    fun skipQuestion() {
        nextQuestion()
    }

    fun goToQuestion(index: Int) {
        _state.update { it.copy(currentQuestionIndex = index) }
    }

    /**
     * Завершает попытку и отдаёт все ответы на проверку ИИ.
     * Во время проверки показывается прогресс, затем — результат по каждому вопросу.
     */
    fun finishExam() {
        val snapshot = _state.value
        if (isFinishing || snapshot.isFinished || snapshot.isChecking ||
            snapshot.isLoading || snapshot.questions.isEmpty()
        ) {
            return
        }
        isFinishing = true

        timerJob?.cancel()
        viewModelScope.launch {
            try {
                val userId = sessionManager.userId.first().coerceAtLeast(0)
                val answers = snapshot.answers
                val answeredQuestions = snapshot.questions.filter { !answers[it.id].isNullOrBlank() }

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

                _state.update {
                    it.copy(
                        isChecking = true,
                        checkedCount = 0,
                        totalToCheck = answeredQuestions.size
                    )
                }

                // Модель проверки выбирается в админке; сейчас это заглушка
                val evaluator = aiModelRegistry.answerEvaluator(
                    aiSettingsRepository.evaluationModelId.first()
                )

                val results = snapshot.questions.map { question ->
                    val answer = answers[question.id]?.trim().orEmpty()
                    val evaluation = if (answer.isBlank()) {
                        EvaluationResult(
                            score = 0.0,
                            maxScore = question.maxScore,
                            feedback = "Ответ не дан"
                        )
                    } else {
                        try {
                            evaluator.evaluate(question, answer)
                        } catch (e: Exception) {
                            EvaluationResult(
                                score = 0.0,
                                maxScore = question.maxScore,
                                feedback = e.message?.let { "Не удалось проверить ответ: $it" }
                                    ?: "Не удалось проверить ответ"
                            )
                        }
                    }

                    if (answer.isNotBlank()) {
                        _state.update { it.copy(checkedCount = it.checkedCount + 1) }
                    }

                    QuestionResult(
                        questionId = question.id,
                        score = evaluation.score,
                        maxScore = evaluation.maxScore,
                        feedback = evaluation.feedback,
                        hasAnswer = answer.isNotBlank(),
                        points = evaluation.points
                    )
                }

                // Итоговый процент по оценкам ИИ
                val maxScore = snapshot.questions.sumOf { it.maxScore }.coerceAtLeast(1)
                val earnedScore = results.sumOf { it.score }.coerceIn(0.0, maxScore.toDouble())
                val score = ((earnedScore / maxScore) * 100).roundToInt()

                val subjectId = currentDisciplineId.toIntOrNull() ?: 0
                val attemptId = attemptDao.insertAttempt(
                    AttemptEntity(
                        userId = userId,
                        disciplineId = subjectId,
                        score = score,
                        questionsTotal = snapshot.questions.size,
                        questionsAnswered = answers.values.count { it.isNotBlank() },
                        startedAt = examStartedAt
                    )
                )

                // Сохраняем разбор ответов, чтобы администратор видел, что ответил студент
                // и как это оценила модель.
                runCatching {
                    val questionById = snapshot.questions.associateBy { it.id }
                    answerReviewDao.insertAll(
                        results.map { result ->
                            AnswerReviewEntity(
                                attemptId = attemptId,
                                userId = userId,
                                subjectId = subjectId,
                                questionId = result.questionId,
                                questionText = questionById[result.questionId]?.text.orEmpty(),
                                userAnswer = answers[result.questionId].orEmpty(),
                                score = result.score,
                                maxScore = result.maxScore,
                                feedback = result.feedback,
                                pointsJson = ReviewPointsCodec.encode(result.points)
                            )
                        }
                    )
                }

                _state.update {
                    it.copy(
                        isFinished = true,
                        isChecking = false,
                        score = score,
                        results = results
                    )
                }
            } catch (e: Exception) {
                // Даже при сбое проверки не оставляем пользователя на экране теста
                _state.update {
                    it.copy(isChecking = false, isFinished = true, score = it.score ?: 0)
                }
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
