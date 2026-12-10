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
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.ritg.assessmentvt.data.ai.AiModelRegistry
import ru.ritg.assessmentvt.data.ai.AiSettingsRepository
import ru.ritg.assessmentvt.data.ai.MaterialSource
import ru.ritg.assessmentvt.data.ai.QuestionGenerationRequest
import ru.ritg.assessmentvt.data.ai.ollama.PromptCodes
import ru.ritg.assessmentvt.data.local.AiDao
import ru.ritg.assessmentvt.data.local.AiPurpose
import ru.ritg.assessmentvt.data.local.AiRunEntity
import ru.ritg.assessmentvt.data.local.AiRunStatus
import ru.ritg.assessmentvt.data.local.AssessmentEntity
import ru.ritg.assessmentvt.data.local.AssessmentStatus
import ru.ritg.assessmentvt.data.local.AssessmentType
import ru.ritg.assessmentvt.data.local.DirectionDao
import ru.ritg.assessmentvt.data.local.DirectionEntity
import ru.ritg.assessmentvt.data.local.GradeScaleDao
import ru.ritg.assessmentvt.data.local.MaterialDao
import ru.ritg.assessmentvt.data.local.MaterialEntity
import ru.ritg.assessmentvt.data.local.MaterialStorage
import ru.ritg.assessmentvt.data.local.QuestionEntity
import ru.ritg.assessmentvt.data.local.QuestionPointEntity
import ru.ritg.assessmentvt.data.local.SessionManager
import ru.ritg.assessmentvt.data.local.SubjectCard
import ru.ritg.assessmentvt.data.local.SubjectDao
import ru.ritg.assessmentvt.data.local.SubjectEntity
import ru.ritg.assessmentvt.data.local.UserDao
import ru.ritg.assessmentvt.data.local.UserRole
import ru.ritg.assessmentvt.data.local.UserRow
import ru.ritg.assessmentvt.data.local.newId
import ru.ritg.assessmentvt.data.local.nowMillis
import ru.ritg.assessmentvt.data.repository.AuditRepository
import ru.ritg.assessmentvt.data.repository.MobileSyncRepository
import ru.ritg.assessmentvt.data.repository.RemoteResult
import ru.ritg.assessmentvt.data.repository.UserAdminRepository
import ru.ritg.assessmentvt.data.repository.UserChangeResult
import ru.ritg.assessmentvt.utils.parseDate
import ru.ritg.assessmentvt.utils.deadlineEndOfDay
import javax.inject.Inject

