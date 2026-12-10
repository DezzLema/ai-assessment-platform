package ru.ritg.assessmentritg.data.local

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
    val subjectTitle: String?,
    /** Сервер ещё не подтвердил баллы — показываем «ожидает проверки». */
    val needsReview: Boolean = false
)
