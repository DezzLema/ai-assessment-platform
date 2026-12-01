package ru.ritg.assessmentritg.data.ai

import ru.ritg.assessmentritg.data.repository.AnswerEvaluator

/**
 * Реестр доступных ИИ-моделей.
 *
 * Чтобы подключить реальную модель:
 * 1. Реализуйте [QuestionGenerator] и/или [AnswerEvaluator].
 * 2. Добавьте модель в [generationModels]/[evaluationModels] и в соответствующую map.
 * 3. Всё остальное (выбор в админке, генерация, проверка) подхватится автоматически.
 */
class AiModelRegistry(
    val generationModels: List<AiModelInfo>,
    private val generators: Map<String, QuestionGenerator>,
    val evaluationModels: List<AiModelInfo>,
    private val evaluators: Map<String, AnswerEvaluator>
) {
    val defaultGenerationModelId: String = generationModels.first().id
    val defaultEvaluationModelId: String = evaluationModels.first().id

    init {
        require(generationModels.isNotEmpty()) { "Нужна хотя бы одна модель генерации" }
        require(evaluationModels.isNotEmpty()) { "Нужна хотя бы одна модель проверки" }
        require(generators.containsKey(defaultGenerationModelId)) {
            "Для модели генерации ${defaultGenerationModelId} нет реализации"
        }
        require(evaluators.containsKey(defaultEvaluationModelId)) {
            "Для модели проверки ${defaultEvaluationModelId} нет реализации"
        }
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
