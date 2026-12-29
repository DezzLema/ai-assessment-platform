package ru.ritg.assessmentvt.ui.admin.results

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.ritg.assessmentvt.data.local.AttemptDao
import ru.ritg.assessmentvt.data.local.AttemptResult
import ru.ritg.assessmentvt.data.local.DialogDao
import ru.ritg.assessmentvt.data.local.DialogMessageEntity
import ru.ritg.assessmentvt.data.local.EvaluationDao
import ru.ritg.assessmentvt.data.local.SubjectCard
import ru.ritg.assessmentvt.data.local.SubjectDao
import ru.ritg.assessmentvt.data.repository.MobileSyncRepository
import ru.ritg.assessmentvt.data.repository.RemoteResult
import ru.ritg.assessmentvt.utils.ErrorText
import javax.inject.Inject

data class AdminResultsState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val attempts: List<AttemptResult> = emptyList(),
    val subjects: List<SubjectCard> = emptyList(),
    val directions: List<String> = emptyList(),
    val groupBy: ResultsGroupBy = ResultsGroupBy.DISCIPLINE,
    val subjectFilterId: String? = null,
    val directionFilter: String? = null,
    val answersTarget: AnswersTarget? = null,
    val answers: List<AttemptAnswers> = emptyList(),
    val answersLoading: Boolean = false,
    // Лог диалога по каждой попытке: вопрос, ответ, комментарий.
    val dialogByAttempt: Map<String, List<DialogMessageEntity>> = emptyMap()
) {
    val hasFilters: Boolean
        get() = subjectFilterId != null || directionFilter != null

    val filteredAttempts: List<AttemptResult>
        get() = attempts.filter { attempt ->
            val matchesSubject = subjectFilterId == null || attempt.disciplineId == subjectFilterId
            val matchesDirection = directionFilter == null ||
                attempt.directionOrUnknown() == directionFilter
            matchesSubject && matchesDirection
        }

    // Направление или прочерк, если его нет.
    private fun AttemptResult.directionOrUnknown(): String =
        userDirection?.takeIf { it.isNotBlank() } ?: ResultsAggregator.UNKNOWN_DIRECTION
}