data class MaterialsUiState(
    val subjectId: String? = null,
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
 * Панель администратора/преподавателя.
 *
 * Все действия проходят через канонические таблицы: мягкое удаление пользователей
 * и предметов, аудит изменений, промпты и модели — из БД.
 */
@HiltViewModel
class AdminViewModel @Inject constructor(
    private val userDao: UserDao,
    private val directionDao: DirectionDao,
    private val subjectDao: SubjectDao,
    private val materialDao: MaterialDao,
    private val gradeScaleDao: GradeScaleDao,
    private val aiDao: AiDao,
    private val materialStorage: MaterialStorage,
    private val aiSettingsRepository: AiSettingsRepository,
    private val aiModelRegistry: AiModelRegistry,
    private val userAdminRepository: UserAdminRepository,
    private val auditRepository: AuditRepository,
    private val sessionManager: SessionManager,
    private val mobileSync: MobileSyncRepository
) : ViewModel() {

    private val _users = MutableStateFlow<List<UserRow>>(emptyList())
    val users: StateFlow<List<UserRow>> = _users

    private val _subjects = MutableStateFlow<List<SubjectCard>>(emptyList())
    val subjects: StateFlow<List<SubjectCard>> = _subjects

    private val _directions = MutableStateFlow<List<DirectionEntity>>(emptyList())
    val directions: StateFlow<List<DirectionEntity>> = _directions

    private val _questions = MutableStateFlow<List<QuestionEntity>>(emptyList())
    val questions: StateFlow<List<QuestionEntity>> = _questions

    private val _materialsState = MutableStateFlow(MaterialsUiState())
    val materialsState: StateFlow<MaterialsUiState> = _materialsState.asStateFlow()

    private val _generationState = MutableStateFlow<QuestionGenerationState>(QuestionGenerationState.Idle)
    val generationState: StateFlow<QuestionGenerationState> = _generationState.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /**
     * Роль текущего пользователя: панель скрывает недоступные преподавателю действия
     * (создание/удаление пользователей и предметов). Проверку всё равно делает сервер.
     */
    private val _currentRole = MutableStateFlow<UserRole?>(null)
    val currentRole: StateFlow<UserRole?> = _currentRole.asStateFlow()

    init {
        viewModelScope.launch { _currentRole.value = resolveCurrentRole() }
    }

    private suspend fun resolveCurrentRole(): UserRole? {
        val id = sessionManager.userId.first()
        val email = sessionManager.userEmail.first()
        val user = when {
            id.isNotBlank() -> userDao.getById(id)
            email.isNotBlank() -> userDao.findByEmail(email.lowercase())
            else -> null
        }
        return user?.role
    }

    val generationModelTitle: StateFlow<String> = aiSettingsRepository.generationModelId
        .map { modelId -> aiModelRegistry.generationModelTitle(modelId) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = aiModelRegistry.generationModelTitle(aiModelRegistry.defaultGenerationModelId)
        )

    fun clearMessage() {
        _message.value = null
    }

    /** Подтягивает серверные изменения (общие с веб-админкой) и обновляет экран. */
    fun refreshFromServer() {
        viewModelScope.launch {
            if (mobileSync.hasSession()) {
                when (val remote = mobileSync.refresh()) {
                    is RemoteResult.Failure -> _message.value = remote.message
                    else -> Unit
                }
            }
            loadUsers()
            loadSubjects()
            loadDirections()
        }
    }

    fun loadUsers() {
        viewModelScope.launch { _users.value = userDao.listRows() }
    }

    fun loadDirections() {
        viewModelScope.launch { _directions.value = directionDao.listActive() }
    }

    fun addUser(
        fullName: String,
        email: String,
        pass: String,
        role: UserRole,
        directionId: String?
    ) {
        viewModelScope.launch {
            val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }
            when (val result = userAdminRepository.addUser(actorId, fullName, email, pass, role, directionId)) {
                UserChangeResult.Success -> {
                    _message.value = "Пользователь создан"
                    loadUsers()
                }

                is UserChangeResult.Failure -> _message.value = result.message
            }
        }
    }

    fun deleteUser(id: String) {
        viewModelScope.launch {
            val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }
            when (val result = userAdminRepository.deleteUser(actorId, id)) {
                UserChangeResult.Success -> {
                    _message.value = "Пользователь удалён"
                    loadUsers()
                }

                is UserChangeResult.Failure -> _message.value = result.message
            }
        }
    }

    fun loadSubjects() {
        viewModelScope.launch { _subjects.value = subjectDao.subjectCards() }
    }

    fun addSubject(
        title: String,
        description: String,
        deadline: String,
        timeLimit: Int,
        questionsCount: Int
    ) {
        viewModelScope.launch {
            val cleanTitle = title.trim()
            if (cleanTitle.isBlank()) {
                _message.value = "Укажите название предмета"
                return@launch
            }
            if (deadline.isNotBlank() && parseDate(deadline) == null) {
                _message.value = "Дедлайн в формате ДД.ММ.ГГГГ"
                return@launch
            }

            val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }
            val now = nowMillis()
            val subject = SubjectEntity(
                title = cleanTitle,
                description = description.trim().ifBlank { null },
                createdBy = actorId,
                createdAt = now,
                updatedAt = now
            )

            val scale = gradeScaleDao.defaultScale()
            val assessment = AssessmentEntity(
                subjectId = subject.id,
                title = cleanTitle,
                description = description.trim().ifBlank { null },
                type = AssessmentType.TEST,
                status = AssessmentStatus.PUBLISHED,
                questionsCount = questionsCount.coerceAtLeast(1),
                durationMinutes = timeLimit.coerceAtLeast(1),
                availableUntil = deadlineEndOfDay(deadline),
                gradeScaleId = scale?.id,
                publishedAt = now,
                createdBy = actorId,
                createdAt = now,
                updatedAt = now
            )

            when (val remote = mobileSync.saveSubject(subject, assessment)) {
                is RemoteResult.Failure -> {
                    _message.value = remote.message
                    return@launch
                }

                else -> Unit
            }

            subjectDao.insertSubject(subject)
            subjectDao.insertAssessment(assessment)

            auditRepository.log(
                actorId = actorId,
                action = AuditRepository.ACTION_SUBJECT_CREATED,
                entityType = "subject",
                entityId = subject.id,
                after = auditRepository.snapshot(
                    "title" to subject.title,
                    "assessmentId" to assessment.id,
                    "deadline" to deadline
                )
            )
            loadSubjects()
        }
    }

    fun updateSubject(
        card: SubjectCard,
        title: String,
        description: String,
        deadline: String,
        timeLimit: Int,
        questionsCount: Int
    ) {
        viewModelScope.launch {
            val cleanTitle = title.trim()
            if (cleanTitle.isBlank()) {
                _message.value = "Укажите название предмета"
                return@launch
            }
            if (deadline.isNotBlank() && parseDate(deadline) == null) {
                _message.value = "Дедлайн в формате ДД.ММ.ГГГГ"
                return@launch
            }

            val subject = subjectDao.subjectById(card.subjectId)
            val assessment = subjectDao.assessmentById(card.assessmentId)
            if (subject == null || assessment == null) {
                _message.value = "Предмет не найден"
                return@launch
            }

            val now = nowMillis()
            val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }
            val updatedSubject = subject.copy(
                title = cleanTitle,
                description = description.trim().ifBlank { null },
                updatedAt = now
            )
            val updatedAssessment = assessment.copy(
                title = cleanTitle,
                description = description.trim().ifBlank { null },
                durationMinutes = timeLimit.coerceAtLeast(1),
                questionsCount = questionsCount.coerceAtLeast(1),
                availableUntil = deadlineEndOfDay(deadline),
                updatedAt = now
            )

            when (val remote = mobileSync.saveSubject(updatedSubject, updatedAssessment)) {
                is RemoteResult.Failure -> {
                    _message.value = remote.message
                    return@launch
                }

                else -> Unit
            }

            subjectDao.updateSubject(updatedSubject)
            subjectDao.updateAssessment(updatedAssessment)
            auditRepository.log(
                actorId = actorId,
                action = AuditRepository.ACTION_SUBJECT_UPDATED,
                entityType = "subject",
                entityId = subject.id,
                before = auditRepository.snapshot(
                    "title" to subject.title,
                    "durationMinutes" to assessment.durationMinutes,
                    "questionsCount" to assessment.questionsCount
                ),
                after = auditRepository.snapshot(
                    "title" to cleanTitle,
                    "durationMinutes" to timeLimit,
                    "questionsCount" to questionsCount,
                    "deadline" to deadline
                )
            )
            loadSubjects()
        }
    }

    fun deleteSubject(card: SubjectCard) {
        viewModelScope.launch {
            val now = nowMillis()
            val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }

            when (val remote = mobileSync.deleteSubject(card.subjectId)) {
                is RemoteResult.Failure -> {
                    _message.value = remote.message
                    return@launch
                }

                else -> Unit
            }

            // Вопросы, уже попавшие в попытки, не удаляем: переводим в архив.
            subjectDao.archiveQuestionsForSubject(card.subjectId, now)
            materialDao.getForSubject(card.subjectId).forEach { material ->
                materialStorage.delete(material)
            }
            materialDao.softDeleteForSubject(card.subjectId, now)
            subjectDao.softDeleteAssessmentsForSubject(card.subjectId, now)
            subjectDao.softDeleteSubject(card.subjectId, now)

            auditRepository.log(
                actorId = actorId,
                action = AuditRepository.ACTION_SUBJECT_DELETED,
                entityType = "subject",
                entityId = card.subjectId,
                before = auditRepository.snapshot("title" to card.title)
            )
            if (_materialsState.value.subjectId == card.subjectId) {
                _materialsState.value = MaterialsUiState()
            }
            loadSubjects()
        }
    }

    fun loadQuestionsForSubject(subjectId: String) {
        viewModelScope.launch {
            _questions.value = subjectDao.questionsForSubject(subjectId)
        }
    }

    fun addQuestion(subjectId: String, text: String) {
        viewModelScope.launch {
            val clean = text.trim()
            if (clean.isBlank()) return@launch
            val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }
            val question = QuestionEntity(
                subjectId = subjectId,
                text = clean,
                createdBy = actorId
            )

            when (val remote = mobileSync.saveQuestion(subjectId, question, emptyList())) {
                is RemoteResult.Failure -> {
                    _message.value = remote.message
                    return@launch
                }

                else -> Unit
            }

            subjectDao.insertQuestion(question)
            auditRepository.log(
                actorId = actorId,
                action = AuditRepository.ACTION_QUESTION_CREATED,
                entityType = "question",
                entityId = question.id,
                after = auditRepository.snapshot("text" to clean, "subjectId" to subjectId)
            )
            loadQuestionsForSubject(subjectId)
        }
    }

    fun updateQuestion(question: QuestionEntity) {
        viewModelScope.launch {
            val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }
            val updated = question.copy(version = question.version + 1, updatedAt = nowMillis())
            val points = subjectDao.questionPoints(question.id)

            when (val remote = mobileSync.saveQuestion(question.subjectId, updated, points)) {
                is RemoteResult.Failure -> {
                    _message.value = remote.message
                    return@launch
                }

                else -> Unit
            }

            subjectDao.updateQuestion(updated)
            auditRepository.log(
                actorId = actorId,
                action = AuditRepository.ACTION_QUESTION_UPDATED,
                entityType = "question",
                entityId = question.id,
                before = auditRepository.snapshot("text" to question.text, "version" to question.version),
                after = auditRepository.snapshot("text" to updated.text, "version" to updated.version)
            )
            loadQuestionsForSubject(question.subjectId)
        }
    }

    fun deleteQuestion(question: QuestionEntity) {
        viewModelScope.launch {
            val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }
            val now = nowMillis()

            when (val remote = mobileSync.deleteQuestion(question.subjectId, question.id)) {
                is RemoteResult.Failure -> {
                    _message.value = remote.message
                    return@launch
                }

                else -> Unit
            }

            if (subjectDao.countAttemptUsages(question.id) > 0) {
                subjectDao.archiveQuestion(question.id, now)
                _message.value = "Вопрос использовался в попытках — переведён в архив"
            } else {
                subjectDao.softDeleteQuestion(question.id, now)
            }
            auditRepository.log(
                actorId = actorId,
                action = AuditRepository.ACTION_QUESTION_DELETED,
                entityType = "question",
                entityId = question.id,
                before = auditRepository.snapshot("text" to question.text)
            )
            loadQuestionsForSubject(question.subjectId)
        }
    }

    fun clearGenerationState() {
        _generationState.value = QuestionGenerationState.Idle
    }

    /**
     * Генерирует вопросы по прикреплённым материалам и сохраняет их в банк
     * вместе с ключевыми пунктами (question_points).
     */
    fun generateQuestions(subjectId: String, count: Int) {
        viewModelScope.launch {
            _generationState.value = QuestionGenerationState.Loading
            val startedAt = nowMillis()
            var runId: String? = null
            try {
                val subject = subjectDao.subjectById(subjectId)
                    ?: throw IllegalStateException("Тест не найден")

                val materials = materialDao.getForSubject(subjectId)
                if (materials.isEmpty()) {
                    _generationState.value = QuestionGenerationState.Error(
                        "Сначала прикрепите материалы к тесту"
                    )
                    return@launch
                }

                val modelCode = aiSettingsRepository.generationModelId.first()
                val generator = aiModelRegistry.questionGenerator(modelCode)
                val model = aiDao.modelByCode(modelCode)
                val promptVersion = aiDao.activeVersionByCode(PromptCodes.QUESTION_GENERATION)
                val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }

                runId = newId()
                aiDao.insertRun(
                    AiRunEntity(
                        id = runId,
                        purpose = AiPurpose.GENERATION,
                        modelId = model?.id,
                        promptVersionId = promptVersion?.id,
                        subjectId = subjectId,
                        requestPayload = buildJsonObject {
                            put("count", count)
                            put("subject", subject.title)
                            put("materials", materials.size)
                        }.toString(),
                        status = AiRunStatus.PENDING,
                        createdBy = actorId
                    )
                )

                val generated = generator.generate(
                    QuestionGenerationRequest(
                        subjectTitle = subject.title,
                        subjectDescription = subject.description.orEmpty(),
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
                    val question = QuestionEntity(
                        subjectId = subjectId,
                        text = item.text,
                        isGenerated = true,
                        generationModelId = model?.id,
                        promptVersionId = promptVersion?.id,
                        createdBy = actorId
                    )
                    subjectDao.insertQuestion(question)
                    val points = item.points.mapIndexed { index, point ->
                        QuestionPointEntity(
                            questionId = question.id,
                            position = index + 1,
                            text = point.text,
                            quote = point.quote.ifBlank { null }
                        )
                    }
                    if (points.isNotEmpty()) {
                        subjectDao.insertQuestionPoints(points)
                    }
                    // Сгенерированные вопросы сразу попадают в общий банк веб-версии.
                    mobileSync.saveQuestion(subjectId, question, points)
                }

                aiDao.markRun(
                    id = runId,
                    status = AiRunStatus.SUCCEEDED,
                    responsePayload = buildJsonObject {
                        put("generated", generated.size)
                    }.toString(),
                    latencyMs = (nowMillis() - startedAt).toInt(),
                    errorMessage = null,
                    now = nowMillis()
                )
                auditRepository.log(
                    actorId = actorId,
                    action = AuditRepository.ACTION_QUESTION_GENERATED,
                    entityType = "subject",
                    entityId = subjectId,
                    after = auditRepository.snapshot(
                        "generated" to generated.size,
                        "model" to modelCode
                    )
                )

                _generationState.value = QuestionGenerationState.Success(generated.size)
                loadQuestionsForSubject(subjectId)
            } catch (e: Exception) {
                runId?.let { id ->
                    aiDao.markRun(
                        id = id,
                        status = AiRunStatus.FAILED,
                        responsePayload = null,
                        latencyMs = (nowMillis() - startedAt).toInt(),
                        errorMessage = e.message,
                        now = nowMillis()
                    )
                }
                _generationState.value = QuestionGenerationState.Error(
                    e.message ?: "Не удалось сгенерировать вопросы"
                )
            }
        }
    }

    // --- Материалы предмета ---

    fun openMaterials(subjectId: String) {
        _materialsState.value = MaterialsUiState(subjectId = subjectId, isLoading = true)
        viewModelScope.launch {
            try {
                val cached = materialDao.getForSubject(subjectId)
                _materialsState.update { it.copy(isLoading = false, materials = cached) }

                // Материалы, загруженные через веб-админку или другим клиентом.
                when (val remote = mobileSync.pullSubjectMaterials(subjectId)) {
                    is RemoteResult.Failure ->
                        _materialsState.update { it.copy(error = remote.message) }

                    else -> Unit
                }
                _materialsState.update {
                    it.copy(materials = materialDao.getForSubject(subjectId))
                }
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
            try {
                val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }
                materialStorage.save(subjectId, actorId, uri).fold(
                    onSuccess = { material ->
                        when (val remote = mobileSync.uploadMaterial(material)) {
                            is RemoteResult.Failure -> {
                                materialStorage.delete(material)
                                _materialsState.update {
                                    it.copy(error = remote.message)
                                }
                            }

                            else -> {
                                materialDao.insert(material)
                                auditRepository.log(
                                    actorId = actorId,
                                    action = AuditRepository.ACTION_MATERIAL_UPLOADED,
                                    entityType = "material",
                                    entityId = material.id,
                                    after = auditRepository.snapshot(
                                        "name" to material.originalName,
                                        "size" to material.sizeBytes,
                                        "checksum" to material.checksumSha256
                                    )
                                )
                            }
                        }
                    },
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
                when (val remote = mobileSync.deleteMaterial(material.id)) {
                    is RemoteResult.Failure -> {
                        _materialsState.update {
                            it.copy(error = remote.message)
                        }
                        return@launch
                    }

                    else -> Unit
                }

                materialStorage.delete(material)
                materialDao.softDelete(material.id, nowMillis())
                val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }
                auditRepository.log(
                    actorId = actorId,
                    action = AuditRepository.ACTION_MATERIAL_DELETED,
                    entityType = "material",
                    entityId = material.id,
                    before = auditRepository.snapshot("name" to material.originalName)
                )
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

    /**
     * Скачивает материал (в том числе загруженный через веб-админку) и отдаёт его в UI
     * для открытия через FileProvider.
     */
    fun downloadMaterial(material: MaterialEntity, onReady: (MaterialEntity) -> Unit) {
        viewModelScope.launch {
            _materialsState.update { it.copy(error = null) }
            when (val result = mobileSync.downloadMaterial(material)) {
                is RemoteResult.Success ->
                    onReady(materialDao.byId(material.id) ?: material)

                is RemoteResult.Failure ->
                    _materialsState.update { it.copy(error = result.message) }

                is RemoteResult.Skipped ->
                    _materialsState.update { it.copy(error = "Нет связи с сервером") }
            }
        }
    }

    private companion object {
        const val MAX_GENERATED_QUESTIONS = 100
    }
}
