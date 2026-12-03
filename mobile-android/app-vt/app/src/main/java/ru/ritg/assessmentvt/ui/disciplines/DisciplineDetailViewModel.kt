package ru.ritg.assessmentvt.ui.disciplines

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.ritg.assessmentvt.data.local.AssessmentEntity
import ru.ritg.assessmentvt.data.local.AttemptDao
import ru.ritg.assessmentvt.data.local.MaterialDao
import ru.ritg.assessmentvt.data.local.MaterialEntity
import ru.ritg.assessmentvt.data.local.SessionManager
import ru.ritg.assessmentvt.data.local.SubjectDao
import javax.inject.Inject
import kotlin.math.roundToInt

sealed interface DisciplineDetailUiState {
    data object Loading : DisciplineDetailUiState
    data class Error(val message: String) : DisciplineDetailUiState
    data class Success(
        val assessment: AssessmentEntity,
        val subjectTitle: String,
        val subjectDescription: String?,
        val availableQuestions: Int,
        val bestScore: Int?,
        val materials: List<MaterialEntity>
    ) : DisciplineDetailUiState {
        /** Сколько вопросов реально попадёт в попытку (с учётом настройки админа). */
        val questionsToPass: Int
            get() = if (assessment.questionsCount in 1..availableQuestions) {
                assessment.questionsCount
            } else {
                availableQuestions
            }
    }
}

@HiltViewModel
class DisciplineDetailViewModel @Inject constructor(
    private val subjectDao: SubjectDao,
    private val attemptDao: AttemptDao,
    private val materialDao: MaterialDao,
    private val sessionManager: SessionManager
) : ViewModel() {

    private val _state = MutableStateFlow<DisciplineDetailUiState>(DisciplineDetailUiState.Loading)
    val state: StateFlow<DisciplineDetailUiState> = _state.asStateFlow()

    fun load(disciplineId: String) {
        viewModelScope.launch {
            _state.value = DisciplineDetailUiState.Loading
            try {
                val assessment = subjectDao.assessmentById(disciplineId)
                if (assessment == null) {
                    _state.value = DisciplineDetailUiState.Error("Дисциплина не найдена")
                    return@launch
                }
                val subject = subjectDao.subjectById(assessment.subjectId)
                if (subject == null) {
                    _state.value = DisciplineDetailUiState.Error("Дисциплина не найдена")
                    return@launch
                }

                val availableQuestions = subjectDao.countQuestions(subject.id)
                val materials = materialDao.getForSubject(subject.id)
                val userId = sessionManager.userId.first()
                val bestScore = if (userId.isNotBlank()) {
                    attemptDao.bestPercent(userId, assessment.id)?.roundToInt()
                } else {
                    null
                }

                _state.value = DisciplineDetailUiState.Success(
                    assessment = assessment,
                    subjectTitle = subject.title,
                    subjectDescription = subject.description,
                    availableQuestions = availableQuestions,
                    bestScore = bestScore,
                    materials = materials
                )
            } catch (e: Exception) {
                _state.value = DisciplineDetailUiState.Error(e.message ?: "Ошибка загрузки")
            }
        }
    }
}
