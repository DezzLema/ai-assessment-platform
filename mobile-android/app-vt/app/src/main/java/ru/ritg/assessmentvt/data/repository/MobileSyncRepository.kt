package ru.ritg.assessmentvt.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import ru.ritg.assessmentvt.data.local.AiDao
import ru.ritg.assessmentvt.data.local.AiModelEntity
import ru.ritg.assessmentvt.data.local.AiModelSettingEntity
import ru.ritg.assessmentvt.data.local.AiPurpose
import ru.ritg.assessmentvt.data.local.AnswerEvaluationEntity
import ru.ritg.assessmentvt.data.local.AnswerStatus
import ru.ritg.assessmentvt.data.local.AssessmentEntity
import ru.ritg.assessmentvt.data.local.AssessmentStatus
import ru.ritg.assessmentvt.data.local.AssessmentType
import ru.ritg.assessmentvt.data.local.AttemptDao
import ru.ritg.assessmentvt.data.local.AttemptEntity
import ru.ritg.assessmentvt.data.local.AttemptStatus
import ru.ritg.assessmentvt.data.local.DirectionDao
import ru.ritg.assessmentvt.data.local.DirectionEntity
import ru.ritg.assessmentvt.data.local.DialogDao
import ru.ritg.assessmentvt.data.local.EvaluationDao
import ru.ritg.assessmentvt.data.local.EvaluationPointEntity
import ru.ritg.assessmentvt.data.local.EvaluationStatus
import ru.ritg.assessmentvt.data.local.EvaluationType
import ru.ritg.assessmentvt.data.local.GradeScaleDao
import ru.ritg.assessmentvt.data.local.MaterialDao
import ru.ritg.assessmentvt.data.local.MaterialEntity
import ru.ritg.assessmentvt.data.local.MaterialStatus
import ru.ritg.assessmentvt.data.local.MaterialStorage
import ru.ritg.assessmentvt.data.local.PromptTemplateEntity
import ru.ritg.assessmentvt.data.local.PromptVersionEntity
import ru.ritg.assessmentvt.data.local.PointStatus
import ru.ritg.assessmentvt.data.local.QuestionEntity
import ru.ritg.assessmentvt.data.local.QuestionPointEntity
import ru.ritg.assessmentvt.data.local.QuestionStatus
import ru.ritg.assessmentvt.data.local.QuestionType
import ru.ritg.assessmentvt.data.local.SessionManager
import ru.ritg.assessmentvt.data.local.SubjectDao
import ru.ritg.assessmentvt.data.local.SubjectEntity
import ru.ritg.assessmentvt.data.local.UserDao
import ru.ritg.assessmentvt.data.local.UserEntity
import ru.ritg.assessmentvt.data.local.UserRole
import ru.ritg.assessmentvt.data.local.UserStatus
import ru.ritg.assessmentvt.data.local.newId
import ru.ritg.assessmentvt.data.local.nowMillis
import ru.ritg.assessmentvt.data.model.GenerationJob
import ru.ritg.assessmentvt.data.remote.AiPayloadDto
import ru.ritg.assessmentvt.data.remote.ApiErrorDto
import ru.ritg.assessmentvt.data.remote.AttemptQuestionDto
import ru.ritg.assessmentvt.data.remote.AttemptDto
import ru.ritg.assessmentvt.data.remote.AuthResponse
import ru.ritg.assessmentvt.data.remote.BootstrapDto
import ru.ritg.assessmentvt.data.remote.DirectionDto
import ru.ritg.assessmentvt.data.remote.GenerationJobStore
import ru.ritg.assessmentvt.data.remote.MobileApi
import ru.ritg.assessmentvt.data.remote.MobileJson
import ru.ritg.assessmentvt.data.remote.PromptDto
import ru.ritg.assessmentvt.data.remote.QuestionDto
import ru.ritg.assessmentvt.data.remote.AssessmentDto
import ru.ritg.assessmentvt.data.remote.MaterialDto
import ru.ritg.assessmentvt.data.remote.SubjectDto
import ru.ritg.assessmentvt.data.remote.TokenStore
import ru.ritg.assessmentvt.data.remote.UserDto
import ru.ritg.assessmentvt.utils.ErrorText
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Результат обращения к серверу. */
sealed interface RemoteResult<out T> {
    data class Success<T>(val value: T) : RemoteResult<T>

    /** [network] = true, если сервер недоступен и имеет смысл локальный fallback. */
    data class Failure(val message: String, val network: Boolean = false) :
        RemoteResult<Nothing>

    /** Сервер не настроен/нет токена: работаем как офлайн-приложение. */
    data class Skipped(val reason: String = "Нет активной серверной сессии") :
        RemoteResult<Nothing>
}

/** Ответ на запрос кода регистрации (в dev-режиме сервер возвращает код). */
data class RegistrationCode(
    val debugCode: String?,
    val message: String
)

/**
 * Мост между Android и Laravel-бэкендом.
 *
 * Схема работы:
 *  - админские изменения сначала уходят на сервер, затем сохраняются в Room;
 *  - при входе/старте приложение забирает bootstrap (предметы, вопросы, ИИ)
 *    и список пользователей, чтобы локальный кэш совпадал с веб-админкой;
 *  - завершённые попытки отправляются на сервер и помечаются syncedAt.
 */
