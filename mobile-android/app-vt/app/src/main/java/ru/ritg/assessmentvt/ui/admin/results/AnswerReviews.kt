package ru.ritg.assessmentvt.ui.admin.results

import ru.ritg.assessmentvt.data.local.AnswerReviewRow
import ru.ritg.assessmentvt.data.local.AttemptResult
import ru.ritg.assessmentvt.data.local.EvaluationPointRow
import ru.ritg.assessmentvt.data.local.PointStatus
import kotlin.math.roundToInt

/** Кого и по какой дисциплине сейчас смотрим в окне ответов. */
data class AnswersTarget(
    val userId: String,
    val subjectId: String,
    val studentName: String,
    val subjectTitle: String
)

/** Вердикт модели по одному ключевому пункту эталонного ответа. */
enum class PointVerdict(val label: String) {
    FULL("Засчитано"),
    PARTIAL("Частично"),
    MISSED("Не засчитано");

    companion object {
        fun fromStatus(status: PointStatus): PointVerdict = when (status) {
            PointStatus.FULL -> FULL
            PointStatus.PARTIAL -> PARTIAL
            PointStatus.NONE -> MISSED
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
    val maxScore: Double,
    val feedback: String,
    val points: List<ReviewedPoint>
) {
    val hasAnswer: Boolean get() = userAnswer.isNotBlank()

    val matchedPoints: Int get() = points.count { it.verdict == PointVerdict.FULL }
}

/** Сохранённые ответы одной попытки (вместе с итогом самой попытки). */
data class AttemptAnswers(
    val attemptId: String,
    val finishedAt: Long,
    /** null — сервер ещё не выставил балл: попытка ожидает ручной проверки. */
    val score: Int?,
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
     * @param reviews финальные оценки ответов (answer_evaluations) студента по дисциплине
     * @param attempts попытки этого же студента по этой же дисциплине
     * @param points оценки ключевых пунктов: evaluationId -> список пунктов
     */
    fun byAttempts(
        reviews: List<AnswerReviewRow>,
        attempts: List<AttemptResult>,
        points: Map<String, List<EvaluationPointRow>> = emptyMap()
    ): List<AttemptAnswers> {
        val reviewsByAttempt = reviews.groupBy { it.attemptId }
        val attemptIds = (reviewsByAttempt.keys + attempts.map { it.id }).distinct()

        return attemptIds
            .map { attemptId ->
                val attempt = attempts.firstOrNull { it.id == attemptId }
                val rows = reviewsByAttempt[attemptId].orEmpty()
                    // Порядок теста: вопрос 1, 2, 3… — а не порядок, в котором модель
                    // вернула проверку (иначе «Вопрос 1» мог оказаться пятым).
                    .sortedWith(compareBy({ it.position }, { it.createdAt }, { it.evaluationId }))

                // Если попытка есть в БД, её балл — источник истины: null означает
                // «ожидает проверки», и подставлять 0 процентов нельзя.
                val fallbackScore = if (attempt == null && rows.isNotEmpty()) percentOf(rows) else null
                AttemptAnswers(
                    attemptId = attemptId,
                    finishedAt = attempt?.finishedAt
                        ?: rows.maxOfOrNull { it.createdAt }
                        ?: 0L,
                    score = attempt?.score ?: fallbackScore,
                    questionsTotal = attempt?.questionsTotal ?: rows.size,
                    answers = rows.map { row ->
                        ReviewedAnswer(
                            questionText = row.questionText,
                            userAnswer = row.userAnswer,
                            score = row.score ?: 0.0,
                            maxScore = row.maxScore,
                            feedback = row.feedback.orEmpty(),
                            points = reviewedPoints(points[row.evaluationId].orEmpty())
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
    private fun percentOf(rows: List<AnswerReviewRow>): Int {
        if (rows.isEmpty()) return 0
        val maxScore = rows.sumOf { it.maxScore }.coerceAtLeast(1.0)
        val earned = rows.sumOf { (it.score ?: 0.0).coerceIn(0.0, it.maxScore) }
        return ((earned / maxScore) * 100.0).roundToInt()
    }

    private fun reviewedPoints(rows: List<EvaluationPointRow>): List<ReviewedPoint> =
        rows.sortedBy { it.position }.map { point ->
            ReviewedPoint(
                title = point.pointText.ifBlank { "Ключевой пункт ${point.position}" },
                verdict = PointVerdict.fromStatus(point.status),
                evidence = point.evidence.orEmpty().trim()
            )
        }
}
