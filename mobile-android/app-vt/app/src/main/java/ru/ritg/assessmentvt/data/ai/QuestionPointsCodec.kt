package ru.ritg.assessmentvt.data.ai

import kotlinx.serialization.json.Json
import ru.ritg.assessmentvt.data.model.QuestionPoint

/** Превращает ключевые пункты вопроса в строку для Room и обратно. */
object QuestionPointsCodec {

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(points: List<QuestionPoint>): String =
        if (points.isEmpty()) "" else json.encodeToString(points)

    fun decode(raw: String): List<QuestionPoint> =
        if (raw.isBlank()) {
            emptyList()
        } else {
            runCatching { json.decodeFromString<List<QuestionPoint>>(raw) }
                .getOrDefault(emptyList())
        }
}
