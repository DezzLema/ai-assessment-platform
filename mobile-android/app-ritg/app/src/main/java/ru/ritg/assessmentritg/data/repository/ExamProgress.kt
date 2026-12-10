package ru.ritg.assessmentritg.data.repository

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import ru.ritg.assessmentritg.data.local.ExamProgressEntity
import ru.ritg.assessmentritg.data.remote.MobileJson

/** Снимок вопроса в черновике попытки: id — локальный ключ Room, как и в UI. */
@Serializable
data class ExamQuestionSnapshot(
    val id: String,
    val text: String,
    val maxScore: Int
)

/**
 * Состояние незавершённой попытки, которое переживает закрытие приложения:
 * вопросы, ответы, пропущенные/просмотренные вопросы, текущая позиция и сроки.
 */
data class PersistedExamProgress(
    val subjectId: Int,
    val attemptExternalId: String,
    val questions: List<ExamQuestionSnapshot>,
    val answers: Map<String, String>,
    val skipped: Set<String>,
    val visited: Set<String>,
    val currentIndex: Int,
    val startedAt: Long,
    val expiresAt: Long
)

/**
 * Преобразование [PersistedExamProgress] ↔ [ExamProgressEntity].
 *
 * Вынесено отдельным объектом без обращения к Room и Android: маппинг покрыт
 * unit-тестами (в том числе на битые/пустые JSON-поля из старой версии).
 */
object ExamProgressCodec {

    fun encode(progress: PersistedExamProgress): ExamProgressEntity = ExamProgressEntity(
        subjectId = progress.subjectId,
        attemptExternalId = progress.attemptExternalId,
        questionsJson = MobileJson.encodeToString(progress.questions),
        answersJson = buildJsonObject {
            progress.answers.forEach { (questionId, answer) -> put(questionId, answer) }
        }.toString(),
        skippedJson = MobileJson.encodeToString(progress.skipped.toList()),
        visitedJson = MobileJson.encodeToString(progress.visited.toList()),
        currentIndex = progress.currentIndex,
        startedAt = progress.startedAt,
        expiresAt = progress.expiresAt,
        updatedAt = System.currentTimeMillis()
    )

    fun decode(entity: ExamProgressEntity): PersistedExamProgress? {
        val questions = runCatching {
            MobileJson.decodeFromString<List<ExamQuestionSnapshot>>(entity.questionsJson)
        }.getOrDefault(emptyList())
        if (questions.isEmpty()) return null

        val answers = runCatching {
            MobileJson.parseToJsonElement(entity.answersJson).jsonObject
                .mapValues { (_, value) -> value.jsonPrimitive.content }
        }.getOrDefault(emptyMap())

        val skipped = runCatching {
            MobileJson.decodeFromString<List<String>>(entity.skippedJson).toSet()
        }.getOrDefault(emptySet())

        val visited = runCatching {
            MobileJson.decodeFromString<List<String>>(entity.visitedJson).toSet()
        }.getOrDefault(emptySet())

        return PersistedExamProgress(
            subjectId = entity.subjectId,
            attemptExternalId = entity.attemptExternalId,
            questions = questions,
            answers = answers,
            skipped = skipped,
            visited = visited,
            currentIndex = entity.currentIndex.coerceIn(0, questions.lastIndex),
            startedAt = entity.startedAt,
            expiresAt = entity.expiresAt
        )
    }

    /** Остаток времени в секундах (0 — время вышло). */
    fun remainingSeconds(progress: PersistedExamProgress, now: Long): Int =
        ((progress.expiresAt - now) / 1000L).toInt().coerceAtLeast(0)
}
