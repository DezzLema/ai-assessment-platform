package ru.ritg.assessmentritg.data.ai

/**
 * Список моделей ИИ для подписей на экране настроек.
 *
 * В app-ritg генерация вопросов и проверка ответов выполняются сервером (ai-agent)
 * облачной моделью, поэтому здесь регистрируются только описания моделей, а локальных
 * реализаций нет. Рабочий список моделей приходит с сервера (bootstrap/`/api/mobile/ai`)
 * и показывается на экране; реестр задаёт подписи, пока сервер не ответил.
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

    fun generationModelTitle(id: String?): String =
        generationModels.firstOrNull { it.id == id }?.title ?: generationModels.first().title

    fun evaluationModelTitle(id: String?): String =
        evaluationModels.firstOrNull { it.id == id }?.title ?: evaluationModels.first().title
}
