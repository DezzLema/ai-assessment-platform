package ru.ritg.assessmentvt.data.bootstrap

import ru.ritg.assessmentvt.data.ai.ollama.FREE_GRADING_SYSTEM_PROMPT
import ru.ritg.assessmentvt.data.ai.ollama.GENERATION_SYSTEM_PROMPT
import ru.ritg.assessmentvt.data.ai.ollama.GRADING_SYSTEM_PROMPT
import ru.ritg.assessmentvt.data.ai.ollama.OllamaSettings
import ru.ritg.assessmentvt.data.ai.ollama.PromptCodes
import ru.ritg.assessmentvt.data.local.AiDao
import ru.ritg.assessmentvt.data.local.AiModelEntity
import ru.ritg.assessmentvt.data.local.AiModelSettingEntity
import ru.ritg.assessmentvt.data.local.AiPurpose
import ru.ritg.assessmentvt.data.local.AppSettingEntity
import ru.ritg.assessmentvt.data.local.AccessDao
import ru.ritg.assessmentvt.data.local.AttemptDao
import ru.ritg.assessmentvt.data.local.DirectionDao
import ru.ritg.assessmentvt.data.local.DirectionEntity
import ru.ritg.assessmentvt.data.local.GradeScaleDao
import ru.ritg.assessmentvt.data.local.GradeScaleEntity
import ru.ritg.assessmentvt.data.local.GradeScaleItemEntity
import ru.ritg.assessmentvt.data.local.LegalDocumentEntity
import ru.ritg.assessmentvt.data.local.LegalDocumentType
import ru.ritg.assessmentvt.data.local.PromptTemplateEntity
import ru.ritg.assessmentvt.data.local.PromptVersionEntity
import ru.ritg.assessmentvt.data.local.SettingsDao
import ru.ritg.assessmentvt.data.local.SubjectDao
import ru.ritg.assessmentvt.data.local.UserDao
import ru.ritg.assessmentvt.data.local.UserEntity
import ru.ritg.assessmentvt.data.local.UserRole
import ru.ritg.assessmentvt.data.local.nowMillis
import ru.ritg.assessmentvt.data.auth.PasswordHasher
import ru.ritg.assessmentvt.data.model.DirectionsCatalog
import java.util.UUID

/**
 * Наполнение БД при первом запуске (docs/database-schema.md §9).
 *
 * Все шаги идемпотентны: если данные уже есть, они не перезаписываются.
 * Поэтому сид можно безопасно вызывать и после миграции со старой версии.
 */
