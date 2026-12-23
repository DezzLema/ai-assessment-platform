package ru.ritg.assessmentritg.data.repository

import ru.ritg.assessmentritg.data.remote.AttemptQuestionDto

/** Тексты экрана теста, которые не должны расходиться с серверным контрактом. */
object ExamMessages {
    /**
     * Вопросов нет в банке. Генерация выполняется только на сервере, поэтому
     * приложение не пытается придумать вопросы само.
     */
    const val EMPTY_BANK =
        "Вопросы ещё не добавлены. Администратор может сгенерировать их по материалу"

    /** Сервер ещё не вернул балл и комментарий по ответу. */
    const val PENDING_REVIEW = "Ожидает проверки"

    const val SKIPPED = "Вопрос пропущен"
    const val NO_ANSWER = "Ответ не дан"
}

/** Итог проверки одного ответа: от сервера либо состояние «ещё не проверено». */
data class QuestionGrading(
    val score: Double?,
    val maxScore: Double,
    val feedback: String,
    val needsReview: Boolean
)

/**
 * Сопоставляет ответ сервера на снимок попытки с вопросом.
 *
 * Сервер проверяет ответы облачной моделью и возвращает `score`/`feedback` по каждому
 * вопросу (`AttemptQuestionDto`). Пока ответа нет, вопрос помечается «Ожидает проверки»,
 * а не оценивается локально.
 */
object ServerQuestionGradingMapper {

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

/**
 * Авторитетный результат попытки, который вернул сервер после загрузки снимка.
 * Бэкенд пересчитывает баллы сам (docs/exam-flow.md §5.2), клиент обязан показать
 * именно эти значения, а не собственные.
 */
data class ServerGrading(
    val percent: Double?,
    val gradeCode: String?,
    val earnedPoints: Double?,
    val maxPoints: Double?,
    val needsReview: Boolean,
    /** Балл и комментарий по каждому вопросу: основа разбора ответов на клиенте. */
    val questions: List<AttemptQuestionDto> = emptyList()
)
