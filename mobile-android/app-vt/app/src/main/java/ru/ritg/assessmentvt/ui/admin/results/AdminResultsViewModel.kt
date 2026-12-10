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
    /** Лог диалога по каждой попытке: question → answer → feedback. */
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

    private fun AttemptResult.directionOrUnknown(): String =
        userDirection?.takeIf { it.isNotBlank() } ?: ResultsAggregator.UNKNOWN_DIRECTION
}

@HiltViewModel
class AdminResultsViewModel @Inject constructor(
    private val attemptDao: AttemptDao,
    private val subjectDao: SubjectDao,
    private val evaluationDao: EvaluationDao,
    private val dialogDao: DialogDao
) : ViewModel() {

    private val _state = MutableStateFlow(AdminResultsState())
    val state: StateFlow<AdminResultsState> = _state.asStateFlow()

    fun load() {
        viewModelScope.launch {
            _state.update { it.copy(isLoading = true, error = null) }
            try {
                val attempts = attemptDao.attemptResults()
                val subjects = subjectDao.subjectCards()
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
                    it.copy(isLoading = false, error = e.message ?: "Ошибка загрузки результатов")
                }
            }
        }
    }

    fun setGroupBy(groupBy: ResultsGroupBy) {
        _state.update { it.copy(groupBy = groupBy) }
    }

    fun setSubjectFilter(subjectId: String?) {
        _state.update { it.copy(subjectFilterId = subjectId) }
    }

    fun setDirectionFilter(direction: String?) {
        _state.update { it.copy(directionFilter = direction) }
    }

    fun resetFilters() {
        _state.update { it.copy(subjectFilterId = null, directionFilter = null) }
    }

    fun openAnswers(userId: String, subjectId: String, studentName: String, subjectTitle: String) {
        _state.update {
            it.copy(
                answersTarget = AnswersTarget(userId, subjectId, studentName, subjectTitle),
                answers = emptyList(),
                answersLoading = true
            )
        }
        viewModelScope.launch {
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
                        answersLoading = false
                    )
                }
            }
        }
    }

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
}
