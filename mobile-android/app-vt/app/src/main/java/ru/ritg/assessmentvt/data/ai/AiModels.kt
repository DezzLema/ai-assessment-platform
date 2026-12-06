package ru.ritg.assessmentvt.data.ai

import ru.ritg.assessmentvt.data.model.QuestionPoint

/** Описание доступной ИИ-модели для выбора в настройках админа. */
data class AiModelInfo(
    val id: String,
    val title: String,
    val description: String
)

/** Файл материала, который передаётся модели генерации вопросов. */
data class MaterialSource(
    val fileName: String,
    val mimeType: String,
    val filePath: String
)

data class QuestionGenerationRequest(
    val subjectTitle: String,
    val subjectDescription: String,
    val materials: List<MaterialSource>,
    val count: Int
)

/** Вопрос, сгенерированный моделью, вместе с ключевыми пунктами ответа. */
data class GeneratedQuestion(
    val text: String,
    val points: List<QuestionPoint> = emptyList()
)

/**
 * Модель, генерирующая вопросы по материалам теста.
 * Реальная реализация подключается в [AiModelRegistry] без изменений UI.
 */
interface QuestionGenerator {
    val modelId: String
    val modelTitle: String
    suspend fun generate(request: QuestionGenerationRequest): List<GeneratedQuestion>
}
