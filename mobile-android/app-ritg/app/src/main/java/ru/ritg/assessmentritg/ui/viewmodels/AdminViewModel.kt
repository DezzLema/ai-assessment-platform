package ru.ritg.assessmentritg.ui.viewmodels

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
import ru.ritg.assessmentritg.data.ai.AiModelRegistry
import ru.ritg.assessmentritg.data.ai.AiSettingsRepository
import ru.ritg.assessmentritg.data.ai.MaterialSource
import ru.ritg.assessmentritg.data.ai.QuestionGenerationRequest
import ru.ritg.assessmentritg.data.local.DirectionDao
import ru.ritg.assessmentritg.data.local.MaterialDao
import ru.ritg.assessmentritg.data.local.MaterialEntity
import ru.ritg.assessmentritg.data.local.MaterialStorage
import ru.ritg.assessmentritg.data.local.QuestionEntity
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.local.SubjectEntity
import ru.ritg.assessmentritg.data.local.UserDao
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.RemoteResult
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

/**
 * Админ-панель работает по схеме «сначала сервер, потом Room»: изменения уходят в Laravel
 * и только после успешного ответа применяются локально. Ошибка сервера/сети показывается
 * в UI через [operationError], локальное состояние при этом не меняется.
 */
@HiltViewModel
class AdminViewModel @Inject constructor(
    private val userDao: UserDao,
    private val subjectDao: SubjectDao,
    private val materialDao: MaterialDao,
    private val directionDao: DirectionDao,
    private val materialStorage: MaterialStorage,
    private val aiSettingsRepository: AiSettingsRepository,
    private val aiModelRegistry: AiModelRegistry,
    private val mobileSync: MobileSyncRepository
) : ViewModel() {

    private val _users = MutableStateFlow<List<UserEntity>>(emptyList())
    val users: StateFlow<List<UserEntity>> = _users

    /**
     * Направления из серверного справочника: именно их названия принимает API.
     * Локальный список `Directions.list` — только офлайн-заглушка для UI.
     */
    private val _directionTitles = MutableStateFlow<List<String>>(emptyList())
    val directionTitles: StateFlow<List<String>> = _directionTitles

    init {
        viewModelScope.launch { refreshDirectionTitles() }
    }

    private suspend fun refreshDirectionTitles() {
        _directionTitles.value = directionDao.getAll().map { it.title }.filter { it.isNotBlank() }
    }

    private val _subjects = MutableStateFlow<List<SubjectEntity>>(emptyList())
    val subjects: StateFlow<List<SubjectEntity>> = _subjects

    private val _questions = MutableStateFlow<List<QuestionEntity>>(emptyList())
    val questions: StateFlow<List<QuestionEntity>> = _questions

    private val _materialsState = MutableStateFlow(MaterialsUiState())
    val materialsState: StateFlow<MaterialsUiState> = _materialsState.asStateFlow()

    private val _generationState =
        MutableStateFlow<QuestionGenerationState>(QuestionGenerationState.Idle)
    val generationState: StateFlow<QuestionGenerationState> = _generationState.asStateFlow()

    /** Последняя ошибка сервера для показа в админ-панели. */
    private val _operationError = MutableStateFlow<String?>(null)
    val operationError: StateFlow<String?> = _operationError.asStateFlow()

    val generationModelTitle: StateFlow<String> = aiSettingsRepository.generationModelId
        .map { modelId -> aiModelRegistry.generationModelTitle(modelId) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = aiModelRegistry.generationModelTitle(aiModelRegistry.defaultGenerationModelId)
        )

    fun dismissError() {
        _operationError.value = null
    }

    fun loadUsers() {
        viewModelScope.launch {
            _users.value = userDao.getAllUsers()
            // Список сотрудников видят только админ/методист — сервер решит это сам.
            mobileSync.refresh()
            _users.value = userDao.getAllUsers()
            refreshDirectionTitles()
        }
    }

    fun addUser(fullName: String, email: String, pass: String, role: String, direction: String) {
        viewModelScope.launch {
            val name = fullName.trim()
            val normalizedEmail = email.trim().lowercase()

            if (name.length < 3) {
                _operationError.value = "Укажите ФИО полностью"
                return@launch
            }
            if (!EMAIL_PATTERN.matches(normalizedEmail)) {
                _operationError.value = "Проверьте адрес почты"
                return@launch
            }
            if (pass.length < MIN_PASSWORD_LENGTH) {
                _operationError.value = "Пароль должен быть не короче $MIN_PASSWORD_LENGTH символов"
                return@launch
            }
            val existing = userDao.getUserByEmail(normalizedEmail)
            if (existing != null) {
                _operationError.value = "Пользователь с такой почтой уже существует"
                return@launch
            }

            val user = UserEntity(
                fullName = name,
                email = normalizedEmail,
                password = pass,
                role = role,
                direction = direction
            )

            when (val remote = mobileSync.createUser(user, pass)) {
                is RemoteResult.Success -> {
                    userDao.insertUser(user.copy(externalId = remote.value))
                    loadUsers()
                }

                is RemoteResult.Failure -> _operationError.value = remote.message

                is RemoteResult.Skipped -> {
                    // Серверная сессия отсутствует (офлайн-режим) — как в app-vt,
                    // сохраняем локально, иначе админ потеряет введённые данные.
                    userDao.insertUser(user)
                    loadUsers()
                }
            }
        }
    }

    fun deleteUser(id: Int) {
        viewModelScope.launch {
            val user = userDao.getUserById(id) ?: return@launch

            if (user.externalId.isBlank()) {
                userDao.deleteUser(id)
                loadUsers()
                return@launch
            }

            when (val remote = mobileSync.deleteUser(user)) {
                is RemoteResult.Success, is RemoteResult.Skipped -> {
                    userDao.deleteUser(id)
                    loadUsers()
                }

                is RemoteResult.Failure -> _operationError.value = remote.message
            }
        }
    }

    fun loadSubjects() {
        viewModelScope.launch {
            _subjects.value = subjectDao.getAllSubjects()
            mobileSync.refresh()
            _subjects.value = subjectDao.getAllSubjects()
        }
    }

    fun addSubject(
        title: String,
        description: String,
        deadline: String,
        timeLimit: Int,
        questionsCount: Int
    ) {
        viewModelScope.launch {
            if (title.isBlank()) {
                _operationError.value = "Укажите название аттестации"
                return@launch
            }

            val subject = SubjectEntity(
                title = title.trim(),
                description = description.trim(),
                deadline = deadline.trim(),
                timeLimitMinutes = timeLimit,
                questionsCount = questionsCount
            )

            when (val remote = mobileSync.createSubject(subject)) {
                is RemoteResult.Success -> {
                    subjectDao.insertSubject(subject.copy(externalId = remote.value))
                    loadSubjects()
                }

                is RemoteResult.Failure -> _operationError.value = remote.message

                is RemoteResult.Skipped -> {
                    subjectDao.insertSubject(subject)
                    loadSubjects()
                }
            }
        }
    }

    fun updateSubject(subject: SubjectEntity) {
        viewModelScope.launch {
            if (subject.externalId.isBlank()) {
                subjectDao.updateSubject(subject)
                loadSubjects()
                return@launch
            }

            when (val remote = mobileSync.updateSubject(subject)) {
                is RemoteResult.Success, is RemoteResult.Skipped -> {
                    subjectDao.updateSubject(subject)
                    loadSubjects()
                }

                is RemoteResult.Failure -> _operationError.value = remote.message
            }
        }
    }

    fun deleteSubject(subject: SubjectEntity) {
        viewModelScope.launch {
            if (subject.externalId.isNotBlank()) {
                when (val remote = mobileSync.deleteSubject(subject)) {
                    is RemoteResult.Success, is RemoteResult.Skipped -> Unit
                    is RemoteResult.Failure -> {
                        _operationError.value = remote.message
                        return@launch
                    }
                }
            }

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

    fun loadQuestionsForSubject(subjectId: Int) {
        viewModelScope.launch {
            _questions.value = subjectDao.getQuestionsForSubject(subjectId)

            val subject = subjectDao.getSubjectById(subjectId) ?: return@launch
            if (subject.externalId.isNotBlank()) {
                mobileSync.pullSubjectQuestions(subject)
                _questions.value = subjectDao.getQuestionsForSubject(subjectId)
            }
        }
    }

    fun addQuestion(subjectId: Int, text: String) {
        viewModelScope.launch {
            if (text.isBlank()) return@launch
            val subject = subjectDao.getSubjectById(subjectId) ?: return@launch

            if (subject.externalId.isBlank()) {
                _operationError.value =
                    "Аттестация не сохранена на сервере — вопрос нельзя сохранить"
                return@launch
            }

            val question = QuestionEntity(subjectId = subjectId, text = text.trim())

            when (val remote = mobileSync.createQuestion(subject, question)) {
                is RemoteResult.Success -> {
                    subjectDao.insertQuestion(question.copy(externalId = remote.value))
                    loadQuestionsForSubject(subjectId)
                }

                is RemoteResult.Failure -> _operationError.value = remote.message

                is RemoteResult.Skipped -> {
                    subjectDao.insertQuestion(question)
                    loadQuestionsForSubject(subjectId)
                }
            }
        }
    }

    fun updateQuestion(question: QuestionEntity) {
        viewModelScope.launch {
            val subject = subjectDao.getSubjectById(question.subjectId)
            if (subject != null && subject.externalId.isNotBlank() &&
                question.externalId.isNotBlank()
            ) {
                when (val remote = mobileSync.updateQuestion(subject, question)) {
                    is RemoteResult.Success, is RemoteResult.Skipped -> Unit
                    is RemoteResult.Failure -> {
                        _operationError.value = remote.message
                        return@launch
                    }
                }
            }

            subjectDao.updateQuestion(question)
            loadQuestionsForSubject(question.subjectId)
        }
    }

    fun deleteQuestion(question: QuestionEntity) {
        viewModelScope.launch {
            val subject = subjectDao.getSubjectById(question.subjectId)
            if (subject != null && subject.externalId.isNotBlank() &&
                question.externalId.isNotBlank()
            ) {
                when (val remote = mobileSync.deleteQuestion(subject, question)) {
                    is RemoteResult.Success, is RemoteResult.Skipped -> Unit
                    is RemoteResult.Failure -> {
                        _operationError.value = remote.message
                        return@launch
                    }
                }
            }

            subjectDao.deleteQuestion(question)
            loadQuestionsForSubject(question.subjectId)
        }
    }

    fun clearGenerationState() {
        _generationState.value = QuestionGenerationState.Idle
    }

    fun generateQuestions(subjectId: Int, count: Int) {
        viewModelScope.launch {
            _generationState.value = QuestionGenerationState.Loading
            try {
                val subject = subjectDao.getSubjectById(subjectId)
                    ?: throw IllegalStateException("Аттестация не найдена")

                if (subject.externalId.isBlank()) {
                    _generationState.value = QuestionGenerationState.Error(
                        "Аттестация не сохранена на сервере — вопросы некуда сохранить"
                    )
                    return@launch
                }

                val materials = materialDao.getForSubject(subjectId)
                if (materials.isEmpty()) {
                    _generationState.value = QuestionGenerationState.Error(
                        "Сначала прикрепите материалы к аттестации"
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

                // Сгенерированные вопросы тоже сохраняем через сервер, чтобы веб-админка
                // видела тот же банк вопросов.
                var saved = 0
                for (text in generated) {
                    val question = QuestionEntity(
                        subjectId = subjectId,
                        text = text,
                        isGenerated = true
                    )

                    when (val remote = mobileSync.createQuestion(subject, question)) {
                        is RemoteResult.Success -> {
                            subjectDao.insertQuestion(question.copy(externalId = remote.value))
                            saved++
                        }

                        is RemoteResult.Failure -> {
                            _generationState.value = QuestionGenerationState.Error(remote.message)
                            loadQuestionsForSubject(subjectId)
                            return@launch
                        }

                        is RemoteResult.Skipped -> {
                            subjectDao.insertQuestion(question)
                            saved++
                        }
                    }
                }

                _generationState.value = QuestionGenerationState.Success(saved)
                loadQuestionsForSubject(subjectId)
            } catch (e: Exception) {
                _generationState.value = QuestionGenerationState.Error(
                    e.message ?: "Не удалось сгенерировать вопросы"
                )
            }
        }
    }

    fun openMaterials(subjectId: Int) {
        _materialsState.value = MaterialsUiState(subjectId = subjectId, isLoading = true)
        viewModelScope.launch {
            try {
                val materials = materialDao.getForSubject(subjectId)
                _materialsState.update { it.copy(isLoading = false, materials = materials) }
            } catch (e: Exception) {
                _materialsState.update {
                    it.copy(
                        isLoading = false,
                        error = e.message ?: "Ошибка загрузки материалов"
                    )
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

            val saved = materialStorage.save(subjectId, uri).getOrElse { error ->
                _materialsState.update {
                    it.copy(
                        isUploading = false,
                        error = error.message ?: "Не удалось прикрепить файл"
                    )
                }
                return@launch
            }

            when (val remote = mobileSync.uploadMaterial(saved)) {
                is RemoteResult.Success -> {
                    materialDao.insert(saved.copy(externalId = remote.value))
                }

                is RemoteResult.Failure -> {
                    // Файл уже сохранён локально как черновик: показываем ошибку,
                    // но не выдаём загруженный материал за серверный.
                    materialDao.insert(saved)
                    _materialsState.update { it.copy(error = remote.message) }
                }

                is RemoteResult.Skipped -> {
                    materialDao.insert(saved)
                }
            }

            _materialsState.update {
                it.copy(
                    isUploading = false,
                    materials = materialDao.getForSubject(subjectId)
                )
            }
        }
    }

    fun deleteMaterial(material: MaterialEntity) {
        viewModelScope.launch {
            if (material.externalId.isNotBlank()) {
                when (val remote = mobileSync.deleteMaterial(material)) {
                    is RemoteResult.Success, is RemoteResult.Skipped -> Unit
                    is RemoteResult.Failure -> {
                        _materialsState.update { it.copy(error = remote.message) }
                        return@launch
                    }
                }
            }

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

    private companion object {
        const val MAX_GENERATED_QUESTIONS = 100
        const val MIN_PASSWORD_LENGTH = 8
        val EMAIL_PATTERN = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$")
    }
}
