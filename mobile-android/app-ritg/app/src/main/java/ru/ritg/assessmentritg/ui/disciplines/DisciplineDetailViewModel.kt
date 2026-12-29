package ru.ritg.assessmentritg.ui.disciplines

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.ritg.assessmentritg.data.local.AssessmentEntity
import ru.ritg.assessmentritg.data.local.AssessmentStatus
import ru.ritg.assessmentritg.data.local.AttemptDao
import ru.ritg.assessmentritg.data.local.MaterialDao
import ru.ritg.assessmentritg.data.local.MaterialEntity
import ru.ritg.assessmentritg.data.local.MaterialStorage
import ru.ritg.assessmentritg.data.local.SessionManager
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.RemoteResult
import ru.ritg.assessmentritg.utils.ErrorText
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
    private val materialStorage: MaterialStorage,
    private val sessionManager: SessionManager,
    private val mobileSync: MobileSyncRepository
) : ViewModel() {

    private val _state = MutableStateFlow<DisciplineDetailUiState>(DisciplineDetailUiState.Loading)
    val state: StateFlow<DisciplineDetailUiState> = _state.asStateFlow()

    /** Ошибка скачивания материала (показывается под списком файлов). */
    private val _materialError = MutableStateFlow<String?>(null)
    val materialError: StateFlow<String?> = _materialError.asStateFlow()

    fun load(disciplineId: String) {
        viewModelScope.launch {
            _state.value = DisciplineDetailUiState.Loading
            try {
                val assessment = subjectDao.assessmentById(disciplineId)
                if (assessment == null) {
                    _state.value = DisciplineDetailUiState.Error("Аттестация не найдена")
                    return@launch
                }
                val subject = subjectDao.subjectById(assessment.subjectId)
                if (subject == null) {
                    _state.value = DisciplineDetailUiState.Error("Аттестация не найдена")
                    return@launch
                }

                // Материалы студент видит только у доступной дисциплины: опубликована
                // и текущее время внутри окна «доступ с / доступ до».
                if (isAvailable(assessment)) {
                    mobileSync.pullSubjectMaterials(subject.id, assessment.id)
                }

                val availableQuestions = subjectDao.countQuestions(subject.id)
                val materials = materialsForAssessment(subject.id, assessment.id)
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
                _state.value = DisciplineDetailUiState.Error(ErrorText.forUser(e, "Ошибка загрузки"))
            }
        }
    }

    /**
     * Материалы именно этого теста. Сервер уже фильтрует их по assessment_id;
     * дополнительно отбираем локальный кэш по идентификаторам, чтобы в тесте
     * не показывались файлы других тестов с тем же именем.
     */
    private suspend fun materialsForAssessment(
        subjectId: String,
        assessmentId: String
    ): List<MaterialEntity> {
        val cached = materialDao.getForSubject(subjectId)
        val remote = mobileSync.assessmentMaterials(subjectId, assessmentId)

        return when (remote) {
            is RemoteResult.Success -> {
                val allowed = remote.value.map { it.id }.toSet()
                cached.filter { it.id in allowed }
            }

            else -> cached
        }
    }

    /**
     * Открывает материал: если файл ещё не скачан, сначала загружает его с сервера
     * (материалы, добавленные через веб-админку, лежат только там).
     */
    fun prepareMaterial(material: MaterialEntity, onReady: (MaterialEntity) -> Unit) {
        viewModelScope.launch {
            _materialError.value = null
            if (materialStorage.fileFor(material).exists()) {
                onReady(material)
                return@launch
            }

            when (val result = mobileSync.downloadMaterial(material)) {
                is RemoteResult.Success -> onReady(materialDao.byId(material.id) ?: material)
                is RemoteResult.Failure -> _materialError.value = result.message
                is RemoteResult.Skipped -> _materialError.value = "Нет связи с сервером"
            }
        }
    }

    private fun isAvailable(assessment: AssessmentEntity): Boolean {
        if (assessment.status != AssessmentStatus.PUBLISHED) return false
        val now = System.currentTimeMillis()
        val notStarted = assessment.availableFrom?.let { now < it } ?: false
        val expired = assessment.availableUntil?.let { now > it } ?: false
        return !notStarted && !expired
    }
}
