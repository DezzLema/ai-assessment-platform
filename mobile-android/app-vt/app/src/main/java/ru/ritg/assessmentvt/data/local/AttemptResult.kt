package ru.ritg.assessmentvt.data.local

// Результат попытки вместе с данными пользователя и теста.
// Приходит JOIN-запросом для статистики администратора.
data class AttemptResult(
    val id: String,
    val userId: String,
    // ID теста (assessments.id): в интерфейсе это и есть дисциплина.
    val disciplineId: String,
    // null - сервер ещё не выставил балл, попытка ждёт ручной проверки.
    val score: Int? = null,
    val questionsTotal: Int,
    val questionsAnswered: Int,
    val startedAt: Long,
    val finishedAt: Long,
    val userName: String?,
    val userEmail: String?,
    val userDirection: String?,
    val subjectTitle: String?,
    // Название теста внутри предмета.
    val assessmentTitle: String? = null,
    // Сервер ещё не подтвердил баллы: в статистике показываем ожидание проверки.
    val needsReview: Boolean = false
)
