package ru.ritg.assessmentvt.ui.admin.results

import ru.ritg.assessmentvt.data.ai.ReviewPointsCodec
import ru.ritg.assessmentvt.data.local.AnswerReviewEntity
import ru.ritg.assessmentvt.data.local.AttemptResult
import ru.ritg.assessmentvt.data.model.QuestionPoint
import kotlin.math.roundToInt

/** Кого и по какой дисциплине сейчас смотрим в окне ответов. */
data class AnswersTarget(
    val userId: Int,
    val subjectId: Int,
    val studentName: String,
    val subjectTitle: String
)

/** Вердикт модели по одному ключевому пункту эталонного ответа. */
enum class PointVerdict(val label: String) {
    FULL("Засчитано"),
    PARTIAL("Частично"),
    MISSED("Не засчитано");

    companion object {
        fun fromStatus(status: String): PointVerdict = when (status.trim().lowercase()) {
            "full" -> FULL
            "partial" -> PARTIAL
            else -> MISSED
        }
    }
}

/** Ключевой пункт вопроса и то, как его закрыл студент. */
data class ReviewedPoint(
    val title: String,
    val verdict: PointVerdict,
    val evidence: String
)

/** Один ответ студента вместе с разбором модели. */
data class ReviewedAnswer(
    val questionText: String,
    val userAnswer: String,
    val score: Double,
    val maxScore: Int,
    val feedback: String,
    val points: List<ReviewedPoint>
) {
    val hasAnswer: Boolean get() = userAnswer.isNotBlank()

    val matchedPoints: Int get() = points.count { it.verdict == PointVerdict.FULL }
}

/** Сохранённые ответы одной попытки (вместе с итогом самой попытки). */
data class AttemptAnswers(
    val attemptId: Long,
    val finishedAt: Long,
    val score: Int,
    val questionsTotal: Int,
    val answers: List<ReviewedAnswer>
) {
    val hasSavedAnswers: Boolean get() = answers.isNotEmpty()
}

/**
 * Собирает сохранённые ответы студента в разрезе попыток.
 * Чистая логика без обращения к БД — покрыта unit-тестами.
 */
object AnswerReviewsAggregator {

    /**
     * @param reviews сохранённые разборы ответов (любые попытки студента по дисциплине)
     * @param attempts попытки этого же студента по этой же дисциплине
     * @param questionPoints ключевые пункты вопросов: id вопроса -> список пунктов
     */
    fun byAttempts(
        reviews: List<AnswerReviewEntity>,
        attempts: List<AttemptResult>,
        questionPoints: Map<String, List<QuestionPoint>> = emptyMap()
    ): List<AttemptAnswers> {
        val reviewsByAttempt = reviews.groupBy { it.attemptId }
        val attemptIds = (reviewsByAttempt.keys + attempts.map { it.id }).distinct()

        return attemptIds
            .map { attemptId ->
                val attempt = attempts.firstOrNull { it.id == attemptId }
                val rows = reviewsByAttempt[attemptId].orEmpty().sortedBy { it.id }

                AttemptAnswers(
                    attemptId = attemptId,
                    finishedAt = attempt?.finishedAt
                        ?: rows.maxOfOrNull { it.createdAt }
                        ?: 0L,
                    score = attempt?.score ?: percentOf(rows),
                    questionsTotal = attempt?.questionsTotal ?: rows.size,
                    answers = rows.map { row ->
                        ReviewedAnswer(
                            questionText = row.questionText,
                            userAnswer = row.userAnswer,
                            score = row.score,
                            maxScore = row.maxScore,
                            feedback = row.feedback,
                            points = reviewedPoints(row, questionPoints[row.questionId].orEmpty())
                        )
                    }
                )
            }
            .sortedWith(
                compareByDescending<AttemptAnswers> { it.finishedAt }
                    .thenByDescending { it.attemptId }
            )
    }

    /** Процент по сохранённым ответам — запасной вариант, если попытка не найдена. */
    private fun percentOf(rows: List<AnswerReviewEntity>): Int {
        if (rows.isEmpty()) return 0
        val maxScore = rows.sumOf { it.maxScore }.coerceAtLeast(1)
        val earned = rows.sumOf { it.score }.coerceIn(0.0, maxScore.toDouble())
        return ((earned / maxScore) * 100).roundToInt()
    }

    private fun reviewedPoints(
        row: AnswerReviewEntity,
        expectedPoints: List<QuestionPoint>
    ): List<ReviewedPoint> {
        val evaluations = ReviewPointsCodec.decode(row.pointsJson)
        if (evaluations.isEmpty()) return emptyList()

        val titlesById = expectedPoints.associate { it.id to it.text }
        return evaluations.map { evaluation ->
            ReviewedPoint(
                title = titlesById[evaluation.id]?.takeIf { it.isNotBlank() }
                    ?: "Ключевой пункт ${evaluation.id}",
                verdict = PointVerdict.fromStatus(evaluation.status),
                evidence = evaluation.evidence.trim()
            )
        }
    }
}
