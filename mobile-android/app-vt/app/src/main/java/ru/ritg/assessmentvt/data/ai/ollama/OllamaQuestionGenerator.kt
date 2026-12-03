package ru.ritg.assessmentvt.data.ai.ollama

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import ru.ritg.assessmentvt.data.ai.AiSettingsRepository
import ru.ritg.assessmentvt.data.ai.GeneratedQuestion
import ru.ritg.assessmentvt.data.ai.PromptRepository
import ru.ritg.assessmentvt.data.ai.QuestionGenerationRequest
import ru.ritg.assessmentvt.data.ai.QuestionGenerator
import ru.ritg.assessmentvt.data.model.QuestionPoint
import java.io.File

/**
 * Генерация вопросов локальной моделью Ollama по промптам модуля ai-agent:
 * материал режется на фрагменты, по каждому задаётся вопрос с ключевыми пунктами
 * и дословными цитатами, цитаты проверяются по тексту.
 */
class OllamaQuestionGenerator(
    private val client: OllamaClient,
    private val settingsRepository: AiSettingsRepository,
    private val extractor: MaterialTextExtractor,
    private val prompts: PromptRepository
) : QuestionGenerator {

    override val modelId: String = MODEL_ID
    override val modelTitle: String = "Ollama · локальная модель"

    override suspend fun generate(request: QuestionGenerationRequest): List<GeneratedQuestion> {
        val settings = settingsRepository.ollamaSettings.first()

        val materialText = request.materials
            .mapNotNull { source ->
                extractor.extract(File(source.filePath), source.mimeType, source.fileName)
            }
            .joinToString("\n\n")
            .trim()

        if (materialText.length < TextPipeline.MIN_CHUNK_CHARS) {
            throw IllegalStateException(
                "Не удалось прочитать текст материалов. Поддерживаются PDF, DOCX, PPTX, TXT и MD."
            )
        }

        val (chunks, targets) = withContext(Dispatchers.Default) {
            val parsed = TextPipeline.splitChunks(materialText)
            val candidates = minOf(
                parsed.count { TextPipeline.isMeaningful(it) },
                maxOf(request.count * 3, request.count + 2)
            )
            parsed to TextPipeline.pickChunks(parsed, candidates)
        }
        if (targets.isEmpty()) {
            throw IllegalStateException("В материалах слишком мало связного текста для вопросов")
        }

        val generated = mutableListOf<GeneratedQuestion>()
        val existing = mutableListOf<String>()
        val systemPrompt = prompts.body(PromptCodes.QUESTION_GENERATION) ?: GENERATION_SYSTEM_PROMPT
        targets.forEach { chunk ->
            if (generated.size >= request.count) return@forEach
            val question = generateForChunk(chunk, existing, settings, systemPrompt) ?: return@forEach
            generated += question
            existing += question.text
        }

        if (generated.isEmpty()) {
            throw IllegalStateException("Модель не смогла составить вопросы по этим материалам")
        }
        return generated.take(request.count)
    }

    private suspend fun generateForChunk(
        chunk: String,
        existing: List<String>,
        settings: OllamaSettings,
        systemPrompt: String
    ): GeneratedQuestion? {
        var fallback: GeneratedQuestion? = null

        repeat(MAX_ATTEMPTS) {
            val raw = client.chat(
                settings = settings,
                messages = generationMessages(chunk, existing, settings.language, systemPrompt),
                schema = QUESTION_SCHEMA,
                think = true,
                options = GENERATION_OPTIONS
            )
            val data = try {
                client.parseJsonObject(raw)
            } catch (e: OllamaException) {
                return@repeat
            }

            val text = data["question"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            val rawPoints = data["points"]?.jsonArray ?: return@repeat
            if (text.isEmpty() && rawPoints.isEmpty()) return null

            val points = rawPoints
                .mapNotNull { element ->
                    val point = element.jsonObject
                    val pointText = point["text"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    val quote = point["quote"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                    if (TextPipeline.isStatement(pointText) && TextPipeline.quoteIn(chunk, quote)) {
                        pointText to quote
                    } else {
                        null
                    }
                }
                .mapIndexed { index, (pointText, quote) ->
                    QuestionPoint(id = index + 1, text = pointText, quote = quote)
                }

            if (text.isEmpty() || points.size < MIN_POINTS || TextPipeline.isMetaQuestion(text)) {
                return@repeat
            }

            val candidate = GeneratedQuestion(text = text, points = points)
            if (TextPipeline.isAcceptableQuestion(text)) return candidate
            if (fallback == null) fallback = candidate
        }

        return fallback
    }

    companion object {
        const val MODEL_ID = "ollama-generator"
        private const val MAX_ATTEMPTS = 3
        private const val MIN_POINTS = 2

        private val GENERATION_OPTIONS = OllamaOptions(
            temperature = 0.6,
            numPredict = 6000,
            numCtx = 8192
        )
    }
}
