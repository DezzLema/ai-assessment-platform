package ru.ritg.assessmentvt.data.bootstrap

import ru.ritg.assessmentvt.data.local.AccessDao
import ru.ritg.assessmentvt.data.local.AppSettingEntity
import ru.ritg.assessmentvt.data.local.AttemptDao
import ru.ritg.assessmentvt.data.local.DirectionDao
import ru.ritg.assessmentvt.data.local.DirectionEntity
import ru.ritg.assessmentvt.data.local.GradeScaleDao
import ru.ritg.assessmentvt.data.local.GradeScaleEntity
import ru.ritg.assessmentvt.data.local.GradeScaleItemEntity
import ru.ritg.assessmentvt.data.local.LegalDocumentEntity
import ru.ritg.assessmentvt.data.local.LegalDocumentType
import ru.ritg.assessmentvt.data.local.SettingsDao
import ru.ritg.assessmentvt.data.local.SubjectDao
import ru.ritg.assessmentvt.data.local.UserDao
import ru.ritg.assessmentvt.data.local.UserEntity
import ru.ritg.assessmentvt.data.local.UserRole
import ru.ritg.assessmentvt.data.local.nowMillis
import ru.ritg.assessmentvt.data.auth.PasswordHasher
import ru.ritg.assessmentvt.data.model.DirectionsCatalog
import java.util.UUID

// Наполнение БД при первом запуске. Все шаги идемпотентны: если данные уже есть,
// они не перезаписываются, поэтому сид можно звать и после миграции.
// Модели ИИ и промпты локально не создаём: они приходят с сервера.
class DatabaseSeeder(
    private val directionDao: DirectionDao,
    private val settingsDao: SettingsDao,
    private val gradeScaleDao: GradeScaleDao,
    private val userDao: UserDao,
    private val accessDao: AccessDao,
    private val subjectDao: SubjectDao,
    private val attemptDao: AttemptDao,
    private val passwordHasher: PasswordHasher
) {

    // Заполняет БД начальными данными, повторный вызов ничего не меняет.
    suspend fun ensureSeeded() {
        val scale = ensureGradeScale()
        subjectDao.backfillGradeScale(scale.id, nowMillis())
        attemptDao.backfillGradeScale(scale.id, nowMillis())
        ensureDirections()
        ensureSettings(scale)
        ensureLegalDocuments()
        ensureFirstAdmin()
    }

    // Создаёт направления кафедры, если их ещё нет.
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

    // Создаёт пятибалльную шкалу с диапазонами процентов.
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

    // Строки пятибалльной шкалы.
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

    // Настройки экземпляра по умолчанию.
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

    // Документы и согласия: по одному на каждый тип.
    private suspend fun ensureLegalDocuments() {
        if (accessDao.countLegalDocuments() > 0) return
        val now = nowMillis()
        LegalDocumentType.entries.forEach { type ->
            accessDao.insertLegalDocument(
                LegalDocumentEntity(
                    type = type,
                    version = "1.0",
                    title = type.title,
                    // Заглушка публичной страницы: на сервере подставляется реальный адрес.
                    url = "https://ulstu.ru/",
                    effectiveAt = now,
                    createdAt = now
                )
            )
        }
    }

    // Первый админ, защищённая учётная запись.
    private suspend fun ensureFirstAdmin() {
        if (userDao.countAll() > 0) return
        val now = nowMillis()
        // Пароль не задаём: случайный хеш делает офлайн-вход по этой записи невозможным,
        // а рабочий вход идёт через сервер.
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

        // Первый админ создаётся сидом, а не регистрацией. Пароль не задаётся:
        // запись нужна как локальная заглушка, вход выполняет сервер.
        const val FIRST_ADMIN_EMAIL = "admin@ulstu.ru"
    }
}
