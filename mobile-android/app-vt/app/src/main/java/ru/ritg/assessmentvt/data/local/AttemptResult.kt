package ru.ritg.assessmentvt.data.local

/**
 * Результат попытки вместе с данными пользователя и дисциплины.
 * Возвращается JOIN-запросом для админской статистики.
 */
data class AttemptResult(
    val id: Long,
    val userId: Int,
    val disciplineId: Int,
    val score: Int,
    val questionsTotal: Int,
    val questionsAnswered: Int,
    val startedAt: Long,
    val finishedAt: Long,
    val userName: String?,
    val userEmail: String?,
    val userDirection: String?,
    val subjectTitle: String?
)
