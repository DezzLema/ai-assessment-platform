package ru.ritg.assessmentritg.data.ai

import ru.ritg.assessmentritg.data.repository.AnswerEvaluator

/**
 * Список моделей ИИ для экрана настроек.
 *
 * В app-ritg генерация вопросов и проверка ответов выполняются сервером (ai-agent),
 * поэтому здесь регистрируются только описания («серверная модель»), а локальных
 * реализаций нет. Классы-заглушки (Mock*) остаются в коде как образец, но в DI не
 * подключаются и в интерфейсе не появляются.
 */
class AiModelRegistry(
    val generationModels: List<AiModelInfo>,
    private val generators: Map<String, QuestionGenerator> = emptyMap(),
    val evaluationModels: List<AiModelInfo>,
    private val evaluators: Map<String, AnswerEvaluator> = emptyMap()
) {
    val defaultGenerationModelId: String = generationModels.first().id
    val defaultEvaluationModelId: String = evaluationModels.first().id

    init {
        require(generationModels.isNotEmpty()) { "Нужна хотя бы одна модель генерации" }
        require(evaluationModels.isNotEmpty()) { "Нужна хотя бы одна модель проверки" }
    }

    fun questionGenerator(id: String): QuestionGenerator =
        generators[id] ?: generators.getValue(defaultGenerationModelId)

    fun answerEvaluator(id: String): AnswerEvaluator =
        evaluators[id] ?: evaluators.getValue(defaultEvaluationModelId)

    fun generationModelTitle(id: String): String =
        generationModels.firstOrNull { it.id == id }?.title ?: generationModels.first().title

    fun evaluationModelTitle(id: String): String =
        evaluationModels.firstOrNull { it.id == id }?.title ?: evaluationModels.first().title
}
