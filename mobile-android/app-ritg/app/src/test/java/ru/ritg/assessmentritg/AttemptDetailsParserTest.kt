package ru.ritg.assessmentritg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ritg.assessmentritg.data.local.AttemptEntity
import ru.ritg.assessmentritg.ui.admin.results.AttemptDetailsParser

/**
 * Разбор снимка попытки для админского экрана: ответы сотрудника и комментарии модели
 * приходят в `attempts.resultJson` и дополняются серверными баллами.
 */
class AttemptDetailsParserTest {

    private val resultJson = """
        {
          "attemptNumber": 1,
          "questionsTotal": 2,
          "questionsAnswered": 1,
          "questions": [
            {
              "position": 1,
              "questionId": "q-1",
              "text": "Что такое НФ?",
              "maxScore": 2,
              "answer": "Нормальная форма",
              "answerStatus": "answered",
              "score": 1.5,
              "feedback": "Верно, но неполно",
              "needsReview": false
            },
            {
              "position": 2,
              "questionId": "q-2",
              "text": "Опишите порядок эвакуации",
              "maxScore": 1,
              "answer": "",
              "answerStatus": "skipped",
              "skipped": true,
              "score": null,
              "feedback": "Вопрос пропущен",
              "needsReview": true
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `answers and model feedback are parsed`() {
        val questions = AttemptDetailsParser.parse(resultJson)

        assertEquals(2, questions.size)

        val first = questions[0]
        assertEquals(1, first.position)
        assertEquals("Что такое НФ?", first.text)
        assertEquals("Нормальная форма", first.answer)
        assertEquals(1.5, first.score!!, 0.0)
        assertEquals(2.0, first.maxScore, 0.0)
        assertEquals("Верно, но неполно", first.feedback)
        assertTrue(first.hasAnswer)
        assertFalse(first.skipped)

        val second = questions[1]
        assertEquals(2, second.position)
        assertEquals("", second.answer)
        assertNull(second.score)
        assertTrue(second.skipped)
        assertFalse(second.hasAnswer)
        assertEquals("Вопрос пропущен", second.feedback)
    }

    @Test
    fun `blank or broken snapshot returns empty list`() {
        assertTrue(AttemptDetailsParser.parse("").isEmpty())
        assertTrue(AttemptDetailsParser.parse("not a json").isEmpty())
        assertTrue(AttemptDetailsParser.parse("""{"questions": []}""").isEmpty())
    }

    @Test
    fun `answers outside of snapshot are ignored`() {
        val questions = AttemptDetailsParser.parse(
            """{"questions": [{"text": "Без балла", "maxScore": 1, "answer": "ok"}]}"""
        )

        assertEquals(1, questions.size)
        assertEquals(1, questions.first().position)
        assertNull(questions.first().score)
        assertTrue(questions.first().hasAnswer)
    }

    @Test
    fun `graded snapshot shows model comment instead of pending review`() {
        // Так выглядит снимок после ответа сервера: комментарий модели и балл 0
        // вместо локальной заглушки «Ожидает проверки».
        val graded = AttemptDetailsParser.parse(
            """
            {
              "questions": [
                {
                  "position": 1,
                  "text": "Что такое нормализация?",
                  "maxScore": 1,
                  "answer": "",
                  "answerStatus": "not_answered",
                  "score": 0.0,
                  "feedback": "Студент не ответил на вопрос по источнику «Нормальные формы».",
                  "needsReview": false
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals(1, graded.size)
        assertEquals(
            "Студент не ответил на вопрос по источнику «Нормальные формы».",
            graded.single().feedback
        )
        assertEquals(0.0, graded.single().score!!, 0.0)
        assertFalse(graded.single().hasAnswer)
        assertFalse(graded.single().feedback.contains("Ожидает"))
    }

    @Test
    fun `refreshed attempt is not marked as pending review`() {
        val attempt = AttemptEntity(
            id = 7,
            userId = 1,
            disciplineId = 2,
            score = 0,
            questionsTotal = 1,
            questionsAnswered = 0,
            startedAt = 0L,
            finishedAt = 0L,
            externalId = "2e8f85a8-62db-4ee7-80fe-1affcfc0e635",
            percent = 0.0,
            needsReview = false
        )

        val details = AttemptDetailsParser.details(
            attempt = attempt,
            studentName = "Демонстрационный Студент",
            subjectTitle = "newmodeltest",
            dialog = emptyList()
        )

        assertFalse(details.needsReview)
        assertEquals(0, details.percent)
        assertEquals("Демонстрационный Студент", details.studentName)
    }
}
