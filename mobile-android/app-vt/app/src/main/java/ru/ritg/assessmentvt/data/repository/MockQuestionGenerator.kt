package ru.ritg.assessmentvt.data.repository

import kotlinx.coroutines.delay
import ru.ritg.assessmentvt.data.ai.GeneratedQuestion
import ru.ritg.assessmentvt.data.ai.MaterialSource
import ru.ritg.assessmentvt.data.ai.QuestionGenerationRequest
import ru.ritg.assessmentvt.data.ai.QuestionGenerator

/**
 * Заглушка модели генерации вопросов: реальная модель пока не подключена.
 * Создаёт правдоподобные вопросы по названиям прикреплённых материалов.
 */
class MockQuestionGenerator : QuestionGenerator {
    override val modelId: String = "mock-generator"
    override val modelTitle: String = "Заглушка (Mock)"

    override suspend fun generate(request: QuestionGenerationRequest): List<GeneratedQuestion> {
        delay(400)

        val materials = request.materials.ifEmpty {
            listOf(MaterialSource("материал теста", "text/plain", ""))
        }
        val templates = listOf(
            "Что является ключевым в материале «%s»?",
            "Опишите основные положения материала «%s».",
            "Приведите пример применения знаний из материала «%s».",
            "Какие термины и определения из материала «%s» вы можете назвать?"
        )

        return (1..request.count).map { index ->
            val material = materials[(index - 1) % materials.size]
            val template = templates[(index - 1) % templates.size]
            GeneratedQuestion(text = template.replace("%s", material.fileName))
        }
    }
}
