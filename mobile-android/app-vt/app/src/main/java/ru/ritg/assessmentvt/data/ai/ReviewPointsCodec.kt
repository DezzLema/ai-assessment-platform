package ru.ritg.assessmentvt.data.ai

import kotlinx.serialization.json.Json
import ru.ritg.assessmentvt.data.model.PointEvaluation

/** Список оценок по ключевым пунктам в строку для Room и обратно. */
object ReviewPointsCodec {

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(points: List<PointEvaluation>): String =
        if (points.isEmpty()) "" else json.encodeToString(points)

    fun decode(raw: String): List<PointEvaluation> =
        if (raw.isBlank()) {
            emptyList()
        } else {
            runCatching { json.decodeFromString<List<PointEvaluation>>(raw) }
                .getOrDefault(emptyList())
        }
}
