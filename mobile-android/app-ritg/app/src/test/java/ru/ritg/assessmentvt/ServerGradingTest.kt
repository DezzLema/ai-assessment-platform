package ru.ritg.assessmentritg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ritg.assessmentritg.data.remote.AttemptQuestionDto
import ru.ritg.assessmentritg.data.repository.ExamMessages
import ru.ritg.assessmentritg.data.repository.ServerQuestionGradingMapper

/**
 * Разбор ответов сервера: балл и комментарий приходят в снимке попытки,
 * локальной проверки в приложении больше нет.
 */
class ServerGradingTest {

    @Test
    fun `server score and feedback are used as is`() {
        val result = ServerQuestionGradingMapper.map(
            server = AttemptQuestionDto(
                position = 1,
                text = "Что такое регрессионное тестирование?",
                maxScore = 2.0,
                status = "graded",
                score = 1.5,
                feedback = "Ответ верный, но не хватает примера."
            ),
            maxScore = 2.0,
            skipped = false,
            hasAnswer = true
        )

        assertEquals(1.5, result.score!!, 0.001)
        assertEquals(2.0, result.maxScore, 0.001)
        assertEquals("Ответ верный, но не хватает примера.", result.feedback)
        assertFalse(result.needsReview)
    }

    @Test
    fun `missing server grading means pending review`() {
        val result = ServerQuestionGradingMapper.map(
            server = null,
            maxScore = 1.0,
            skipped = false,
            hasAnswer = true
        )

        assertNull("Балл не выдумывается локально", result.score)
        assertEquals(ExamMessages.PENDING_REVIEW, result.feedback)
        assertTrue(result.needsReview)
    }

    @Test
    fun `server score without feedback stays pending review`() {
        val result = ServerQuestionGradingMapper.map(
            server = AttemptQuestionDto(position = 1, score = 1.0, feedback = "  "),
            maxScore = 1.0,
            skipped = false,
            hasAnswer = true
        )

        assertEquals(1.0, result.score!!, 0.001)
        assertEquals(ExamMessages.PENDING_REVIEW, result.feedback)
        assertTrue(result.needsReview)
    }

    @Test
    fun `skipped and unanswered questions are not sent for review`() {
        val skipped = ServerQuestionGradingMapper.map(
            server = null,
            maxScore = 1.0,
            skipped = true,
            hasAnswer = false
        )
        val unanswered = ServerQuestionGradingMapper.map(
            server = null,
            maxScore = 1.0,
            skipped = false,
            hasAnswer = false
        )

        assertEquals(0.0, skipped.score!!, 0.001)
        assertEquals(ExamMessages.SKIPPED, skipped.feedback)
        assertFalse(skipped.needsReview)

        assertEquals(0.0, unanswered.score!!, 0.001)
        assertEquals(ExamMessages.NO_ANSWER, unanswered.feedback)
        assertFalse(unanswered.needsReview)
    }

    @Test
    fun `server score is clamped to question max score`() {
        val result = ServerQuestionGradingMapper.map(
            server = AttemptQuestionDto(position = 1, score = 5.0, feedback = "Отлично"),
            maxScore = 2.0,
            skipped = false,
            hasAnswer = true
        )

        assertEquals(2.0, result.score!!, 0.001)
        assertFalse(result.needsReview)
    }

    @Test
    fun `empty bank message asks administrator to generate questions`() {
        assertEquals(
            "Вопросы ещё не добавлены. Администратор может сгенерировать их по материалу",
            ExamMessages.EMPTY_BANK
        )
    }

    @Test
    fun `server feedback for unanswered question replaces pending review`() {
        // Сервер уже проверил попытку: по вопросу без ответа приходит комментарий
        // и балл 0 — в разборе админа не должно остаться «Ожидает проверки».
        val result = ServerQuestionGradingMapper.map(
            server = AttemptQuestionDto(
                position = 1,
                score = 0.0,
                feedback = "Студент не ответил на вопрос по источнику «...»."
            ),
            maxScore = 1.0,
            skipped = false,
            hasAnswer = false
        )

        assertEquals(0.0, result.score!!, 0.001)
        assertEquals("Студент не ответил на вопрос по источнику «...».", result.feedback)
        assertFalse(result.needsReview)
        assertTrue(result.feedback != ExamMessages.PENDING_REVIEW)
    }
}
