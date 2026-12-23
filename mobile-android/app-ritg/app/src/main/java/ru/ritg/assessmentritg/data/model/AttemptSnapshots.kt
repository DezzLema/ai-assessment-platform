package ru.ritg.assessmentritg.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Снимок ключевых пунктов на момент старта попытки.
 *
 * Схема прямо задана в docs/database-schema.md (`attempt_questions.points_snapshot`):
 * массив `{position, text, quote, weight}`. Правка банка вопросов не меняет
 * уже начатую попытку.
 */
@Serializable
data class SnapshotPoint(
    val position: Int,
    val text: String,
    val quote: String = "",
    val weight: Double = 1.0
)

object AttemptSnapshotCodec {

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(points: List<SnapshotPoint>): String =
        if (points.isEmpty()) "[]" else json.encodeToString(points)

    fun decode(raw: String?): List<SnapshotPoint> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<SnapshotPoint>>(raw) }
            .getOrDefault(emptyList())
    }
}
