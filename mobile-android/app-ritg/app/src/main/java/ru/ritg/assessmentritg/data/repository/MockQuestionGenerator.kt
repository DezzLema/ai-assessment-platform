package ru.ritg.assessmentritg.data.repository

import kotlinx.coroutines.delay
import ru.ritg.assessmentritg.data.ai.MaterialSource
import ru.ritg.assessmentritg.data.ai.QuestionGenerationRequest
import ru.ritg.assessmentritg.data.ai.QuestionGenerator

/**
 * Заглушка модели генерации вопросов: реальная модель пока не подключена.
 * Создаёт правдоподобные вопросы по названиям прикреплённых материалов.
 */
class MockQuestionGenerator : QuestionGenerator {
    override val modelId: String = "mock-generator"
    override val modelTitle: String = "Заглушка (Mock)"

    override suspend fun generate(request: QuestionGenerationRequest): List<String> {
        delay(400)

        val materials = request.materials.ifEmpty {
            listOf(MaterialSource("материалы аттестации", "text/plain", ""))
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
            template.replace("%s", material.fileName)
        }
    }
}
