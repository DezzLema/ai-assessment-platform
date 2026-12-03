package ru.ritg.assessmentvt.data.repository

import ru.ritg.assessmentvt.data.model.PointEvaluation
import ru.ritg.assessmentvt.data.model.Question

interface AnswerEvaluator {
    val modelId: String
    val modelTitle: String

    /**
     * Оценивает ответ пользователя на вопрос.
     * @param question Вопрос, на который отвечал пользователь.
     * @param userAnswer Текст ответа пользователя.
     * @return Результат оценки (балл и комментарий).
     */
    suspend fun evaluate(question: Question, userAnswer: String): EvaluationResult
}

data class EvaluationResult(
    val score: Double, // дробный балл: 0.5 — частично верный ответ
    val maxScore: Int,
    val feedback: String, // Комментарий от "ИИ" (например, "Верно, но не хватает деталей")
    val points: List<PointEvaluation> = emptyList(), // Разбор по ключевым пунктам
    /** Ответ стоит показать преподавателю: cite не совпал с текстом ответа и т.п. */
    val needsReview: Boolean = false
)
