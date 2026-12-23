package ru.ritg.assessmentritg.data.local

/**
 * Результат попытки вместе с данными пользователя и теста.
 * Возвращается JOIN-запросом для статистики администратора.
 */
data class AttemptResult(
    val id: String,
    val userId: String,
    /** ID теста (assessments.id) — именно он называется «дисциплиной» в интерфейсе. */
    val disciplineId: String,
    val score: Int,
    val questionsTotal: Int,
    val questionsAnswered: Int,
    val startedAt: Long,
    val finishedAt: Long,
    val userName: String?,
    val userEmail: String?,
    val userDirection: String?,
    val subjectTitle: String?,
    /** Название теста внутри предмета. */
    val assessmentTitle: String? = null,
    /** Сервер ещё не подтвердил баллы — в статистике показываем «ожидает проверки». */
    val needsReview: Boolean = false
)
