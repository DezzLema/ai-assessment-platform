package ru.ritg.assessmentritg.data.repository

import ru.ritg.assessmentritg.data.model.Question

interface AnswerEvaluator {
    val modelId: String
    val modelTitle: String

    suspend fun evaluate(question: Question, userAnswer: String): EvaluationResult
}

data class EvaluationResult(
    val score: Int,
    val maxScore: Int,
    val feedback: String
)
