package ru.ritg.assessmentritg.data.bootstrap

import ru.ritg.assessmentritg.data.local.AccessDao
import ru.ritg.assessmentritg.data.local.AppSettingEntity
import ru.ritg.assessmentritg.data.local.AttemptDao
import ru.ritg.assessmentritg.data.local.DirectionDao
import ru.ritg.assessmentritg.data.local.DirectionEntity
import ru.ritg.assessmentritg.data.local.GradeScaleDao
import ru.ritg.assessmentritg.data.local.GradeScaleEntity
import ru.ritg.assessmentritg.data.local.GradeScaleItemEntity
import ru.ritg.assessmentritg.data.local.LegalDocumentEntity
import ru.ritg.assessmentritg.data.local.LegalDocumentType
import ru.ritg.assessmentritg.data.local.SettingsDao
import ru.ritg.assessmentritg.data.local.SubjectDao
import ru.ritg.assessmentritg.data.local.UserDao
import ru.ritg.assessmentritg.data.local.UserEntity
import ru.ritg.assessmentritg.data.local.UserRole
import ru.ritg.assessmentritg.data.local.nowMillis
import ru.ritg.assessmentritg.data.auth.PasswordHasher
import ru.ritg.assessmentritg.data.model.DirectionsCatalog
import java.util.UUID

/**
 * Наполнение БД при первом запуске.
 * Все шаги идемпотентны: уже существующие данные не перезаписываются.
 */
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

    // Заполняет все справочники и настройки; можно вызывать повторно.
    suspend fun ensureSeeded() {
        val scale = ensureGradeScale()
        subjectDao.backfillGradeScale(scale.id, nowMillis())
        attemptDao.backfillGradeScale(scale.id, nowMillis())
        ensureDirections()
        ensureSettings(scale)
        ensureLegalDocuments()
        ensureFirstAdmin()
    }

    // Справочник направлений, если он пуст.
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

    // Пятибалльная шкала по умолчанию, создаётся при отсутствии.
    private suspend fun ensureGradeScale(): GradeScaleEntity {
        gradeScaleDao.byCode(SCALE_CODE)?.let { existing ->
            if (gradeScaleDao.countItems(existing.id) == 0) {
                gradeScaleDao.insertItems(itemsFor(existing.id))
            }
            return existing
        }

        val scale = GradeScaleEntity(
            code = SCALE_CODE,
            title = "Пятибалльная шкала РИТГ",
            isDefault = true
        )
        gradeScaleDao.insertScale(scale)
        gradeScaleDao.insertItems(itemsFor(scale.id))
        return scale
    }

    // Оценки шкалы и их проценты.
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

    // Настройки бренда, подписей ролей и проверки по умолчанию.
    private suspend fun ensureSettings(scale: GradeScaleEntity) {
        val defaults = listOf(
            "brand.code" to """ "ritg" """,
            "brand.name" to """ "РИТГ" """,
            "brand.primary_color" to """ "#1495E0" """,
            "roles.student_label" to """ "Сотрудник" """,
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

    // Документы, которые принимает пользователь при регистрации.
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

    // Первый администратор, создаётся только на пустой базе.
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
                fullName = "Администратор РИТГ",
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
        const val SCALE_CODE = "ritg_5point"

        /**
         * Локальная заглушка администратора: реальный вход выполняет сервер.
         * Пароль не задаётся, поэтому офлайн войти под этой записью нельзя.
         */
        const val FIRST_ADMIN_EMAIL = "admin@ritg.ru"
    }
}