@HiltViewModel
class AdminResultsViewModel @Inject constructor(
    private val attemptDao: AttemptDao,
    private val subjectDao: SubjectDao,
    private val evaluationDao: EvaluationDao,
    private val dialogDao: DialogDao,
    private val mobileSync: MobileSyncRepository
) : ViewModel() {

    private val _state = MutableStateFlow(AdminResultsState())
    val state: StateFlow<AdminResultsState> = _state.asStateFlow()

    // Открытие вкладки: сначала отдаём кэш из Room, потом в фоне перечитываем с сервера
    // попытки, которые ещё помечены «ожидают проверки». Ошибки сети не показываем.
    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            emitState()
            pullFromServer()
            refreshAttemptsNeedingReview()
        }
    }

    // Забирает попытки с сервера: студент мог пройти тест в вебе или на другом
    // устройстве, в локальной базе таких строк ещё нет. Ошибки сети молчаливые.
    private suspend fun pullFromServer() {
        if (!mobileSync.hasSession()) return

        if (mobileSync.pullAdminAttempts() is RemoteResult.Success) {
            emitState()
        }
    }

    private suspend fun emitState() {
        try {
            val attempts = attemptDao.attemptResults()
            _state.update {
                it.copy(
                    isLoading = false,
                    error = null,
                    attempts = attempts,
                    subjects = subjectDao.subjectCards(),
                    directions = directionsOf(attempts)
                )
            }
        } catch (e: Exception) {
            _state.update {
                it.copy(isLoading = false, error = ErrorText.forUser(e, "Ошибка загрузки результатов"))
            }
        }
    }

    // Список направлений из попыток.
    private fun directionsOf(attempts: List<AttemptResult>): List<String> = attempts
        .map { it.userDirection?.takeIf { direction -> direction.isNotBlank() } }
        .map { it ?: ResultsAggregator.UNKNOWN_DIRECTION }
        .distinct()
        .sorted()

    // Перечитывает с сервера попытки, у которых уже может быть готовый разбор.
    // Сервер проверяет ответы несколько минут, поэтому «Ожидает проверки» не приговор.
    private suspend fun refreshAttemptsNeedingReview() {
        if (!mobileSync.hasSession()) return

        val ids = _state.value.attempts
            .filter { it.needsReview }
            .map { it.id }
            .take(MAX_REFRESHED_ATTEMPTS)
        if (ids.isEmpty()) return

        var changed = false
        ids.forEach { attemptId ->
            when (mobileSync.refreshAttemptFromServer(attemptId)) {
                is RemoteResult.Success -> changed = true
                else -> Unit
            }
        }
        if (changed) emitState()
    }

    // Меняет группировку результатов.
    fun setGroupBy(groupBy: ResultsGroupBy) {
        _state.update { it.copy(groupBy = groupBy) }
    }

    // Фильтр по предмету.
    fun setSubjectFilter(subjectId: String?) {
        _state.update { it.copy(subjectFilterId = subjectId) }
    }

    // Фильтр по направлению.
    fun setDirectionFilter(direction: String?) {
        _state.update { it.copy(directionFilter = direction) }
    }

    // Сбрасывает фильтры.
    fun resetFilters() {
        _state.update { it.copy(subjectFilterId = null, directionFilter = null) }
    }

    // Открывает окно с ответами студента.
    fun openAnswers(userId: String, subjectId: String, studentName: String, subjectTitle: String) {
        _state.update {
            it.copy(
                answersTarget = AnswersTarget(userId, subjectId, studentName, subjectTitle),
                answers = emptyList(),
                answersLoading = true
            )
        }
        viewModelScope.launch {
            // Кэш показываем сразу, сервер подтягиваем следом.
            publishAnswers(userId, subjectId, loading = false)
            refreshAnswersFromServer(userId, subjectId)
        }
    }

    // Обновляет разбор по серверу: у попыток, проверенных после таймаута загрузки,
    // локально остались заглушки «Ожидает проверки».
    private suspend fun refreshAnswersFromServer(userId: String, subjectId: String) {
        if (!mobileSync.hasSession()) return

        val ids = _state.value.attempts
            .filter { it.userId == userId && it.disciplineId == subjectId }
            .map { it.id }
            .take(MAX_REFRESHED_ATTEMPTS)
        if (ids.isEmpty()) return

        var changed = false
        ids.forEach { attemptId ->
            when (mobileSync.refreshAttemptFromServer(attemptId)) {
                is RemoteResult.Success -> changed = true
                else -> Unit
            }
        }
        if (changed) emitState()
        publishAnswers(userId, subjectId, loading = false)
    }

    private suspend fun publishAnswers(userId: String, subjectId: String, loading: Boolean) {
        val reviews = runCatching {
            evaluationDao.reviewRows(userId, subjectId)
        }.getOrDefault(emptyList())

        val points = runCatching {
            evaluationDao.evaluationPointRows(userId, subjectId)
                .groupBy { it.evaluationId }
        }.getOrDefault(emptyMap())

        val attempts = _state.value.attempts
            .filter { it.userId == userId && it.disciplineId == subjectId }

        // Журнал диалога хранится по попыткам: вопрос, ответ, комментарий модели.
        val dialogues = attempts.associate { attempt ->
            attempt.id to runCatching { dialogDao.forAttempt(attempt.id) }
                .getOrDefault(emptyList())
        }

        _state.update {
            // Пока грузили, администратор мог закрыть окно или открыть другого студента.
            if (it.answersTarget?.userId != userId || it.answersTarget?.subjectId != subjectId) {
                it
            } else {
                it.copy(
                    answers = AnswerReviewsAggregator.byAttempts(reviews, attempts, points),
                    dialogByAttempt = dialogues,
                    answersLoading = loading
                )
            }
        }
    }

    // Закрывает окно с ответами.
    fun closeAnswers() {
        _state.update {
            it.copy(
                answersTarget = null,
                answers = emptyList(),
                dialogByAttempt = emptyMap(),
                answersLoading = false
            )
        }
    }

    private companion object {
        // Сколько попыток обновляем за один заход, чтобы не устроить лавину запросов.
        const val MAX_REFRESHED_ATTEMPTS = 20
    }
}
