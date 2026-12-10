package ru.ritg.assessmentritg.data.repository

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import retrofit2.HttpException
import ru.ritg.assessmentritg.data.ai.AiSettingsRepository
import ru.ritg.assessmentritg.data.local.AttemptDao
import ru.ritg.assessmentritg.data.local.AttemptEntity
import ru.ritg.assessmentritg.data.local.DialogLogDao
import ru.ritg.assessmentritg.data.local.DirectionDao
import ru.ritg.assessmentritg.data.local.DirectionEntity
import ru.ritg.assessmentritg.data.local.MaterialDao
import ru.ritg.assessmentritg.data.local.MaterialEntity
import ru.ritg.assessmentritg.data.local.MaterialStorage
import ru.ritg.assessmentritg.data.local.QuestionEntity
import ru.ritg.assessmentritg.data.local.SessionManager
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.local.SubjectEntity
import ru.ritg.assessmentritg.data.local.UserDao
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.data.model.Grading
import ru.ritg.assessmentritg.data.remote.AiPayloadDto
import ru.ritg.assessmentritg.data.remote.ApiErrorDto
import ru.ritg.assessmentritg.data.remote.AttemptQuestionDto
import ru.ritg.assessmentritg.data.remote.BootstrapDto
import ru.ritg.assessmentritg.data.remote.DirectionDto
import ru.ritg.assessmentritg.data.remote.MobileApi
import ru.ritg.assessmentritg.data.remote.MobileJson
import ru.ritg.assessmentritg.data.remote.QuestionDto
import ru.ritg.assessmentritg.data.remote.SubjectDto
import ru.ritg.assessmentritg.data.model.GenerationJob
import ru.ritg.assessmentritg.data.remote.GenerationJobStore
import ru.ritg.assessmentritg.data.remote.TokenStore
import ru.ritg.assessmentritg.data.remote.UserDto
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.roundToInt

/** Результат обращения к серверу. */
sealed interface RemoteResult<out T> {
    data class Success<T>(val value: T) : RemoteResult<T>

    /** [network] = true, если сервер недоступен и имеет смысл локальный fallback. */
    data class Failure(val message: String, val network: Boolean = false) :
        RemoteResult<Nothing>

    /** Сервер не настроен/нет токена: работаем как офлайн-приложение на кэше Room. */
    data class Skipped(val reason: String = "Нет активной серверной сессии") :
        RemoteResult<Nothing>
}

/** Ответ на запрос кода регистрации (в dev-режиме сервер возвращает код). */
data class RegistrationCode(
    val debugCode: String?,
    val message: String
)

/**
 * Снимок одного вопроса попытки in-memory. Нужен, чтобы сохранить ответы и оценки
 * в `attempts.resultJson` и не потерять их при повторной отправке из офлайна.
 */
data class AttemptQuestionSnapshot(
    val questionId: Int,
    val text: String,
    val maxScore: Int,
    val answer: String,
    val score: Int,
    val feedback: String,
    val skipped: Boolean = false
) {
    val hasAnswer: Boolean get() = answer.isNotBlank()
}

/**
 * Авторитетный результат, который вернул сервер после проверки снимка попытки
 * (docs/exam-flow.md §5.2): именно эти цифры обязан показать клиент.
 * [questions] — по вопросу, если сервер прислал разбор (балл и комментарий модели).
 */
data class ServerAttemptResult(
    val percent: Double?,
    val gradeCode: String?,
    val earnedPoints: Double?,
    val maxPoints: Double?,
    val needsReview: Boolean,
    val questions: List<AttemptQuestionDto> = emptyList()
)

/** Вопрос банка аттестации для прохождения (id — локальный ключ Room). */
data class ExamBankQuestion(
    val localId: Int,
    val text: String,
    val maxScore: Int
)

/**
 * Мост между Android и Laravel-бэкендом (`/api/mobile`).
 *
 * Схема:
 *  - вход/регистрация идут на общий сервер: те же учётные записи, что и в веб-версии;
 *  - `bootstrap` наполняет Room (направления, аттестации, вопросы, свой профиль), поэтому
 *    изменения из веб-админки видны после входа/возврата в приложение;
 *  - админские изменения уходят на сервер **до** записи в Room: если сервер отказал или
 *    недоступен, локально ничего не меняется и UI видит ошибку;
 *  - завершённая попытка сохраняется локально, затем отправляется; при отсутствии сети
 *    `attempts.syncedAt` остаётся `NULL`, и `refresh()` досылает её при следующем запуске.
 *
 * Room — кэш/офлайн-зеркало, источник истины — сервер.
 */
