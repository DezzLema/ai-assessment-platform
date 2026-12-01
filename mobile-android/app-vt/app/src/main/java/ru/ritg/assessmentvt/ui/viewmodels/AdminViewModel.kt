package ru.ritg.assessmentvt.ui.viewmodels

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import ru.ritg.assessmentvt.data.ai.AiModelRegistry
import ru.ritg.assessmentvt.data.ai.AiSettingsRepository
import ru.ritg.assessmentvt.data.ai.QuestionPointsCodec
import ru.ritg.assessmentvt.data.ai.MaterialSource
import ru.ritg.assessmentvt.data.ai.QuestionGenerationRequest
import ru.ritg.assessmentvt.data.local.MaterialDao
import ru.ritg.assessmentvt.data.local.MaterialEntity
import ru.ritg.assessmentvt.data.local.MaterialStorage
import ru.ritg.assessmentvt.data.local.QuestionEntity
import ru.ritg.assessmentvt.data.local.SubjectDao
import ru.ritg.assessmentvt.data.local.SubjectEntity
import ru.ritg.assessmentvt.data.local.UserDao
import ru.ritg.assessmentvt.data.local.UserEntity
import javax.inject.Inject

data class MaterialsUiState(
    val subjectId: Int? = null,
    val isLoading: Boolean = false,
    val isUploading: Boolean = false,
    val materials: List<MaterialEntity> = emptyList(),
    val error: String? = null
)

sealed interface QuestionGenerationState {
    data object Idle : QuestionGenerationState
    data object Loading : QuestionGenerationState
    data class Success(val count: Int) : QuestionGenerationState
    data class Error(val message: String) : QuestionGenerationState
}

