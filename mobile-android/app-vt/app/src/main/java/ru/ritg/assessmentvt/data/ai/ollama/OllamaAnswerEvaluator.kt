package ru.ritg.assessmentvt.data.ai.ollama

import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ru.ritg.assessmentvt.data.ai.AiSettingsRepository
import ru.ritg.assessmentvt.data.ai.PromptRepository
import ru.ritg.assessmentvt.data.model.PointEvaluation
import ru.ritg.assessmentvt.data.model.Question
import ru.ritg.assessmentvt.data.repository.AnswerEvaluator
import ru.ritg.assessmentvt.data.repository.EvaluationResult

/**
 * Проверка ответов локальной моделью Ollama по промптам ai-agent:
 * модель оценивает каждый ключевой пункт (full/partial/none), балл считает код.
 */
class OllamaAnswerEvaluator(
    private val client: OllamaClient,
    private val settingsRepository: AiSettingsRepository,
    private val prompts: PromptRepository
) : AnswerEvaluator {

    override val modelId: String = MODEL_ID
    override val modelTitle: String = "Ollama · локальная модель"

    override suspend fun evaluate(question: Question, userAnswer: String): EvaluationResult {
        val settings = settingsRepository.ollamaSettings.first()
        val answer = userAnswer.trim()

        if (answer.isEmpty() || TextPipeline.isRefusal(answer)) {
            return EvaluationResult(score = 0.0, maxScore = question.maxScore, feedback = "")
        }
        if (question.points.isEmpty()) {
            return gradeFreeForm(question, answer, settings)
        }
        return gradeByPoints(question, answer, settings)
    }

    private suspend fun gradeByPoints(
        question: Question,
        answer: String,
        settings: OllamaSettings
    ): EvaluationResult {
        val raw = client.chat(
            settings = settings,
            messages = gradingMessages(
                question = question.text,
                points = question.points,
                answer = answer,
                language = settings.language,
                systemPrompt = prompts.body(PromptCodes.ANSWER_EVALUATION) ?: GRADING_SYSTEM_PROMPT
            ),
            schema = GRADE_SCHEMA,
            think = false,
            options = GRADING_OPTIONS
        )

        val data = try {
            client.parseJsonObject(raw)
        } catch (e: OllamaException) {
            return EvaluationResult(
                score = 0.0,
                maxScore = question.maxScore,
                feedback = "Не удалось проверить ответ: модель вернула некорректный результат"
            )
        }

        val statuses = mutableMapOf<Int, Pair<String, String>>()
        data["points"]?.jsonArray?.forEach { element ->
            val point = element.jsonObject
            val id = point["id"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: return@forEach
            val status = point["status"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val evidence = point["evidence"]?.jsonPrimitive?.contentOrNull.orEmpty()
            statuses[id] = status to evidence
        }

        var total = 0.0
        var needsReview = false
        val evaluations = mutableListOf<PointEvaluation>()
        question.points.forEach { point ->
            val entry = statuses[point.id]
            val status = entry?.first?.takeIf { it in WEIGHTS } ?: "none"
            val evidence = if (status == "none") "" else entry?.second.orEmpty()
            if (status != "none" && !TextPipeline.evidenceIn(answer, evidence)) {
                needsReview = true
            }
            total += WEIGHTS[status] ?: 0.0
            evaluations += PointEvaluation(id = point.id, status = status, evidence = evidence)
        }

        val fraction = total / question.points.size
        val comment = data["comment"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val feedback = buildString {
            if (comment.isNotEmpty()) append(comment)
            if (needsReview) {
                if (isNotEmpty()) append(' ')
                append("Ответ стоит показать преподавателю.")
            }
        }

        return EvaluationResult(
            score = fraction * question.maxScore,
            maxScore = question.maxScore,
            feedback = feedback,
            points = evaluations,
            needsReview = needsReview
        )
    }

    private suspend fun gradeFreeForm(
        question: Question,
        answer: String,
        settings: OllamaSettings
    ): EvaluationResult {
        val raw = client.chat(
            settings = settings,
            messages = freeGradingMessages(
                question = question.text,
                answer = answer,
                language = settings.language,
                systemPrompt = prompts.body(PromptCodes.ANSWER_EVALUATION_FREE)
                    ?: FREE_GRADING_SYSTEM_PROMPT
            ),
            schema = FREE_GRADE_SCHEMA,
            think = false,
            options = GRADING_OPTIONS
        )
        val data = try {
            client.parseJsonObject(raw)
        } catch (e: OllamaException) {
            return EvaluationResult(
                score = 0.0,
                maxScore = question.maxScore,
                feedback = "Не удалось проверить ответ: модель вернула некорректный результат"
            )
        }

        val fraction = (data["score"]?.jsonPrimitive?.doubleOrNull ?: 0.0).coerceIn(0.0, 1.0)
        val comment = data["comment"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()

        return EvaluationResult(
            score = fraction * question.maxScore,
            maxScore = question.maxScore,
            feedback = comment
        )
    }

    companion object {
        const val MODEL_ID = "ollama-evaluator"
        private val WEIGHTS = mapOf("full" to 1.0, "partial" to 0.5, "none" to 0.0)
        private val GRADING_OPTIONS = OllamaOptions(
            temperature = 0.2,
            numPredict = 512,
            numCtx = 8192
        )
    }
}
