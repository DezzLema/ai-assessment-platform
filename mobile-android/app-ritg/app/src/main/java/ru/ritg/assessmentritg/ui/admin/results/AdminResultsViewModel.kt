package ru.ritg.assessmentritg.ui.admin.results

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.ritg.assessmentritg.data.local.AttemptDao
import ru.ritg.assessmentritg.data.local.AttemptEntity
import ru.ritg.assessmentritg.data.local.AttemptResult
import ru.ritg.assessmentritg.data.local.DialogLogDao
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.local.SubjectEntity
import ru.ritg.assessmentritg.data.local.UserDao
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.RemoteResult
import javax.inject.Inject

data class AdminResultsState(
    val isLoading: Boolean = true,
    val error: String? = null,
    val attempts: List<AttemptResult> = emptyList(),
    val subjects: List<SubjectEntity> = emptyList(),
    val directions: List<String> = emptyList(),
    val groupBy: ResultsGroupBy = ResultsGroupBy.DISCIPLINE,
    val subjectFilterId: Int? = null,
    val directionFilter: String? = null,
    /** Разбор выбранной попытки: ответы сотрудника, комментарии модели, журнал диалога. */
    val details: AttemptDetails? = null,
    val detailsLoading: Boolean = false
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

    private fun AttemptResult.directionOrUnknown(): String =
        userDirection?.takeIf { it.isNotBlank() } ?: ResultsAggregator.UNKNOWN_DIRECTION
}

@HiltViewModel
class AdminResultsViewModel @Inject constructor(
    private val attemptDao: AttemptDao,
    private val subjectDao: SubjectDao,
    private val userDao: UserDao,
    private val dialogLogDao: DialogLogDao,
    private val mobileSync: MobileSyncRepository
) : ViewModel() {

    private val _state = MutableStateFlow(AdminResultsState())
    val state: StateFlow<AdminResultsState> = _state.asStateFlow()

    /** Номер последнего запроса разбора: поздние ответы сервера не должны его перебивать. */
    private var detailsRequest = 0

    /**
     * Кнопка «Обновить» в панели результатов: сначала показываем кэш, затем досылаем
     * неподтверждённые попытки и обновляем серверные данные, после чего перечитываем Room.
     *
     * Дополнительно перечитываем попытки с `needsReview`: сервер мог проверить их,
     * пока приложение было закрыто.
     */
    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            emitState()

            mobileSync.refresh()
            emitState()

            refreshAttemptsNeedingReview()
        }
    }

    private suspend fun emitState() {
        try {
            val attempts = attemptDao.getAttemptResults()
            val subjects = subjectDao.getAllSubjects()
            val directions = attempts
                .map { it.userDirection?.takeIf { direction -> direction.isNotBlank() } }
                .map { it ?: ResultsAggregator.UNKNOWN_DIRECTION }
                .distinct()
                .sorted()

            _state.update {
                it.copy(
                    isLoading = false,
                    error = null,
                    attempts = attempts,
                    subjects = subjects,
                    directions = directions
                )
            }
        } catch (e: Exception) {
            _state.update {
                it.copy(
                    isLoading = false,
                    error = e.message ?: "Ошибка загрузки результатов"
                )
            }
        }
    }

    /** Фоновое обновление попыток, по которым сервер ещё не подтвердил баллы. */
    private suspend fun refreshAttemptsNeedingReview() {
        if (!mobileSync.hasSession()) return

        val pending = runCatching {
            attemptDao.attemptsNeedingReview(MAX_REFRESHED_ATTEMPTS)
        }.getOrDefault(emptyList())
        if (pending.isEmpty()) return

        var changed = false
        pending.forEach { attempt ->
            when (mobileSync.refreshAttemptFromServer(attempt.id)) {
                is RemoteResult.Success -> changed = true
                // Фоновое обновление не должно показывать ошибку: генерация/проверка
                // всё равно продолжается на сервере.
                else -> Unit
            }
        }
        if (changed) emitState()
    }

    fun setGroupBy(groupBy: ResultsGroupBy) {
        _state.update { it.copy(groupBy = groupBy) }
    }

    fun setSubjectFilter(subjectId: Int?) {
        _state.update { it.copy(subjectFilterId = subjectId) }
    }

    fun setDirectionFilter(direction: String?) {
        _state.update { it.copy(directionFilter = direction) }
    }

    fun resetFilters() {
        _state.update { it.copy(subjectFilterId = null, directionFilter = null) }
    }

    /**
     * Разбор последней попытки сотрудника по аттестации: ответы, баллы и комментарии модели
     * из снимка попытки + журнал диалога. Ошибки чтения не роняют экран — показываем то,
     * что удалось прочитать.
     *
     * Сначала показываем локальный снимок, затем в фоне перечитываем попытку с сервера:
     * если она была проверена после обрыва загрузки, «Ожидает проверки» заменится
     * реальными баллами и комментариями.
     */
    fun openDetailsFor(userId: Int, subjectId: Int) {
        val request = ++detailsRequest
        viewModelScope.launch {
            _state.update { it.copy(detailsLoading = true) }
            val attempt = runCatching {
                attemptDao.getAttemptsForUser(userId)
                    .filter { it.disciplineId == subjectId }
                    .maxByOrNull { it.finishedAt }
            }.getOrNull()

            if (attempt == null) {
                _state.update { it.copy(detailsLoading = false) }
                return@launch
            }

            publishDetails(attempt, userId, subjectId, request)
            refreshDetails(attempt.id, userId, subjectId, request)
        }
    }

    private suspend fun publishDetails(
        attempt: AttemptEntity,
        userId: Int,
        subjectId: Int,
        request: Int
    ) {
        if (request != detailsRequest) return

        val user = runCatching { userDao.getUserById(userId) }.getOrNull()
        val subject = runCatching { subjectDao.getSubjectById(subjectId) }.getOrNull()
        val dialog = runCatching {
            dialogLogDao.getForAttempt(userId, subjectId.toString(), attempt.startedAt)
        }.getOrDefault(emptyList())

        if (request != detailsRequest) return

        _state.update {
            it.copy(
                details = AttemptDetailsParser.details(
                    attempt = attempt,
                    studentName = user?.fullName,
                    subjectTitle = subject?.title,
                    dialog = dialog
                ),
                detailsLoading = false
            )
        }
    }

    /** Перечитывает попытку с сервера и обновляет разбор, если она уже проверена. */
    private suspend fun refreshDetails(
        attemptId: Long,
        userId: Int,
        subjectId: Int,
        request: Int
    ) {
        if (!mobileSync.hasSession()) return

        val refreshed = when (mobileSync.refreshAttemptFromServer(attemptId)) {
            is RemoteResult.Success -> attemptDao.attemptById(attemptId)
            else -> null
        } ?: return

        publishDetails(refreshed, userId, subjectId, request)
    }

    fun closeDetails() {
        detailsRequest++
        _state.update { it.copy(details = null, detailsLoading = false) }
    }

    private companion object {
        /** Сколько попыток обновляем за один заход: защита от лавины запросов. */
        const val MAX_REFRESHED_ATTEMPTS = 20
    }
}
