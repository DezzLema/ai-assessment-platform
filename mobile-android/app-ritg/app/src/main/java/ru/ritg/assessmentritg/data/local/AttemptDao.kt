package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update

/** Попытки, их вопросы, ответы и журнал действий. */
@Dao
interface AttemptDao {

    // Сохраняет новую попытку.
    @Insert
    suspend fun insertAttempt(attempt: AttemptEntity)

    // Обновляет попытку.
    @Update
    suspend fun updateAttempt(attempt: AttemptEntity)

    // Попытка по id.
    @Query("SELECT * FROM attempts WHERE id = :id LIMIT 1")
    suspend fun attemptById(id: String): AttemptEntity?

    // Последняя попытка пользователя по тесту.
    @Query(
        """
        SELECT * FROM attempts
        WHERE assessmentId = :assessmentId AND userId = :userId
        ORDER BY attemptNumber DESC
        LIMIT 1
        """
    )
    suspend fun latestAttempt(assessmentId: String, userId: String): AttemptEntity?

    // Все попытки пользователя по тесту, новые сверху.
    @Query(
        """
        SELECT * FROM attempts
        WHERE assessmentId = :assessmentId AND userId = :userId
        ORDER BY attemptNumber DESC
        """
    )
    suspend fun attemptsFor(assessmentId: String, userId: String): List<AttemptEntity>

    // Номер последней попытки.
    @Query("SELECT COALESCE(MAX(attemptNumber), 0) FROM attempts WHERE assessmentId = :assessmentId AND userId = :userId")
    suspend fun maxAttemptNumber(assessmentId: String, userId: String): Int

    // Сколько попыток у пользователя по тесту.
    @Query("SELECT COUNT(*) FROM attempts WHERE assessmentId = :assessmentId AND userId = :userId")
    suspend fun countAttempts(assessmentId: String, userId: String): Int

    // Незавершённая попытка пользователя.
    @Query(
        """
        SELECT * FROM attempts
        WHERE userId = :userId AND status = 'in_progress'
        ORDER BY startedAt DESC
        LIMIT 1
        """
    )
    suspend fun inProgressAttempt(userId: String): AttemptEntity?

    // Все попытки пользователя.
    @Query("SELECT * FROM attempts WHERE userId = :userId ORDER BY startedAt DESC")
    suspend fun attemptsForUser(userId: String): List<AttemptEntity>

    // Попытки с баллами, ещё не отправленные на сервер.
    @Query("SELECT * FROM attempts WHERE percent IS NOT NULL AND syncedAt IS NULL")
    suspend fun pendingSyncAttempts(): List<AttemptEntity>

    // Отмечает попытку отправленной на сервер.
    @Query("UPDATE attempts SET syncedAt = :at WHERE id = :id")
    suspend fun markSynced(id: String, at: Long)

    // Фиксирует вопросы попытки.
    @Insert
    suspend fun insertAttemptQuestions(questions: List<AttemptQuestionEntity>)

    // Вопросы попытки по порядку.
    @Query("SELECT * FROM attempt_questions WHERE attemptId = :attemptId ORDER BY position")
    suspend fun attemptQuestions(attemptId: String): List<AttemptQuestionEntity>

    // Вопрос попытки по id.
    @Query("SELECT * FROM attempt_questions WHERE id = :id LIMIT 1")
    suspend fun attemptQuestionById(id: String): AttemptQuestionEntity?

    // Отмечает просмотр вопроса и считает заходы.
    @Query(
        """
        UPDATE attempt_questions
        SET firstViewedAt = COALESCE(firstViewedAt, :at),
            lastViewedAt = :at,
            visitCount = visitCount + 1,
            updatedAt = :at
        WHERE id = :id
        """
    )
    suspend fun markQuestionViewed(id: String, at: Long)

    // Сколько вопросов в попытке.
    @Query("SELECT COUNT(*) FROM attempt_questions WHERE attemptId = :attemptId")
    suspend fun countAttemptQuestions(attemptId: String): Int

    // Сохраняет ответы попытки.
    @Insert
    suspend fun insertAnswers(answers: List<AttemptAnswerEntity>)

    // Ответы попытки.
    @Query("SELECT * FROM attempt_answers WHERE attemptId = :attemptId")
    suspend fun answers(attemptId: String): List<AttemptAnswerEntity>

    // Ответ на вопрос попытки.
    @Query("SELECT * FROM attempt_answers WHERE attemptQuestionId = :attemptQuestionId LIMIT 1")
    suspend fun answerForQuestion(attemptQuestionId: String): AttemptAnswerEntity?

    // Сохраняет текст ответа и увеличивает ревизию.
    @Query(
        """
        UPDATE attempt_answers
        SET answerText = :text,
            status = :status,
            answeredAt = :at,
            revision = revision + 1,
            updatedAt = :at
        WHERE id = :id
        """
    )
    suspend fun saveAnswer(id: String, text: String?, status: AnswerStatus, at: Long)

    // Меняет статус ответа.
    @Query("UPDATE attempt_answers SET status = :status, updatedAt = :at WHERE id = :id")
    suspend fun setAnswerStatus(id: String, status: AnswerStatus, at: Long)

