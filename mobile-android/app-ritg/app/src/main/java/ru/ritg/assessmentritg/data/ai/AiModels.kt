package ru.ritg.assessmentritg.data.ai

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

/**
 * Модель, генерирующая вопросы по материалам аттестации.
 * Реальная реализация подключается в [AiModelRegistry] без изменений UI.
 */
interface QuestionGenerator {
    val modelId: String
    val modelTitle: String
    suspend fun generate(request: QuestionGenerationRequest): List<String>
}
