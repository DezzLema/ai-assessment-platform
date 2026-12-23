package ru.ritg.assessmentritg.data.ai

/**
 * Список моделей ИИ для экрана настроек.
 *
 * В app-vt генерация вопросов и проверка ответов выполняются сервером (ai-agent)
 * облачной моделью, поэтому здесь регистрируются только описания моделей, а
 * локальных реализаций нет. Список моделей с сервера (`/api/mobile/ai`) приходит
 * в bootstrap и показывается на экране настроек; реестр задаёт значения по умолчанию
 * и подписи, если сервер ещё не ответил.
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
