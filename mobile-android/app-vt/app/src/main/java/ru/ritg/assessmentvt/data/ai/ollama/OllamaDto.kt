package ru.ritg.assessmentvt.data.ai.ollama

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
data class OllamaMessage(
    val role: String,
    val content: String
)

@Serializable
data class OllamaOptions(
    val temperature: Double = 0.2,
    @SerialName("num_predict") val numPredict: Int = 512,
    @SerialName("num_ctx") val numCtx: Int = 8192
)

@Serializable
data class OllamaChatRequest(
    val model: String,
    val messages: List<OllamaMessage>,
    val stream: Boolean = false,
    val think: Boolean = false,
    val format: JsonObject? = null,
    val options: OllamaOptions = OllamaOptions()
)

@Serializable
data class OllamaChatResponse(
    val message: OllamaMessage? = null,
    val model: String? = null
)

@Serializable
data class OllamaTagsResponse(
    val models: List<OllamaTag> = emptyList()
)

@Serializable
data class OllamaTag(
    val name: String = "",
    val model: String = ""
)

/** Настройки подключения к Ollama, которые админ задаёт в разделе «ИИ». */
data class OllamaSettings(
    val baseUrl: String,
    val model: String,
    val language: String = DEFAULT_LANGUAGE
) {
    companion object {
        const val DEFAULT_BASE_URL = "http://10.0.2.2:11434"
        const val DEFAULT_MODEL = "qwen3.5:4b"
        const val DEFAULT_LANGUAGE = "the same language as the material"
    }
}

class OllamaException(message: String) : Exception(message)
