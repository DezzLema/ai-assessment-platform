package ru.ritg.assessmentvt.data.ai.ollama

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Минимальный клиент родного API Ollama (/api/chat, /api/tags).
 * Повторяет поведение llm.py: JSON по схеме, флаг think, повтор без рассуждений
 * при пустом ответе, вырезание  thinking-блоков.
 */
class OllamaClient {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(300, TimeUnit.SECONDS)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    /** Модели без режима рассуждений: запоминаем, чтобы не тратить запрос на отказ. */
    @Volatile
    private var thinkingUnsupportedFor: String? = null

    suspend fun chat(
        settings: OllamaSettings,
        messages: List<OllamaMessage>,
        schema: JsonObject?,
        think: Boolean,
        options: OllamaOptions
    ): String = withContext(Dispatchers.IO) {
        require(settings.baseUrl.isNotBlank()) { "Не задан адрес Ollama" }
        require(settings.model.isNotBlank()) { "Не задана модель Ollama" }

        var thinking = think && settings.model != thinkingUnsupportedFor
        var answer = try {
            requestChat(settings, messages, schema, thinking, options)
        } catch (e: OllamaException) {
            if (thinking && e.isThinkingUnsupported()) {
                thinkingUnsupportedFor = settings.model
                thinking = false
                requestChat(settings, messages, schema, false, options)
            } else {
                throw e
            }
        }

        if (thinking && answer.isBlank()) {
            answer = requestChat(settings, messages, schema, false, options)
        }
        answer
    }

    private fun OllamaException.isThinkingUnsupported(): Boolean =
        message?.contains("does not support thinking", ignoreCase = true) == true

    suspend fun listModels(baseUrl: String): List<String> = withContext(Dispatchers.IO) {
        if (baseUrl.isBlank()) throw OllamaException("Не задан адрес Ollama")
        val body = execute(baseUrl.trimEnd('/') + "/api/tags", null)
        val parsed = runCatching { json.decodeFromString<OllamaTagsResponse>(body) }
            .getOrElse { throw OllamaException("Ollama вернула неожиданный ответ") }
        parsed.models.map { it.name.ifBlank { it.model } }.filter { it.isNotBlank() }
    }

    fun parseJsonObject(text: String): JsonObject {
        val cleaned = text.replace(Regex("(?s) thinking.*?(</think>|$)"), "")
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) {
            throw OllamaException("Модель вернула ответ без JSON")
        }
        return runCatching { json.parseToJsonElement(cleaned.substring(start, end + 1)).jsonObject }
            .getOrElse { throw OllamaException("Модель вернула некорректный JSON") }
    }

    private fun requestChat(
        settings: OllamaSettings,
        messages: List<OllamaMessage>,
        schema: JsonObject?,
        think: Boolean,
        options: OllamaOptions
    ): String {
        val payload = OllamaChatRequest(
            model = settings.model,
            messages = messages,
            think = think,
            format = schema,
            options = options
        )
        val body = execute(
            settings.baseUrl.trimEnd('/') + "/api/chat",
            json.encodeToString(OllamaChatRequest.serializer(), payload)
        )
        val parsed = runCatching { json.decodeFromString<OllamaChatResponse>(body) }
            .getOrElse { throw OllamaException("Ollama вернула неожиданный ответ") }
        return parsed.message?.content.orEmpty()
    }

    private fun execute(url: String, payload: String?): String {
        val builder = Request.Builder().url(url)
        if (payload != null) {
            builder.post(payload.toRequestBody(JSON_MEDIA_TYPE))
        } else {
            builder.get()
        }
        return try {
            http.newCall(builder.build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw OllamaException(
                        "Ollama ответила HTTP ${response.code}: ${text.take(300)}"
                    )
                }
                text
            }
        } catch (e: OllamaException) {
            throw e
        } catch (e: Exception) {
            throw OllamaException(
                "Сервер модели недоступен по адресу $url: ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    private companion object {
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