class DatabaseSeeder(
    private val directionDao: DirectionDao,
    private val settingsDao: SettingsDao,
    private val gradeScaleDao: GradeScaleDao,
    private val aiDao: AiDao,
    private val userDao: UserDao,
    private val accessDao: AccessDao,
    private val subjectDao: SubjectDao,
    private val attemptDao: AttemptDao,
    private val passwordHasher: PasswordHasher
) {

    suspend fun ensureSeeded() {
        val scale = ensureGradeScale()
        subjectDao.backfillGradeScale(scale.id, nowMillis())
        attemptDao.backfillGradeScale(scale.id, nowMillis())
        ensureDirections()
        ensureSettings(scale)
        ensureLegalDocuments()
        ensureAiModels()
        ensurePrompts()
        ensureFirstAdmin()
    }

    private suspend fun ensureDirections() {
        if (directionDao.count() > 0) return
        DirectionsCatalog.vt.forEachIndexed { index, seed ->
            directionDao.insertIfAbsent(
                DirectionEntity(
                    code = seed.code,
                    title = seed.title,
                    sortOrder = index
                )
            )
        }
    }

    private suspend fun ensureGradeScale(): GradeScaleEntity {
        gradeScaleDao.byCode(SCALE_CODE)?.let { existing ->
            if (gradeScaleDao.countItems(existing.id) == 0) {
                gradeScaleDao.insertItems(itemsFor(existing.id))
            }
            return existing
        }

        val scale = GradeScaleEntity(
            code = SCALE_CODE,
            title = "Пятибалльная шкала ВТ",
            isDefault = true
        )
        gradeScaleDao.insertScale(scale)
        gradeScaleDao.insertItems(itemsFor(scale.id))
        return scale
    }

    private fun itemsFor(scaleId: String): List<GradeScaleItemEntity> = listOf(
        GradeScaleItemEntity(
            gradeScaleId = scaleId,
            gradeCode = "5",
            label = "Отлично",
            minPercent = 85.0,
            maxPercent = 100.0,
            sortOrder = 1
        ),
        GradeScaleItemEntity(
            gradeScaleId = scaleId,
            gradeCode = "4",
            label = "Хорошо",
            minPercent = 70.0,
            maxPercent = 84.99,
            sortOrder = 2
        ),
        GradeScaleItemEntity(
            gradeScaleId = scaleId,
            gradeCode = "3",
            label = "Удовлетворительно",
            minPercent = 60.0,
            maxPercent = 69.99,
            sortOrder = 3
        ),
        GradeScaleItemEntity(
            gradeScaleId = scaleId,
            gradeCode = "2",
            label = "Неудовлетворительно",
            minPercent = 0.0,
            maxPercent = 59.99,
            sortOrder = 4
        )
    )

    private suspend fun ensureSettings(scale: GradeScaleEntity) {
        val defaults = listOf(
            "brand.code" to """ "vt" """,
            "brand.name" to """ "Кафедра ВТ УлГТУ" """,
            "brand.primary_color" to """ "#1565C0" """,
            "roles.student_label" to """ "Студент" """,
            "roles.teacher_label" to """ "Преподаватель" """,
            "roles.admin_label" to """ "Администратор" """,
            "grading.default_scale_id" to "\"${scale.id}\"",
            "grading.passing_score" to "60",
            "ai.log_retention_days" to "90",
            "audit.retention_days" to "365"
        )
        val now = nowMillis()
        defaults.forEach { (key, value) ->
            settingsDao.putIfAbsent(
                AppSettingEntity(
                    key = key,
                    value = value.trim(),
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
    }

    private suspend fun ensureLegalDocuments() {
        if (accessDao.countLegalDocuments() > 0) return
        val now = nowMillis()
        LegalDocumentType.entries.forEach { type ->
            accessDao.insertLegalDocument(
                LegalDocumentEntity(
                    type = type,
                    version = "1.0",
                    title = type.title,
                    // Публичная страница документа; на сервере заменяется на реальный адрес.
                    url = "https://ulstu.ru/",
                    effectiveAt = now,
                    createdAt = now
                )
            )
        }
    }

    private suspend fun ensureAiModels() {
        if (aiDao.countModels() > 0) return
        val now = nowMillis()
        val models = listOf(
            AiModelEntity(
                code = "ollama-generator",
                provider = "ollama",
                modelKey = OllamaSettings.DEFAULT_MODEL,
                displayName = "Ollama · генерация вопросов",
                capabilities = """{"generation":true,"evaluation":false}""",
                defaultParameters = """{"temperature":0.6,"numCtx":8192}""",
                createdAt = now,
                updatedAt = now
            ),
            AiModelEntity(
                code = "mock-generator",
                provider = "internal",
                modelKey = "mock",
                displayName = "Заглушка (генерация)",
                capabilities = """{"generation":true,"evaluation":false}""",
                createdAt = now,
                updatedAt = now
            ),
            AiModelEntity(
                code = "ollama-evaluator",
                provider = "ollama",
                modelKey = OllamaSettings.DEFAULT_MODEL,
                displayName = "Ollama · проверка ответов",
                capabilities = """{"generation":false,"evaluation":true}""",
                defaultParameters = """{"temperature":0.2,"numCtx":8192}""",
                createdAt = now,
                updatedAt = now
            ),
            AiModelEntity(
                code = "mock-evaluator",
                provider = "internal",
                modelKey = "mock",
                displayName = "Заглушка (проверка)",
                capabilities = """{"generation":false,"evaluation":true}""",
                createdAt = now,
                updatedAt = now
            )
        )
        models.forEach { aiDao.insertModel(it) }

        val generation = aiDao.modelByCode("ollama-generator")
        val evaluation = aiDao.modelByCode("ollama-evaluator")
        if (generation != null) {
            aiDao.insertSetting(
                AiModelSettingEntity(
                    purpose = AiPurpose.GENERATION,
                    modelId = generation.id,
                    isActive = true,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
        if (evaluation != null) {
            aiDao.insertSetting(
                AiModelSettingEntity(
                    purpose = AiPurpose.EVALUATION,
                    modelId = evaluation.id,
                    isActive = true,
                    createdAt = now,
                    updatedAt = now
                )
            )
        }
    }

    private suspend fun ensurePrompts() {
        if (aiDao.countTemplates() > 0) return
        val now = nowMillis()
        val templates = listOf(
            Triple(
                PromptCodes.QUESTION_GENERATION,
                "Генерация вопросов",
                GENERATION_SYSTEM_PROMPT
            ),
            Triple(
                PromptCodes.ANSWER_EVALUATION,
                "Оценка ответа по ключевым пунктам",
                GRADING_SYSTEM_PROMPT
            ),
            Triple(
                PromptCodes.ANSWER_EVALUATION_FREE,
                "Свободная оценка ответа",
                FREE_GRADING_SYSTEM_PROMPT
            )
        )

        templates.forEach { (code, title, body) ->
            val template = PromptTemplateEntity(
                code = code,
                purpose = if (code == PromptCodes.QUESTION_GENERATION) {
                    AiPurpose.GENERATION
                } else {
                    AiPurpose.EVALUATION
                },
                title = title,
                createdAt = now,
                updatedAt = now
            )
            aiDao.insertTemplate(template)
            val saved = aiDao.templateByCode(code) ?: return@forEach
            aiDao.insertVersion(
                PromptVersionEntity(
                    promptTemplateId = saved.id,
                    version = 1,
                    body = body,
                    variables = """["language"]""",
                    isActive = true,
                    createdAt = now
                )
            )
        }
    }

    private suspend fun ensureFirstAdmin() {
        if (userDao.countAll() > 0) return
        val now = nowMillis()
        // Локальная учётная запись без пароля в открытом виде: в git не попадает ни один
        // известный пароль, а вход в рабочем контуре идёт через сервер (общая учётка с веб).
        // Случайный пароль делает офлайн-вход по этой записи невозможным.
        userDao.insert(
            UserEntity(
                email = FIRST_ADMIN_EMAIL,
                passwordHash = passwordHasher.hash(UUID.randomUUID().toString()),
                fullName = "Администратор кафедры ВТ",
                role = UserRole.ADMIN,
                emailVerifiedAt = now,
                isProtected = true,
                passwordChangedAt = now,
                createdAt = now,
                updatedAt = now
            )
        )
    }

    companion object {
        const val SCALE_CODE = "vt_5point"

        /**
         * Первый администратор создаётся сидом, а не публичной регистрацией (docs §9).
         * Пароль не задаётся: учётная запись нужна только как локальная заглушка,
         * реальный вход выполняет сервер (`/api/mobile/auth/login`).
         */
        const val FIRST_ADMIN_EMAIL = "admin@ulstu.ru"
    }
}
