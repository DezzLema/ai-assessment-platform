package ru.ritg.assessmentritg.data.local

/**
 * Результат попытки вместе с данными сотрудника и аттестации.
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
