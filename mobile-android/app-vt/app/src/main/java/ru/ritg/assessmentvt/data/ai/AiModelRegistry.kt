package ru.ritg.assessmentvt.data.ai

// Список моделей для экрана настроек.
// Работа идёт на сервере, локальных реализаций нет: список с сервера приходит
// в bootstrap, а реестр даёт значения по умолчанию и подписи, пока ответа нет.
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
