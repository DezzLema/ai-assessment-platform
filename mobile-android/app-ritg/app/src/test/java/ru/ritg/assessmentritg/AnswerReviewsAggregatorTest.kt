package ru.ritg.assessmentritg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ritg.assessmentritg.data.local.AnswerReviewRow
import ru.ritg.assessmentritg.data.local.AttemptResult
import ru.ritg.assessmentritg.data.local.EvaluationPointRow
import ru.ritg.assessmentritg.data.local.PointStatus
import ru.ritg.assessmentritg.ui.admin.results.AnswerReviewsAggregator
import ru.ritg.assessmentritg.ui.admin.results.PointVerdict

class AnswerReviewsAggregatorTest {

    @Test
    fun `answers are grouped by attempt and newest attempt goes first`() {
        val reviews = listOf(
            review(evaluationId = "e1", attemptId = "1", userAnswer = "Старый ответ"),
            review(evaluationId = "e2", attemptId = "2", userAnswer = "Новый ответ")
        )
        val attempts = listOf(
            attempt(id = "1", score = 40, finishedAt = 100),
            attempt(id = "2", score = 80, finishedAt = 200)
        )

        val result = AnswerReviewsAggregator.byAttempts(reviews, attempts)

        assertEquals(2, result.size)
        assertEquals("2", result[0].attemptId)
        assertEquals(80, result[0].score)
        assertEquals(200L, result[0].finishedAt)
        assertEquals("Новый ответ", result[0].answers.single().userAnswer)
        assertEquals("1", result[1].attemptId)
        assertEquals(40, result[1].score)
    }

    @Test
    fun `attempt without saved answers stays visible`() {
        val attempts = listOf(attempt(id = "3", score = 90, finishedAt = 50))

        val result = AnswerReviewsAggregator.byAttempts(emptyList(), attempts)

        val attempt = result.single()
        assertEquals("3", attempt.attemptId)
        assertEquals(90, attempt.score)
        assertFalse(attempt.hasSavedAnswers)
    }

    @Test
    fun `score is calculated from reviews when attempt row is missing`() {
        val reviews = listOf(
            review(evaluationId = "e1", attemptId = "7", score = 1.0, maxScore = 2.0),
            review(evaluationId = "e2", attemptId = "7", score = 0.0, maxScore = 2.0)
        )

        val attempt = AnswerReviewsAggregator.byAttempts(reviews, emptyList()).single()

        assertEquals(25, attempt.score)
        assertEquals(2, attempt.questionsTotal)
        assertEquals("7", attempt.attemptId)
    }

    @Test
    fun `reviewed points are decoded with question titles and verdicts`() {
        val reviews = listOf(
            review(
                evaluationId = "e1",
                attemptId = "1",
                userAnswer = "Ответ студента",
                feedback = "Ответ по существу, но не хватает деталей"
            )
        )
        val points = mapOf(
            "e1" to listOf(
                point(evaluationId = "e1", position = 1, text = "Первый пункт", status = PointStatus.FULL, evidence = "цитата из ответа"),
                point(evaluationId = "e1", position = 2, text = "Второй пункт", status = PointStatus.PARTIAL, evidence = "ещё цитата"),
                point(evaluationId = "e1", position = 3, text = "Третий пункт", status = PointStatus.NONE)
            )
        )

        val answer = AnswerReviewsAggregator.byAttempts(reviews, emptyList(), points)
            .single()
            .answers
            .single()

        assertEquals("Ответ студента", answer.userAnswer)
        assertTrue(answer.hasAnswer)
        assertEquals("Ответ по существу, но не хватает деталей", answer.feedback)
        assertEquals(3, answer.points.size)
        assertEquals(1, answer.matchedPoints)
        assertEquals("Первый пункт", answer.points[0].title)
        assertEquals(PointVerdict.FULL, answer.points[0].verdict)
        assertEquals("цитата из ответа", answer.points[0].evidence)
        assertEquals(PointVerdict.PARTIAL, answer.points[1].verdict)
        assertEquals(PointVerdict.MISSED, answer.points[2].verdict)
        assertEquals("", answer.points[2].evidence)
    }

    @Test
    fun `points fall back to readable titles when text is empty`() {
        val reviews = listOf(review(evaluationId = "e1", attemptId = "1"))

        val point = AnswerReviewsAggregator.byAttempts(
            reviews,
            emptyList(),
            mapOf("e1" to listOf(point(evaluationId = "e1", position = 4, text = "", status = PointStatus.FULL)))
        ).single().answers.single().points.single()

        assertEquals("Ключевой пункт 4", point.title)
        assertEquals(PointVerdict.FULL, point.verdict)
    }

    @Test
    fun `blank answer stays visible but marked as unanswered`() {
        val reviews = listOf(
            review(
                evaluationId = "e1",
                attemptId = "1",
                userAnswer = "",
                feedback = ""
            )
        )

        val answer = AnswerReviewsAggregator.byAttempts(reviews, emptyList())
            .single()
            .answers
            .single()

        assertFalse(answer.hasAnswer)
        assertEquals("", answer.feedback)
    }

    @Test
    fun `answers follow the test order even if grading arrived in another order`() {
        val reviews = listOf(
            review(evaluationId = "e3", attemptId = "1", userAnswer = "third", position = 3),
            review(evaluationId = "e1", attemptId = "1", userAnswer = "first", position = 1),
            review(evaluationId = "e2", attemptId = "1", userAnswer = "second", position = 2)
        )

        val answers = AnswerReviewsAggregator.byAttempts(reviews, emptyList())
            .single()
            .answers

        assertEquals(listOf("first", "second", "third"), answers.map { it.userAnswer })
    }

    private fun review(
        evaluationId: String,
        attemptId: String,
        userAnswer: String = "Ответ",
        feedback: String = "Комментарий",
        score: Double? = 1.0,
        maxScore: Double = 1.0,
        position: Int = 0,
        createdAt: Long = 0
    ) = AnswerReviewRow(
        evaluationId = evaluationId,
        attemptId = attemptId,
        userId = "1",
        assessmentId = "1",
        questionId = "q1",
        position = position,
        questionText = "Вопрос",
        userAnswer = userAnswer,
        score = score,
        maxScore = maxScore,
        feedback = feedback,
        needsReview = false,
        createdAt = createdAt
    )

    private fun point(
        evaluationId: String,
        position: Int,
        text: String,
        status: PointStatus,
        evidence: String? = null
    ) = EvaluationPointRow(
        evaluationId = evaluationId,
        position = position,
        pointText = text,
        status = status,
        evidence = evidence
    )

    private fun attempt(
        id: String,
        score: Int,
        finishedAt: Long,
        questionsTotal: Int = 10
    ) = AttemptResult(
        id = id,
        userId = "1",
        disciplineId = "1",
        score = score,
        questionsTotal = questionsTotal,
        questionsAnswered = questionsTotal,
        startedAt = 0,
        finishedAt = finishedAt,
        userName = "Студент",
        userEmail = "student@test.ru",
        userDirection = "Направление A",
        subjectTitle = "Дисциплина 1"
    )
}