@HiltViewModel
class AdminViewModel @Inject constructor(
    private val userDao: UserDao,
    private val subjectDao: SubjectDao,
    private val materialDao: MaterialDao,
    private val materialStorage: MaterialStorage,
    private val aiSettingsRepository: AiSettingsRepository,
    private val aiModelRegistry: AiModelRegistry
) : ViewModel() {

    private val _users = MutableStateFlow<List<UserEntity>>(emptyList())
    val users: StateFlow<List<UserEntity>> = _users

    private val _subjects = MutableStateFlow<List<SubjectEntity>>(emptyList())
    val subjects: StateFlow<List<SubjectEntity>> = _subjects

    // Состояние для вопросов текущего выбранного предмета
    private val _questions = MutableStateFlow<List<QuestionEntity>>(emptyList())
    val questions: StateFlow<List<QuestionEntity>> = _questions

    // Состояние диалога материалов конкретного предмета
    private val _materialsState = MutableStateFlow(MaterialsUiState())
    val materialsState: StateFlow<MaterialsUiState> = _materialsState.asStateFlow()

    // Состояние генерации вопросов ИИ
    private val _generationState = MutableStateFlow<QuestionGenerationState>(QuestionGenerationState.Idle)
    val generationState: StateFlow<QuestionGenerationState> = _generationState.asStateFlow()

    val generationModelTitle: StateFlow<String> = aiSettingsRepository.generationModelId
        .map { modelId -> aiModelRegistry.generationModelTitle(modelId) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = aiModelRegistry.generationModelTitle(aiModelRegistry.defaultGenerationModelId)
        )

    fun loadUsers() {
        viewModelScope.launch { _users.value = userDao.getAllUsers() }
    }

    fun addUser(fullName: String, email: String, pass: String, role: String, direction: String) {
        viewModelScope.launch {
            userDao.insertUser(
                UserEntity(
                    fullName = fullName,
                    email = email,
                    password = pass,
                    role = role,
                    direction = direction
                )
            )
            loadUsers()
        }
    }

    fun deleteUser(id: Int) {
        viewModelScope.launch {
            userDao.deleteUser(id)
            loadUsers()
        }
    }

    fun loadSubjects() {
        viewModelScope.launch { _subjects.value = subjectDao.getAllSubjects() }
    }

    fun addSubject(title: String, description: String, deadline: String, timeLimit: Int, questionsCount: Int) {
        viewModelScope.launch {
            subjectDao.insertSubject(SubjectEntity(title = title, description = description, deadline = deadline, timeLimitMinutes = timeLimit, questionsCount = questionsCount))
            loadSubjects()
        }
    }

    fun updateSubject(subject: SubjectEntity) {
        viewModelScope.launch {
            subjectDao.updateSubject(subject)
            loadSubjects()
        }
    }

    fun deleteSubject(subject: SubjectEntity) {
        viewModelScope.launch {
            subjectDao.deleteQuestionsForSubject(subject.id)
            materialDao.deleteForSubject(subject.id)
            materialStorage.deleteAll(subject.id)
            subjectDao.deleteSubject(subject)
            if (_materialsState.value.subjectId == subject.id) {
                _materialsState.value = MaterialsUiState()
            }
            loadSubjects()
        }
    }

    // Загрузка вопросов для конкретного предмета
    fun loadQuestionsForSubject(subjectId: Int) {
        viewModelScope.launch {
            _questions.value = subjectDao.getQuestionsForSubject(subjectId)
        }
    }

    // Добавление нового вопроса
    fun addQuestion(subjectId: Int, text: String) {
        viewModelScope.launch {
            subjectDao.insertQuestion(QuestionEntity(subjectId = subjectId, text = text))
            loadQuestionsForSubject(subjectId)
        }
    }

    // Редактирование существующего вопроса
    fun updateQuestion(question: QuestionEntity) {
        viewModelScope.launch {
            subjectDao.updateQuestion(question)
            loadQuestionsForSubject(question.subjectId)
        }
    }

    fun deleteQuestion(question: QuestionEntity) {
        viewModelScope.launch {
            subjectDao.deleteQuestion(question)
            loadQuestionsForSubject(question.subjectId)
        }
    }

    fun clearGenerationState() {
        _generationState.value = QuestionGenerationState.Idle
    }

    /**
     * Генерирует вопросы по прикреплённым материалам и добавляет их в банк теста.
     * Модель берётся из настроек ИИ (сейчас — заглушка).
     */
    fun generateQuestions(subjectId: Int, count: Int) {
        viewModelScope.launch {
            _generationState.value = QuestionGenerationState.Loading
            try {
                val subject = subjectDao.getSubjectById(subjectId)
                    ?: throw IllegalStateException("Тест не найден")

                val materials = materialDao.getForSubject(subjectId)
                if (materials.isEmpty()) {
                    _generationState.value = QuestionGenerationState.Error(
                        "Сначала прикрепите материалы к тесту"
                    )
                    return@launch
                }

                val modelId = aiSettingsRepository.generationModelId.first()
                val generator = aiModelRegistry.questionGenerator(modelId)

                val generated = generator.generate(
                    QuestionGenerationRequest(
                        subjectTitle = subject.title,
                        subjectDescription = subject.description,
                        materials = materials.map { material ->
                            MaterialSource(
                                fileName = material.originalName,
                                mimeType = material.mimeType,
                                filePath = materialStorage.fileFor(material).absolutePath
                            )
                        },
                        count = count.coerceIn(1, MAX_GENERATED_QUESTIONS)
                    )
                )

                generated.forEach { item ->
                    subjectDao.insertQuestion(
                        QuestionEntity(
                            subjectId = subjectId,
                            text = item.text,
                            isGenerated = true,
                            pointsJson = QuestionPointsCodec.encode(item.points)
                        )
                    )
                }

                _generationState.value = QuestionGenerationState.Success(generated.size)
                loadQuestionsForSubject(subjectId)
            } catch (e: Exception) {
                _generationState.value = QuestionGenerationState.Error(
                    e.message ?: "Не удалось сгенерировать вопросы"
                )
            }
        }
    }

    private companion object {
        const val MAX_GENERATED_QUESTIONS = 100
    }

    // --- Материалы предмета ---

    fun openMaterials(subjectId: Int) {
        _materialsState.value = MaterialsUiState(subjectId = subjectId, isLoading = true)
        viewModelScope.launch {
            try {
                val materials = materialDao.getForSubject(subjectId)
                _materialsState.update { it.copy(isLoading = false, materials = materials) }
            } catch (e: Exception) {
                _materialsState.update {
                    it.copy(isLoading = false, error = e.message ?: "Ошибка загрузки материалов")
                }
            }
        }
    }

    fun closeMaterials() {
        _materialsState.value = MaterialsUiState()
    }

    fun addMaterial(uri: Uri) {
        val subjectId = _materialsState.value.subjectId ?: return
        viewModelScope.launch {
            _materialsState.update { it.copy(isUploading = true, error = null) }
            try {
                materialStorage.save(subjectId, uri).fold(
                    onSuccess = { material -> materialDao.insert(material) },
                    onFailure = { error ->
                        _materialsState.update {
                            it.copy(error = error.message ?: "Не удалось прикрепить файл")
                        }
                    }
                )
                _materialsState.update {
                    it.copy(
                        isUploading = false,
                        materials = materialDao.getForSubject(subjectId)
                    )
                }
            } catch (e: Exception) {
                _materialsState.update {
                    it.copy(isUploading = false, error = e.message ?: "Ошибка загрузки файла")
                }
            }
        }
    }

    fun deleteMaterial(material: MaterialEntity) {
        viewModelScope.launch {
            try {
                materialStorage.delete(material)
                materialDao.delete(material)
                val subjectId = _materialsState.value.subjectId ?: material.subjectId
                _materialsState.update {
                    it.copy(materials = materialDao.getForSubject(subjectId))
                }
            } catch (e: Exception) {
                _materialsState.update {
                    it.copy(error = e.message ?: "Не удалось удалить файл")
                }
            }
        }
    }
}
