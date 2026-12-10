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
import ru.ritg.assessmentritg.data.local.AttemptResult
import ru.ritg.assessmentritg.data.local.DialogLogDao
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.local.SubjectEntity
import ru.ritg.assessmentritg.data.local.UserDao
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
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

    /**
     * Кнопка «Обновить» в панели результатов: сначала показываем кэш, затем досылаем
     * неподтверждённые попытки и обновляем серверные данные, после чего перечитываем Room.
     */
    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            emitState()

            mobileSync.refresh()
            emitState()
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
     */
    fun openDetailsFor(userId: Int, subjectId: Int) {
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

            val user = runCatching { userDao.getUserById(userId) }.getOrNull()
            val subject = runCatching { subjectDao.getSubjectById(subjectId) }.getOrNull()
            val dialog = runCatching {
                dialogLogDao.getForAttempt(userId, subjectId.toString(), attempt.startedAt)
            }.getOrDefault(emptyList())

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
    }

    fun closeDetails() {
        _state.update { it.copy(details = null, detailsLoading = false) }
    }
}
