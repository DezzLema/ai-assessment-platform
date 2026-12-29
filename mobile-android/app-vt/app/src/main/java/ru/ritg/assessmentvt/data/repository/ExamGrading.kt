package ru.ritg.assessmentvt.data.repository

import ru.ritg.assessmentvt.data.remote.AttemptQuestionDto

// Тексты экрана теста, сверенные с серверным контрактом.
object ExamMessages {
    // Вопросов нет в банке. Генерация идёт только на сервере,
    // приложение вопросы не придумывает.
    const val EMPTY_BANK =
        "Вопросы ещё не добавлены. Администратор может сгенерировать их по материалу"

    // Сервер ещё не вернул балл и комментарий по ответу.
    const val PENDING_REVIEW = "Ожидает проверки"

    const val SKIPPED = "Вопрос пропущен"
    const val NO_ANSWER = "Ответ не дан"
}

// Итог проверки одного ответа: от сервера либо «ещё не проверено».
data class QuestionGrading(
    val score: Double?,
    val maxScore: Double,
    val feedback: String,
    val needsReview: Boolean
)

// Сопоставляет ответ сервера на снимок попытки с вопросом. Сервер возвращает
// score и feedback по каждому вопросу, локально ничего не считаем.
object ServerQuestionGradingMapper {

    // Собирает итог по вопросу из ответа сервера.
    fun map(
        server: AttemptQuestionDto?,
        maxScore: Double,
        skipped: Boolean,
        hasAnswer: Boolean
    ): QuestionGrading {
        val serverScore = server?.score?.coerceIn(0.0, maxScore)
        val serverFeedback = server?.feedback?.takeIf { it.isNotBlank() }

        val feedback = serverFeedback ?: when {
            !hasAnswer && skipped -> ExamMessages.SKIPPED
            !hasAnswer -> ExamMessages.NO_ANSWER
            else -> ExamMessages.PENDING_REVIEW
        }
        val score = when {
            serverScore != null -> serverScore
            hasAnswer -> null
            else -> 0.0
        }

        return QuestionGrading(
            score = score,
            maxScore = maxScore,
            feedback = feedback,
            // Без ответа вопрос не требует проверки: балл 0 выставлен системой.
            needsReview = hasAnswer && (serverScore == null || serverFeedback == null)
        )
    }
}

// Авторитетный результат попытки из ответа сервера. Бэкенд пересчитывает баллы сам,
// клиент показывает именно его значения.
data class ServerGrading(
    val percent: Double?,
    val gradeCode: String?,
    val earnedPoints: Double?,
    val maxPoints: Double?,
    val needsReview: Boolean,
    // Балл и комментарий по каждому вопросу: основа разбора ответов.
    val questions: List<AttemptQuestionDto> = emptyList()
)
