package ru.ritg.assessmentvt.data.model

data class ExamState(
    val questions: List<Question> = emptyList(),
    val answers: Map<String, String> = emptyMap(), // questionId -> ответ
    val currentQuestionIndex: Int = 0,
    val timeLeftSeconds: Int = 0,
    val isFinished: Boolean = false,
    val score: Int? = null,
    val isLoading: Boolean = true,
    val disciplineTitle: String = ""
)
