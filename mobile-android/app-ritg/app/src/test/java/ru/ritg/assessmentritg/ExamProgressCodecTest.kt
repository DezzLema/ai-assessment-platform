package ru.ritg.assessmentritg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ritg.assessmentritg.data.local.ExamProgressEntity
import ru.ritg.assessmentritg.data.repository.ExamProgressCodec
import ru.ritg.assessmentritg.data.repository.ExamQuestionSnapshot
import ru.ritg.assessmentritg.data.repository.PersistedExamProgress

/**
 * Прогресс попытки сохраняется в Room и восстанавливается после закрытия приложения.
 * Тест проверяет маппинг «модель ↔ JSON-колонки» и устойчивость к битым данным.
 */
class ExamProgressCodecTest {

    private val progress = PersistedExamProgress(
        subjectId = 7,
        attemptExternalId = "attempt-1",
        questions = listOf(
            ExamQuestionSnapshot(id = "1", text = "Первый вопрос", maxScore = 2),
            ExamQuestionSnapshot(id = "2", text = "Второй вопрос", maxScore = 1)
        ),
        answers = mapOf("1" to "ответ один", "2" to ""),
        skipped = setOf("2"),
        visited = setOf("1", "2"),
        currentIndex = 1,
        startedAt = 1_000L,
        expiresAt = 61_000L
    )

    @Test
    fun `progress survives encode and decode`() {
        val entity = ExamProgressCodec.encode(progress)
        val restored = ExamProgressCodec.decode(entity)

        assertEquals(progress, restored)
    }

    @Test
    fun `answers are stored as json object`() {
        val entity = ExamProgressCodec.encode(progress)

        assertTrue(entity.answersJson.contains("\"1\""))
        assertTrue(entity.answersJson.contains("ответ один"))
        assertEquals("[]", ExamProgressCodec.encode(progress.copy(skipped = emptySet())).skippedJson)
    }

    @Test
    fun `remaining time is clamped to zero`() {
        assertEquals(60, ExamProgressCodec.remainingSeconds(progress, 1_000L))
        assertEquals(0, ExamProgressCodec.remainingSeconds(progress, 61_000L))
        assertEquals(0, ExamProgressCodec.remainingSeconds(progress, 99_000L))
    }

    @Test
    fun `broken json does not crash and returns null`() {
        val broken = ExamProgressEntity(subjectId = 1, questionsJson = "not json at all")

        assertNull(ExamProgressCodec.decode(broken))
    }

    @Test
    fun `answers with broken json fall back to empty map`() {
        val entity = ExamProgressCodec.encode(progress).copy(answersJson = "oops", skippedJson = "oops")

        val restored = ExamProgressCodec.decode(entity)

        assertEquals(emptyMap<String, String>(), restored?.answers)
        assertEquals(emptySet<String>(), restored?.skipped)
        assertEquals(2, restored?.questions?.size)
    }

    @Test
    fun `current index is clamped to questions range`() {
        val entity = ExamProgressCodec.encode(progress).copy(currentIndex = 99)

        assertEquals(1, ExamProgressCodec.decode(entity)?.currentIndex)
    }
}
