package ru.ritg.assessmentvt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ritg.assessmentvt.data.ai.ReviewPointsCodec
import ru.ritg.assessmentvt.data.local.AnswerReviewEntity
import ru.ritg.assessmentvt.data.local.AttemptResult
import ru.ritg.assessmentvt.data.model.PointEvaluation
import ru.ritg.assessmentvt.data.model.QuestionPoint
import ru.ritg.assessmentvt.ui.admin.results.AnswerReviewsAggregator
import ru.ritg.assessmentvt.ui.admin.results.PointVerdict

class AnswerReviewsAggregatorTest {

    @Test
    fun `answers are grouped by attempt and newest attempt goes first`() {
        val reviews = listOf(
            review(attemptId = 1, questionId = "10", userAnswer = "Старый ответ"),
            review(attemptId = 2, questionId = "10", userAnswer = "Новый ответ")
        )
        val attempts = listOf(
            attempt(id = 1, score = 40, finishedAt = 100),
            attempt(id = 2, score = 80, finishedAt = 200)
        )

        val result = AnswerReviewsAggregator.byAttempts(reviews, attempts)

        assertEquals(2, result.size)
        assertEquals(2L, result[0].attemptId)
        assertEquals(80, result[0].score)
        assertEquals(200L, result[0].finishedAt)
        assertEquals("Новый ответ", result[0].answers.single().userAnswer)
        assertEquals(1L, result[1].attemptId)
        assertEquals(40, result[1].score)
    }

    @Test
    fun `attempt without saved answers stays visible`() {
        val attempts = listOf(attempt(id = 3, score = 90, finishedAt = 50))

        val result = AnswerReviewsAggregator.byAttempts(emptyList(), attempts)

        val attempt = result.single()
        assertEquals(3L, attempt.attemptId)
        assertEquals(90, attempt.score)
        assertFalse(attempt.hasSavedAnswers)
    }

    @Test
    fun `score is calculated from reviews when attempt row is missing`() {
        val reviews = listOf(
            review(attemptId = 7, questionId = "1", score = 1.0, maxScore = 2),
            review(attemptId = 7, questionId = "2", score = 0.0, maxScore = 2)
        )

        val attempt = AnswerReviewsAggregator.byAttempts(reviews, emptyList()).single()

        assertEquals(25, attempt.score)
        assertEquals(2, attempt.questionsTotal)
        assertEquals(7L, attempt.attemptId)
    }

    @Test
    fun `reviewed points are decoded with question titles and verdicts`() {
        val reviews = listOf(
            review(
                attemptId = 1,
                questionId = "5",
                userAnswer = "Ответ студента",
                feedback = "Ответ по существу, но не хватает деталей",
                pointsJson = ReviewPointsCodec.encode(
                    listOf(
                        PointEvaluation(id = 1, status = "full", evidence = "цитата из ответа"),
                        PointEvaluation(id = 2, status = "partial", evidence = "ещё цитата"),
                        PointEvaluation(id = 3, status = "none")
                    )
                )
            )
        )
        val questionPoints = mapOf(
            "5" to listOf(
                QuestionPoint(id = 1, text = "Первый пункт"),
                QuestionPoint(id = 2, text = "Второй пункт"),
                QuestionPoint(id = 3, text = "Третий пункт")
            )
        )

        val answer = AnswerReviewsAggregator.byAttempts(reviews, emptyList(), questionPoints)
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
    fun `points fall back to readable titles when question is gone`() {
        val reviews = listOf(
            review(
                attemptId = 1,
                questionId = "99",
                pointsJson = ReviewPointsCodec.encode(
                    listOf(PointEvaluation(id = 4, status = "full", evidence = "цитата"))
                )
            )
        )

        val point = AnswerReviewsAggregator.byAttempts(reviews, emptyList())
            .single()
            .answers
            .single()
            .points
            .single()

        assertEquals("Ключевой пункт 4", point.title)
        assertEquals(PointVerdict.FULL, point.verdict)
    }

    @Test
    fun `blank answer and unknown status are handled`() {
        val reviews = listOf(
            review(
                attemptId = 1,
                questionId = "1",
                userAnswer = "",
                feedback = "",
                pointsJson = ReviewPointsCodec.encode(
                    listOf(PointEvaluation(id = 1, status = "something-new", evidence = ""))
                )
            )
        )

        val answer = AnswerReviewsAggregator.byAttempts(reviews, emptyList())
            .single()
            .answers
            .single()

        assertFalse(answer.hasAnswer)
        assertEquals(PointVerdict.MISSED, answer.points.single().verdict)
    }

    private fun review(
        attemptId: Long,
        questionId: String,
        userAnswer: String = "Ответ",
        feedback: String = "Комментарий",
        score: Double = 1.0,
        maxScore: Int = 1,
        pointsJson: String = "",
        createdAt: Long = 0
    ) = AnswerReviewEntity(
        attemptId = attemptId,
        userId = 1,
        subjectId = 1,
        questionId = questionId,
        questionText = "Вопрос $questionId",
        userAnswer = userAnswer,
        score = score,
        maxScore = maxScore,
        feedback = feedback,
        pointsJson = pointsJson,
        createdAt = createdAt
    )

    private fun attempt(
        id: Long,
        score: Int,
        finishedAt: Long,
        questionsTotal: Int = 10
    ) = AttemptResult(
        id = id,
        userId = 1,
        disciplineId = 1,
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
