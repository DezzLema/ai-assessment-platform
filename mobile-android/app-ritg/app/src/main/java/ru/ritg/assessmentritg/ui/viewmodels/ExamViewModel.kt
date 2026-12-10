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
import ru.ritg.assessmentritg.data.local.AttemptDao
import ru.ritg.assessmentritg.data.local.AttemptEntity
import ru.ritg.assessmentritg.data.local.DialogLog
import ru.ritg.assessmentritg.data.local.DialogLogDao
import ru.ritg.assessmentritg.data.local.ExamProgressDao
import ru.ritg.assessmentritg.data.local.SessionManager
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.local.SubjectEntity
import ru.ritg.assessmentritg.data.model.ExamState
import ru.ritg.assessmentritg.data.model.Question
import ru.ritg.assessmentritg.data.model.QuestionResult
import ru.ritg.assessmentritg.data.repository.AttemptQuestionSnapshot
import ru.ritg.assessmentritg.data.repository.ExamBankQuestion
import ru.ritg.assessmentritg.data.repository.ExamProgressCodec
import ru.ritg.assessmentritg.data.repository.ExamQuestionSnapshot
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.PersistedExamProgress
import ru.ritg.assessmentritg.data.repository.RemoteResult
import ru.ritg.assessmentritg.data.repository.ServerAttemptResult
import javax.inject.Inject
import kotlin.math.roundToInt

/**
 * Экран прохождения аттестации.
 *
 * Правила контракта v2 (docs/exam-flow.md):
 *  - вопросы приходят с сервера (`GET /subjects/{id}/questions`), локальный банк — только
 *    офлайн-фолбэк;
 *  - прогресс (ответы, пропуски, посещения, позиция, сроки) сохраняется в Room, поэтому
 *    закрытие приложения не теряет попытку и она продолжается с того же места;
 *  - «Пропустить» фиксирует статус `skipped`, а не просто листает дальше;
 *  - баллы показывает сервер: он проверяет загруженный снимок ответов сам. Пока ответа
 *    сервера нет, попытка помечается «ожидает проверки» и оценка не показывается.
 */
