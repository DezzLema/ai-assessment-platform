package ru.ritg.assessmentritg.data.local.migration

import android.content.Context
import android.database.Cursor
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteStatement
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ru.ritg.assessmentritg.data.auth.PasswordHasher
import ru.ritg.assessmentritg.data.local.AttemptStatus
import ru.ritg.assessmentritg.data.local.AnswerStatus
import ru.ritg.assessmentritg.data.local.EvaluationStatus
import ru.ritg.assessmentritg.data.local.EvaluationType
import ru.ritg.assessmentritg.data.local.MaterialStatus
import ru.ritg.assessmentritg.data.local.PointStatus
import ru.ritg.assessmentritg.data.local.UserRole
import ru.ritg.assessmentritg.data.local.UserStatus
import ru.ritg.assessmentritg.data.local.newId
import ru.ritg.assessmentritg.data.local.nowMillis
import ru.ritg.assessmentritg.data.model.AttemptSnapshotCodec
import ru.ritg.assessmentritg.data.model.DirectionsCatalog
import ru.ritg.assessmentritg.data.model.SnapshotPoint
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

// Миграция 9 → 10: переход с таблиц прототипа на каноническую схему.
// Старые таблицы переименовываются, создаётся новая схема, данные переносятся, старое удаляется.
class Migration9To10(
    private val context: Context
) : Migration(9, 10) {

    private val passwordHasher = PasswordHasher()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val now = nowMillis()

    // Переносит данные в новую схему и убирает старые таблицы.
    override fun migrate(db: SupportSQLiteDatabase) {
        renameLegacyTables(db)
        SchemaV10.statements.forEach(db::execSQL)

        if (db.tableExists(LEGACY_USERS)) {
            val directionIds = copyDirections(db)
            val userIds = copyUsers(db, directionIds)
            val subjectIds = copySubjects(db)
            val assessmentIds = copyAssessments(db, subjectIds)
            val questionIds = copyQuestions(db, subjectIds)
            copyMaterials(db, subjectIds)
            val attemptIds = copyAttempts(db, userIds, assessmentIds)
            copyAnswerReviews(db, attemptIds, questionIds)
            copyDialogLogs(db, attemptIds, questionIds, userIds, assessmentIds)
        }

        dropLegacyTables(db)
    }

    // Схема

    // Переименовывает старые таблицы с префиксом.
    private fun renameLegacyTables(db: SupportSQLiteDatabase) {
        listOf(
            "users",
            "subjects",
            "questions",
            "attempts",
            "materials",
            "dialog_logs",
            "answer_reviews"
        ).forEach { table ->
            if (db.tableExists(table)) {
                db.execSQL("ALTER TABLE `$table` RENAME TO `$LEGACY_PREFIX$table`")
            }
        }
    }

    // Удаляет переименованные старые таблицы.
    private fun dropLegacyTables(db: SupportSQLiteDatabase) {
        listOf(
            "answer_reviews",
            "dialog_logs",
            "materials",
            "attempts",
            "questions",
            "subjects",
            "users"
        ).forEach { table ->
            db.execSQL("DROP TABLE IF EXISTS `$LEGACY_PREFIX$table`")
        }
    }

    // Направления и пользователи

    // Переносит направления и возвращает соответствие старых id новым.
    private fun copyDirections(db: SupportSQLiteDatabase): Map<String, String> {
        val legacyTitles = db.queryRows("SELECT DISTINCT `direction` FROM `$LEGACY_USERS`")
            .mapNotNull { cursor -> cursor.string("direction")?.trim() }
            .filter { it.isNotEmpty() }

        val titles = (DirectionsCatalog.vt.map { it.title } + legacyTitles).distinct()
        val ids = mutableMapOf<String, String>()

        titles.forEachIndexed { index, title ->
            val existing = db.scalar("SELECT `id` FROM `directions` WHERE `title` = ?", title)
            ids[title] = existing ?: newId().also { id ->
                val code = DirectionsCatalog.vt.getOrNull(index)?.code ?: "legacy-${index + 1}"
                db.insert(
                    "INSERT OR IGNORE INTO `directions` " +
                        "(`id`, `code`, `title`, `sortOrder`, `isActive`, `createdAt`, `updatedAt`) " +
                        "VALUES (?, ?, ?, ?, 1, ?, ?)",
                    listOf(id, code, title, index, now, now)
                )
            }
        }
        return ids
    }

    // Переносит пользователей, пароли перехешируются.
    private fun copyUsers(
        db: SupportSQLiteDatabase,
        directionIds: Map<String, String>
    ): Map<Int, String> {
        val ids = mutableMapOf<Int, String>()

        db.queryRows("SELECT * FROM `$LEGACY_USERS` ORDER BY `id`").forEach { cursor ->
            val legacyId = cursor.int("id") ?: return@forEach
            val email = cursor.string("email").orEmpty().trim().lowercase()
            if (email.isEmpty()) return@forEach

            // Уникальность email: дубликат из старой базы привязываем к уже созданному.
            val existingId = db.scalar("SELECT `id` FROM `users` WHERE `email` = ?", email)
            if (existingId != null) {
                ids[legacyId] = existingId
                return@forEach
            }

            val plainPassword = cursor.string("password").orEmpty()
            val password = if (plainPassword.isBlank()) newId() else plainPassword
            val directionTitle = cursor.string("direction")?.trim().orEmpty()
            val id = newId()
            db.insert(
                "INSERT INTO `users` (" +
                    "`id`, `email`, `emailVerifiedAt`, `passwordHash`, `fullName`, `role`, `status`, " +
                    "`directionId`, `isProtected`, `locale`, `lastLoginAt`, `failedLoginAttempts`, " +
                    "`createdAt`, `updatedAt`" +
                    ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0, 'ru', NULL, 0, ?, ?)",
                listOf(
                    id,
                    email,
                    now,
                    passwordHasher.hash(password),
                    cursor.string("fullName").orEmpty().ifBlank { "Пользователь" },
                    UserRole.fromLegacy(cursor.string("role").orEmpty()).wire,
                    UserStatus.ACTIVE.wire,
                    directionIds[directionTitle],
                    now,
                    now
                )
            )
            ids[legacyId] = id
        }
        return ids
    }

    // Предметы, тесты, вопросы

    // Переносит предметы, возвращает соответствие id.
    private fun copySubjects(db: SupportSQLiteDatabase): Map<Int, String> {
        val ids = mutableMapOf<Int, String>()
        db.queryRows("SELECT * FROM `$LEGACY_SUBJECTS` ORDER BY `id`").forEach { cursor ->
            val legacyId = cursor.int("id") ?: return@forEach
            val id = newId()
            db.insert(
                "INSERT INTO `subjects` " +
                    "(`id`, `title`, `description`, `isActive`, `createdAt`, `updatedAt`) " +
                    "VALUES (?, ?, ?, 1, ?, ?)",
                listOf(
                    id,
                    cursor.string("title").orEmpty().ifBlank { "Предмет" },
                    cursor.string("description").orEmpty().ifBlank { null },
                    now,
                    now
                )
            )
            ids[legacyId] = id
        }
        return ids
    }

    // Переносит тесты: дедлайн, время и число вопросов.
    private fun copyAssessments(
        db: SupportSQLiteDatabase,
        subjectIds: Map<Int, String>
    ): Map<Int, String> {
        val ids = mutableMapOf<Int, String>()
        db.queryRows("SELECT * FROM `$LEGACY_SUBJECTS` ORDER BY `id`").forEach { cursor ->
            val legacyId = cursor.int("id") ?: return@forEach
            val subjectId = subjectIds[legacyId] ?: return@forEach
            val id = newId()
            db.insert(
                "INSERT INTO `assessments` (" +
                    "`id`, `subjectId`, `title`, `description`, `type`, `status`, `questionsCount`, " +
                    "`durationMinutes`, `availableUntil`, `timezone`, `passingScore`, " +
                    "`shuffleQuestions`, `showResultsImmediately`, `publishedAt`, `createdAt`, `updatedAt`" +
                    ") VALUES (?, ?, ?, ?, 'test', 'published', ?, ?, ?, 'Europe/Samara', 60.0, 1, 1, ?, ?, ?)",
                listOf(
                    id,
                    subjectId,
                    cursor.string("title").orEmpty().ifBlank { "Тест" },
                    cursor.string("description").orEmpty().ifBlank { null },
                    cursor.int("questionsCount")?.coerceAtLeast(1) ?: 10,
                    cursor.int("timeLimitMinutes")?.coerceAtLeast(1) ?: 20,
                    legacyDeadlineToMillis(cursor.string("deadline")),
                    now,
                    now,
                    now
                )
            )
            ids[legacyId] = id
        }
        return ids
    }

    // Переносит вопросы и их ключевые пункты.
    private fun copyQuestions(
        db: SupportSQLiteDatabase,
        subjectIds: Map<Int, String>
    ): Map<Int, String> {
        val ids = mutableMapOf<Int, String>()

        db.queryRows("SELECT * FROM `$LEGACY_QUESTIONS` ORDER BY `id`").forEach { cursor ->
            val legacyId = cursor.int("id") ?: return@forEach
            val subjectLegacyId = cursor.int("subjectId") ?: return@forEach
            val subjectId = subjectIds[subjectLegacyId] ?: return@forEach

            val id = newId()
            val pointsJson = cursor.string("pointsJson").orEmpty()
            val points = decodePoints(pointsJson)

            db.insert(
                "INSERT INTO `questions` (" +
                    "`id`, `subjectId`, `text`, `type`, `maxScore`, `isGenerated`, `status`, `version`, " +
                    "`createdAt`, `updatedAt`" +
                    ") VALUES (?, ?, ?, 'open', ?, ?, 'active', 1, ?, ?)",
                listOf(
                    id,
                    subjectId,
                    cursor.string("text").orEmpty(),
                    (cursor.int("maxScore") ?: 1).toDouble().coerceAtLeast(1.0),
                    cursor.int("isGenerated") ?: 0,
                    now,
                    now
                )
            )

            points.forEachIndexed { index, point ->
                db.insert(
                    "INSERT INTO `question_points` " +
                        "(`id`, `questionId`, `position`, `text`, `quote`, `weight`, `createdAt`, `updatedAt`) " +
                        "VALUES (?, ?, ?, ?, ?, 1.0, ?, ?)",
                    listOf(
                        newId(),
                        id,
                        index + 1,
                        point.text.ifBlank { "Пункт ${index + 1}" },
                        point.quote.ifBlank { null },
                        now,
                        now
                    )
                )
            }

            ids[legacyId] = id
        }
        return ids
    }

    // Переносит материалы, файлы остаются на месте.
    private fun copyMaterials(
        db: SupportSQLiteDatabase,
        subjectIds: Map<Int, String>
    ) {
        db.queryRows("SELECT * FROM `$LEGACY_MATERIALS` ORDER BY `id`").forEach { cursor ->
            val subjectLegacyId = cursor.int("subjectId") ?: return@forEach
            val subjectId = subjectIds[subjectLegacyId] ?: return@forEach
            val storedFileName = cursor.string("storedFileName").orEmpty()
            if (storedFileName.isBlank()) return@forEach

            // Файл остаётся на месте: ключ повторяет старый путь, ничего не перемещаем.
            val storageKey = "materials/$subjectLegacyId/$storedFileName"
            val addedAt = cursor.long("addedAt") ?: now

            db.insert(
                "INSERT OR IGNORE INTO `materials` (" +
                    "`id`, `subjectId`, `originalName`, `storageDisk`, `storageKey`, `mimeType`, " +
                    "`sizeBytes`, `checksumSha256`, `version`, `status`, `createdAt`, `updatedAt`" +
                    ") VALUES (?, ?, ?, 'local', ?, ?, ?, ?, 1, ?, ?, ?)",
                listOf(
                    newId(),
                    subjectId,
                    cursor.string("originalName").orEmpty().ifBlank { storedFileName },
                    storageKey,
                    cursor.string("mimeType").orEmpty().ifBlank { "application/octet-stream" },
                    (cursor.long("sizeBytes") ?: 0L).coerceAtLeast(0L),
                    checksumOf(storageKey, storedFileName),
                    MaterialStatus.READY.wire,
                    addedAt,
                    addedAt
                )
            )
        }
    }

    // Попытки

    // Переносит попытки со шкалой, процентом и оценкой.
    private fun copyAttempts(
        db: SupportSQLiteDatabase,
        userIds: Map<Int, String>,
        assessmentIds: Map<Int, String>
    ): Map<Long, String> {
        val ids = mutableMapOf<Long, String>()
        val attemptNumbers = mutableMapOf<Pair<String, String>, Int>()

        db.queryRows("SELECT * FROM `$LEGACY_ATTEMPTS` ORDER BY `id`").forEach { cursor ->
            val legacyId = cursor.long("id") ?: return@forEach
            val userId = userIds[cursor.int("userId") ?: return@forEach] ?: return@forEach
            val assessmentId = assessmentIds[cursor.int("disciplineId") ?: return@forEach]
                ?: return@forEach

            val key = assessmentId to userId
            val nextNumber = (attemptNumbers[key] ?: 0) + 1
            attemptNumbers[key] = nextNumber

            val score = (cursor.int("score") ?: 0).coerceIn(0, 100)
            val questionsTotal = cursor.int("questionsTotal")?.coerceAtLeast(0) ?: 0
            val startedAt = cursor.long("startedAt") ?: now
            val finishedAt = cursor.long("finishedAt") ?: startedAt
            val maxPoints = questionsTotal.coerceAtLeast(1).toDouble()
            val earnedPoints = score / 100.0 * maxPoints

            val id = newId()
            db.insert(
                "INSERT INTO `attempts` (" +
                    "`id`, `assessmentId`, `userId`, `attemptNumber`, `status`, `startedAt`, " +
                    "`expiresAt`, `submittedAt`, `finishedAt`, `durationSeconds`, `earnedPoints`, " +
                    "`maxPoints`, `percent`, `gradeCode`, `needsReview`, `createdAt`, `updatedAt`" +
                    ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, ?, ?)",
                listOf(
                    id,
                    assessmentId,
                    userId,
                    nextNumber,
                    AttemptStatus.GRADED.wire,
                    startedAt,
                    finishedAt,
                    finishedAt,
                    finishedAt,
                    ((finishedAt - startedAt) / 1000L).toInt().coerceAtLeast(0),
                    earnedPoints,
                    maxPoints,
                    score.toDouble(),
                    legacyGradeCode(score),
                    startedAt,
                    finishedAt
                )
            )

            db.insert(
                "INSERT INTO `attempt_events` " +
                    "(`id`, `attemptId`, `userId`, `type`, `payload`, `createdAt`) " +
                    "VALUES (?, ?, ?, 'graded', ?, ?)",
                listOf(
                    newId(),
                    id,
                    userId,
                    """{"source":"migration","percent":$score}""",
                    finishedAt
                )
            )

            ids[legacyId] = id
        }
        return ids
    }

    // Разбор ответов

    // Переносит старые разборы ответов в вопросы, ответы и оценки.
    private fun copyAnswerReviews(
        db: SupportSQLiteDatabase,
        attemptIds: Map<Long, String>,
        questionIds: Map<Int, String>
    ) {
        if (!db.tableExists(LEGACY_ANSWER_REVIEWS)) return

        val rows = db.queryRows("SELECT * FROM `$LEGACY_ANSWER_REVIEWS` ORDER BY `attemptId`, `id`")
        val byAttempt = rows.groupBy { it.long("attemptId") ?: -1L }

        byAttempt.forEach { (legacyAttemptId, reviewRows) ->
            val attemptId = attemptIds[legacyAttemptId] ?: return@forEach
            val attempt = db.queryAttemptMeta(attemptId) ?: return@forEach

            // Один вопрос — один ответ в попытке; при дубликатах оставляем последний.
            val uniqueByQuestion = LinkedHashMap<String, CursorFacade>()
            reviewRows.forEach { cursor ->
                val key = cursor.string("questionId").orEmpty() +
                    "|" + cursor.string("questionText").orEmpty()
                uniqueByQuestion[key] = cursor
            }

            var position = 0
            uniqueByQuestion.values.forEach { cursor ->
                position += 1
                val legacyQuestionId = cursor.string("questionId")?.toIntOrNull()
                val questionId = legacyQuestionId?.let { questionIds[it] }
                val maxScore = (cursor.int("maxScore") ?: 1).toDouble().coerceAtLeast(1.0)
                val score = (cursor.double("score") ?: 0.0).coerceIn(0.0, maxScore)
                val answerText = cursor.string("userAnswer").orEmpty()
                val createdAt = cursor.long("createdAt") ?: now
                val pointSnapshots = snapshotFor(db, questionId)
                val attemptQuestionId = newId()

                db.insert(
                    "INSERT INTO `attempt_questions` (" +
                        "`id`, `attemptId`, `questionId`, `position`, `questionTextSnapshot`, " +
                        "`questionTypeSnapshot`, `maxScoreSnapshot`, `pointsSnapshot`, " +
                        "`visitCount`, `createdAt`, `updatedAt`" +
                        ") VALUES (?, ?, ?, ?, ?, 'open', ?, ?, 0, ?, ?)",
                    listOf(
                        attemptQuestionId,
                        attemptId,
                        questionId,
                        position,
                        cursor.string("questionText").orEmpty(),
                        maxScore,
                        AttemptSnapshotCodec.encode(pointSnapshots),
                        createdAt,
                        createdAt
                    )
                )

                val attemptAnswerId = newId()
                db.insert(
                    "INSERT INTO `attempt_answers` (" +
                        "`id`, `attemptId`, `attemptQuestionId`, `questionId`, `answerText`, " +
                        "`answerFormat`, `status`, `answeredAt`, `revision`, `createdAt`, `updatedAt`" +
                        ") VALUES (?, ?, ?, ?, ?, 'text', ?, ?, 1, ?, ?)",
                    listOf(
                        attemptAnswerId,
                        attemptId,
                        attemptQuestionId,
                        questionId,
                        answerText.ifBlank { null },
                        if (answerText.isBlank()) AnswerStatus.NOT_ANSWERED.wire else AnswerStatus.SUBMITTED.wire,
                        createdAt,
                        createdAt,
                        createdAt
                    )
                )

                val evaluationId = newId()
                db.insert(
                    "INSERT INTO `answer_evaluations` (" +
                        "`id`, `attemptId`, `attemptAnswerId`, `questionId`, `evaluatorType`, " +
                        "`status`, `score`, `maxScore`, `feedback`, `needsReview`, `isFinal`, " +
                        "`createdAt`, `updatedAt`" +
                        ") VALUES (?, ?, ?, ?, 'ai', ?, ?, ?, ?, 0, 1, ?, ?)",
                    listOf(
                        evaluationId,
                        attemptId,
                        attemptAnswerId,
                        questionId,
                        EvaluationStatus.COMPLETED.wire,
                        score,
                        maxScore,
                        cursor.string("feedback").orEmpty().ifBlank { null },
                        createdAt,
                        createdAt
                    )
                )

                val verdicts = decodeVerdicts(cursor.string("pointsJson").orEmpty())
                val byPosition = pointSnapshots.associateBy { it.position }
                verdicts.forEach { verdict ->
                    val snapshot = byPosition[verdict.id]
                    db.insert(
                        "INSERT OR IGNORE INTO `evaluation_points` (" +
                            "`id`, `evaluationId`, `position`, `pointTextSnapshot`, `status`, " +
                            "`weight`, `evidence`, `createdAt`" +
                            ") VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                        listOf(
                            newId(),
                            evaluationId,
                            verdict.id,
                            snapshot?.text?.ifBlank { null } ?: "Ключевой пункт ${verdict.id}",
                            PointStatus.fromWire(verdict.status).wire,
                            snapshot?.weight ?: 1.0,
                            verdict.evidence.ifBlank { null },
                            createdAt
                        )
                    )
                }

                db.insert(
                    "INSERT INTO `attempt_events` " +
                        "(`id`, `attemptId`, `userId`, `type`, `questionId`, `createdAt`) " +
                        "VALUES (?, ?, ?, 'answer_saved', ?, ?)",
                    listOf(newId(), attemptId, attempt.userId, questionId, createdAt)
                )
            }
        }
    }

    // Диалог

    // Переносит лог диалога в dialog_messages.
    private fun copyDialogLogs(
        db: SupportSQLiteDatabase,
        attemptIds: Map<Long, String>,
        questionIds: Map<Int, String>,
        userIds: Map<Int, String>,
        assessmentIds: Map<Int, String>
    ) {
        if (!db.tableExists(LEGACY_DIALOG_LOGS)) return

        // «Пользователь + тест» → попытка: старый лог не хранил номер попытки.
        val attemptByUserAssessment = mutableMapOf<Pair<String, String>, String>()
        attemptIds.values.forEach { attemptId ->
            val meta = db.queryAttemptMeta(attemptId) ?: return@forEach
            attemptByUserAssessment[meta.userId to meta.assessmentId] = attemptId
        }

        val sequences = mutableMapOf<String, Int>()
        db.queryRows("SELECT * FROM `$LEGACY_DIALOG_LOGS` ORDER BY `timestamp`").forEach { cursor ->
            val legacyUserId = cursor.int("userId") ?: return@forEach
            val userId = userIds[legacyUserId] ?: return@forEach
            val legacySubjectId = cursor.string("disciplineId")?.toIntOrNull() ?: return@forEach
            val assessmentId = assessmentIds[legacySubjectId] ?: return@forEach
            val attemptId = attemptByUserAssessment[userId to assessmentId] ?: return@forEach

            val sequence = (sequences[attemptId] ?: 0) + 1
            sequences[attemptId] = sequence

            val legacyQuestionId = cursor.string("questionId")?.toIntOrNull()
            val questionId = legacyQuestionId?.let { questionIds[it] }
            val timestamp = cursor.long("timestamp") ?: now
            val questionText = cursor.string("questionText").orEmpty()
            val answer = cursor.string("userAnswer").orEmpty()

            db.insert(
                "INSERT INTO `dialog_messages` (" +
                    "`id`, `attemptId`, `userId`, `questionId`, `sequence`, `role`, `messageType`, " +
                    "`content`, `contentFormat`, `createdAt`" +
                    ") VALUES (?, ?, ?, ?, ?, 'assistant', 'question', ?, 'text', ?)",
                listOf(
                    newId(),
                    attemptId,
                    userId,
                    questionId,
                    sequence * 2 - 1,
                    questionText,
                    timestamp
                )
            )
            db.insert(
                "INSERT INTO `dialog_messages` (" +
                    "`id`, `attemptId`, `userId`, `questionId`, `sequence`, `role`, `messageType`, " +
                    "`content`, `contentFormat`, `createdAt`" +
                    ") VALUES (?, ?, ?, ?, ?, 'user', 'answer', ?, 'text', ?)",
                listOf(
                    newId(),
                    attemptId,
                    userId,
                    questionId,
                    sequence * 2,
                    answer,
                    timestamp
                )
            )
        }
    }

    // Вспомогательные функции

    // Данные попытки для снимка ответа.
    private fun SupportSQLiteDatabase.queryAttemptMeta(attemptId: String): AttemptMeta? {
        query(
            "SELECT `userId`, `assessmentId` FROM `attempts` WHERE `id` = ?",
            arrayOf(attemptId)
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return AttemptMeta(
                userId = cursor.getString(0).orEmpty(),
                assessmentId = cursor.getString(1).orEmpty()
            )
        }
    }

    private data class AttemptMeta(val userId: String, val assessmentId: String)

    // Снимок ключевых пунктов вопроса.
    private fun snapshotFor(
        db: SupportSQLiteDatabase,
        questionId: String?
    ): List<SnapshotPoint> {
        if (questionId == null) return emptyList()
        return db.queryRows(
            "SELECT `position`, `text`, `quote`, `weight` FROM `question_points` " +
                "WHERE `questionId` = ? ORDER BY `position`",
            questionId
        ).map { cursor ->
            SnapshotPoint(
                position = cursor.int("position") ?: 1,
                text = cursor.string("text").orEmpty(),
                quote = cursor.string("quote").orEmpty(),
                weight = cursor.double("weight") ?: 1.0
            )
        }
    }

    // Разбирает старый дедлайн из текста.
    private fun legacyDeadlineToMillis(text: String?): Long? {
        if (text.isNullOrBlank()) return null
        return runCatching {
            val format = SimpleDateFormat("dd.MM.yyyy", Locale.US).apply { isLenient = false }
            val date = format.parse(text.trim()) ?: return null
            Calendar.getInstance().apply {
                time = date
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }.timeInMillis
        }.getOrNull()
    }

    // Оценка по проценту.
    private fun legacyGradeCode(percent: Int): String = when {
        percent >= 85 -> "5"
        percent >= 70 -> "4"
        percent >= 60 -> "3"
        else -> "2"
    }

    // Контрольная сумма для старых файлов.
    private fun checksumOf(storageKey: String, seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val file = File(context.filesDir, storageKey)
        if (file.isFile && file.length() > 0) {
            file.inputStream().use { input ->
                val buffer = ByteArray(8 * 1024)
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
        } else {
            digest.update("$storageKey:$seed".toByteArray())
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    // Разбирает старый JSON с пунктами вопроса.
    private fun decodePoints(raw: String): List<LegacyPoint> {
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<LegacyPoint>>(raw) }
            .getOrDefault(emptyList())
    }

    // Разбирает старый JSON с вердиктами по пунктам.
    private fun decodeVerdicts(raw: String): List<LegacyPoint> {
        if (raw.isBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<LegacyPoint>>(raw) }
            .getOrDefault(emptyList())
    }

    @Serializable
    private data class LegacyPoint(
        val id: Int = 0,
        val text: String = "",
        val quote: String = "",
        val status: String = "none",
        val evidence: String = ""
    )

    // Примитивы SQLite

    // Есть ли такая таблица.
    private fun SupportSQLiteDatabase.tableExists(name: String): Boolean =
        query(
            "SELECT `name` FROM `sqlite_master` WHERE `type` = 'table' AND `name` = ?",
            arrayOf(name)
        ).use { cursor -> cursor.moveToFirst() }

    // Читает строки запроса.
    private fun SupportSQLiteDatabase.queryRows(
        sql: String,
        vararg args: Any?
    ): List<CursorFacade> {
        val rows = mutableListOf<CursorFacade>()
        query(sql, args).use { cursor ->
            while (cursor.moveToNext()) {
                rows += CursorFacade(cursor)
            }
        }
        return rows
    }

    // Первое значение запроса строкой.
    private fun SupportSQLiteDatabase.scalar(sql: String, vararg args: Any?): String? =
        query(sql, args).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getString(0) else null
        }

    // Выполняет вставку с привязкой аргументов.
    private fun SupportSQLiteDatabase.insert(sql: String, args: List<Any?>) {
        val statement = compileStatement(sql)
        try {
            args.forEachIndexed { index, value -> statement.bind(index + 1, value) }
            statement.executeInsert()
        } finally {
            statement.close()
        }
    }

    // Привязывает значение по индексу.
    private fun SupportSQLiteStatement.bind(index: Int, value: Any?) {
        when (value) {
            null -> bindNull(index)
            is String -> bindString(index, value)
            is Int -> bindLong(index, value.toLong())
            is Long -> bindLong(index, value)
            is Double -> bindDouble(index, value)
            is Boolean -> bindLong(index, if (value) 1 else 0)
            else -> bindString(index, value.toString())
        }
    }

    /** Курсор, живущий после закрытия: значения читаются сразу, а не лениво. */
    private class CursorFacade(cursor: Cursor) {
        private val values = mutableMapOf<String, Any?>()

        init {
            cursor.columnNames.forEachIndexed { index, name ->
                values[name] = when (cursor.getType(index)) {
                    Cursor.FIELD_TYPE_NULL -> null
                    Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)
                    Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index)
                    Cursor.FIELD_TYPE_STRING -> cursor.getString(index)
                    else -> cursor.getString(index)
                }
            }
        }

        fun string(name: String): String? = values[name] as? String

        fun int(name: String): Int? = (values[name] as? Number)?.toInt()

        fun long(name: String): Long? = (values[name] as? Number)?.toLong()

        fun double(name: String): Double? = (values[name] as? Number)?.toDouble()
    }

    private companion object {
        const val LEGACY_PREFIX = "_legacy_"
        const val LEGACY_USERS = "${LEGACY_PREFIX}users"
        const val LEGACY_SUBJECTS = "${LEGACY_PREFIX}subjects"
        const val LEGACY_QUESTIONS = "${LEGACY_PREFIX}questions"
        const val LEGACY_ATTEMPTS = "${LEGACY_PREFIX}attempts"
        const val LEGACY_MATERIALS = "${LEGACY_PREFIX}materials"
        const val LEGACY_DIALOG_LOGS = "${LEGACY_PREFIX}dialog_logs"
        const val LEGACY_ANSWER_REVIEWS = "${LEGACY_PREFIX}answer_reviews"
    }
}
