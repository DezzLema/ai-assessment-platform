package ru.ritg.assessmentritg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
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
}