class MobileSyncRepository(
    private val api: MobileApi,
    private val tokenStore: TokenStore,
    private val sessionManager: SessionManager,
    private val userDao: UserDao,
    private val directionDao: DirectionDao,
    private val subjectDao: SubjectDao,
    private val materialDao: MaterialDao,
    private val attemptDao: AttemptDao,
    private val dialogDao: DialogDao,
    private val evaluationDao: EvaluationDao,
    private val aiDao: AiDao,
    private val gradeScaleDao: GradeScaleDao,
    private val materialStorage: MaterialStorage,
    private val generationJobStore: GenerationJobStore
) {

    fun hasSession(): Boolean = tokenStore.hasToken()

    suspend fun login(email: String, password: String): RemoteResult<UserEntity> =
        try {
            val response = api.login(
                buildJsonObject {
                    put("email", email.trim().lowercase())
                    put("password", password)
                    put("device_name", "Android")
                }
            )

            tokenStore.save(response.data.token)
            val user = applyUser(response.data.user)
            sessionManager.saveSession(user.id, user.email, user.fullName)
            pullBootstrapInternal()
            RemoteResult.Success(user)
        } catch (e: Exception) {
            mapError(e)
        }

    suspend fun requestRegistrationCode(email: String): RemoteResult<RegistrationCode> =
        try {
            val response = api.requestCode(
                buildJsonObject { put("email", email.trim().lowercase()) }
            )
            RemoteResult.Success(
                RegistrationCode(
                    debugCode = response.debugCode,
                    message = response.message.orEmpty()
                )
            )
        } catch (e: Exception) {
            mapError(e)
        }

    suspend fun verifyRegistration(
        fullName: String,
        email: String,
        code: String,
        password: String,
        directionId: String?
    ): RemoteResult<UserEntity> =
        try {
            val directionCode = directionId?.let { directionDao.getById(it)?.code }
            val response = api.verifyRegistration(
                buildJsonObject {
                    put("full_name", fullName.trim())
                    put("email", email.trim().lowercase())
                    put("code", code.trim())
                    put("password", password)
                    put("password_confirmation", password)
                    put("device_name", "Android")
                    if (directionCode != null) {
                        put("direction_code", directionCode)
                    }
                }
            )

            tokenStore.save(response.data.token)
            val user = applyUser(response.data.user)
            sessionManager.saveSession(user.id, user.email, user.fullName)
            pullBootstrapInternal()
            RemoteResult.Success(user)
        } catch (e: Exception) {
            mapError(e)
        }

    suspend fun logout() {
        runCatching { api.logout() }
        tokenStore.clear()
        // Задания генерации привязаны к сессии: после выхода опрос возобновлять нечем.
        generationJobStore.clearAll()
    }

    /**
     * Удаление аккаунта: сначала сервер, потом локальная очистка.
     * Если сервер недоступен или отказал, аккаунт остаётся — клиент не «удаляет» его
     * только у себя, иначе данные разъедутся с остальными клиентами.
     */
    suspend fun deleteAccount(): RemoteResult<Unit> = authorizedCall {
        api.deleteAccount(buildJsonObject { })
        Unit
    }

    /** Материалы предмета или конкретного теста с сервера. */
    suspend fun pullSubjectMaterials(
        subjectId: String,
        assessmentId: String? = null
    ): RemoteResult<Unit> = authorizedCall {
        val materials = api.subjectMaterials(subjectId, assessmentId).data
        val now = nowMillis()
        val local = materialDao.getForSubject(subjectId)
        materials.forEach { dto ->
            val existing = materialDao.byId(dto.id)
            // Для конкретного теста одинаковые по имени файлы — это разные материалы
            // разных тестов, поэтому не склеиваем их. Для общего списка предмета
            // оставляем защиту от дублей, загруженных с этого же устройства.
            val duplicate = assessmentId == null && local.any {
                it.id != dto.id &&
                    it.originalName == dto.originalName &&
                    it.sizeBytes == dto.sizeBytes
            }
            if (duplicate) return@forEach

            materialDao.upsert(
                MaterialEntity(
                    id = dto.id,
                    subjectId = subjectId,
                    uploadedBy = existing?.uploadedBy,
                    originalName = dto.originalName.ifBlank { "material" },
                    storageDisk = existing?.storageDisk ?: "server",
                    storageKey = existing?.storageKey ?: SERVER_MATERIAL_PREFIX + dto.id,
                    mimeType = dto.mimeType.ifBlank { "application/octet-stream" },
                    sizeBytes = dto.sizeBytes,
                    checksumSha256 = dto.checksumSha256,
                    status = MaterialStatus.READY,
                    createdAt = RemoteTime.toMillis(dto.createdAt) ?: existing?.createdAt ?: now,
                    updatedAt = now,
                    deletedAt = null
                )
            )
        }
        Unit
    }

    /**
     * Скачивает материал с сервера в приватное хранилище приложения.
     * Возвращает файл, готовый к открытию через FileProvider.
     */
    suspend fun downloadMaterial(material: MaterialEntity): RemoteResult<java.io.File> =
        authorizedCall {
            val target = materialStorage.newFileFor(material.subjectId, material.originalName)
            val body = api.downloadMaterial(material.id)
            withContext(Dispatchers.IO) {
                body.byteStream().use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
            if (!target.exists() || target.length() <= 0L) {
                throw IllegalStateException("Сервер вернул пустой файл")
            }
            materialDao.upsert(
                material.copy(
                    storageDisk = "local",
                    storageKey = target.relativeTo(materialStorage.filesDir).path,
                    sizeBytes = target.length(),
                    status = MaterialStatus.READY,
                    updatedAt = nowMillis()
                )
            )
            target
        }

    /** Вызывается при старте: подтянуть серверные данные и дослать попытки. */
    suspend fun refresh(): RemoteResult<Unit> {
        if (!tokenStore.hasToken()) {
            return RemoteResult.Skipped()
        }

        return try {
            pullBootstrapInternal()

            val userId = sessionManager.userId.first()
            val user = userDao.getById(userId)
            if (user != null && user.role != UserRole.STUDENT) {
                runCatching { pullAdminUsersInternal() }
                runCatching { pullAdminAttemptsInternal() }
            }

            runCatching { pushPendingAttemptsInternal() }
            RemoteResult.Success(Unit)
        } catch (e: Exception) {
            mapError(e)
        }
    }

    // --- Подтягивание серверного состояния ---

    private suspend fun pullBootstrapInternal(): BootstrapDto {
        val bootstrap = api.bootstrap().data
        applyBootstrap(bootstrap)
        return bootstrap
    }

    suspend fun pullAdminUsers(): RemoteResult<List<UserDto>> = authorizedCall {
        pullAdminUsersInternal()
    }

    private suspend fun pullAdminUsersInternal(): List<UserDto> {
        val users = api.adminUsers().data
        users.forEach { applyUser(it) }

        // Удалённый на сервере пользователь перестаёт приходить в списке. Без этого
        // локальная копия оставалась живой: строка висела в админке, а повторное
        // удаление падало, потому что на сервере учётной записи уже нет.
        val serverIds = users.map { it.id }.toSet()
        if (serverIds.isNotEmpty()) {
            val currentUserId = sessionManager.userId.first()
            val now = nowMillis()
            userDao.activeUserIds()
                .filter { it !in serverIds && it != currentUserId }
                .forEach { staleId ->
                    val stale = userDao.getById(staleId)
                    if (stale != null && !stale.isProtected) {
                        userDao.softDelete(staleId, UserStatus.BLOCKED, now)
                    }
                }
        }

        return users
    }

    /** Попытки с сервера: админка показывает и то, что студент прошёл в вебе. */
    suspend fun pullAdminAttempts(): RemoteResult<Int> = authorizedCall {
        pullAdminAttemptsInternal()
    }

    /**
     * Импорт завершённых серверных попыток в локальную базу.
     *
     * Попытка без известного локально теста или пользователя пропускается: внешние
     * ключи `attempts` ссылаются на них, а без строки Room отклонит вставку. Вопросы
     * и ответы здесь не создаются — разбор подтягивает `refreshAttemptFromServer`.
     */
    private suspend fun pullAdminAttemptsInternal(): Int {
        val remote = api.attempts().data
        val now = nowMillis()
        var imported = 0

        remote.forEach { dto ->
            val status = AttemptStatus.fromWire(dto.status)
            // Незавершённые попытки локально не нужны: они ещё могут измениться.
            if (status != AttemptStatus.SUBMITTED &&
                status != AttemptStatus.GRADED &&
                status != AttemptStatus.EXPIRED
            ) {
                return@forEach
            }

            val assessmentId = dto.assessmentId ?: return@forEach
            val userId = dto.userId ?: return@forEach
            if (subjectDao.assessmentById(assessmentId) == null) return@forEach
            if (userDao.getById(userId) == null) return@forEach

            val startedAt = RemoteTime.toMillis(dto.startedAt) ?: now
            val existing = attemptDao.attemptById(dto.id)

            val entity = existing?.copy(
                status = status,
                submittedAt = RemoteTime.toMillis(dto.submittedAt),
                finishedAt = RemoteTime.toMillis(dto.finishedAt),
                durationSeconds = dto.durationSeconds,
                earnedPoints = dto.earnedPoints,
                maxPoints = dto.maxPoints,
                percent = dto.percent,
                gradeCode = dto.gradeCode,
                needsReview = dto.needsReview,
                syncedAt = now,
                updatedAt = now
            ) ?: AttemptEntity(
                id = dto.id,
                assessmentId = assessmentId,
                userId = userId,
                attemptNumber = dto.attemptNumber,
                status = status,
                startedAt = startedAt,
                expiresAt = RemoteTime.toMillis(dto.expiresAt) ?: startedAt,
                submittedAt = RemoteTime.toMillis(dto.submittedAt),
                finishedAt = RemoteTime.toMillis(dto.finishedAt),
                durationSeconds = dto.durationSeconds,
                earnedPoints = dto.earnedPoints,
                maxPoints = dto.maxPoints,
                percent = dto.percent,
                gradeCode = dto.gradeCode,
                needsReview = dto.needsReview,
                syncedAt = now,
                createdAt = startedAt,
                updatedAt = now
            )

            // Номер попытки уникален в рамках «студент + тест»: чужую локальную
            // попытку с тем же номером не перезаписываем, просто пропускаем.
            runCatching {
                if (existing == null) {
                    attemptDao.insertAttempt(entity)
                } else {
                    attemptDao.updateAttempt(entity)
                }
            }.onSuccess { imported++ }
        }

        return imported
    }

    private suspend fun applyBootstrap(bootstrap: BootstrapDto) {
        bootstrap.directions.forEach { applyDirection(it) }
        bootstrap.subjects.forEach { applySubject(it) }
        applyUser(bootstrap.user)
        bootstrap.ai?.let { applyAi(it) }

        // Предмет, которого больше нет на сервере, не должен висеть в админке
        // и на главной: иначе повторное удаление даёт «No query result».
        val serverIds = bootstrap.subjects.map { it.id }.toSet()
        val now = nowMillis()
        subjectDao.activeSubjectIds()
            .filter { it !in serverIds }
            .forEach { staleId ->
                subjectDao.softDeleteAssessmentsForSubject(staleId, now)
                subjectDao.softDeleteSubject(staleId, now)
            }
    }

    private suspend fun applyDirection(dto: DirectionDto) {
        val existing = dto.code?.let { directionDao.getByCode(it) }
            ?: directionDao.getById(dto.id)

        val entity = DirectionEntity(
            id = existing?.id ?: dto.id,
            code = dto.code ?: existing?.code ?: dto.id,
            title = dto.title,
            sortOrder = dto.sortOrder,
            isActive = dto.isActive,
            createdAt = existing?.createdAt ?: nowMillis(),
            updatedAt = nowMillis()
        )
        directionDao.upsert(entity)
    }

    private suspend fun applyUser(dto: UserDto): UserEntity {
        val existing = userDao.findByEmailIncludingDeleted(dto.email.lowercase())
            ?: userDao.getById(dto.id)

        val directionId = resolveDirectionId(dto)
        val now = nowMillis()

        val entity = UserEntity(
            id = existing?.id ?: dto.id,
            email = dto.email.lowercase(),
            emailVerifiedAt = if (dto.emailVerified) {
                existing?.emailVerifiedAt ?: now
            } else {
                null
            },
            passwordHash = existing?.passwordHash?.takeIf { it.isNotBlank() }
                ?: REMOTE_PASSWORD_PLACEHOLDER,
            fullName = dto.fullName.ifBlank { existing?.fullName ?: dto.email },
            role = UserRole.fromWire(dto.role),
            status = UserStatus.fromWire(dto.status),
            directionId = directionId ?: existing?.directionId,
            isProtected = dto.isProtected,
            createdAt = existing?.createdAt ?: RemoteTime.toMillis(dto.createdAt) ?: now,
            updatedAt = RemoteTime.toMillis(dto.updatedAt) ?: now,
            deletedAt = RemoteTime.toMillis(dto.deletedAt)
        )

        userDao.upsert(entity)
        return entity
    }

    private suspend fun resolveDirectionId(dto: UserDto): String? {
        val code = dto.direction?.code
        if (code != null) {
            directionDao.getByCode(code)?.let { return it.id }
        }

        val title = dto.direction?.title
        if (!title.isNullOrBlank()) {
            directionDao.getByTitle(title)?.let { return it.id }
        }

        return dto.directionId?.let { directionDao.getById(it)?.id }
    }

    private suspend fun applySubject(dto: SubjectDto) {
        val now = nowMillis()
        val existing = subjectDao.subjectById(dto.id)
        val createdAt = RemoteTime.toMillis(dto.createdAt) ?: existing?.createdAt ?: now
        val updatedAt = RemoteTime.toMillis(dto.updatedAt) ?: now

        subjectDao.upsertSubject(
            SubjectEntity(
                id = dto.id,
                code = dto.code,
                title = dto.title,
                description = dto.description,
                isActive = dto.isActive,
                createdBy = existing?.createdBy,
                createdAt = createdAt,
                updatedAt = updatedAt,
                deletedAt = null
            )
        )

        val serverTests = if (dto.assessments.isNotEmpty()) {
            // Новый сервер отдаёт все тесты предмета. Пустые тоже сохраняем:
            // админка должна видеть предмет и его тесты.
            dto.assessments
        } else {
            // Старый сервер: единственный тест приходит полями предмета.
            if (dto.assessmentId != null) {
                listOf(
                    AssessmentDto(
                        id = dto.assessmentId,
                        subjectId = dto.id,
                        name = dto.title,
                        description = dto.description,
                        status = dto.status,
                        availableFrom = dto.availableFrom,
                        availableUntil = dto.availableUntil,
                        durationMinutes = dto.durationMinutes,
                        questionsCount = dto.questionsCount,
                        timezone = dto.timezone,
                        passingScore = dto.passingScore,
                        maxAttempts = dto.maxAttempts,
                        shuffleQuestions = dto.shuffleQuestions,
                        showResultsImmediately = dto.showResultsImmediately
                    )
                )
            } else {
                emptyList()
            }
        }

        val keepIds = mutableSetOf<String>()

        serverTests.forEach { test ->
            keepIds += test.id
            upsertAssessment(test, dto.id)
        }

        // Предмет — контейнер. Локальные тесты, которых сервер больше не отдаёт
        // (например, пустой тест по умолчанию), скрываем, чтобы по предмету
        // нельзя было начать попытку.
        subjectDao.assessmentsForSubject(dto.id).forEach { localTest ->
            if (localTest.id !in keepIds) {
                subjectDao.updateAssessment(
                    localTest.copy(deletedAt = now, updatedAt = now)
                )
            }
        }

        if (dto.questions.isNotEmpty()) {
            dto.questions.forEach { applyQuestion(it, dto.id) }
        }
    }

    private suspend fun upsertAssessment(dto: AssessmentDto, subjectId: String) {
        val existing = subjectDao.assessmentById(dto.id)
        val now = nowMillis()
        val status = AssessmentStatus.fromWire(dto.status)

        subjectDao.upsertAssessment(
            AssessmentEntity(
                id = dto.id,
                subjectId = dto.subjectId ?: subjectId,
                isDefault = dto.isDefault,
                title = dto.name.ifBlank { existing?.title ?: "Тест" },
                description = dto.description ?: existing?.description,
                type = AssessmentType.TEST,
                status = status,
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
                publishedAt = if (status == AssessmentStatus.PUBLISHED) {
                    existing?.publishedAt ?: now
                } else {
                    null
                },
                createdBy = existing?.createdBy,
                createdAt = existing?.createdAt ?: now,
                updatedAt = now,
                deletedAt = null
            )
        )
    }

    private suspend fun applyQuestion(dto: QuestionDto, fallbackSubjectId: String) {
        val subjectId = dto.subjectId ?: fallbackSubjectId
        val existing = subjectDao.questionById(dto.id)
        val now = nowMillis()

        subjectDao.upsertQuestion(
            QuestionEntity(
                id = dto.id,
                subjectId = subjectId,
                text = dto.text,
                type = QuestionType.fromWire(dto.type),
                maxScore = dto.maxScore,
                explanation = dto.explanation,
                isGenerated = dto.isGenerated,
                generationModelId = existing?.generationModelId,
                promptVersionId = existing?.promptVersionId,
                status = QuestionStatus.fromWire(dto.status),
                version = dto.version,
                createdBy = existing?.createdBy,
                createdAt = RemoteTime.toMillis(dto.createdAt) ?: existing?.createdAt ?: now,
                updatedAt = RemoteTime.toMillis(dto.updatedAt) ?: now,
                deletedAt = null
            )
        )

        subjectDao.deleteQuestionPoints(dto.id)
        if (dto.points.isNotEmpty()) {
            subjectDao.insertQuestionPoints(
                dto.points.mapIndexed { index, point ->
                    QuestionPointEntity(
                        questionId = dto.id,
                        position = point.position.takeIf { it > 0 } ?: index + 1,
                        text = point.text,
                        quote = point.quote,
                        weight = point.weight
                    )
                }
            )
        }
    }

    private suspend fun applyAi(payload: AiPayloadDto) {
        val now = nowMillis()

        payload.models.forEach { model ->
            val existing = aiDao.modelByCode(model.code)
            aiDao.upsertModel(
                AiModelEntity(
                    id = existing?.id ?: newId(),
                    code = model.code,
                    provider = model.provider,
                    modelKey = model.modelKey,
                    displayName = model.displayName.ifBlank { model.code },
                    capabilities = existing?.capabilities ?: "{}",
                    defaultParameters = existing?.defaultParameters ?: "{}",
                    isActive = model.isActive,
                    createdAt = existing?.createdAt ?: now,
                    updatedAt = now
                )
            )
        }

        // Устройство могло обновиться с версии, где модель работала локально:
        // сервер — единственный источник списка, остальные записи скрываем.
        val serverCodes = payload.models.map { it.code }.toSet()
        aiDao.activeModels()
            .filter { it.code !in serverCodes }
            .forEach { stale -> aiDao.deactivateModel(stale.code, now) }

        payload.settings.forEach { setting ->
            val model = aiDao.modelByCode(setting.modelCode) ?: return@forEach
            val purpose = AiPurpose.fromWire(setting.purpose)
            aiDao.deactivateSettings(purpose, now)
            aiDao.insertSetting(
                AiModelSettingEntity(
                    purpose = purpose,
                    modelId = model.id,
                    isActive = true,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }

        payload.prompts.forEach { applyPrompt(it) }
    }

    private suspend fun applyPrompt(dto: PromptDto) {
        val now = nowMillis()
        var template = aiDao.templateByCode(dto.code)

        if (template == null) {
            template = PromptTemplateEntity(
                code = dto.code,
                purpose = AiPurpose.fromWire(dto.purpose),
                title = dto.title.ifBlank { dto.code },
                description = dto.description,
                isActive = dto.isActive,
                createdAt = now,
                updatedAt = now
            )
            aiDao.insertTemplate(template)
            template = aiDao.templateByCode(dto.code) ?: return
        }

        val serverVersion = dto.version ?: return
        val localVersion = aiDao.activeVersion(template.id)
        val body = dto.body

        if (body.isNullOrBlank()) return
        if (localVersion != null && localVersion.version >= serverVersion) return

        aiDao.deactivateVersions(template.id)
        aiDao.upsertVersion(
            PromptVersionEntity(
                promptTemplateId = template.id,
                version = serverVersion,
                body = body,
                variables = dto.variables?.toString() ?: "[\"language\"]",
                isActive = true,
                createdAt = now
            )
        )
    }

    // --- Отправка админских изменений ---

    suspend fun createUser(user: UserEntity, password: String): RemoteResult<Unit> =
        authorizedCall {
            val directionCode = user.directionId?.let { directionDao.getById(it)?.code }
            api.createUser(
                buildJsonObject {
                    put("id", user.id)
                    put("full_name", user.fullName)
                    put("email", user.email)
                    put("password", password)
                    put("role", user.role.wire)
                    if (directionCode != null) {
                        put("direction_code", directionCode)
                    }
                }
            )
            Unit
        }

    suspend fun updateUser(user: UserEntity): RemoteResult<Unit> = authorizedCall {
        api.updateUser(
            user.id,
            buildJsonObject {
                put("full_name", user.fullName)
                put("role", user.role.wire)
                put("status", user.status.wire)
            }
        )
        Unit
    }

    suspend fun deleteUser(userId: String): RemoteResult<Unit> = authorizedCall {
        api.deleteUser(userId)
        Unit
    }

    suspend fun saveSubject(
        subject: SubjectEntity,
        assessment: AssessmentEntity?
    ): RemoteResult<Unit> = authorizedCall {
        api.createSubject(
            buildJsonObject {
                put("id", subject.id)
                put("assessment_id", assessment?.id ?: newId())
                put("title", subject.title)
                putNullable("description", subject.description)
                put("is_active", subject.isActive)
                put("status", assessment?.status?.wire ?: "published")
                putNullable("max_attempts", assessment?.maxAttempts)
                putNullable(
                    "available_from",
                    assessment?.availableFrom?.let(RemoteTime::toIso)
                )
                putNullable(
                    "available_until",
                    assessment?.availableUntil?.let(RemoteTime::toIso)
                )
                put("duration_minutes", assessment?.durationMinutes ?: 20)
                put("questions_count", assessment?.questionsCount ?: 10)
                put("timezone", assessment?.timezone ?: "Europe/Samara")
                put("passing_score", assessment?.passingScore ?: 60.0)
                put("shuffle_questions", assessment?.shuffleQuestions ?: true)
                put(
                    "show_results_immediately",
                    assessment?.showResultsImmediately ?: true
                )
            }
        )
        Unit
    }

    suspend fun deleteSubject(subjectId: String): RemoteResult<Unit> = authorizedCall {
        api.deleteSubject(subjectId)
        Unit
    }

    suspend fun pullAssessments(subjectId: String): RemoteResult<List<ru.ritg.assessmentvt.data.remote.AssessmentDto>> =
        authorizedCall { api.assessments(subjectId).data }

    suspend fun createAssessment(
        subjectId: String,
        body: kotlinx.serialization.json.JsonObject
    ): RemoteResult<ru.ritg.assessmentvt.data.remote.AssessmentDto> = authorizedCall {
        api.createAssessment(subjectId, body).data
    }

    suspend fun updateAssessment(
        assessmentId: String,
        body: kotlinx.serialization.json.JsonObject
    ): RemoteResult<ru.ritg.assessmentvt.data.remote.AssessmentDto> = authorizedCall {
        api.updateAssessment(assessmentId, body).data
    }

    suspend fun deleteAssessment(assessmentId: String): RemoteResult<Unit> = authorizedCall {
        api.deleteAssessment(assessmentId)
        Unit
    }

    suspend fun saveQuestion(
        subjectId: String,
        question: QuestionEntity,
        points: List<QuestionPointEntity>,
        assessmentId: String? = null
    ): RemoteResult<Unit> = authorizedCall {
        api.createQuestion(
            subjectId,
            buildJsonObject {
                put("id", question.id)
                putNullable("assessment_id", assessmentId)
                put("text", question.text)
                put("type", question.type.wire)
                put("max_score", question.maxScore)
                putNullable("explanation", question.explanation)
                put("is_generated", question.isGenerated)
                put("status", question.status.wire)
                put(
                    "points",
                    buildJsonArray {
                        points.forEach { point ->
                            add(
                                buildJsonObject {
                                    put("position", point.position)
                                    put("text", point.text)
                                    putNullable("quote", point.quote)
                                    put("weight", point.weight)
                                }
                            )
                        }
                    }
                )
            }
        )
        Unit
    }

    suspend fun deleteQuestion(subjectId: String, questionId: String): RemoteResult<Unit> =
        authorizedCall {
            api.deleteQuestion(subjectId, questionId)
            Unit
        }

    suspend fun uploadMaterial(
        material: MaterialEntity,
        assessmentId: String? = null
    ): RemoteResult<Unit> =
        authorizedCall {
            val file = materialStorage.fileFor(material)
            if (!file.exists()) {
                throw IllegalStateException("Файл материала не найден на устройстве")
            }

            val part = MultipartBody.Part.createFormData(
                "file",
                material.originalName,
                file.asRequestBody(material.mimeType.toMediaTypeOrNull())
            )

            api.uploadMaterial(
                material.subjectId,
                part,
                material.id.toRequestBody("text/plain".toMediaTypeOrNull()),
                material.checksumSha256.toRequestBody("text/plain".toMediaTypeOrNull()),
                assessmentId?.toRequestBody("text/plain".toMediaTypeOrNull())
            )
            Unit
        }

    /** Материалы, прикреплённые именно к тесту (assessment). */
    suspend fun assessmentMaterials(
        subjectId: String,
        assessmentId: String
    ): RemoteResult<List<MaterialDto>> = authorizedCall {
        api.subjectMaterials(subjectId, assessmentId).data
    }

    suspend fun deleteMaterial(materialId: String): RemoteResult<Unit> = authorizedCall {
        api.deleteMaterial(materialId)
        Unit
    }

    /** Статус ключа без раскрытия самого ключа. */
    suspend fun aiKeyStatus(): RemoteResult<AiPayloadDto> = authorizedCall {
        api.ai().data
    }

    suspend fun setAiModel(purpose: AiPurpose, modelCode: String): RemoteResult<Unit> =
        authorizedCall {
            api.updateAiSetting(
                buildJsonObject {
                    put("purpose", purpose.wire)
                    put("model_code", modelCode)
                }
            )
            Unit
        }

    suspend fun savePrompt(code: String, body: String): RemoteResult<Unit> = authorizedCall {
        api.savePrompt(code, buildJsonObject { put("body", body) })
        Unit
    }

    /**
     * Свежий список моделей и промптов с сервера (`GET /api/mobile/ai`).
     * Модель работает в облаке, поэтому список — единственный источник правды:
     * в приложении нет ни адреса модели, ни ключа.
     */
    suspend fun pullAi(): RemoteResult<Int> = authorizedCall {
        val payload = api.ai().data
        applyAi(payload)
        payload.models.size
    }

    // --- Банк вопросов и серверная генерация ---

    /** Свежий банк вопросов предмета с сервера: админ видит то же, что и в веб-админке. */
    suspend fun pullSubjectQuestions(
        subjectId: String,
        assessmentId: String? = null
    ): RemoteResult<Int> = authorizedCall {
        val remote = api.subjectQuestions(subjectId, assessmentId).data
        remote.forEach { applyQuestion(it, subjectId) }
        remote.size
    }

    /** Вопросы конкретного теста: список с сервера, затем локальные сущности. */
    suspend fun loadQuestionsForAssessment(
        subjectId: String,
        assessmentId: String
    ): RemoteResult<List<QuestionEntity>> = authorizedCall {
        val remote = api.subjectQuestions(subjectId, assessmentId).data
        remote.forEach { applyQuestion(it, subjectId) }
        remote.mapNotNull { dto -> subjectDao.questionById(dto.id) }
    }

    /**
     * Банк вопросов для прохождения теста (`GET /api/mobile/subjects/{id}/questions`).
     * Вопросы апсертятся в Room, чтобы снимок попытки ссылался на локальные ключи.
     */
    suspend fun loadExamQuestions(
        subjectId: String,
        assessmentId: String
    ): RemoteResult<List<QuestionEntity>> = authorizedCall {
        val remote = api.subjectQuestions(subjectId, assessmentId).data
        remote.forEach { applyQuestion(it, subjectId) }
        remote.mapNotNull { dto -> subjectDao.questionById(dto.id) }
    }

    /**
     * Запуск генерации вопросов по материалам предмета в облаке (ai-agent).
     *
     * Сервер отвечает 202 и `jobId` сразу, а вопросы создаёт в фоне. Задание
     * запоминается за предметом, чтобы опрос продолжился после закрытия диалога
     * или перезапуска приложения. Доступно админу и преподавателю.
     */
    suspend fun startQuestionGeneration(
        subjectId: String,
        count: Int,
        assessmentId: String? = null
    ): RemoteResult<GenerationJob> = authorizedCall {
        val job = GenerationJob.from(
            api.startQuestionGeneration(
                subjectId,
                buildJsonObject {
                    put("count", count.coerceIn(1, MAX_GENERATED_QUESTIONS))
                    putNullable("assessment_id", assessmentId)
                }
            ).data
        )
        generationJobStore.save(assessmentId ?: subjectId, job.jobId)
        job
    }

    /** Прогресс задания; на `done` вопросы уже лежат в банке на сервере. */
    suspend fun questionGenerationStatus(jobId: String): RemoteResult<GenerationJob> =
        authorizedCall { GenerationJob.from(api.generationStatus(jobId).data) }

    /** Отмена задания; уже созданные вопросы остаются в банке теста. */
    suspend fun cancelQuestionGeneration(jobId: String): RemoteResult<GenerationJob> =
        authorizedCall { GenerationJob.from(api.cancelGeneration(jobId).data) }

    /** Сохранённое задание предмета (переживает перезапуск процесса). */
    fun storedGenerationJob(subjectId: String): String? = generationJobStore.jobId(subjectId)

    /** Предметы, для которых сохранено незавершённое задание. */
    fun storedGenerationSubjects(): List<String> = generationJobStore.subjectIds()

    /** Задание завершено или отменено — больше его не опрашиваем. */
    fun forgetGenerationJob(subjectId: String) = generationJobStore.clear(subjectId)

    // --- Попытки ---

    suspend fun uploadAttempt(
        attemptId: String,
        answerOverrides: Map<String, String> = emptyMap()
    ): RemoteResult<ServerGrading> {
        if (!tokenStore.hasToken()) return RemoteResult.Skipped()

        val attempt = attemptDao.attemptById(attemptId)
            ?: return RemoteResult.Failure("Попытка не найдена локально")

        val assessment = subjectDao.assessmentById(attempt.assessmentId)
            ?: return RemoteResult.Failure("Тест не найден локально")

        val subject = subjectDao.subjectById(assessment.subjectId)
            ?: return RemoteResult.Failure("Предмет не найден локально")

        val questions = attemptDao.attemptQuestions(attemptId)
        val answers = attemptDao.answers(attemptId).associateBy { it.attemptQuestionId }
        val evaluations = evaluationDao.forAttempt(attemptId)
            .filter { it.isFinal }
            .associateBy { it.attemptAnswerId }

        val payload = buildJsonObject {
            put("id", attempt.id)
            put("subject_id", subject.id)
            put("assessment_id", assessment.id)
            put("attempt_number", attempt.attemptNumber)
            put("status", attempt.status.wire)
            put("started_at", RemoteTime.toIso(attempt.startedAt))
            put("expires_at", RemoteTime.toIso(attempt.expiresAt))
            putNullable("submitted_at", attempt.submittedAt?.let(RemoteTime::toIso))
            putNullable("finished_at", attempt.finishedAt?.let(RemoteTime::toIso))
            putNullable("duration_seconds", attempt.durationSeconds)
            putNullable("earned_points", attempt.earnedPoints)
            putNullable("max_points", attempt.maxPoints)
            putNullable("percent", attempt.percent)
            putNullable("grade_code", attempt.gradeCode)
            put("needs_review", attempt.needsReview)
            put("settings", assessmentJson(assessment))
            put(
                "result",
                attemptResultJson(attempt, assessment, questions, answers, evaluations, answerOverrides)
            )
            put("messages", messagesJson(attemptId))
        }

        return authorizedCall {
            val response = api.uploadAttempt(payload).data
            val grading = ServerGrading(
                percent = response.percent,
                gradeCode = response.gradeCode,
                earnedPoints = response.earnedPoints,
                maxPoints = response.maxPoints,
                needsReview = response.needsReview,
                questions = response.questions
            )
            // Сервер пересчитал баллы сам (docs/exam-flow.md §5.2): сохраняем его цифры,
            // а локальные оставляем только если сервер их не прислал.
            val now = nowMillis()
            // Часть ответов не проверена: сервер не выставил ни процента, ни оценки.
            // Тогда локальные цифры стираем, иначе в списке остаётся ложный «0».
            val pendingReview = grading.needsReview && grading.percent == null
            attemptDao.updateAttempt(
                attempt.copy(
                    percent = if (pendingReview) null else grading.percent ?: attempt.percent,
                    gradeCode = if (pendingReview) null else grading.gradeCode ?: attempt.gradeCode,
                    earnedPoints = grading.earnedPoints ?: attempt.earnedPoints,
                    maxPoints = grading.maxPoints ?: attempt.maxPoints,
                    // Сервер авторитетно говорит, нужна ли ручная проверка. Если он
                    // прислал только итог без разбора — вопрос остаётся «ожидает проверки».
                    needsReview = grading.needsReview ||
                        (grading.percent == null && grading.questions.isEmpty()),
                    syncedAt = now,
                    updatedAt = now
                )
            )
            // Разбор ответов: балл и комментарий по каждому вопросу пришли с сервера.
            applyServerGrading(attemptId, grading.questions)
            grading
        }
    }

    /**
     * Перечитывает попытку с сервера: итог и комментарии модели по каждому ответу.
     *
     * Нужно для попыток, которые сервер проверил уже после обрыва загрузки (или после
     * таймаута): локально осталась заглушка «Ожидает проверки», а серверный разбор готов.
     * Пустой `questions` в ответе не затирает локальные данные.
     */
    suspend fun refreshAttemptFromServer(attemptId: String): RemoteResult<Unit> {
        val attempt = attemptDao.attemptById(attemptId)
            ?: return RemoteResult.Failure("Попытка не найдена локально")

        return authorizedCall {
            val response = api.attempt(attemptId).data
            val now = nowMillis()
            // Непроверенная часть ответов: сервер вернул null — не подставляем старое.
            val pendingReview = response.needsReview && response.percent == null

            attemptDao.updateAttempt(
                attempt.copy(
                    percent = if (pendingReview) null else response.percent ?: attempt.percent,
                    gradeCode = if (pendingReview) null else response.gradeCode ?: attempt.gradeCode,
                    earnedPoints = response.earnedPoints ?: attempt.earnedPoints,
                    maxPoints = response.maxPoints ?: attempt.maxPoints,
                    // Сервер авторитетно говорит, нужна ли ручная проверка.
                    needsReview = response.needsReview ||
                        (response.percent == null && response.questions.isEmpty()),
                    syncedAt = now,
                    updatedAt = now
                )
            )
            // Балл и комментарий по каждому вопросу: обновляем оценки и журнал диалога.
            applyServerGrading(attemptId, response.questions)
            Unit
        }
    }

    /**
     * Переносит серверные баллы и комментарии в оценки ответов и журнал диалога.
     * Позиция вопроса в ответе сервера совпадает с позицией в снимке попытки.
     */
    private suspend fun applyServerGrading(
        attemptId: String,
        serverQuestions: List<AttemptQuestionDto>
    ) {
        if (serverQuestions.isEmpty()) return

        val questions = attemptDao.attemptQuestions(attemptId)
        val answers = attemptDao.answers(attemptId).associateBy { it.attemptQuestionId }
        val byPosition = serverQuestions.associateBy { it.position }
        val now = nowMillis()

        questions.forEach { item ->
            val graded = byPosition[item.position] ?: return@forEach
            val answer = answers[item.id]
            val hasAnswer = !answer?.answerText.isNullOrBlank()
            val skipped = answer?.status == AnswerStatus.SKIPPED
            val result = ServerQuestionGradingMapper.map(
                server = graded,
                maxScore = item.maxScoreSnapshot,
                skipped = skipped,
                hasAnswer = hasAnswer
            )

            if (answer != null) {
                val existing = evaluationDao.finalForAnswer(answer.id)
                if (existing != null) {
                    evaluationDao.updateEvaluation(
                        existing.copy(
                            score = result.score ?: existing.score,
                            feedback = result.feedback,
                            status = if (result.needsReview) {
                                EvaluationStatus.NEEDS_REVIEW
                            } else {
                                EvaluationStatus.COMPLETED
                            },
                            needsReview = result.needsReview,
                            updatedAt = now
                        )
                    )
                } else {
                    evaluationDao.insertEvaluation(
                        AnswerEvaluationEntity(
                            attemptId = attemptId,
                            attemptAnswerId = answer.id,
                            questionId = item.questionId,
                            evaluatorType = if (hasAnswer) EvaluationType.AI else EvaluationType.SYSTEM,
                            status = if (result.needsReview) {
                                EvaluationStatus.NEEDS_REVIEW
                            } else {
                                EvaluationStatus.COMPLETED
                            },
                            score = result.score,
                            maxScore = result.maxScore,
                            feedback = result.feedback,
                            needsReview = result.needsReview,
                            isFinal = true,
                            createdAt = now,
                            updatedAt = now
                        )
                    )
                }
            }

            if (answer != null && graded.pointResults.isNotEmpty()) {
                evaluationDao.finalForAnswer(answer.id)?.let { evaluation ->
                    evaluationDao.deletePointsForEvaluation(evaluation.id)
                    evaluationDao.insertPoints(
                        graded.pointResults.map { point ->
                            EvaluationPointEntity(
                                evaluationId = evaluation.id,
                                position = point.position,
                                pointTextSnapshot = point.text,
                                status = PointStatus.fromWire(point.status),
                                weight = point.weight,
                                evidence = point.evidence
                            )
                        }
                    )
                }
            }

            dialogDao.updateFeedback(attemptId, item.questionId, result.feedback)
        }
    }

    private suspend fun pushPendingAttemptsInternal() {
        attemptDao.pendingSyncAttempts().forEach { attempt ->
            runCatching { uploadAttempt(attempt.id) }
        }
    }

    private fun assessmentJson(assessment: AssessmentEntity): JsonObject = buildJsonObject {
        put("id", assessment.id)
        put("title", assessment.title)
        put("questionsCount", assessment.questionsCount)
        put("durationMinutes", assessment.durationMinutes)
        putNullable("availableUntil", assessment.availableUntil?.let(RemoteTime::toIso))
        put("status", assessment.status.wire)
        put("passingScore", assessment.passingScore)
    }

    private suspend fun attemptResultJson(
        attempt: ru.ritg.assessmentvt.data.local.AttemptEntity,
        assessment: AssessmentEntity,
        questions: List<ru.ritg.assessmentvt.data.local.AttemptQuestionEntity>,
        answers: Map<String, ru.ritg.assessmentvt.data.local.AttemptAnswerEntity>,
        evaluations: Map<String, ru.ritg.assessmentvt.data.local.AnswerEvaluationEntity>,
        answerOverrides: Map<String, String> = emptyMap()
    ): JsonObject = buildJsonObject {
        put("attemptNumber", attempt.attemptNumber)
        put("assessment", assessmentJson(assessment))
        put(
            "questions",
            buildJsonArray {
                questions.sortedBy { it.position }.forEach { question ->
                    val answer = answers[question.id]
                    val evaluation = answer?.let { evaluations[it.id] }
                    // Финальный текст берём из состояния экрана: локальная запись
                    // могла ещё не успеть сохраниться к моменту отправки.
                    val overrideText = answerOverrides[question.id]?.trim().orEmpty()
                    val effectiveText = if (overrideText.isNotEmpty()) {
                        overrideText
                    } else {
                        answer?.answerText
                    }
                    add(
                        buildJsonObject {
                            put("position", question.position)
                            putNullable("questionId", question.questionId)
                            put("text", question.questionTextSnapshot)
                            put("maxScore", question.maxScoreSnapshot)
                            put("points", jsonArrayOf(question.pointsSnapshot))
                            putNullable("answer", effectiveText)
                            put(
                                "answerStatus",
                                if (overrideText.isNotEmpty()) {
                                    "submitted"
                                } else {
                                    answer?.status?.wire ?: AnswerStatus.NOT_ANSWERED.wire
                                }
                            )
                            putNullable("score", evaluation?.score)
                            putNullable("feedback", evaluation?.feedback)
                            put("needsReview", evaluation?.needsReview ?: false)
                            put(
                                "pointResults",
                                buildJsonArray {
                                    val evaluationPoints = evaluation?.let {
                                        evaluationDao.pointsForEvaluation(it.id)
                                    }.orEmpty()
                                    evaluationPoints.forEach { point ->
                                        add(
                                            buildJsonObject {
                                                put("position", point.position)
                                                put("status", point.status.wire)
                                                putNullable("evidence", point.evidence)
                                            }
                                        )
                                    }
                                }
                            )
                        }
                    )
                }
            }
        )
    }

    private suspend fun messagesJson(attemptId: String): JsonArray = buildJsonArray {
        dialogDao.forAttempt(attemptId).forEach { message ->
            add(
                buildJsonObject {
                    put("id", message.id)
                    put("sequence", message.sequence)
                    put("role", message.role.wire)
                    put("message_type", message.messageType.wire)
                    putNullable("question_id", message.questionId)
                    put("content", message.content)
                    put("content_format", message.contentFormat.wire)
                    message.metadata?.let { raw ->
                        runCatching {
                            MobileJson.parseToJsonElement(raw).jsonObject
                        }.getOrNull()?.let { put("metadata", it) }
                    }
                }
            )
        }
    }

    // --- Служебное ---

    private suspend fun <T> authorizedCall(block: suspend () -> T): RemoteResult<T> {
        if (!tokenStore.hasToken()) {
            return RemoteResult.Skipped()
        }

        return try {
            RemoteResult.Success(block())
        } catch (e: Exception) {
            mapError(e)
        }
    }

    private fun mapError(error: Exception): RemoteResult.Failure {
        if (error is HttpException) {
            val response = error.response()
            val body = runCatching { response?.errorBody()?.string() }.getOrNull()
            val payload = body?.let {
                runCatching { MobileJson.decodeFromString<ApiErrorDto>(it) }.getOrNull()
            }
            val status = error.code()
            val serverMessage = payload?.message?.trim()

            // Технические подробности — в logcat, пользователю — русский текст.
            ErrorText.log(
                context = "HTTP ${response?.raw()?.request?.method ?: "?"} ${response?.raw()?.request?.url ?: "?"}",
                error = error,
                status = status,
                code = payload?.code,
                detail = body
            )

            val message = if (ErrorText.isRussian(serverMessage)) {
                serverMessage!!
            } else {
                ErrorText.httpStatusMessage(status)
            }

            return RemoteResult.Failure(message, network = false)
        }

        if (error is IOException) {
            ErrorText.log(context = "Сеть недоступна", error = error)
            return RemoteResult.Failure(
                "Нет связи с сервером. Проверьте адрес API и сеть.",
                network = true
            )
        }

        return RemoteResult.Failure(
            ErrorText.forUser(error, "Не удалось выполнить запрос к серверу. Попробуйте позже."),
            network = false
        )
    }

    private fun JsonObjectBuilder.putNullable(key: String, value: String?) {
        if (value == null) put(key, JsonNull) else put(key, value)
    }

    private fun JsonObjectBuilder.putNullable(key: String, value: Int?) {
        if (value == null) put(key, JsonNull) else put(key, value)
    }

    private fun JsonObjectBuilder.putNullable(key: String, value: Double?) {
        if (value == null) put(key, JsonNull) else put(key, value)
    }

    private fun jsonArrayOf(raw: String?): JsonArray =
        runCatching { MobileJson.parseToJsonElement(raw ?: "[]").jsonArray }
            .getOrElse { JsonArray(emptyList()) }

    companion object {
        private const val REMOTE_PASSWORD_PLACEHOLDER = "server-account"

        /** Ключ-заглушка для материала, который ещё не скачан с сервера. */
        private const val SERVER_MATERIAL_PREFIX = "materials/server/"

        /** Верхняя граница запроса генерации: сервер принимает не больше этого числа. */
        private const val MAX_GENERATED_QUESTIONS = 100
    }
}

/** ISO-8601 UTC ↔ миллисекунды. Сервер отдаёт время без долей секунды. */
object RemoteTime {
    private val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss"
    )

    fun toMillis(value: String?): Long? {
        if (value.isNullOrBlank()) return null

        for (pattern in patterns) {
            try {
                val format = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = false
                }
                format.parse(value)?.let { return it.time }
            } catch (_: Exception) {
                // пробуем следующий формат
            }
        }

        return null
    }

    fun toIso(millis: Long?): String? {
        if (millis == null) return null

        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return format.format(millis)
    }
}