@HiltViewModel
class ExamViewModel @Inject constructor(
    private val logDao: DialogLogDao,
    private val subjectDao: SubjectDao,
    private val attemptDao: AttemptDao,
    private val progressDao: ExamProgressDao,
    private val sessionManager: SessionManager,
    private val mobileSync: MobileSyncRepository
) : ViewModel() {

    private val _state = MutableStateFlow(ExamState())
    val state: StateFlow<ExamState> = _state.asStateFlow()

    /** Журнал диалога завершённой попытки (вопрос → ответ → комментарий модели). */
    private val _dialogLogs = MutableStateFlow<List<DialogLog>>(emptyList())
    val dialogLogs: StateFlow<List<DialogLog>> = _dialogLogs.asStateFlow()

    private var timerJob: Job? = null
    private var saveJob: Job? = null
    private var isFinishing = false

    private var currentDisciplineId: String = ""
    private var currentSubjectId: Int = 0
    private var examStartedAt: Long = System.currentTimeMillis()
    private var examExpiresAt: Long = 0L

    fun loadExam(disciplineId: String) {
        currentDisciplineId = disciplineId
        isFinishing = false
        _state.value = ExamState(isLoading = true)

        viewModelScope.launch {
            val subjectId = disciplineId.toIntOrNull()
            val subject = subjectId?.let { subjectDao.getSubjectById(it) }
            if (subject == null || subjectId == null) {
                _state.value = ExamState(isLoading = false, errorMessage = "Аттестация не найдена")
                return@launch
            }
            currentSubjectId = subjectId
            // Незавершённая попытка: продолжаем с сохранённого места, если срок не вышел.
            val saved = progressDao.bySubject(subjectId)?.let(ExamProgressCodec::decode)
            if (saved != null) {
                val remaining = ExamProgressCodec.remainingSeconds(saved, System.currentTimeMillis())
                if (remaining > 0) {
                    restoreProgress(saved, subject, remaining)
                    return@launch
                }
                progressDao.clear(subjectId)
            }

            startNewExam(subject)
        }
    }

    private suspend fun startNewExam(subject: SubjectEntity) {
        // Основной путь — серверный банк вопросов; локальный кэш нужен, если сети нет.
        val remote = mobileSync.loadExamQuestions(subject)
        val bank: List<ExamBankQuestion> = when (remote) {
            is RemoteResult.Success -> remote.value
            else -> subjectDao.getQuestionsForSubject(subject.id).map {
                ExamBankQuestion(localId = it.id, text = it.text, maxScore = it.maxScore)
            }
        }
        val offline = remote !is RemoteResult.Success

        if (bank.isEmpty()) {
            _state.value = ExamState(
                isLoading = false,
                errorMessage = "Вопросы для этой аттестации не добавлены"
            )
            return
        }

        val count = subject.questionsCount.coerceAtLeast(1)
        val selected = if (count in 1..bank.size) bank.shuffled().take(count) else bank.shuffled()
        val now = System.currentTimeMillis()
        val expiresAt = now + subject.timeLimitMinutes.coerceAtLeast(1) * 60_000L

        val progress = PersistedExamProgress(
            subjectId = subject.id,
            attemptExternalId = "",
            questions = selected.map {
                ExamQuestionSnapshot(
                    id = it.localId.toString(),
                    text = it.text,
                    maxScore = it.maxScore
                )
            },
            answers = emptyMap(),
            skipped = emptySet(),
            visited = emptySet(),
            currentIndex = 0,
            startedAt = now,
            expiresAt = expiresAt
        )
        persist(progress)
        restoreProgress(progress, subject, ExamProgressCodec.remainingSeconds(progress, now), offline)
    }

    private fun restoreProgress(
        progress: PersistedExamProgress,
        subject: SubjectEntity,
        remainingSeconds: Int,
        offline: Boolean = false
    ) {
        examStartedAt = progress.startedAt
        examExpiresAt = progress.expiresAt

        val questions = progress.questions.map {
            Question(
                id = it.id,
                text = it.text,
                maxScore = it.maxScore
            )
        }

        _state.value = ExamState(
            questions = questions,
            answers = progress.answers,
            skippedQuestionIds = progress.skipped,
            visitedQuestionIds = progress.visited + questions.getOrNull(progress.currentIndex)?.id.orEmpty(),
            currentQuestionIndex = progress.currentIndex,
            timeLeftSeconds = remainingSeconds,
            isLoading = false,
            disciplineTitle = subject.title,
            isOffline = offline
        )

        if (questions.isNotEmpty()) {
            if (remainingSeconds <= 0) {
                finishExam()
            } else {
                startTimer()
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
        _state.update {
            it.copy(
                answers = it.answers + (question.id to text),
                // Ответ на пропущенный вопрос снимает отметку «пропущен».
                skippedQuestionIds = if (text.isNotBlank()) {
                    it.skippedQuestionIds - question.id
                } else {
                    it.skippedQuestionIds
                }
            )
        }
        schedulePersist()
    }

    fun nextQuestion() {
        moveTo(_state.value.currentQuestionIndex + 1)
    }

    /**
     * «Пропустить» фиксирует статус вопроса: он уйдёт на сервер как `skipped`,
     * а не просто «следующий вопрос» (docs/exam-flow.md §1.2).
     */
    fun skipQuestion() {
        val question = _state.value.questions.getOrNull(_state.value.currentQuestionIndex) ?: return
        _state.update {
            it.copy(
                skippedQuestionIds = it.skippedQuestionIds + question.id,
                visitedQuestionIds = it.visitedQuestionIds + question.id
            )
        }
        viewModelScope.launch { persistCurrentState() }
        moveTo(_state.value.currentQuestionIndex + 1)
    }

    fun goToQuestion(index: Int) {
        moveTo(index)
    }

    private fun moveTo(index: Int) {
        val questions = _state.value.questions
        if (index !in questions.indices) return
        _state.update {
            it.copy(
                currentQuestionIndex = index,
                visitedQuestionIds = it.visitedQuestionIds + questions[index].id
            )
        }
        schedulePersist()
    }

    private fun schedulePersist() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(SAVE_DELAY_MS)
            persistCurrentState()
        }
    }

    private suspend fun persistCurrentState() {
        val snapshot = _state.value
        if (snapshot.questions.isEmpty() || snapshot.isFinished) return
        persist(
            PersistedExamProgress(
                subjectId = currentSubjectId,
                attemptExternalId = "",
                questions = snapshot.questions.map {
                    ExamQuestionSnapshot(id = it.id, text = it.text, maxScore = it.maxScore)
                },
                answers = snapshot.answers,
                skipped = snapshot.skippedQuestionIds,
                visited = snapshot.visitedQuestionIds,
                currentIndex = snapshot.currentQuestionIndex,
                startedAt = examStartedAt,
                expiresAt = examExpiresAt
            )
        )
    }

    private suspend fun persist(progress: PersistedExamProgress) {
        runCatching { progressDao.save(ExamProgressCodec.encode(progress)) }
    }

    /**
     * Завершает попытку: сохраняет снимок локально, отправляет на сервер и показывает
     * его авторитетные баллы. Без ответа сервера попытка остаётся «ожидает проверки».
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
                persistCurrentState()

                val userId = sessionManager.userId.first().coerceAtLeast(0)
                val answers = snapshot.answers
                val answered = snapshot.questions.count { !answers[it.id].isNullOrBlank() }
                _state.update {
                    it.copy(isChecking = true, checkedCount = 0, totalToCheck = answered)
                }

                val snapshots = snapshot.questions.map { question ->
                    val answer = answers[question.id]?.trim().orEmpty()
                    AttemptQuestionSnapshot(
                        questionId = question.id.toIntOrNull() ?: 0,
                        text = question.text,
                        maxScore = question.maxScore,
                        answer = answer,
                        score = 0,
                        feedback = "",
                        skipped = snapshot.skippedQuestionIds.contains(question.id) &&
                            answer.isBlank()
                    )
                }

                val saved = mobileSync.saveAttempt(
                    AttemptEntity(
                        userId = userId,
                        disciplineId = currentSubjectId,
                        score = 0,
                        questionsTotal = snapshot.questions.size,
                        questionsAnswered = answered,
                        startedAt = examStartedAt,
                        finishedAt = System.currentTimeMillis(),
                        needsReview = true
                    ),
                    snapshots
                )

                if (saved !is RemoteResult.Success) {
                    _state.update {
                        it.copy(
                            isChecking = false,
                            isFinished = true,
                            needsReview = true,
                            errorMessage = "Не удалось сохранить попытку на устройстве"
                        )
                    }
                    return@launch
                }

                // Попытка уже сохранена в Room: черновик больше не нужен, иначе при
                // повторном открытии экрана можно случайно начать вторую попытку.
                runCatching { progressDao.clear(currentSubjectId) }

                val upload = mobileSync.uploadAttempt(saved.value)
                val graded = (upload as? RemoteResult.Success<ServerAttemptResult>)?.value
                val needsReview = graded == null || graded.needsReview || graded.percent == null
                val byPosition = graded?.questions.orEmpty().associateBy { it.position }
                val finishedAt = System.currentTimeMillis()

                writeDialogLogs(
                    userId = userId,
                    questions = snapshot.questions.mapIndexed { index, question ->
                        val answer = answers[question.id]?.trim().orEmpty()
                        val skipped = snapshot.skippedQuestionIds.contains(question.id) &&
                            answer.isBlank()
                        DialogLine(
                            index = index,
                            question = question,
                            answer = answer,
                            skipped = skipped,
                            feedback = feedbackFor(byPosition[index + 1]?.feedback, skipped, answer)
                        )
                    },
                    finishedAt = finishedAt
                )

                val results = snapshot.questions.mapIndexedNotNull { index, question ->
                    val gradedQuestion = byPosition[index + 1] ?: return@mapIndexedNotNull null
                    val answer = answers[question.id]?.trim().orEmpty()
                    QuestionResult(
                        questionId = question.id,
                        score = (gradedQuestion.score ?: 0.0).roundToInt().coerceAtLeast(0),
                        maxScore = gradedQuestion.maxScore.roundToInt().coerceAtLeast(1),
                        feedback = gradedQuestion.feedback.orEmpty(),
                        hasAnswer = answer.isNotBlank(),
                        skipped = gradedQuestion.status == "skipped"
                    )
                }

                _state.update {
                    it.copy(
                        isFinished = true,
                        isChecking = false,
                        checkedCount = results.size,
                        score = graded?.percent?.roundToInt(),
                        gradeCode = graded?.gradeCode,
                        earnedPoints = graded?.earnedPoints,
                        maxPoints = graded?.maxPoints,
                        needsReview = needsReview,
                        isOffline = upload !is RemoteResult.Success,
                        results = results
                    )
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isChecking = false,
                        isFinished = true,
                        needsReview = true,
                        errorMessage = e.message ?: "Не удалось завершить попытку"
                    )
                }
            } finally {
                isFinishing = false
            }
        }
    }

    private data class DialogLine(
        val index: Int,
        val question: Question,
        val answer: String,
        val skipped: Boolean,
        val feedback: String
    )

    private fun feedbackFor(serverFeedback: String?, skipped: Boolean, answer: String): String =
        when {
            !serverFeedback.isNullOrBlank() -> serverFeedback
            skipped -> "Вопрос пропущен"
            answer.isBlank() -> "Ответ не дан"
            else -> "Ответ получен, ожидает проверки на сервере"
        }

    private suspend fun writeDialogLogs(
        userId: Int,
        questions: List<DialogLine>,
        finishedAt: Long
    ) {
        val logs = questions.map { line ->
            DialogLog(
                userId = userId,
                disciplineId = currentDisciplineId,
                questionId = line.question.id,
                questionText = line.question.text,
                userAnswer = when {
                    line.skipped -> "(Пропущен)"
                    line.answer.isBlank() -> "(Нет ответа)"
                    else -> line.answer
                },
                modelFeedback = line.feedback,
                skipped = line.skipped,
                // Внутри попытки сохраняем порядок: вопрос 1, вопрос 2, ...
                timestamp = examStartedAt + line.index + 1L
            )
        }
        logs.forEach { runCatching { logDao.insertLog(it) } }
    }

    override fun onCleared() {
        super.onCleared()
        timerJob?.cancel()
        saveJob?.cancel()
    }

    /**
     * Загружает журнал диалога текущей попытки из Room: вопрос, ответ сотрудника,
     * комментарий модели и отметку «пропущен».
     */
    fun loadDialogLog() {
        viewModelScope.launch {
            val userId = sessionManager.userId.first()
            _dialogLogs.value = runCatching {
                logDao.getForAttempt(userId, currentDisciplineId, examStartedAt)
            }.getOrDefault(emptyList())
        }
    }

    fun clearDialogLog() {
        _dialogLogs.value = emptyList()
    }

    private companion object {
        const val SAVE_DELAY_MS = 350L
    }
}
