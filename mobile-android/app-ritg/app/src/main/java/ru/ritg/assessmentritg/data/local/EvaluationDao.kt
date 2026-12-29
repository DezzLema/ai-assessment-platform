package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update

/** Оценки ответов и разбор по ключевым пунктам. */
@Dao
interface EvaluationDao {

    // Сохраняет оценку ответа.
    @Insert
    suspend fun insertEvaluation(evaluation: AnswerEvaluationEntity)

    // Обновляет оценку ответа.
    @Update
    suspend fun updateEvaluation(evaluation: AnswerEvaluationEntity)

    // Сохраняет разбор по ключевым пунктам.
    @Insert
    suspend fun insertPoints(points: List<EvaluationPointEntity>)

    // Снимает признак финальной оценки: финальная может быть только одна.
    @Query(
        """
        UPDATE answer_evaluations SET isFinal = 0, updatedAt = :at
        WHERE attemptAnswerId = :attemptAnswerId AND isFinal = 1
        """
    )
    suspend fun clearFinal(attemptAnswerId: String, at: Long)

    // Финальная оценка ответа.
    @Query("SELECT * FROM answer_evaluations WHERE attemptAnswerId = :attemptAnswerId AND isFinal = 1 LIMIT 1")
    suspend fun finalForAnswer(attemptAnswerId: String): AnswerEvaluationEntity?

    // Все оценки попытки.
    @Query("SELECT * FROM answer_evaluations WHERE attemptId = :attemptId ORDER BY createdAt")
    suspend fun forAttempt(attemptId: String): List<AnswerEvaluationEntity>

    // Ответы с оценками для разбора в админке.
    @Query(
        """
        SELECT e.id AS evaluationId,
               a.id AS attemptId,
               a.userId AS userId,
               a.assessmentId AS assessmentId,
               aq.questionId AS questionId,
               aq.position AS position,
               aq.questionTextSnapshot AS questionText,
               COALESCE(an.answerText, '') AS userAnswer,
               e.score AS score,
               e.maxScore AS maxScore,
               e.feedback AS feedback,
               e.needsReview AS needsReview,
               e.createdAt AS createdAt
        FROM answer_evaluations e
        JOIN attempt_answers an ON an.id = e.attemptAnswerId
        JOIN attempt_questions aq ON aq.id = an.attemptQuestionId
        JOIN attempts a ON a.id = e.attemptId
        WHERE e.isFinal = 1 AND a.userId = :userId AND a.assessmentId = :assessmentId
        ORDER BY a.startedAt DESC, aq.position
        """
    )
    suspend fun reviewRows(userId: String, assessmentId: String): List<AnswerReviewRow>

    // Пункты разбора по всем оценкам пользователя.
    @Query(
        """
        SELECT ep.evaluationId AS evaluationId,
               ep.position AS position,
               ep.pointTextSnapshot AS pointText,
               ep.status AS status,
               ep.evidence AS evidence
        FROM evaluation_points ep
        JOIN answer_evaluations e ON e.id = ep.evaluationId
        JOIN attempts a ON a.id = e.attemptId
        WHERE e.isFinal = 1 AND a.userId = :userId AND a.assessmentId = :assessmentId
        ORDER BY ep.position
        """
    )
    suspend fun evaluationPointRows(userId: String, assessmentId: String): List<EvaluationPointRow>

    // Пункты одной оценки.
    @Query("SELECT * FROM evaluation_points WHERE evaluationId = :evaluationId ORDER BY position")
    suspend fun pointsForEvaluation(evaluationId: String): List<EvaluationPointEntity>

    // Удаляет пункты оценки.
    @Query("DELETE FROM evaluation_points WHERE evaluationId = :evaluationId")
    suspend fun deletePointsForEvaluation(evaluationId: String)

    // Сколько ответов попытки ждут ручной проверки.
    @Query("SELECT COUNT(*) FROM answer_evaluations WHERE attemptId = :attemptId AND needsReview = 1")
    suspend fun countNeedsReview(attemptId: String): Int

    // Удаляет оценки попытки вместе с пунктами.
    @Query("DELETE FROM answer_evaluations WHERE attemptId = :attemptId")
    suspend fun deleteForAttempt(attemptId: String)
}