class MobileSyncRepository(
    private val api: MobileApi,
    private val tokenStore: TokenStore,
    private val sessionManager: SessionManager,
    private val userDao: UserDao,
    private val directionDao: DirectionDao,
    private val subjectDao: SubjectDao,
    private val attemptDao: AttemptDao,
    private val materialDao: MaterialDao,
    private val dialogLogDao: DialogLogDao,
    private val materialStorage: MaterialStorage,
    private val aiSettingsRepository: AiSettingsRepository,
    private val generationJobStore: GenerationJobStore
) {

    fun hasSession(): Boolean = tokenStore.hasToken()

    /**
     * Одновременные pull-запросы (старт приложения + возврат в foreground) не должны
     * вставлять дубли: серверные сущности апсертятся по `externalId`, поэтому применяем
     * снимки строго последовательно.
     */
    private val pullMutex = Mutex()

    // --- Аутентификация ---

    suspend fun login(email: String, password: String): RemoteResult<UserEntity> = try {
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
        // Если bootstrap не удался, вход всё равно считаем успешным: токен уже сохранён.
        runCatching { pullBootstrapInternal() }
        RemoteResult.Success(user)
    } catch (e: Exception) {
        mapError(e)
    }

    suspend fun requestRegistrationCode(email: String): RemoteResult<RegistrationCode> = try {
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
        directionName: String?
    ): RemoteResult<UserEntity> = try {
        val direction = directionName?.let { directionDao.getByTitle(it.trim()) }
        val response = api.verifyRegistration(
            buildJsonObject {
                put("full_name", fullName.trim())
                put("email", email.trim().lowercase())
                put("code", code.trim())
                put("password", password)
                put("password_confirmation", password)
                put("device_name", "Android")
                if (direction != null) {
                    if (direction.code.isNotBlank()) {
                        put("direction_code", direction.code)
                    } else if (direction.externalId.isNotBlank()) {
                        put("direction_id", direction.externalId)
                    }
                }
            }
        )

        tokenStore.save(response.data.token)
        val user = applyUser(response.data.user)
        sessionManager.saveSession(user.id, user.email, user.fullName)
        runCatching { pullBootstrapInternal() }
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
     * Удаление аккаунта: сначала сервер (он скрывает учётную запись и запускает удаление
     * данных), затем локальная очистка. Ошибку сервера показываем как есть — аккаунт
     * остаётся, чтобы данные не разъехались с веб-версией.
     */
    suspend fun deleteAccount(): RemoteResult<Unit> = authorizedCall {
        api.deleteAccount(buildJsonObject { })
        Unit
    }

    /** Изменение своего профиля (PATCH /me). */
    suspend fun updateProfile(fullName: String, directionName: String?): RemoteResult<UserEntity> =
        authorizedCall {
            val body = buildJsonObject {
                put("full_name", fullName.trim())
                directionName?.let { name ->
                    val direction = directionDao.getByTitle(name.trim())
                    when {
                        direction == null -> Unit
                        direction.externalId.isNotBlank() -> put("direction_id", direction.externalId)
                    }
                }
            }
            applyUser(api.updateProfile(body).data)
        }

    // --- Синхронизация ---

    /**
     * Вызывается при старте/возврате в приложение: подтянуть серверные данные и досылать
     * неподтверждённые попытки.
     */
    suspend fun refresh(): RemoteResult<Unit> {
        if (!tokenStore.hasToken()) return RemoteResult.Skipped()

        return try {
            pullBootstrapInternal()

            val userId = sessionManager.userId.first()
            val user = userDao.getUserById(userId)
            if (user != null && user.role != ROLE_STUDENT) {
                runCatching { pullAdminUsersInternal() }
            }

            runCatching { syncPendingAttemptsInternal() }
            RemoteResult.Success(Unit)
        } catch (e: Exception) {
            mapError(e)
        }
    }

    suspend fun pullBootstrap(): RemoteResult<Unit> = authorizedCall {
        pullBootstrapInternal()
        Unit
    }

    suspend fun pullAdminUsers(): RemoteResult<Unit> = authorizedCall {
        pullAdminUsersInternal()
        Unit
    }

    private suspend fun pullBootstrapInternal(): BootstrapDto = pullMutex.withLock {
        val bootstrap = api.bootstrap().data
        applyBootstrap(bootstrap)
        bootstrap
    }

    private suspend fun pullAdminUsersInternal() = pullMutex.withLock {
        api.adminUsers().data.forEach { applyUser(it) }
    }

    private suspend fun applyBootstrap(bootstrap: BootstrapDto) {
        bootstrap.directions.forEach { applyDirection(it) }
        bootstrap.subjects.forEach { applySubject(it) }
        dropSubjectsMissingOnServer(bootstrap.subjects)
        applyUser(bootstrap.user)
        // Модели и выбранные на сервере значения — только зеркало для экрана «ИИ»:
        // генерация и проверка всё равно выполняются сервером.
        bootstrap.ai?.let { applyAi(it) }
    }

    private suspend fun applyDirection(dto: DirectionDto) {
        val existing = directionDao.getByExternalId(dto.id)
            ?: dto.code?.let { directionDao.getByCode(it) }
            ?: directionDao.getByTitle(dto.title)

        val entity = DirectionEntity(
            id = existing?.id ?: 0,
            externalId = dto.id,
            code = dto.code ?: existing?.code ?: "",
            title = dto.title.ifBlank { existing?.title ?: "" },
            sortOrder = dto.sortOrder,
            isActive = dto.isActive
        )

        if (existing == null) {
            directionDao.insert(entity)
        } else {
            directionDao.update(entity)
        }
    }

    private suspend fun applyUser(dto: UserDto): UserEntity {
        val email = dto.email.lowercase()
        val existing = userDao.getUserByExternalId(dto.id) ?: userDao.getUserByEmail(email)
        val direction = dto.direction
        val directionTitle = direction?.title?.takeIf { it.isNotBlank() }
            ?: existing?.direction
            ?: ""

        val entity = UserEntity(
            id = existing?.id ?: 0,
            fullName = dto.fullName.ifBlank { existing?.fullName ?: email },
            email = email,
            password = existing?.password?.takeIf { it.isNotBlank() }
                ?: REMOTE_PASSWORD_PLACEHOLDER,
            role = roleFromWire(dto.role),
            direction = directionTitle,
            externalId = dto.id
        )

        return if (existing == null) {
            val id = userDao.insertUser(entity)
            entity.copy(id = id.toInt())
        } else {
            userDao.updateUser(entity)
            entity
        }
    }

    private suspend fun applySubject(dto: SubjectDto) {
        val existing = subjectDao.getSubjectByExternalId(dto.id)
        val deadline = dto.availableUntil?.let { RemoteTime.toMillis(it) }
        val availableFrom = dto.availableFrom?.let { RemoteTime.toMillis(it) }

        val entity = SubjectEntity(
            id = existing?.id ?: 0,
            title = dto.title,
            description = dto.description.orEmpty(),
            deadline = if (deadline != null) {
                RemoteTime.toDisplayDate(deadline)
            } else {
                existing?.deadline.orEmpty()
            },
            availableFrom = if (availableFrom != null) {
                RemoteTime.toDisplayDate(availableFrom)
            } else {
                existing?.availableFrom.orEmpty()
            },
            timeLimitMinutes = dto.durationMinutes.coerceAtLeast(1),
            questionsCount = dto.questionsCount.coerceAtLeast(1),
            externalId = dto.id
        )

        val localId = if (existing == null) {
            subjectDao.insertSubject(entity).toInt()
        } else {
            subjectDao.updateSubject(entity)
            existing.id
        }

        dto.questions.forEach { applyQuestion(it, localId) }
        dropQuestionsMissingOnServer(localId, dto.questions)
    }

    private suspend fun applyQuestion(dto: QuestionDto, subjectId: Int) {
        val existing = subjectDao.getQuestionByExternalId(subjectId, dto.id)

        val entity = QuestionEntity(
            id = existing?.id ?: 0,
            subjectId = subjectId,
            text = dto.text,
            maxScore = dto.maxScore.toInt().coerceAtLeast(1),
            isGenerated = dto.isGenerated,
            externalId = dto.id
        )

        if (existing == null) {
            subjectDao.insertQuestion(entity)
        } else {
            subjectDao.updateQuestion(entity)
        }
    }

    /** Аттестация, удалённая в веб-админке, исчезает и в кэше телефона. */
    private suspend fun dropSubjectsMissingOnServer(remote: List<SubjectDto>) {
        val remoteIds = remote.map { it.id }.toSet()
        subjectDao.getAllSubjects().forEach { local ->
            if (local.externalId.isNotBlank() && local.externalId !in remoteIds) {
                subjectDao.deleteQuestionsForSubject(local.id)
                subjectDao.deleteSubject(local)
            }
        }
    }

    /**
     * Вопросы, которых больше нет в выдаче сервера (например, переведены в архив),
     * убираем из кэша. Если сервер вернул пустой список, локальные вопросы не трогаем:
     * пустой ответ может означать «у предмета нет активных вопросов», а не «удалить всё».
     */
    private suspend fun dropQuestionsMissingOnServer(
        subjectId: Int,
        remote: List<QuestionDto>
    ) {
        if (remote.isEmpty()) return

        val remoteIds = remote.map { it.id }.toSet()
        subjectDao.getQuestionsForSubject(subjectId).forEach { local ->
            if (local.externalId.isNotBlank() && local.externalId !in remoteIds) {
                subjectDao.deleteQuestion(local)
            }
        }
    }

    // --- Админские изменения: сначала сервер, потом Room ---

    suspend fun createUser(user: UserEntity, password: String): RemoteResult<String> =
        authorizedCall { createUserInternal(user, password) }

    private suspend fun createUserInternal(user: UserEntity, password: String): String {
        val externalId = user.externalId.ifBlank { newId() }
        val direction = user.direction.takeIf { it.isNotBlank() }
            ?.let { directionDao.getByTitle(it) }

        val response = api.createUser(
            buildJsonObject {
                put("id", externalId)
                put("full_name", user.fullName)
                put("email", user.email.lowercase())
                put("password", password)
                put("role", roleToWire(user.role))
                if (direction != null) {
                    if (direction.code.isNotBlank()) {
                        put("direction_code", direction.code)
                    } else if (direction.externalId.isNotBlank()) {
                        put("direction_id", direction.externalId)
                    }
                }
            }
        )
        return response.data.id
    }

    suspend fun updateUser(user: UserEntity): RemoteResult<Unit> = authorizedCall {
        val externalId = requireExternalId(user.externalId, user.email)
        val direction = user.direction.takeIf { it.isNotBlank() }
            ?.let { directionDao.getByTitle(it) }

        api.updateUser(
            externalId,
            buildJsonObject {
                put("full_name", user.fullName)
                put("role", roleToWire(user.role))
                if (direction != null) {
                    if (direction.code.isNotBlank()) {
                        put("direction_code", direction.code)
                    } else if (direction.externalId.isNotBlank()) {
                        put("direction_id", direction.externalId)
                    }
                }
            }
        )
        Unit
    }

    suspend fun deleteUser(user: UserEntity): RemoteResult<Unit> = authorizedCall {
        api.deleteUser(requireExternalId(user.externalId, user.email))
        Unit
    }

    suspend fun createSubject(subject: SubjectEntity): RemoteResult<String> =
        authorizedCall { createSubjectInternal(subject) }

    private suspend fun createSubjectInternal(subject: SubjectEntity): String {
        val externalId = subject.externalId.ifBlank { newId() }
        val response = api.createSubject(subjectPayload(subject, externalId, creating = true))
        return response.data.id
    }

    suspend fun updateSubject(subject: SubjectEntity): RemoteResult<Unit> = authorizedCall {
        val externalId = requireExternalId(subject.externalId, subject.title)
        // При обновлении не пересылаем статус/активность: в UI app-ritg их нет,
        // иначе правка названия вернула бы в архив/из черновика чужое состояние.
        api.updateSubject(externalId, subjectPayload(subject, externalId, creating = false))
        Unit
    }

    private fun subjectPayload(
        subject: SubjectEntity,
        externalId: String,
        creating: Boolean
    ): JsonObject = buildJsonObject {
        put("id", externalId)
        put("title", subject.title)
        putNullable("description", subject.description.takeIf { it.isNotBlank() })
        put("duration_minutes", subject.timeLimitMinutes.coerceIn(1, 1440))
        put("questions_count", subject.questionsCount.coerceIn(1, 500))
        put("passing_score", PASSING_SCORE)
        if (creating) {
            put("status", "published")
            put("is_active", true)
        }
        val deadline = RemoteTime.fromDisplayDate(subject.deadline)
        putNullable("available_until", deadline?.let(RemoteTime::toIso))
        val availableFrom = RemoteTime.fromDisplayDate(subject.availableFrom)
        putNullable("available_from", availableFrom?.let(RemoteTime::toIso))
    }

    suspend fun deleteSubject(subject: SubjectEntity): RemoteResult<Unit> = authorizedCall {
        api.deleteSubject(requireExternalId(subject.externalId, subject.title))
        Unit
    }

    suspend fun createQuestion(
        subject: SubjectEntity,
        question: QuestionEntity
    ): RemoteResult<String> = authorizedCall {
        val subjectExternalId = requireExternalId(subject.externalId, subject.title)
        val externalId = question.externalId.ifBlank { newId() }
        val response = api.createQuestion(
            subjectExternalId,
            buildJsonObject {
                put("id", externalId)
                put("text", question.text)
                put("type", "open")
                put("max_score", question.maxScore.coerceAtLeast(1))
                put("is_generated", question.isGenerated)
                put("status", "active")
            }
        )
        response.data.id
    }

    suspend fun updateQuestion(
        subject: SubjectEntity,
        question: QuestionEntity
    ): RemoteResult<Unit> = authorizedCall {
        val subjectExternalId = requireExternalId(subject.externalId, subject.title)
        val questionExternalId = requireExternalId(question.externalId, question.text)
        api.updateQuestion(
            subjectExternalId,
            questionExternalId,
            buildJsonObject {
                put("text", question.text)
                put("max_score", question.maxScore.coerceAtLeast(1))
                put("is_generated", question.isGenerated)
            }
        )
        Unit
    }

    suspend fun deleteQuestion(
        subject: SubjectEntity,
        question: QuestionEntity
    ): RemoteResult<Unit> = authorizedCall {
        val subjectExternalId = requireExternalId(subject.externalId, subject.title)
        val questionExternalId = requireExternalId(question.externalId, question.text)
        api.deleteQuestion(subjectExternalId, questionExternalId)
        Unit
    }

    /** Свежий банк вопросов одной аттестации (админ/методист) — для экрана вопросов. */
    suspend fun pullSubjectQuestions(subject: SubjectEntity): RemoteResult<Unit> = authorizedCall {
        val subjectExternalId = requireExternalId(subject.externalId, subject.title)
        pullMutex.withLock {
            val questions = api.subjectQuestions(subjectExternalId).data
            questions.forEach { applyQuestion(it, subject.id) }
            dropQuestionsMissingOnServer(subject.id, questions)
        }
        Unit
    }

    // --- Материалы ---

    /**
     * Загрузка материала на сервер. Вызывается после того, как файл уже сохранён локально:
     * если сервер откажет, UI покажет ошибку, а локальная запись останется как черновик.
     */
    suspend fun uploadMaterial(material: MaterialEntity): RemoteResult<String> = authorizedCall {
        val subject = subjectDao.getSubjectById(material.subjectId)
            ?: throw IllegalStateException("Аттестация не найдена локально")
        val subjectExternalId = subject.externalId.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException(
                "Аттестация ещё не сохранена на сервере — сначала сохраните её"
            )

        val file = materialStorage.fileFor(material)
        if (!file.exists()) {
            throw IllegalStateException("Файл материала не найден на устройстве")
        }

        val externalId = material.externalId.ifBlank { newId() }
        val part = MultipartBody.Part.createFormData(
            "file",
            material.originalName,
            file.asRequestBody(material.mimeType.toMediaTypeOrNull())
        )

        val response = api.uploadMaterial(
            subjectExternalId,
            part,
            externalId.toRequestBody("text/plain".toMediaTypeOrNull()),
            null
        )
        response.data.id
    }

    suspend fun deleteMaterial(material: MaterialEntity): RemoteResult<Unit> = authorizedCall {
        if (material.externalId.isBlank()) {
            // Материал никогда не уходил на сервер — удалять там нечего.
            return@authorizedCall Unit
        }
        api.deleteMaterial(material.externalId)
        Unit
    }

    /**
     * Материалы аттестации с сервера: то, что загрузили через веб-админку или другой клиент.
     * Сервер сам отдаёт только материалы доступных сотруднику аттестаций.
     */
    suspend fun pullSubjectMaterials(subject: SubjectEntity): RemoteResult<Unit> =
        authorizedCall {
            val externalId = requireExternalId(subject.externalId, subject.title)
            val materials = api.subjectMaterials(externalId).data
            val now = System.currentTimeMillis()
            materials.forEach { dto ->
                val existing = materialDao.getByExternalId(dto.id)
                val entity = MaterialEntity(
                    id = existing?.id ?: 0,
                    subjectId = subject.id,
                    originalName = dto.originalName.ifBlank { "material" },
                    mimeType = dto.mimeType.ifBlank { "application/octet-stream" },
                    sizeBytes = dto.sizeBytes,
                    storedFileName = existing?.storedFileName.orEmpty(),
                    addedAt = RemoteTime.toMillis(dto.createdAt) ?: existing?.addedAt ?: now,
                    externalId = dto.id
                )
                if (existing == null) {
                    materialDao.insert(entity)
                } else {
                    materialDao.update(entity)
                }
            }
            Unit
        }

    /** Скачивает материал в приватное хранилище приложения; возвращает готовый файл. */
    suspend fun downloadMaterial(material: MaterialEntity): RemoteResult<java.io.File> =
        authorizedCall {
            if (material.externalId.isBlank()) {
                throw IllegalStateException("Материал ещё не сохранён на сервере")
            }
            val target = materialStorage.newFileFor(material.subjectId, material.originalName)
            val body = api.downloadMaterial(material.externalId)
            withContext(Dispatchers.IO) {
                body.byteStream().use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
            }
            if (!target.exists() || target.length() <= 0L) {
                throw IllegalStateException("Сервер вернул пустой файл")
            }
            val updated = material.copy(
                storedFileName = target.name,
                sizeBytes = target.length()
            )
            materialDao.update(updated)
            target
        }

    // --- Вопросы для экзамена и серверная генерация ---

    /**
     * Банк вопросов для прохождения аттестации с сервера (`GET /subjects/{id}/questions`).
     * Вопросы апсертятся в Room, чтобы снимок попытки ссылался на локальные ключи.
     */
    suspend fun loadExamQuestions(subject: SubjectEntity): RemoteResult<List<ExamBankQuestion>> =
        authorizedCall {
            val externalId = requireExternalId(subject.externalId, subject.title)
            val remote = api.subjectQuestionsForExam(externalId).data
            remote.forEach { applyQuestion(it, subject.id) }

            remote.mapNotNull { dto ->
                val local = subjectDao.getQuestionByExternalId(subject.id, dto.id) ?: return@mapNotNull null
                ExamBankQuestion(
                    localId = local.id,
                    text = local.text,
                    maxScore = local.maxScore
                )
            }
        }

    /**
     * Запуск генерации вопросов по материалам на сервере (ai-agent).
     *
     * Сервер отвечает 202 и `jobId` сразу, а вопросы создаёт в фоне. Задание
     * запоминается за аттестацией, чтобы опрос продолжился после закрытия диалога
     * или перезапуска приложения. Доступно админу и преподавателю.
     */
    suspend fun startQuestionGeneration(
        subject: SubjectEntity,
        count: Int
    ): RemoteResult<GenerationJob> = authorizedCall {
        val externalId = requireExternalId(subject.externalId, subject.title)
        val job = GenerationJob.from(
            api.startQuestionGeneration(
                externalId,
                buildJsonObject { put("count", count.coerceIn(1, MAX_GENERATED_QUESTIONS)) }
            ).data
        )
        generationJobStore.save(subject.id.toString(), job.jobId)
        job
    }

    /** Прогресс задания; на `done` вопросы уже лежат в банке на сервере. */
    suspend fun questionGenerationStatus(jobId: String): RemoteResult<GenerationJob> =
        authorizedCall { GenerationJob.from(api.generationStatus(jobId).data) }

    /** Сохранённое задание аттестации (переживает перезапуск процесса). */
    fun storedGenerationJob(subjectId: Int): String? =
        generationJobStore.jobId(subjectId.toString())

    /** Аттестации, для которых сохранено незавершённое задание. */
    fun storedGenerationSubjects(): List<Int> = generationJobStore.subjectIds()
        .mapNotNull { it.toIntOrNull() }

    /** Задание завершено или отменено — больше его не опрашиваем. */
    fun forgetGenerationJob(subjectId: Int) =
        generationJobStore.clear(subjectId.toString())

    // --- ИИ: модели и выбранная модель ---

    /**
     * Свежий список моделей и серверных настроек (`GET /api/mobile/ai`).
     * Модель работает в облаке, поэтому список — единственный источник правды:
     * в приложении нет ни адреса модели, ни ключа API.
     */
    suspend fun pullAi(): RemoteResult<Int> = authorizedCall {
        val payload = api.ai().data
        applyAi(payload)
        payload.models.size
    }

    /**
     * Смена модели под задачу. Сначала уходит на сервер
     * (`PATCH /api/mobile/ai/settings`), и только после успеха зеркалится локально.
     */
    suspend fun setAiModel(purpose: String, modelCode: String): RemoteResult<Unit> =
        authorizedCall {
            api.updateAiSetting(
                buildJsonObject {
                    put("purpose", purpose)
                    put("model_code", modelCode)
                }
            )
            when (purpose) {
                AiSettingsRepository.PURPOSE_GENERATION ->
                    aiSettingsRepository.setGenerationModel(modelCode)

                AiSettingsRepository.PURPOSE_EVALUATION ->
                    aiSettingsRepository.setEvaluationModel(modelCode)
            }
            Unit
        }

    private suspend fun applyAi(payload: AiPayloadDto) {
        aiSettingsRepository.applyServerPayload(payload)
    }

    // --- Попытки ---

    /**
     * Сохраняет завершённую попытку локально (быстро, без сети) и возвращает её id.
     * Отправку на сервер выполняет [uploadAttempt]; если она не удалась, `syncedAt`
     * остаётся `null` и [refresh] досылает попытку позже.
     */
    suspend fun saveAttempt(
        attempt: AttemptEntity,
        snapshots: List<AttemptQuestionSnapshot>
    ): RemoteResult<Long> {
        val subject = subjectDao.getSubjectById(attempt.disciplineId)
            ?: return RemoteResult.Failure("Аттестация не найдена локально")

        val externalId = attempt.externalId.ifBlank { newId() }
        val attemptNumber = attemptDao
            .getAttemptsCountForSubject(attempt.userId, attempt.disciplineId) + 1

        val prepared = attempt.copy(
            externalId = externalId,
            syncedAt = null,
            resultJson = buildResultJson(attempt, subject, snapshots, attemptNumber)
        )

        return RemoteResult.Success(attemptDao.insertAttempt(prepared))
    }

    /** Досылает попытки, у которых `syncedAt IS NULL`. */
    suspend fun syncPendingAttempts(): RemoteResult<Unit> {
        if (!tokenStore.hasToken()) return RemoteResult.Skipped()

        return try {
            syncPendingAttemptsInternal()
            RemoteResult.Success(Unit)
        } catch (e: Exception) {
            mapError(e)
        }
    }

    private suspend fun syncPendingAttemptsInternal() {
        attemptDao.pendingSyncAttempts().forEach { attempt ->
            runCatching { uploadAttempt(attempt.id) }
        }
    }

    suspend fun uploadAttempt(attemptId: Long): RemoteResult<ServerAttemptResult> {
        if (!tokenStore.hasToken()) return RemoteResult.Skipped()

        val attempt = attemptDao.attemptById(attemptId)
            ?: return RemoteResult.Failure("Попытка не найдена локально")
        val subject = subjectDao.getSubjectById(attempt.disciplineId)
            ?: return RemoteResult.Failure("Аттестация не найдена локально")
        val subjectExternalId = subject.externalId.takeIf { it.isNotBlank() }
            ?: return RemoteResult.Skipped("Аттестация ещё не связана с сервером")

        val externalId = attempt.externalId.ifBlank {
            val generated = newId()
            attemptDao.setExternalId(attempt.id, generated)
            generated
        }

        val attemptNumber = attemptDao
            .getAttemptsCountForSubject(attempt.userId, attempt.disciplineId)
            .coerceAtLeast(1)

        val payload = buildJsonObject {
            put("id", externalId)
            put("subject_id", subjectExternalId)
            put("attempt_number", attemptNumber)
            put("status", "graded")
            put("started_at", RemoteTime.toIso(attempt.startedAt))
            put(
                "expires_at",
                RemoteTime.toIso(
                    attempt.startedAt + subject.timeLimitMinutes.coerceAtLeast(1) * 60_000L
                )
            )
            put("finished_at", RemoteTime.toIso(attempt.finishedAt))
            put(
                "duration_seconds",
                ((attempt.finishedAt - attempt.startedAt) / 1000L)
                    .toInt()
                    .coerceAtLeast(0)
            )
            put("percent", attempt.score.coerceIn(0, 100).toDouble())
            put("grade_code", Grading.gradeFor(attempt.score).shortLabel)
            put("needs_review", false)
            put("settings", subjectSettingsJson(subject))

            val result = parseResultJson(attempt.resultJson)
            if (result != null) {
                put("result", result)
                totalsFromResult(result).let { (earned, max) ->
                    if (max > 0) {
                        put("earned_points", earned)
                        put("max_points", max)
                    }
                }
            }

            put("messages", buildMessagesJson(attempt, result))
        }

        return authorizedCall {
            val response = api.uploadAttempt(payload).data
            val serverQuestions = response.questions
            val mergedResult = mergeServerGrading(parseResultJson(attempt.resultJson), serverQuestions)
            val percent = response.percent
            val needsReview = response.needsReview || percent == null
            val now = System.currentTimeMillis()

            // Баллы пришли от сервера: он пересчитал снимок ответов сам (docs §5.2).
            attemptDao.applyServerGrading(
                id = attempt.id,
                score = percent?.roundToInt()?.coerceIn(0, 100) ?: attempt.score,
                percent = percent,
                gradeCode = response.gradeCode,
                earnedPoints = response.earnedPoints,
                maxPoints = response.maxPoints,
                needsReview = needsReview,
                syncedAt = now,
                resultJson = mergedResult
            )

            ServerAttemptResult(
                percent = percent,
                gradeCode = response.gradeCode,
                earnedPoints = response.earnedPoints,
                maxPoints = response.maxPoints,
                needsReview = needsReview,
                questions = serverQuestions
            )
        }
    }

    /**
     * Перечитывает попытку с сервера: итог и комментарии модели по каждому ответу.
     *
     * Нужно для попыток, которые сервер проверил уже после обрыва загрузки (или после
     * таймаута): локально осталась заглушка «Ожидает проверки», а серверный разбор готов.
     * Пустой `questions` в ответе не затирает локальный снимок.
     */
    suspend fun refreshAttemptFromServer(attemptId: Long): RemoteResult<Unit> {
        if (!tokenStore.hasToken()) return RemoteResult.Skipped()

        val attempt = attemptDao.attemptById(attemptId)
            ?: return RemoteResult.Failure("Попытка не найдена локально")
        val externalId = attempt.externalId.takeIf { it.isNotBlank() }
            ?: return RemoteResult.Skipped("Попытка ещё не отправлена на сервер")

        return authorizedCall {
            val response = api.attempt(externalId).data
            val percent = response.percent
            val needsReview = response.needsReview ||
                (percent == null && response.questions.isEmpty())
            val now = System.currentTimeMillis()
            val merged = if (response.questions.isEmpty()) {
                attempt.resultJson
            } else {
                mergeServerGrading(parseResultJson(attempt.resultJson), response.questions)
                    .ifBlank { attempt.resultJson }
            }

            attemptDao.applyServerGrading(
                id = attempt.id,
                score = percent?.roundToInt()?.coerceIn(0, 100) ?: attempt.score,
                percent = percent ?: attempt.percent,
                gradeCode = response.gradeCode ?: attempt.gradeCode,
                earnedPoints = response.earnedPoints ?: attempt.earnedPoints,
                maxPoints = response.maxPoints ?: attempt.maxPoints,
                needsReview = needsReview,
                syncedAt = now,
                resultJson = merged
            )
            Unit
        }
    }

    /**
     * Подставляет в снимок попытки баллы и комментарии, которые вернул сервер.
     * Позиция вопроса в ответе сервера совпадает с позицией в снимке.
     */
    private fun mergeServerGrading(
        result: JsonObject?,
        serverQuestions: List<AttemptQuestionDto>
    ): String {
        val base = result ?: return ""
        val questionsArray = base["questions"] as? JsonArray ?: return base.toString()
        if (serverQuestions.isEmpty()) return base.toString()

        val byPosition = serverQuestions.associateBy { it.position }

        val merged = buildJsonArray {
            questionsArray.forEach { element ->
                val question = runCatching { element.jsonObject }.getOrNull() ?: return@forEach
                val position = jsonString(question["position"])?.toIntOrNull() ?: 0
                val graded = byPosition[position]

                add(
                    buildJsonObject {
                        question.forEach { (key, value) ->
                            if (key !in GRADING_KEYS) put(key, value)
                        }
                        putNullable("score", graded?.score)
                        putNullable("feedback", graded?.feedback)
                        put(
                            "answerStatus",
                            graded?.status ?: jsonString(question["answerStatus"]) ?: "not_answered"
                        )
                        put(
                            "needsReview",
                            graded == null || graded.score == null || graded.feedback.isNullOrBlank()
                        )
                    }
                )
            }
        }

        return buildJsonObject {
            base.forEach { (key, value) ->
                if (key != "questions") put(key, value)
            }
            put("questions", merged)
        }.toString()
    }

    private fun subjectSettingsJson(subject: SubjectEntity): JsonObject = buildJsonObject {
        put("id", subject.externalId)
        put("title", subject.title)
        put("questionsCount", subject.questionsCount)
        put("durationMinutes", subject.timeLimitMinutes)
        put("passingScore", PASSING_SCORE)
        put("availableUntil", RemoteTime.fromDisplayDate(subject.deadline)?.let(RemoteTime::toIso))
    }

    /** Снимок вопросов/ответов/оценок: то, что показывает веб-админка в «Все попытки». */
    private suspend fun buildResultJson(
        attempt: AttemptEntity,
        subject: SubjectEntity,
        snapshots: List<AttemptQuestionSnapshot>,
        attemptNumber: Int
    ): String = buildJsonObject {        put("attemptNumber", attemptNumber)
        put("assessment", subjectSettingsJson(subject))
        put(
            "questions",
            buildJsonArray {
                snapshots.forEachIndexed { index, snapshot ->
                    add(
                        buildJsonObject {
                            put("position", index + 1)
                            put("questionId", questionExternalId(snapshot.questionId))
                            put("text", snapshot.text)
                            put("maxScore", snapshot.maxScore)
                            put("answer", snapshot.answer)
                            put(
                                "answerStatus",
                                when {
                                    snapshot.skipped && !snapshot.hasAnswer -> "skipped"
                                    snapshot.hasAnswer -> "answered"
                                    else -> "not_answered"
                                }
                            )
                            put("skipped", snapshot.skipped)
                            put("score", snapshot.score)
                            put("feedback", snapshot.feedback)
                            put("needsReview", false)
                        }
                    )
                }
            }
        )
        put("questionsTotal", attempt.questionsTotal)
        put("questionsAnswered", attempt.questionsAnswered)
        put("percent", attempt.score)
    }.toString()

    private fun parseResultJson(raw: String): JsonObject? {
        if (raw.isBlank()) return null
        return runCatching { MobileJson.parseToJsonElement(raw).jsonObject }.getOrNull()
    }

    private fun totalsFromResult(result: JsonObject): Pair<Double, Double> {
        val questions = result["questions"] as? JsonArray ?: return 0.0 to 0.0
        var earned = 0.0
        var max = 0.0
        questions.forEach { element ->
            val question = runCatching { element.jsonObject }.getOrNull() ?: return@forEach
            earned += jsonString(question["score"])?.toDoubleOrNull() ?: 0.0
            max += jsonString(question["maxScore"])?.toDoubleOrNull() ?: 0.0
        }
        return earned to max
    }

    /**
     * Лог диалога попытки: вопрос → ответ сотрудника → оценка ИИ.
     * Идентификаторы вопросов переводятся в UUID сервера; если соответствия нет,
     * `question_id` не отправляется (сервер принимает только uuid/null).
     */
    private suspend fun buildMessagesJson(attempt: AttemptEntity, result: JsonObject?): JsonArray =
        buildJsonArray {
            var sequence = 0
            val questions = (result?.get("questions") as? JsonArray)

            if (questions != null) {
                questions.forEach { element ->
                    val question = runCatching { element.jsonObject }.getOrNull()
                        ?: return@forEach
                    val questionExternalId = jsonString(question["questionId"])
                        ?.takeIf { it.isNotBlank() }
                    val text = jsonString(question["text"]).orEmpty()
                    val answer = jsonString(question["answer"]).orEmpty()
                    val feedback = jsonString(question["feedback"]).orEmpty()
                    val score = jsonString(question["score"]).orEmpty()
                    val maxScore = jsonString(question["maxScore"]).orEmpty()
                    val verdict = if (feedback.isBlank()) {
                        "$score/$maxScore"
                    } else {
                        "$score/$maxScore. $feedback"
                    }

                    add(
                        buildJsonObject {
                            put("sequence", ++sequence)
                            put("role", "assistant")
                            put("message_type", "question")
                            putNullable("question_id", questionExternalId)
                            put("content", text)
                            put("content_format", "text")
                        }
                    )
                    add(
                        buildJsonObject {
                            put("sequence", ++sequence)
                            put("role", "user")
                            put("message_type", "answer")
                            putNullable("question_id", questionExternalId)
                            put("content", answer)
                            put("content_format", "text")
                        }
                    )
                    add(
                        buildJsonObject {
                            put("sequence", ++sequence)
                            put("role", "assistant")
                            put("message_type", "feedback")
                            putNullable("question_id", questionExternalId)
                            put("content", verdict)
                            put("content_format", "text")
                        }
                    )
                }
            } else {
                // Резервный путь: снимка нет (старая локальная попытка) — отправляем
                // ответы из журнала диалога.
                dialogLogDao
                    .getForAttempt(
                        attempt.userId,
                        attempt.disciplineId.toString(),
                        attempt.startedAt
                    )
                    .forEach { log ->
                        add(
                            buildJsonObject {
                                put("sequence", ++sequence)
                                put("role", "user")
                                put("message_type", "answer")
                                putNullable(
                                    "question_id",
                                    log.questionId.toIntOrNull()?.let { questionExternalId(it) }
                                )
                                put("content", log.userAnswer)
                                put("content_format", "text")
                            }
                        )
                    }
            }
        }

    /** Строковое значение JSON-поля; `null` для отсутствующих и JSON-null значений. */
    private fun jsonString(element: JsonElement?): String? {
        if (element == null || element is JsonNull) return null
        val primitive = element as? JsonPrimitive ?: return null
        return primitive.content
    }

    private suspend fun questionExternalId(localQuestionId: Int): String? =
        subjectDao.getQuestionById(localQuestionId)?.externalId?.takeIf { it.isNotBlank() }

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

    private fun requireExternalId(externalId: String, fallbackLabel: String): String {
        if (externalId.isNotBlank()) return externalId
        throw IllegalStateException(
            "«$fallbackLabel» ещё не сохранено на сервере — обновите данные и повторите"
        )
    }

    private fun mapError(error: Exception): RemoteResult.Failure {
        if (error is HttpException) {
            val body = runCatching { error.response()?.errorBody()?.string() }.getOrNull()
            val message = body?.let {
                runCatching { MobileJson.decodeFromString<ApiErrorDto>(it).message }
                    .getOrNull()
            }

            return RemoteResult.Failure(
                message ?: "Сервер вернул ошибку ${error.code()}",
                network = false
            )
        }

        if (error is IOException) {
            return RemoteResult.Failure(
                "Нет связи с сервером. Проверьте адрес API и сеть.",
                network = true
            )
        }

        return RemoteResult.Failure(
            error.message ?: "Не удалось выполнить запрос к серверу",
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

    private fun roleFromWire(role: String): String = when (role.lowercase()) {
        "admin" -> ROLE_ADMIN
        "teacher", "staff" -> ROLE_TEACHER
        else -> ROLE_STUDENT
    }

    private fun roleToWire(role: String): String = when (role.uppercase()) {
        ROLE_ADMIN -> "admin"
        ROLE_TEACHER -> "teacher"
        else -> "student"
    }

    private fun newId(): String = UUID.randomUUID().toString()

    companion object {
        private const val REMOTE_PASSWORD_PLACEHOLDER = "server-account"
        private const val PASSING_SCORE = 60.0
        private const val MAX_GENERATED_QUESTIONS = 50

        /** Поля вопроса, которые перезаписываются результатом сервера. */
        private val GRADING_KEYS = setOf("score", "feedback", "answerStatus", "needsReview")

        const val ROLE_STUDENT = "STUDENT"
        const val ROLE_TEACHER = "TEACHER"
        const val ROLE_ADMIN = "ADMIN"
    }
}

/** ISO-8601 UTC ↔ миллисекунды. Сервер отдаёт время без долей секунды. */
object RemoteTime {
    private val isoPatterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
        "yyyy-MM-dd'T'HH:mm:ssXXX",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss"
    )

    fun toMillis(value: String?): Long? {
        if (value.isNullOrBlank()) return null

        for (pattern in isoPatterns) {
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
        return format.format(Date(millis))
    }

    /** Дата дедлайна в человеческом виде — так её показывает UI app-ritg. */
    fun toDisplayDate(millis: Long): String {
        val format = SimpleDateFormat("dd.MM.yyyy", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return format.format(Date(millis))
    }

    /**
     * Разбирает дедлайн из формы админки (`28.12.2026`, `2026-12-28`, ISO).
     * Дата без времени трактуется как конец соответствующих суток UTC.
     */
    fun fromDisplayDate(label: String?): Long? {
        val value = label?.trim().orEmpty()
        if (value.isBlank()) return null

        toMillis(value)?.let { return it }

        val dateOnlyPatterns = listOf("dd.MM.yyyy", "yyyy-MM-dd", "dd/MM/yyyy")
        for (pattern in dateOnlyPatterns) {
            try {
                val format = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = false
                }
                format.parse(value)?.let { return it.time + END_OF_DAY_OFFSET }
            } catch (_: Exception) {
                // пробуем следующий формат
            }
        }

        return null
    }

    private const val END_OF_DAY_OFFSET = 86_399_000L
}
