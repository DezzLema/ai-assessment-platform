package ru.ritg.assessmentvt

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ritg.assessmentvt.data.ai.ollama.TextPipeline

class TextPipelineTest {

    @Test
    fun `long material is split into chunks`() {
        val paragraph = "Паводок это подъём уровня воды в реке. ".repeat(40)
        val chunks = TextPipeline.splitChunks("$paragraph\n\n$paragraph")

        assertEquals(2, chunks.size)
        assertTrue(chunks.all { it.length <= TextPipeline.CHUNK_MAX_CHARS + 200 })
    }

    @Test
    fun `short tail is merged into previous chunk`() {
        val big = "а".repeat(1750)
        val tail = "б".repeat(200)

        val chunks = TextPipeline.splitChunks("$big\n\n$tail")

        assertEquals(1, chunks.size)
        assertTrue(chunks.single().endsWith(tail))
    }

    @Test
    fun `quote check ignores case and whitespace`() {
        val source = "Городские  паводки возникают весной из-за таяния снега."

        assertTrue(TextPipeline.quoteIn(source, "городские паводки"))
        assertTrue(TextPipeline.quoteIn(source, "ПАВОДКИ ВОЗНИКАЮТ"))
        assertFalse(TextPipeline.quoteIn(source, "паводки возникают летом"))
    }

    @Test
    fun `short quote is rejected`() {
        assertFalse(TextPipeline.quoteIn("Вода поднимается.", "вода"))
    }

    @Test
    fun `evidence accepts other word forms`() {
        val answer = "Весной возникают городские паводки из-за таяния снега."

        assertTrue(TextPipeline.evidenceIn(answer, "городским паводкам"))
        assertFalse(TextPipeline.evidenceIn(answer, "ледники в горах"))
    }

    @Test
    fun `statements are distinguished from topics and questions`() {
        assertTrue(TextPipeline.isStatement("Паводок это подъём уровня воды в реке."))
        assertFalse(TextPipeline.isStatement("Определение паводка"))
        assertFalse(TextPipeline.isStatement("Что такое паводок?"))
        assertFalse(TextPipeline.isStatement("кратко"))
    }

    @Test
    fun `meta questions about the document are detected`() {
        assertTrue(TextPipeline.isMetaQuestion("О чём говорится в данной главе?"))
        assertFalse(TextPipeline.isMetaQuestion("Почему возникают паводки весной?"))
    }

    @Test
    fun `long block without blank lines is split into bounded chunks`() {
        val sentence = "Паводок это подъём уровня воды в реке, который приводит к затоплению. "
        val paragraph = sentence.repeat(300)

        val chunks = TextPipeline.splitChunks(paragraph)

        assertTrue("ожидалось несколько фрагментов, получено ${chunks.size}", chunks.size > 1)
        assertTrue(
            "есть фрагмент длиннее лимита: ${chunks.maxOf { it.length }}",
            chunks.all { it.length <= TextPipeline.CHUNK_MAX_CHARS + 50 }
        )
        assertTrue(chunks.all { it.contains("Паводок") || it.length > 100 })
    }

    @Test
    fun `refusals are recognised`() {
        assertTrue(TextPipeline.isRefusal("Не знаю."))
        assertTrue(TextPipeline.isRefusal("затрудняюсь ответить"))
        assertFalse(TextPipeline.isRefusal("Паводки возникают весной"))
    }
}
