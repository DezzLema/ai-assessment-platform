package ru.ritg.assessmentritg.ui.viewmodels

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
import ru.ritg.assessmentritg.data.ai.AiModelRegistry
import ru.ritg.assessmentritg.data.ai.AiSettingsRepository
import ru.ritg.assessmentritg.data.local.AttemptDao
import ru.ritg.assessmentritg.data.local.AttemptEntity
import ru.ritg.assessmentritg.data.local.DialogLog
import ru.ritg.assessmentritg.data.local.DialogLogDao
import ru.ritg.assessmentritg.data.local.SessionManager
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.model.ExamState
import ru.ritg.assessmentritg.data.model.Question
import ru.ritg.assessmentritg.data.model.QuestionResult
import ru.ritg.assessmentritg.data.repository.AttemptQuestionSnapshot
import ru.ritg.assessmentritg.data.repository.EvaluationResult
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.RemoteResult
import javax.inject.Inject

@HiltViewModel
class ExamViewModel @Inject constructor(
    private val logDao: DialogLogDao,
    private val subjectDao: SubjectDao,
    private val attemptDao: AttemptDao,
    private val sessionManager: SessionManager,
    private val aiSettingsRepository: AiSettingsRepository,
    private val aiModelRegistry: AiModelRegistry,
    private val mobileSync: MobileSyncRepository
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
                var dbQuestions = subjectDao.getQuestionsForSubject(subjectId)

                // Свежие вопросы с сервера (например, добавленные в веб-админке).
                if (dbQuestions.isEmpty()) {
                    mobileSync.refresh()
                    dbQuestions = subjectDao.getQuestionsForSubject(subjectId)
                }

                val subject = subjectDao.getSubjectById(subjectId)

                val allQuestions = dbQuestions.map {
                    Question(id = it.id.toString(), text = it.text, maxScore = it.maxScore)
                }

                val questionsCount = subject?.questionsCount ?: 0
                val questions = if (questionsCount in 1..allQuestions.size) {
                    allQuestions.shuffled().take(questionsCount)
                } else {
                    allQuestions.shuffled()
                }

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

                val evaluator = aiModelRegistry.answerEvaluator(
                    aiSettingsRepository.evaluationModelId.first()
                )

                val results = snapshot.questions.map { question ->
                    val answer = answers[question.id]?.trim().orEmpty()
                    val evaluation = if (answer.isBlank()) {
                        EvaluationResult(
                            score = 0,
                            maxScore = question.maxScore,
                            feedback = "Ответ не дан"
                        )
                    } else {
                        try {
                            evaluator.evaluate(question, answer)
                        } catch (e: Exception) {
                            EvaluationResult(
                                score = 0,
                                maxScore = question.maxScore,
                                feedback = "Не удалось проверить ответ"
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
                        hasAnswer = answer.isNotBlank()
                    )
                }

                val maxScore = snapshot.questions.sumOf { it.maxScore }.coerceAtLeast(1)
                val earnedScore = results.sumOf { it.score }.coerceIn(0, maxScore)
                val score = (earnedScore * 100) / maxScore

                // Попытка сначала сохраняется локально, затем уходит на сервер: результат
                // виден даже без сети, а refresh() досылает попытку при следующем запуске.
                val attemptId = mobileSync.saveAttempt(
                    AttemptEntity(
                        userId = userId,
                        disciplineId = currentDisciplineId.toIntOrNull() ?: 0,
                        score = score,
                        questionsTotal = snapshot.questions.size,
                        questionsAnswered = answers.values.count { it.isNotBlank() },
                        startedAt = examStartedAt,
                        finishedAt = System.currentTimeMillis()
                    ),
                    snapshot.questions.map { question ->
                        val answer = answers[question.id]?.trim().orEmpty()
                        val result = results.firstOrNull { it.questionId == question.id }
                        AttemptQuestionSnapshot(
                            questionId = question.id.toIntOrNull() ?: 0,
                            text = question.text,
                            maxScore = question.maxScore,
                            answer = answer,
                            score = result?.score ?: 0,
                            feedback = result?.feedback.orEmpty()
                        )
                    }
                )

                _state.update {
                    it.copy(
                        isFinished = true,
                        isChecking = false,
                        score = score,
                        results = results
                    )
                }

                // Отправка в фоне: при отмене (уход с экрана) попытка останется
                // несинхронизированной и уйдёт при следующем refresh().
                if (attemptId is RemoteResult.Success) {
                    viewModelScope.launch { mobileSync.uploadAttempt(attemptId.value) }
                }
            } catch (e: Exception) {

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
