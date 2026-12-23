package ru.ritg.assessmentritg

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import ru.ritg.assessmentritg.data.auth.PasswordHasher
import ru.ritg.assessmentritg.data.bootstrap.DatabaseSeeder
import ru.ritg.assessmentritg.data.local.AnswerStatus
import ru.ritg.assessmentritg.data.local.AppDatabase
import ru.ritg.assessmentritg.data.local.AttemptStatus
import ru.ritg.assessmentritg.data.local.MaterialStatus
import ru.ritg.assessmentritg.data.local.PointStatus
import ru.ritg.assessmentritg.data.local.UserRole
import ru.ritg.assessmentritg.data.local.migration.SchemaV10
import ru.ritg.assessmentritg.data.local.migration.MIGRATION_9_10
import ru.ritg.assessmentritg.data.local.migration.MIGRATION_10_11
import java.util.Calendar

/**
 * Проверка настоящей миграции 9 → 10 на устройстве:
 * создаём базу прототипа, наполняем её данными и открываем через Room с миграцией.
 *
 * Room при открытии сам валидирует схему, поэтому тест ловит и расхождения DDL,
 * и ошибки переноса данных (порядок вставок, внешние ключи, уникальные индексы).
 */
@RunWith(AndroidJUnit4::class)
class Migration9To10Test {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        context.deleteDatabase(DB_NAME)
        createLegacyDatabase()
        db = Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME)
            .addMigrations(MIGRATION_9_10(context), MIGRATION_10_11)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteDatabase(DB_NAME)
    }

    @Test
    fun migrationKeepsUsersSubjectsQuestionsAttemptsAndAnswers() = runBlocking {
        val users = db.userDao().listRows()
        assertEquals(2, users.size)

        val student = db.userDao().findByEmail("student@ulstu.ru")
        assertNotNull(student)
        assertEquals("Иванов Иван Иванович", student!!.fullName)
        assertEquals(UserRole.STUDENT, student.role)
        assertNotNull("Почта из старой базы считается подтверждённой", student.emailVerifiedAt)
        assertNotNull("Направление смаплено в справочник", student.directionId)
        assertTrue(
            "Пароль из старой базы перехеширован",
            PasswordHasher().verify("secret123", student.passwordHash)
        )

        val subjects = db.subjectDao().subjects()
        assertEquals(1, subjects.size)
        val assessment = db.subjectDao().primaryAssessmentForSubject(subjects.single().id)
        assertNotNull(assessment)
        assertEquals(2, assessment!!.questionsCount)
        assertEquals(20, assessment.durationMinutes)
        assertEquals("дедлайн 28.11.2026 сохраняется", endOfDay(2026, 11, 28), assessment.availableUntil)
        assertEquals(1, db.subjectDao().subjectCards().size)

        val questions = db.subjectDao().questionsForSubject(subjects.single().id)
        assertEquals(1, questions.size)
        val points = db.subjectDao().questionPoints(questions.single().id)
        assertEquals(1, points.size)
        assertEquals("Ключевой пункт", points.single().text)
        assertEquals("цитата из материала", points.single().quote)

        val attempts = db.attemptDao().attemptsForUser(student.id)
        assertEquals(1, attempts.size)
        val attempt = attempts.single()
        assertEquals(AttemptStatus.GRADED, attempt.status)
        assertEquals(80.0, attempt.percent!!, 0.001)
        assertEquals("4", attempt.gradeCode)
        assertEquals(1, attempt.attemptNumber)

        val answers = db.attemptDao().answers(attempt.id)
        assertEquals(1, answers.size)
        assertEquals(AnswerStatus.SUBMITTED, answers.single().status)
        assertEquals("Ответ студента", answers.single().answerText)

        val evaluation = db.evaluationDao().finalForAnswer(answers.single().id)
        assertNotNull(evaluation)
        assertEquals(0.5, evaluation!!.score!!, 0.001)
        val verdicts = db.evaluationDao().pointsForEvaluation(evaluation.id)
        assertEquals(1, verdicts.size)
        assertEquals(PointStatus.PARTIAL, verdicts.single().status)
        assertEquals("Ответ", verdicts.single().evidence)

        val dialog = db.dialogDao().forAttempt(attempt.id)
        assertEquals(2, dialog.size) // вопрос и ответ из старого лога
        assertEquals("Что такое регрессионное тестирование?", dialog[0].content)
        assertEquals("Ответ студента", dialog[1].content)

        val materials = db.materialDao().getForSubject(subjects.single().id)
        assertEquals(1, materials.size)
        assertEquals("materials/1/legacy-file.pdf", materials.single().storageKey)
        assertEquals(MaterialStatus.READY, materials.single().status)
        assertTrue(materials.single().checksumSha256.length == 64)

        val cards = db.subjectDao().subjectCards()
        assertEquals(1, cards.size)
        assertEquals(attempt.assessmentId, cards.single().assessmentId)
    }

    @Test
    fun migrationDropsLegacyTablesAndAcceptsRoomSchema() = runBlocking {
        // Любой запрос открывает базу и запускает миграцию; Room валидирует схему.
        db.userDao().countAll()

        val tables = mutableListOf<String>()
        db.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name LIKE '_legacy_%'"
        ).use { cursor ->
            while (cursor.moveToNext()) tables += cursor.getString(0)
        }
        assertTrue("Старые таблицы должны быть удалены: $tables", tables.isEmpty())

        val newTables = mutableListOf<String>()
        db.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"
        ).use { cursor ->
            while (cursor.moveToNext()) newTables += cursor.getString(0)
        }
        val expected = mutableSetOf("room_master_table")
        SchemaV10.statements.forEach { sql ->
            Regex("CREATE TABLE IF NOT EXISTS `([^`]+)`").find(sql)?.let { expected += it.groupValues[1] }
        }
        assertTrue(
            "Ожидались таблицы ${expected}, получены $newTables",
            newTables.containsAll(expected)
        )
    }

    @Test
    fun seedRunsOnceAndBackfillsGradeScale() = runBlocking {
        val seeder = DatabaseSeeder(
            directionDao = db.directionDao(),
            settingsDao = db.settingsDao(),
            gradeScaleDao = db.gradeScaleDao(),
            userDao = db.userDao(),
            accessDao = db.accessDao(),
            subjectDao = db.subjectDao(),
            attemptDao = db.attemptDao(),
            passwordHasher = PasswordHasher()
        )

        seeder.ensureSeeded()
        seeder.ensureSeeded()

        val scale = db.gradeScaleDao().defaultScale()
        assertNotNull(scale)
        assertEquals(4, db.gradeScaleDao().items(scale!!.id).size)
        assertEquals(4, db.directionDao().listActive().size)
        // Модели и промпты приходят с сервера: локальный сид их больше не создаёт.
        assertEquals(0, db.aiDao().activeModels().size)
        assertEquals(0, db.aiDao().templates().size)
        assertEquals("Повторный запуск не создаёт дубликатов", 2, db.userDao().countAll())

        val attempt = db.attemptDao().attemptsForUser(
            db.userDao().findByEmail("student@ulstu.ru")!!.id
        ).single()
        assertEquals(scale.id, attempt.gradeScaleId)

        val assessment = db.subjectDao().primaryAssessmentForSubject(
            db.subjectDao().subjects().single().id
        )
        assertEquals(scale.id, assessment!!.gradeScaleId)

        val settings = db.settingsDao().get("grading.default_scale_id")
        assertNotNull(settings)
        assertTrue(settings!!.value.contains(scale.id))
    }

    @Test
    fun freshInstallCreatesSchemaAndSeedsFirstAdmin() = runBlocking {
        context.deleteDatabase("fresh-install-test.db")
        val fresh = Room.databaseBuilder(context, AppDatabase::class.java, "fresh-install-test.db")
            .allowMainThreadQueries()
            .build()
        try {
            DatabaseSeeder(
                directionDao = fresh.directionDao(),
                settingsDao = fresh.settingsDao(),
                gradeScaleDao = fresh.gradeScaleDao(),
                userDao = fresh.userDao(),
                accessDao = fresh.accessDao(),
                subjectDao = fresh.subjectDao(),
                attemptDao = fresh.attemptDao(),
                passwordHasher = PasswordHasher()
            ).ensureSeeded()

            val tables = mutableListOf<String>()
            fresh.openHelper.readableDatabase.query(
                "SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"
            ).use { cursor ->
                while (cursor.moveToNext()) tables += cursor.getString(0)
            }
            assertEquals("32 таблицы + room_master_table + sqlite_sequence", 34, tables.size)

            val admin = fresh.userDao().findByEmail("admin@ulstu.ru")
            assertNotNull(admin)
            assertEquals(UserRole.ADMIN, admin!!.role)
            assertTrue(admin.isProtected)
            assertNotNull(admin.emailVerifiedAt)
            assertTrue(
                "Пароль первого администратора задан сидом в виде хэша",
                admin.passwordHash.isNotBlank() && !admin.passwordHash.contains("Vt#Admin2026")
            )

            assertEquals(4, fresh.directionDao().listActive().size)
            assertEquals(0, fresh.aiDao().activeModels().size)
            assertEquals(0, fresh.aiDao().templates().size)
            assertNotNull(fresh.gradeScaleDao().defaultScale())
            assertNotNull(fresh.settingsDao().get("brand.name"))
        } finally {
            fresh.close()
            context.deleteDatabase("fresh-install-test.db")
        }
    }

    private fun createLegacyDatabase() {
        val file = context.getDatabasePath(DB_NAME)
        file.parentFile?.mkdirs()
        val legacy = SQLiteDatabase.openOrCreateDatabase(file, null)
        try {
            LEGACY_DDL.forEach(legacy::execSQL)

            legacy.execSQL(
                "INSERT INTO users (id, fullName, email, password, role, direction) VALUES " +
                    "(1, 'Иванов Иван Иванович', 'Student@Ulstu.RU', 'secret123', 'STUDENT', " +
                    "'09.03.04 Программная инженерия'), " +
                    "(2, 'Петров Пётр Петрович', 'teacher@ulstu.ru', 'teach123', 'TEACHER', '')"
            )
            legacy.execSQL(
                "INSERT INTO subjects (id, title, description, deadline, timeLimitMinutes, questionsCount) " +
                    "VALUES (1, 'Тестирование ПО', 'Зачёт', '28.11.2026', 20, 2)"
            )
            legacy.execSQL(
                "INSERT INTO questions (id, subjectId, text, maxScore, isGenerated, pointsJson) VALUES " +
                    "(1, 1, 'Что такое регрессионное тестирование?', 1, 0, " +
                    "'[{\"id\":1,\"text\":\"Ключевой пункт\",\"quote\":\"цитата из материала\"}]')"
            )
            legacy.execSQL(
                "INSERT INTO attempts (id, userId, disciplineId, score, questionsTotal, questionsAnswered, " +
                    "startedAt, finishedAt) VALUES (1, 1, 1, 80, 1, 1, 1000, 61000)"
            )
            legacy.execSQL(
                "INSERT INTO materials (id, subjectId, originalName, mimeType, sizeBytes, storedFileName, addedAt) " +
                    "VALUES (1, 1, 'Конспект.pdf', 'application/pdf', 1024, 'legacy-file.pdf', 5000)"
            )
            legacy.execSQL(
                "INSERT INTO dialog_logs (id, userId, disciplineId, questionId, questionText, userAnswer, timestamp) " +
                    "VALUES (1, 1, '1', '1', 'Что такое регрессионное тестирование?', 'Ответ студента', 7000)"
            )
            legacy.execSQL(
                "INSERT INTO answer_reviews (id, attemptId, userId, subjectId, questionId, questionText, " +
                    "userAnswer, score, maxScore, feedback, pointsJson, createdAt) VALUES " +
                    "(1, 1, 1, 1, '1', 'Что такое регрессионное тестирование?', 'Ответ студента', 0.5, 1, " +
                    "'Частично верно', '[{\"id\":1,\"status\":\"partial\",\"evidence\":\"Ответ\"}]', 8000)"
            )

            legacy.version = 9
        } finally {
            legacy.close()
        }
    }

    private fun endOfDay(year: Int, month: Int, day: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, 23, 59, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis

    private companion object {
        const val DB_NAME = "migration-test.db"

        /** Схема версии 9, снятая с app/schemas/.../9.json. */
        val LEGACY_DDL = listOf(
            "CREATE TABLE IF NOT EXISTS `dialog_logs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`userId` INTEGER NOT NULL, `disciplineId` TEXT NOT NULL, `questionId` TEXT NOT NULL, " +
                "`questionText` TEXT NOT NULL, `userAnswer` TEXT NOT NULL, `timestamp` INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS `users` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`fullName` TEXT NOT NULL, `email` TEXT NOT NULL, `password` TEXT NOT NULL, " +
                "`role` TEXT NOT NULL, `direction` TEXT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS `subjects` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`title` TEXT NOT NULL, `description` TEXT NOT NULL, `deadline` TEXT NOT NULL, " +
                "`timeLimitMinutes` INTEGER NOT NULL, `questionsCount` INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS `questions` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`subjectId` INTEGER NOT NULL, `text` TEXT NOT NULL, `maxScore` INTEGER NOT NULL, " +
                "`isGenerated` INTEGER NOT NULL, `pointsJson` TEXT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS `attempts` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`userId` INTEGER NOT NULL, `disciplineId` INTEGER NOT NULL, `score` INTEGER NOT NULL, " +
                "`questionsTotal` INTEGER NOT NULL, `questionsAnswered` INTEGER NOT NULL, " +
                "`startedAt` INTEGER NOT NULL, `finishedAt` INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS `materials` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`subjectId` INTEGER NOT NULL, `originalName` TEXT NOT NULL, `mimeType` TEXT NOT NULL, " +
                "`sizeBytes` INTEGER NOT NULL, `storedFileName` TEXT NOT NULL, `addedAt` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_materials_subjectId` ON `materials` (`subjectId`)",
            "CREATE TABLE IF NOT EXISTS `answer_reviews` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`attemptId` INTEGER NOT NULL, `userId` INTEGER NOT NULL, `subjectId` INTEGER NOT NULL, " +
                "`questionId` TEXT NOT NULL, `questionText` TEXT NOT NULL, `userAnswer` TEXT NOT NULL, " +
                "`score` REAL NOT NULL, `maxScore` INTEGER NOT NULL, `feedback` TEXT NOT NULL, " +
                "`pointsJson` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
            "CREATE INDEX IF NOT EXISTS `index_answer_reviews_userId_subjectId` " +
                "ON `answer_reviews` (`userId`, `subjectId`)",
            "CREATE INDEX IF NOT EXISTS `index_answer_reviews_attemptId` ON `answer_reviews` (`attemptId`)"
        )
    }
}