    // Отправляет все черновики ответов.
    @Query(
        """
        UPDATE attempt_answers SET status = 'submitted', updatedAt = :at
        WHERE attemptId = :attemptId AND status = 'draft'
        """
    )
    suspend fun submitDrafts(attemptId: String, at: Long)

    // Сколько ответов дано или пропущено.
    @Query("SELECT COUNT(*) FROM attempt_answers WHERE attemptId = :attemptId AND status IN ('submitted', 'skipped')")
    suspend fun countAnsweredOrSkipped(attemptId: String): Int

    // Пишет событие попытки.
    @Insert
    suspend fun insertEvent(event: AttemptEventEntity)

    // События попытки по времени.
    @Query("SELECT * FROM attempt_events WHERE attemptId = :attemptId ORDER BY createdAt")
    suspend fun events(attemptId: String): List<AttemptEventEntity>

    // Сколько попыток завершено.
    @Query("SELECT COUNT(*) FROM attempts WHERE userId = :userId AND status != 'in_progress'")
    suspend fun countFinishedAttempts(userId: String): Int

    // Сколько тестов сдано, каждый считается один раз.
    @Query(
        """
        SELECT COUNT(*) FROM (
            SELECT DISTINCT assessmentId FROM attempts
            WHERE userId = :userId AND percent IS NOT NULL AND percent >= :passScore
        )
        """
    )
    suspend fun countPassedAssessments(userId: String, passScore: Int): Int

    // Средний процент по попыткам.
    @Query("SELECT AVG(percent) FROM attempts WHERE userId = :userId AND percent IS NOT NULL")
    suspend fun averagePercent(userId: String): Double?

    // Лучший процент по тесту.
    @Query("SELECT MAX(percent) FROM attempts WHERE userId = :userId AND assessmentId = :assessmentId AND percent IS NOT NULL")
    suspend fun bestPercent(userId: String, assessmentId: String): Double?

    // Проставляет шкалу по умолчанию попыткам без ссылки на шкалу.
    @Query("UPDATE attempts SET gradeScaleId = :scaleId, updatedAt = :now WHERE gradeScaleId IS NULL")
    suspend fun backfillGradeScale(scaleId: String, now: Long)

    // Результаты всех попыток для статистики администратора.
    @Query(
        """
        SELECT a.id AS id,
               a.userId AS userId,
               a.assessmentId AS disciplineId,
               COALESCE(CAST(ROUND(a.percent) AS INTEGER), 0) AS score,
               (SELECT COUNT(*) FROM attempt_questions q WHERE q.attemptId = a.id) AS questionsTotal,
               (
                   SELECT COUNT(*) FROM attempt_answers an
                   WHERE an.attemptId = a.id
                     AND an.answerText IS NOT NULL
                     AND TRIM(an.answerText) <> ''
               ) AS questionsAnswered,
               a.startedAt AS startedAt,
               COALESCE(a.finishedAt, a.submittedAt, a.startedAt) AS finishedAt,
               u.fullName AS userName,
               u.email AS userEmail,
               d.title AS userDirection,
               s.title AS subjectTitle,
               asm.title AS assessmentTitle,
               a.needsReview AS needsReview
        FROM attempts a
        LEFT JOIN users u ON u.id = a.userId
        LEFT JOIN directions d ON d.id = u.directionId
        LEFT JOIN assessments asm ON asm.id = a.assessmentId
        LEFT JOIN subjects s ON s.id = asm.subjectId
        WHERE a.status IN ('submitted', 'graded', 'expired')
        ORDER BY finishedAt DESC
        """
    )
    suspend fun attemptResults(): List<AttemptResult>

    // Результат одной попытки.
    @Query(
        """
        SELECT a.id AS id,
               a.userId AS userId,
               a.assessmentId AS disciplineId,
               COALESCE(CAST(ROUND(a.percent) AS INTEGER), 0) AS score,
               (SELECT COUNT(*) FROM attempt_questions q WHERE q.attemptId = a.id) AS questionsTotal,
               (
                   SELECT COUNT(*) FROM attempt_answers an
                   WHERE an.attemptId = a.id
                     AND an.answerText IS NOT NULL
                     AND TRIM(an.answerText) <> ''
               ) AS questionsAnswered,
               a.startedAt AS startedAt,
               COALESCE(a.finishedAt, a.submittedAt, a.startedAt) AS finishedAt,
               u.fullName AS userName,
               u.email AS userEmail,
               d.title AS userDirection,
               s.title AS subjectTitle,
               asm.title AS assessmentTitle,
               a.needsReview AS needsReview
        FROM attempts a
        LEFT JOIN users u ON u.id = a.userId
        LEFT JOIN directions d ON d.id = u.directionId
        LEFT JOIN assessments asm ON asm.id = a.assessmentId
        LEFT JOIN subjects s ON s.id = asm.subjectId
        WHERE a.id = :attemptId
        LIMIT 1
        """
    )
    suspend fun attemptResult(attemptId: String): AttemptResult?
}
