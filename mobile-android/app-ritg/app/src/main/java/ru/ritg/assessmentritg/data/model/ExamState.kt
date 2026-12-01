package ru.ritg.assessmentritg.data.model

data class ExamState(
    val questions: List<Question> = emptyList(),
    val answers: Map<String, String> = emptyMap(), // questionId -> ответ
    val currentQuestionIndex: Int = 0,
    val timeLeftSeconds: Int = 0,
    val isFinished: Boolean = false,
    val score: Int? = null,
    val isLoading: Boolean = true,
    val disciplineTitle: String = "",
    // ИИ проверяет все ответы после завершения аттестации
    val isChecking: Boolean = false,
    val checkedCount: Int = 0,
    val totalToCheck: Int = 0,
    val results: List<QuestionResult> = emptyList()
)

/** Результат проверки одного вопроса ИИ после завершения аттестации. */
data class QuestionResult(
    val questionId: String,
    val score: Int,
    val maxScore: Int,
    val feedback: String,
    val hasAnswer: Boolean
)
