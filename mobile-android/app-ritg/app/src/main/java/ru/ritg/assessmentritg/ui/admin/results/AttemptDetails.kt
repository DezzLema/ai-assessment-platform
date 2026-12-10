package ru.ritg.assessmentritg.ui.admin.results

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import ru.ritg.assessmentritg.data.local.AttemptEntity
import ru.ritg.assessmentritg.data.local.DialogLog
import ru.ritg.assessmentritg.data.remote.MobileJson

/** Ответ сотрудника на один вопрос вместе с вердиктом модели. */
data class AnsweredQuestion(
    val position: Int,
    val text: String,
    val answer: String,
    val score: Double?,
    val maxScore: Double,
    val feedback: String,
    val skipped: Boolean,
    val hasAnswer: Boolean
)

/** Разбор одной попытки: вопросы/ответы, итог сервера и журнал диалога. */
data class AttemptDetails(
    val attemptId: Long,
    val studentName: String,
    val subjectTitle: String,
    val finishedAt: Long,
    val percent: Int?,
    val gradeCode: String?,
    val needsReview: Boolean,
    val questions: List<AnsweredQuestion>,
    val dialog: List<DialogLog>
) {
    val hasAnswers: Boolean get() = questions.any { it.hasAnswer || it.skipped }
}

/**
 * Разбор снимка попытки (`attempts.resultJson`) в модель для админского экрана.
 *
 * Чистая логика без Room: покрыта unit-тестами. Снимок создаётся клиентом и
 * дополняется баллами/комментариями сервера после проверки.
 */
object AttemptDetailsParser {

    fun parse(resultJson: String): List<AnsweredQuestion> {
        if (resultJson.isBlank()) return emptyList()

        return runCatching {
            val root = MobileJson.parseToJsonElement(resultJson).jsonObject
            val array = root["questions"]?.jsonArray ?: return emptyList()

            array.mapIndexedNotNull { index, element ->
                val question = runCatching { element.jsonObject }.getOrNull()
                    ?: return@mapIndexedNotNull null
                val answer = question.text("answer")
                val status = question.text("answerStatus")

                AnsweredQuestion(
                    position = question.number("position")?.toInt() ?: (index + 1),
                    text = question.text("text"),
                    answer = answer,
                    score = question.number("score"),
                    maxScore = question.number("maxScore") ?: 1.0,
                    feedback = question.text("feedback"),
                    skipped = question.flag("skipped") || status == "skipped",
                    hasAnswer = answer.isNotBlank()
                )
            }.sortedBy { it.position }
        }.getOrDefault(emptyList())
    }

    fun details(
        attempt: AttemptEntity,
        studentName: String?,
        subjectTitle: String?,
        dialog: List<DialogLog>
    ): AttemptDetails = AttemptDetails(
        attemptId = attempt.id,
        studentName = studentName?.takeIf { it.isNotBlank() } ?: "Сотрудник #${attempt.userId}",
        subjectTitle = subjectTitle?.takeIf { it.isNotBlank() } ?: "Аттестация #${attempt.disciplineId}",
        finishedAt = attempt.finishedAt,
        percent = attempt.percent?.toInt() ?: attempt.score,
        gradeCode = attempt.gradeCode,
        needsReview = attempt.needsReview,
        questions = parse(attempt.resultJson),
        dialog = dialog
    )

    private fun JsonObject.text(key: String): String {
        val element = this[key] as? JsonPrimitive ?: return ""
        return if (element is JsonNull) "" else element.content
    }

    private fun JsonObject.number(key: String): Double? =
        (this[key] as? JsonPrimitive)?.content?.toDoubleOrNull()

    private fun JsonObject.flag(key: String): Boolean =
        (this[key] as? JsonPrimitive)?.content?.toBooleanStrictOrNull() ?: false
}
