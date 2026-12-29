package ru.ritg.assessmentritg.data.ai

/**
 * Модели ИИ для экрана настроек: генерация вопросов и проверка ответов.
 * Сами запросы идут через сервер, здесь только описания моделей.
 */
class AiModelRegistry(
    val generationModels: List<AiModelInfo>,
    val evaluationModels: List<AiModelInfo>
) {
    val defaultGenerationModelId: String = generationModels.first().id
    val defaultEvaluationModelId: String = evaluationModels.first().id

    init {
        require(generationModels.isNotEmpty()) { "Нужна хотя бы одна модель генерации" }
        require(evaluationModels.isNotEmpty()) { "Нужна хотя бы одна модель проверки" }
    }
}
