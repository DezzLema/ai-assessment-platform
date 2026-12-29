package ru.ritg.assessmentvt.data.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Снимок ключевых пунктов на момент старта попытки.
// Формат взят из схемы БД: массив {position, text, quote, weight}.
// Правка банка вопросов уже начатую попытку не меняет.
@Serializable
data class SnapshotPoint(
    val position: Int,
    val text: String,
    val quote: String = "",
    val weight: Double = 1.0
)

// Сериализация снимка в JSON и обратно.
object AttemptSnapshotCodec {

    private val json = Json { ignoreUnknownKeys = true }

    // Пустой список пишем как "[]", чтобы не зависеть от настроек сериализатора.
    fun encode(points: List<SnapshotPoint>): String =
        if (points.isEmpty()) "[]" else json.encodeToString(points)

    // Битую строку не роняем, а считаем пустым снимком.
    fun decode(raw: String?): List<SnapshotPoint> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<SnapshotPoint>>(raw) }
            .getOrDefault(emptyList())
    }
}
