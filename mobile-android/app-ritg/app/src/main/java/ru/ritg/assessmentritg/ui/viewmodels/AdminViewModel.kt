package ru.ritg.assessmentritg.ui.viewmodels

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import ru.ritg.assessmentritg.data.local.AssessmentEntity
import ru.ritg.assessmentritg.data.local.AssessmentStatus
import ru.ritg.assessmentritg.data.local.AssessmentType
import ru.ritg.assessmentritg.data.local.DirectionDao
import ru.ritg.assessmentritg.data.local.DirectionEntity
import ru.ritg.assessmentritg.data.local.GradeScaleDao
import ru.ritg.assessmentritg.data.local.MaterialDao
import ru.ritg.assessmentritg.data.local.MaterialEntity
import ru.ritg.assessmentritg.data.local.MaterialStorage
import ru.ritg.assessmentritg.data.local.QuestionEntity
import ru.ritg.assessmentritg.data.local.SessionManager
import ru.ritg.assessmentritg.data.local.SubjectCard
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.local.SubjectEntity
import ru.ritg.assessmentritg.data.local.UserDao
import ru.ritg.assessmentritg.data.local.UserRole
import ru.ritg.assessmentritg.data.local.UserRow
import ru.ritg.assessmentritg.data.local.nowMillis
import ru.ritg.assessmentritg.data.model.GenerationJob
import ru.ritg.assessmentritg.data.remote.AssessmentDto
import ru.ritg.assessmentritg.data.model.GenerationPolling
import ru.ritg.assessmentritg.data.repository.RemoteTime
import ru.ritg.assessmentritg.data.repository.AuditRepository
import ru.ritg.assessmentritg.data.remote.MaterialDto
import ru.ritg.assessmentritg.data.repository.MobileSyncRepository
import ru.ritg.assessmentritg.data.repository.RemoteResult
import ru.ritg.assessmentritg.data.repository.UserAdminRepository
import ru.ritg.assessmentritg.data.repository.UserChangeResult
import ru.ritg.assessmentritg.utils.ErrorText
import ru.ritg.assessmentritg.utils.parseDate
import ru.ritg.assessmentritg.utils.deadlineEndOfDay
import javax.inject.Inject
import kotlin.coroutines.coroutineContext

