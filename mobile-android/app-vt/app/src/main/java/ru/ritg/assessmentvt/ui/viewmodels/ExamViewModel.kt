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
import ru.ritg.assessmentvt.data.local.DialogDao
import ru.ritg.assessmentvt.data.local.DialogMessageEntity
import ru.ritg.assessmentvt.data.local.SessionManager
import ru.ritg.assessmentvt.data.model.ExamState
import ru.ritg.assessmentvt.data.model.Question
import ru.ritg.assessmentvt.data.model.QuestionPoint
import ru.ritg.assessmentvt.data.model.QuestionResult
import ru.ritg.assessmentvt.data.repository.ExamRepository
import ru.ritg.assessmentvt.data.repository.FinishExamOutcome
import ru.ritg.assessmentvt.data.repository.StartExamOutcome
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Экран теста.
 *
 * Прогресс живёт в БД: каждый ответ сохраняется как черновик (с небольшой задержкой),
 * пропуск фиксируется статусом `skipped`, возврат к вопросу — новым визитом.
 * Приложение можно закрыть и продолжить попытку с того же места.
 */
@HiltViewModel
class ExamViewModel @Inject constructor(
    private val examRepository: ExamRepository,
    private val sessionManager: SessionManager,
    private val dialogDao: DialogDao
) : ViewModel() {

    private val _state = MutableStateFlow(ExamState())
    val state: StateFlow<ExamState> = _state.asStateFlow()

    /** Лог диалога текущей попытки для экрана результатов (только чтение). */
    private val _dialogLog = MutableStateFlow<List<DialogMessageEntity>>(emptyList())
    val dialogLog: StateFlow<List<DialogMessageEntity>> = _dialogLog.asStateFlow()

    private var timerJob: Job? = null
    private var saveJob: Job? = null
    private var attemptId: String? = null
    private var isFinishing = false

    fun loadExam(assessmentId: String) {
        _state.value = ExamState(isLoading = true)
        isFinishing = false
        viewModelScope.launch {
            val userId = sessionManager.userId.first()
            if (userId.isBlank()) {
                _state.value = ExamState(
                    isLoading = false,
                    errorMessage = "Сессия истекла. Войдите заново."
                )
                return@launch
            }

            when (val outcome = examRepository.startOrResume(assessmentId, userId)) {
                is StartExamOutcome.Failure -> {
                    _state.value = ExamState(
                        isLoading = false,
                        errorMessage = outcome.message
                    )
                }

                is StartExamOutcome.Success -> {
                    val exam = outcome.exam
                    attemptId = exam.attempt.id
                    val questions = exam.questions.map { item ->
                        Question(
                            id = item.attemptQuestionId,
                            text = item.text,
                            maxScore = item.maxScore.roundToInt().coerceAtLeast(1),
                            points = item.points.map { point ->
                                QuestionPoint(
                                    id = point.position,
                                    text = point.text,
                                    quote = point.quote
                                )
                            }
                        )
                    }
                    val timeLeft = ((exam.attempt.expiresAt - System.currentTimeMillis()) / 1000L)
                        .toInt()
                        .coerceAtLeast(0)

                    _state.value = ExamState(
                        questions = questions,
                        answers = exam.answers,
                        timeLeftSeconds = timeLeft,
                        isLoading = false,
                        disciplineTitle = exam.subjectTitle,
                        attemptId = exam.attempt.id
                    )

                    questions.firstOrNull()?.let { question ->
                        examRepository.markQuestionViewed(question.id)
                    }

                    if (questions.isNotEmpty()) {
                        if (timeLeft <= 0) {
                            finishExam()
                        } else {
                            startTimer()
                        }
                    }
                }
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
            if (_state.value.timeLeftSeconds <= 0 && !_state.value.isFinished) {
                finishExam()
            }
        }
    }

    fun updateAnswer(text: String) {
        val question = _state.value.questions.getOrNull(_state.value.currentQuestionIndex) ?: return
        _state.update { it.copy(answers = it.answers + (question.id to text)) }

        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(SAVE_DELAY_MS)
            examRepository.saveDraft(question.id, text)
        }
    }

    fun nextQuestion() {
        moveTo(_state.value.currentQuestionIndex + 1)
    }

    fun skipQuestion() {
        val question = _state.value.questions.getOrNull(_state.value.currentQuestionIndex) ?: return
        viewModelScope.launch {
            saveJob?.cancel()
            examRepository.saveDraft(question.id, _state.value.answers[question.id].orEmpty())
            examRepository.skipQuestion(question.id)
        }
        moveTo(_state.value.currentQuestionIndex + 1)
    }

    fun goToQuestion(index: Int) {
        moveTo(index)
    }

    private fun moveTo(index: Int) {
        val questions = _state.value.questions
        if (index !in questions.indices) return
        _state.update { it.copy(currentQuestionIndex = index) }
        val question = questions[index]
        viewModelScope.launch { examRepository.markQuestionViewed(question.id) }
    }

    /**
     * Завершает попытку: снимок ответов сохраняется локально и уходит на сервер,
     * который проверяет его облачной моделью. Баллы и комментарии по вопросам
     * появляются только из ответа сервера. Повторный вызов безопасен.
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
                saveJob?.cancel()
                // Сохраняем всё, что успел ввести пользователь, даже если debounce
                // последнего вопроса ещё не сработал.
                snapshot.answers.forEach { (questionId, text) ->
                    examRepository.saveDraft(questionId, text)
                }

                val totalToCheck = snapshot.answers.values.count { it.isNotBlank() }
                _state.update {
                    it.copy(
                        isChecking = true,
                        checkedCount = 0,
                        totalToCheck = totalToCheck
                    )
                }

                val id = attemptId
                if (id == null) {
                    _state.update {
                        it.copy(isChecking = false, isFinished = true, score = 0)
                    }
                    return@launch
                }

                when (val outcome = examRepository.finish(id)) {
                    is FinishExamOutcome.Success -> {
                        val results = outcome.results.map { answer ->
                            QuestionResult(
                                questionId = answer.attemptQuestionId,
                                score = answer.score,
                                maxScore = answer.maxScore.roundToInt().coerceAtLeast(1),
                                feedback = answer.feedback,
                                hasAnswer = answer.hasAnswer,
                                points = answer.points
                            )
                        }
                        val score = outcome.attempt.percent?.roundToInt() ?: 0
                        // Баллы авторитетны, только когда их подтвердил сервер:
                        // иначе попытка остаётся «ожидает проверки» без итоговой оценки.
                        val needsReview = outcome.attempt.needsReview ||
                            outcome.attempt.percent == null
                        _state.update {
                            it.copy(
                                isFinished = true,
                                isChecking = false,
                                checkedCount = results.size,
                                score = score,
                                gradeCode = outcome.attempt.gradeCode,
                                earnedPoints = outcome.attempt.earnedPoints,
                                maxPoints = outcome.attempt.maxPoints,
                                needsReview = needsReview,
                                results = results,
                                attemptId = outcome.attempt.id
                            )
                        }
                    }

                    is FinishExamOutcome.Failure -> _state.update {
                        it.copy(
                            isChecking = false,
                            isFinished = true,
                            score = 0,
                            errorMessage = outcome.message
                        )
                    }
                }
            } finally {
                isFinishing = false
            }
        }
    }

    /** Подтягивает актуальный результат с сервера, не перезапуская попытку. */
    fun refreshResult() {
        val id = attemptId ?: return
        viewModelScope.launch {
            when (val outcome = examRepository.refreshResult(id)) {
                is FinishExamOutcome.Success -> {
                    val results = outcome.results.map { answer ->
                        QuestionResult(
                            questionId = answer.attemptQuestionId,
                            score = answer.score,
                            maxScore = answer.maxScore.roundToInt().coerceAtLeast(1),
                            feedback = answer.feedback,
                            hasAnswer = answer.hasAnswer,
                            points = answer.points
                        )
                    }
                    _state.update {
                        it.copy(
                            isFinished = true,
                            isChecking = false,
                            score = outcome.attempt.percent?.roundToInt() ?: 0,
                            gradeCode = outcome.attempt.gradeCode,
                            earnedPoints = outcome.attempt.earnedPoints,
                            maxPoints = outcome.attempt.maxPoints,
                            needsReview = outcome.attempt.needsReview || outcome.attempt.percent == null,
                            results = results,
                            errorMessage = null
                        )
                    }
                }

                is FinishExamOutcome.Failure -> _state.update {
                    it.copy(errorMessage = outcome.message)
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        saveJob?.cancel()
    }

    /** Подгружает журнал диалога попытки: вопрос, ответ пользователя, комментарий сервера. */
    fun loadDialogLog(attemptId: String? = _state.value.attemptId) {
        val id = attemptId ?: return
        viewModelScope.launch {
            _dialogLog.value = runCatching { dialogDao.forAttempt(id) }.getOrDefault(emptyList())
        }
    }

    fun clearDialogLog() {
        _dialogLog.value = emptyList()
    }

    private companion object {
        const val SAVE_DELAY_MS = 350L
    }
}
