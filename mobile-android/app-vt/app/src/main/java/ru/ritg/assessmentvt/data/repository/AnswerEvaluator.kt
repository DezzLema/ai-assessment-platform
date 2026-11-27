package ru.ritg.assessmentvt.data.repository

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
    val score: Int, // 0 или 1 (или больше, если система баллов сложнее)
    val maxScore: Int,
    val feedback: String // Комментарий от "ИИ" (например, "Верно, но не хватает деталей")
)