data class MaterialsUiState(
    val subjectId: String? = null,
    val isLoading: Boolean = false,
    val isUploading: Boolean = false,
    val materials: List<MaterialEntity> = emptyList(),
    val error: String? = null
)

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
    private val materialStorage: MaterialStorage,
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

    /** Материалы тестов: assessmentId -> список файлов. */
    private val _assessmentMaterials = MutableStateFlow<Map<String, List<MaterialDto>>>(emptyMap())
    val assessmentMaterials: StateFlow<Map<String, List<MaterialDto>>> =
        _assessmentMaterials.asStateFlow()

    private val _materialsState = MutableStateFlow(MaterialsUiState())
    val materialsState: StateFlow<MaterialsUiState> = _materialsState.asStateFlow()

    /**
     * Фоновая генерация по предметам: `subjectId -> задание`.
     *
     * Опрос статуса живёт в [viewModelScope], а не в диалоге, поэтому закрытие диалога
     * или уход в фон не останавливают прогресс. Задание сохраняется в SharedPreferences,
     * поэтому после перезапуска процесса опрос восстанавливается с того же `jobId`.
     */
    private val _generationStates = MutableStateFlow<Map<String, GenerationJob>>(emptyMap())
    val generationStates: StateFlow<Map<String, GenerationJob>> = _generationStates.asStateFlow()

    /** Активные циклы опроса по предметам: второй цикл на предмет не запускается. */
    private val generationPollers = mutableMapOf<String, Job>()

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
        // Генерация могла идти, пока приложение было закрыто: вспоминаем сохранённые задания.
        restoreGenerationJobs()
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

    private val _assessments = MutableStateFlow<Map<String, List<AssessmentEntity>>>(emptyMap())
    val assessments: StateFlow<Map<String, List<AssessmentEntity>>> = _assessments.asStateFlow()

    fun loadSubjects() {
        viewModelScope.launch { _subjects.value = subjectDao.subjectCards() }
    }

    fun loadAssessments(subjectId: String) {
        viewModelScope.launch {
            when (val remote = mobileSync.pullAssessments(subjectId)) {
                is RemoteResult.Success -> remote.value.forEach { dto -> upsertAssessment(dto) }
                is RemoteResult.Failure -> Unit
                is RemoteResult.Skipped -> Unit
            }
            _assessments.update { it + (subjectId to subjectDao.assessmentsForSubject(subjectId)) }
        }
    }

    fun createAssessment(
        subjectId: String,
        title: String,
        description: String,
        questionsCount: Int,
        durationMinutes: Int,
        maxAttempts: Int?,
        deadline: String,
        passingScore: Int
    ) {
        viewModelScope.launch {
            val cleanTitle = title.trim()
            if (cleanTitle.isBlank()) {
                _message.value = "Укажите название теста"
                return@launch
            }
            if (deadline.isNotBlank() && parseDate(deadline) == null) {
                _message.value = "Дедлайн в формате ДД.ММ.ГГГГ"
                return@launch
            }

            val body = buildJsonObject {
                put("name", cleanTitle)
                put("description", description.trim().ifBlank { null })
                put("status", "published")
                put("questions_count", questionsCount.coerceAtLeast(1))
                put("duration_minutes", durationMinutes.coerceAtLeast(1))
                put("passing_score", passingScore.coerceIn(0, 100))
                put("shuffle_questions", true)
                put("show_results_immediately", true)
                put("max_attempts", maxAttempts)
                put("available_until", deadlineEndOfDay(deadline)?.let(RemoteTime::toIso))
            }

            when (val remote = mobileSync.createAssessment(subjectId, body)) {
                is RemoteResult.Failure -> {
                    _message.value = remote.message
                    return@launch
                }

                is RemoteResult.Success -> {
                    upsertAssessment(remote.value)
                    _assessments.update {
                        it + (subjectId to subjectDao.assessmentsForSubject(subjectId))
                    }
                    _message.value = "Тест создан"
                }

                is RemoteResult.Skipped -> Unit
            }
        }
    }

    fun updateAssessment(
        subjectId: String,
        assessment: AssessmentEntity,
        title: String,
        description: String,
        questionsCount: Int,
        durationMinutes: Int,
        maxAttempts: Int?,
        deadline: String,
        passingScore: Int
    ) {
        viewModelScope.launch {
            val cleanTitle = title.trim()
            if (cleanTitle.isBlank()) {
                _message.value = "Укажите название теста"
                return@launch
            }

            val body = buildJsonObject {
                put("name", cleanTitle)
                put("description", description.trim().ifBlank { null })
                put("questions_count", questionsCount.coerceAtLeast(1))
                put("duration_minutes", durationMinutes.coerceAtLeast(1))
                put("passing_score", passingScore.coerceIn(0, 100))
                put("max_attempts", maxAttempts)
                put("available_until", deadlineEndOfDay(deadline)?.let(RemoteTime::toIso))
            }

            when (val remote = mobileSync.updateAssessment(assessment.id, body)) {
                is RemoteResult.Failure -> {
                    _message.value = remote.message
                    return@launch
                }

                is RemoteResult.Success -> {
                    upsertAssessment(remote.value)
                    _assessments.update {
                        it + (subjectId to subjectDao.assessmentsForSubject(subjectId))
                    }
                    _message.value = "Тест обновлён"
                }

                is RemoteResult.Skipped -> Unit
            }
        }
    }

    fun deleteAssessment(subjectId: String, assessment: AssessmentEntity) {
        viewModelScope.launch {
            when (val remote = mobileSync.deleteAssessment(assessment.id)) {
                is RemoteResult.Failure -> {
                    _message.value = remote.message
                    return@launch
                }

                else -> Unit
            }

            subjectDao.updateAssessment(
                assessment.copy(deletedAt = nowMillis(), updatedAt = nowMillis())
            )
            _assessments.update {
                it + (subjectId to subjectDao.assessmentsForSubject(subjectId))
            }
            _message.value = "Тест удалён"
        }
    }

    fun uploadAssessmentMaterial(subjectId: String, assessmentId: String, uri: Uri) {
        viewModelScope.launch {
            val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }
            materialStorage.save(subjectId, actorId, uri).fold(
                onSuccess = { material ->
                    when (val remote = mobileSync.uploadMaterial(material, assessmentId)) {
                        is RemoteResult.Failure -> {
                            materialStorage.delete(material)
                            _message.value = remote.message
                        }

                        else -> {
                            materialDao.insert(material)
                            loadAssessmentMaterials(subjectId, assessmentId)
                            _message.value = "Материал прикреплён к тесту"
                        }
                    }
                },
                onFailure = { error ->
                    _message.value = ErrorText.forUser(error, "Не удалось прикрепить файл")
                }
            )
        }
    }

    fun loadAssessmentMaterials(subjectId: String, assessmentId: String) {
        viewModelScope.launch {
            when (val remote = mobileSync.assessmentMaterials(subjectId, assessmentId)) {
                is RemoteResult.Failure -> _message.value = remote.message
                is RemoteResult.Success -> _assessmentMaterials.update {
                    it + (assessmentId to remote.value)
                }
                else -> Unit
            }
        }
    }

    fun deleteAssessmentMaterial(subjectId: String, assessmentId: String, materialId: String) {
        viewModelScope.launch {
            when (val remote = mobileSync.deleteMaterial(materialId)) {
                is RemoteResult.Failure -> {
                    _message.value = remote.message
                    return@launch
                }

                else -> Unit
            }
            loadAssessmentMaterials(subjectId, assessmentId)
            _message.value = "Материал удалён"
        }
    }

    private suspend fun upsertAssessment(dto: AssessmentDto) {
        val existing = subjectDao.assessmentById(dto.id)
        val now = nowMillis()

        subjectDao.upsertAssessment(
            AssessmentEntity(
                id = dto.id,
                subjectId = dto.subjectId ?: existing?.subjectId ?: return,
                isDefault = dto.isDefault,
                title = dto.name.ifBlank { existing?.title ?: "Тест" },
                description = dto.description ?: existing?.description,
                type = AssessmentType.TEST,
                status = AssessmentStatus.fromWire(dto.status),
                questionsCount = dto.questionsCount.coerceAtLeast(1),
                questionsTotal = dto.questionsTotal,
                durationMinutes = dto.durationMinutes.coerceAtLeast(1),
                availableFrom = RemoteTime.toMillis(dto.availableFrom) ?: existing?.availableFrom,
                availableUntil = RemoteTime.toMillis(dto.availableUntil) ?: existing?.availableUntil,
                timezone = dto.timezone,
                maxAttempts = dto.maxAttempts,
                passingScore = dto.passingScore,
                gradeScaleId = existing?.gradeScaleId ?: gradeScaleDao.defaultScale()?.id,
                shuffleQuestions = dto.shuffleQuestions,
                showResultsImmediately = dto.showResultsImmediately,
                publishedAt = existing?.publishedAt ?: now,
                createdBy = existing?.createdBy,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                deletedAt = null
            )
        )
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

    fun loadQuestionsForSubject(subjectId: String, assessmentId: String? = null) {
        viewModelScope.launch {
            if (assessmentId == null) {
                _questions.value = subjectDao.questionsForSubject(subjectId)
                return@launch
            }
            when (val remote = mobileSync.loadQuestionsForAssessment(subjectId, assessmentId)) {
                is RemoteResult.Failure -> {
                    _message.value = remote.message
                    _questions.value = subjectDao.questionsForSubject(subjectId)
                }

                is RemoteResult.Success -> _questions.value = remote.value
                else -> _questions.value = subjectDao.questionsForSubject(subjectId)
            }
        }
    }

    fun addQuestion(subjectId: String, assessmentId: String, text: String) {
        viewModelScope.launch {
            val clean = text.trim()
            if (clean.isBlank()) return@launch
            val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }
            val question = QuestionEntity(
                subjectId = subjectId,
                text = clean,
                createdBy = actorId
            )

            when (val remote = mobileSync.saveQuestion(subjectId, question, emptyList(), assessmentId)) {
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
            loadQuestionsForSubject(subjectId, assessmentId)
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

    // --- Фоновая генерация вопросов ---

    /**
     * Запускает генерацию на сервере (`POST .../questions/generate`, HTTP 202).
     *
     * Запрос больше не ждёт модель: сервер сразу возвращает `jobId`, а прогресс
     * приходит отдельными опросами. Пока задание активно, повторный запуск по тому же
     * предмету игнорируется, чтобы не создавать дубли.
     */
    fun generateQuestions(subjectId: String, assessmentId: String, count: Int) {
        viewModelScope.launch {
            val jobKey = assessmentId
            if (_generationStates.value[jobKey]?.isActive == true) return@launch

            val subject = subjectDao.subjectById(subjectId)
            if (subject == null) {
                _message.value = "Предмет не найден"
                return@launch
            }
            if (count <= 0) {
                _message.value = "Укажите, сколько вопросов создать"
                return@launch
            }

            // Оптимистичное состояние: прогресс-бар появляется сразу после нажатия.
            publishGeneration(
                jobKey,
                GenerationJob(
                    jobId = "",
                    status = GenerationJob.STATUS_QUEUED,
                    requested = count,
                    created = 0
                )
            )

            when (val remote = mobileSync.startQuestionGeneration(subjectId, count, assessmentId)) {
                is RemoteResult.Success -> {
                    val job = remote.value
                    publishGeneration(jobKey, job)

                    val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }
                    auditRepository.log(
                        actorId = actorId,
                        action = AuditRepository.ACTION_QUESTION_GENERATED,
                        entityType = "subject",
                        entityId = subjectId,
                        after = auditRepository.snapshot(
                            "requested" to count,
                            "jobId" to job.jobId,
                            "model" to SERVER_GENERATION_TITLE
                        )
                    )
                    startGenerationPolling(jobKey, subjectId, assessmentId, job, immediate = false)
                }

                is RemoteResult.Failure -> {
                    clearGeneration(jobKey)
                    _message.value = remote.message
                }

                // Нет токена: задание не создать. Это не ожидание модели, а отсутствие входа.
                is RemoteResult.Skipped -> {
                    clearGeneration(jobKey)
                    _message.value = "Требуется вход в систему"
                }
            }
        }
    }

    /**
     * Возобновляет опрос сохранённого задания предмета: вызывается при открытии вкладки
     * «Вопросы», выборе предмета и возвращении приложения на экран.
     */
    fun resumeGeneration(subjectId: String) {
        // Старые задания были привязаны к предмету; новая генерация идёт по тесту,
        // поэтому восстановление по предмету больше не используется.
    }

    /** Восстанавливает опрос всех сохранённых заданий (после перезапуска процесса). */
    fun restoreGenerationJobs() {
        if (!mobileSync.hasSession()) return
        mobileSync.storedGenerationSubjects().forEach { subjectId ->
            resumeGeneration(subjectId)
        }
    }

    /** Скрывает из UI завершённое или упавшее задание (кнопка «Скрыть» у баннера). */
    /** Отменяет задание на сервере; созданные вопросы остаются и подтягиваются. */
    fun cancelGeneration(subjectId: String, assessmentId: String) {
        val job = _generationStates.value[assessmentId] ?: return
        if (!job.isActive || job.jobId.isBlank()) return
        viewModelScope.launch {
            when (val remote = mobileSync.cancelQuestionGeneration(job.jobId)) {
                is RemoteResult.Success -> {
                    generationPollers.remove(assessmentId)?.cancel()
                    publishGeneration(assessmentId, remote.value.copy(connectionUnstable = false))
                    mobileSync.forgetGenerationJob(assessmentId)
                    loadQuestionsForSubject(subjectId, assessmentId)
                    // Воркер мог успеть сохранить ещё несколько вопросов между
                    // группами — через пару секунд подтягиваем финальный список.
                    delay(2000)
                    loadQuestionsForSubject(subjectId, assessmentId)
                    _message.value = "Генерация отменена. Уже созданные вопросы сохранены."
                }

                is RemoteResult.Failure -> _message.value = remote.message
                else -> Unit
            }
        }
    }

    fun dismissGeneration(subjectId: String) {
        val job = _generationStates.value[subjectId] ?: return
        // Активное задание не сбрасываем: генерация на сервере ещё идёт.
        if (job.isActive) return
        generationPollers.remove(subjectId)?.cancel()
        clearGeneration(subjectId)
    }

    /**
     * Цикл опроса статуса в [viewModelScope] с шагом `2 с`.
     *
     * Генерация выполняется на сервере, поэтому обрыв связи или ошибка одного запроса
     * не считаются провалом: опрос продолжается, а пока запросы не проходят, диалог
     * и баннер показывают спокойную подпись «Связь нестабильна…». Останавливаемся
     * только когда сервер вернул `done`/`failed` (или если сервер молчит 10 минут /
     * задание ждём дольше 30 минут — предела самой очереди на сервере).
     *
     * На `done` (в том числе частичном: `created < requested` + пояснение в `error`)
     * подтягиваем свежий банк вопросов и снимаем задание с хранения; на `failed`
     * показываем серверный текст ошибки. Если время ожидания вышло, `jobId` остаётся
     * в хранилище, и опрос возобновится при возврате на вкладку.
     */
    private fun startGenerationPolling(
        jobKey: String,
        subjectId: String,
        assessmentId: String,
        initial: GenerationJob,
        immediate: Boolean
    ) {
        generationPollers.remove(jobKey)?.cancel()
        generationPollers[jobKey] = viewModelScope.launch {
            var job = initial
            var polls = 0
            var unstable = false
            var delayBeforePoll = !immediate
            val startedAt = System.nanoTime()
            var lastReplyAt = startedAt

            while (
                GenerationPolling.shouldContinue(
                    job = job,
                    elapsedMs = (System.nanoTime() - startedAt) / 1_000_000,
                    silenceMs = (System.nanoTime() - lastReplyAt) / 1_000_000,
                    polls = polls
                )
            ) {
                if (delayBeforePoll) delay(GenerationPolling.INTERVAL_MS)
                delayBeforePoll = true
                polls++

                val next = (mobileSync.questionGenerationStatus(job.jobId) as? RemoteResult.Success)?.value
                if (next == null) {
                    // Сеть/сервер моргнули: генерация на сервере не прерывается,
                    // поэтому просто продолжаем опрос и показываем мягкий статус.
                    if (!unstable) {
                        unstable = true
                        publishGeneration(jobKey, job.copy(connectionUnstable = true))
                    }
                    continue
                }
                unstable = false
                lastReplyAt = System.nanoTime()
                job = next
                publishGeneration(jobKey, job)
            }

            // Последнее известное состояние задания; связь могла прерваться уже после
            // того, как сервер закончил, поэтому результат фиксируем по последнему ответу.
            val settled = job.copy(connectionUnstable = false)
            when {
                settled.isFailed -> {
                    mobileSync.forgetGenerationJob(assessmentId)
                    publishGeneration(jobKey, settled)
                    _message.value = settled.error ?: "Не удалось сгенерировать вопросы"
                }

                settled.isDone -> {
                    mobileSync.forgetGenerationJob(assessmentId)
                    publishGeneration(jobKey, settled)

                    // Вопросы уже в банке на сервере — забираем актуальный список.
                    mobileSync.pullSubjectQuestions(subjectId, assessmentId)
                    loadQuestionsForSubject(subjectId, assessmentId)

                    val actorId = sessionManager.userId.first().takeIf { it.isNotBlank() }
                    auditRepository.log(
                        actorId = actorId,
                        action = AuditRepository.ACTION_QUESTION_GENERATED,
                        entityType = "subject",
                        entityId = subjectId,
                        after = auditRepository.snapshot(
                            "generated" to settled.created,
                            "skipped" to settled.skipped,
                            "requested" to settled.requested,
                            "jobId" to settled.jobId,
                            "model" to SERVER_GENERATION_TITLE
                        )
                    )
                    _message.value = settled.doneMessage()
                }

                // Время ожидания вышло: задание остаётся в хранилище,
                // опрос возобновится при возврате на вкладку.
                else -> Unit
            }

            val self = coroutineContext[Job]
            if (generationPollers[jobKey] === self) generationPollers.remove(jobKey)
        }
    }

    private fun publishGeneration(subjectId: String, job: GenerationJob) {
        _generationStates.update { states -> states + (subjectId to job) }
    }

    private fun clearGeneration(subjectId: String) {
        _generationStates.update { states -> states - subjectId }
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
                        error = ErrorText.forUser(e, "Ошибка загрузки материалов")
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
                            it.copy(error = ErrorText.forUser(error, "Не удалось прикрепить файл"))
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
                    it.copy(isUploading = false, error = ErrorText.forUser(e, "Ошибка загрузки файла"))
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
                    it.copy(error = ErrorText.forUser(e, "Не удалось удалить файл"))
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
        /** Модель работает в облаке за сервером; в приложении это только подпись. */
        const val SERVER_GENERATION_TITLE = "Облачная модель на сервере"
    }
}
