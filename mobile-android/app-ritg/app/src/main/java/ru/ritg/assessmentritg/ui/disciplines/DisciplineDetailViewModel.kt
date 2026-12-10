package ru.ritg.assessmentritg.ui.disciplines

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import ru.ritg.assessmentritg.data.local.AttemptDao
import ru.ritg.assessmentritg.data.local.MaterialDao
import ru.ritg.assessmentritg.data.local.MaterialEntity
import ru.ritg.assessmentritg.data.local.MaterialStorage
import ru.ritg.assessmentritg.data.local.SessionManager
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.local.SubjectEntity
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.RemoteResult
import ru.ritg.assessmentritg.utils.isAvailableFromInFuture
import ru.ritg.assessmentritg.utils.isDeadlinePassed
import javax.inject.Inject

sealed interface DisciplineDetailUiState {
    data object Loading : DisciplineDetailUiState
    data class Error(val message: String) : DisciplineDetailUiState
    data class Success(
        val subject: SubjectEntity,
        val availableQuestions: Int,
        val bestScore: Int?,
        val materials: List<MaterialEntity>
    ) : DisciplineDetailUiState {

        val questionsToPass: Int
            get() = if (subject.questionsCount in 1..availableQuestions) {
                subject.questionsCount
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

            // Локальный кэш — сразу, затем серверное обновление (сроки/вопросы/материалы из веба).
            emit(disciplineId)
            mobileSync.refresh()
            pullMaterials(disciplineId)
            emit(disciplineId)
        }
    }

    /**
     * Материалы берём с сервера: загруженные через веб-админку файлы на телефоне
     * изначально отсутствуют. Доступные — только у аттестации, окно которой открыто.
     */
    private suspend fun pullMaterials(disciplineId: String) {
        val id = disciplineId.toIntOrNull() ?: return
        val subject = subjectDao.getSubjectById(id) ?: return
        if (subject.externalId.isBlank()) return
        if (isDeadlinePassed(subject.deadline)) return
        if (isAvailableFromInFuture(subject.availableFrom)) return
        mobileSync.pullSubjectMaterials(subject)
    }

    /** Открывает материал: скачивает его с сервера, если файла ещё нет на устройстве. */
    fun prepareMaterial(material: MaterialEntity, onReady: (MaterialEntity) -> Unit) {
        viewModelScope.launch {
            _materialError.value = null
            if (materialStorage.fileFor(material).exists()) {
                onReady(material)
                return@launch
            }

            when (val result = mobileSync.downloadMaterial(material)) {
                is RemoteResult.Success ->
                    onReady(materialDao.getByExternalId(material.externalId) ?: material)

                is RemoteResult.Failure -> _materialError.value = result.message
                is RemoteResult.Skipped -> _materialError.value = "Нет связи с сервером"
            }
        }
    }

    fun clearMaterialError() {
        _materialError.value = null
    }

    private suspend fun emit(disciplineId: String) {
        try {
            val id = disciplineId.toIntOrNull()
            val subject = id?.let { subjectDao.getSubjectById(it) }
            if (subject == null) {
                _state.value = DisciplineDetailUiState.Error("Аттестация не найдена")
                return
            }

            val availableQuestions = subjectDao.getQuestionsCount(subject.id)
            val materials = materialDao.getForSubject(subject.id)
            val userId = sessionManager.userId.first()
            val bestScore = if (userId > 0) {
                attemptDao.getBestScore(userId, subject.id)
            } else {
                null
            }

            _state.value = DisciplineDetailUiState.Success(
                subject = subject,
                availableQuestions = availableQuestions,
                bestScore = bestScore,
                materials = materials
            )
        } catch (e: Exception) {
            _state.value = DisciplineDetailUiState.Error(e.message ?: "Ошибка загрузки")
        }
    }
}
