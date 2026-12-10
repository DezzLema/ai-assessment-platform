package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface AttemptDao {
    @Insert
    suspend fun insertAttempt(attempt: AttemptEntity): Long

    @Query("SELECT * FROM attempts WHERE id = :id LIMIT 1")
    suspend fun attemptById(id: Long): AttemptEntity?

    /** Поиск попытки по UUID сервера (идемпотентность повторной отправки). */
    @Query("SELECT * FROM attempts WHERE externalId = :externalId AND externalId != '' LIMIT 1")
    suspend fun attemptByExternalId(externalId: String): AttemptEntity?

    /** Попытки, которые ещё не подтверждены сервером. */
    @Query("SELECT * FROM attempts WHERE syncedAt IS NULL ORDER BY finishedAt ASC")
    suspend fun pendingSyncAttempts(): List<AttemptEntity>

    /**
     * Попытки, по которым сервер ещё не подтвердил проверку. Нужны для фонового
     * обновления из `GET /api/mobile/attempts/{id}`: сервер мог всё оценить,
     * пока клиент ждал ответ или был закрыт.
     */
    @Query(
        "SELECT * FROM attempts WHERE needsReview = 1 AND externalId != '' " +
            "ORDER BY finishedAt DESC LIMIT :limit"
    )
    suspend fun attemptsNeedingReview(limit: Int): List<AttemptEntity>

    @Query("UPDATE attempts SET syncedAt = :syncedAt WHERE id = :id")
    suspend fun markSynced(id: Long, syncedAt: Long)

    @Query("UPDATE attempts SET externalId = :externalId WHERE id = :id")
    suspend fun setExternalId(id: Long, externalId: String)

    /**
     * Сохраняет авторитетный результат сервера: процент, оценку и баллы.
     * [score] в локальной шкале — округлённый процент, чтобы статистика не расходилась.
     */
    @Query(
        "UPDATE attempts SET score = :score, percent = :percent, gradeCode = :gradeCode, " +
            "earnedPoints = :earnedPoints, maxPoints = :maxPoints, needsReview = :needsReview, " +
            "syncedAt = :syncedAt, resultJson = :resultJson WHERE id = :id"
    )
    suspend fun applyServerGrading(
        id: Long,
        score: Int,
        percent: Double?,
        gradeCode: String?,
        earnedPoints: Double?,
        maxPoints: Double?,
        needsReview: Boolean,
        syncedAt: Long?,
        resultJson: String
    )

    /** Попытка проверена локально, но сервер её ещё не подтвердил. */
    @Query("UPDATE attempts SET needsReview = 1, syncedAt = NULL WHERE id = :id")
    suspend fun markNeedsReview(id: Long)

    @Query("SELECT COUNT(*) FROM attempts WHERE userId = :userId")
    suspend fun getAttemptsCount(userId: Int): Int

    @Query("SELECT COUNT(*) FROM attempts WHERE userId = :userId AND disciplineId = :disciplineId")
    suspend fun getAttemptsCountForSubject(userId: Int, disciplineId: Int): Int

    @Query("SELECT COUNT(DISTINCT disciplineId) FROM attempts WHERE userId = :userId AND score >= :passScore")
    suspend fun getPassedDisciplinesCount(userId: Int, passScore: Int): Int

    @Query("SELECT AVG(score) FROM attempts WHERE userId = :userId")
    suspend fun getAverageScore(userId: Int): Double?

    @Query("SELECT MAX(score) FROM attempts WHERE userId = :userId AND disciplineId = :disciplineId")
    suspend fun getBestScore(userId: Int, disciplineId: Int): Int?

    @Query("SELECT * FROM attempts WHERE userId = :userId ORDER BY finishedAt DESC")
    suspend fun getAttemptsForUser(userId: Int): List<AttemptEntity>

    @Query("SELECT * FROM attempts ORDER BY finishedAt DESC")
    suspend fun getAllAttempts(): List<AttemptEntity>

    @Query(
        """
        SELECT a.id AS id,
               a.userId AS userId,
               a.disciplineId AS disciplineId,
               a.score AS score,
               a.questionsTotal AS questionsTotal,
               a.questionsAnswered AS questionsAnswered,
               a.startedAt AS startedAt,
               a.finishedAt AS finishedAt,
               u.fullName AS userName,
               u.email AS userEmail,
               u.direction AS userDirection,
               s.title AS subjectTitle,
               a.needsReview AS needsReview
        FROM attempts a
        LEFT JOIN users u ON u.id = a.userId
        LEFT JOIN subjects s ON s.id = a.disciplineId
        ORDER BY a.finishedAt DESC
        """
    )
    suspend fun getAttemptResults(): List<AttemptResult>
}
