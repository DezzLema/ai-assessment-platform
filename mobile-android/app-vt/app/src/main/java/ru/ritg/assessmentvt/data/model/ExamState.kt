package ru.ritg.assessmentvt.data.model

data class ExamState(
    val questions: List<Question> = emptyList(),
    val answers: Map<String, String> = emptyMap(), // questionId -> ответ
    val currentQuestionIndex: Int = 0,
    val timeLeftSeconds: Int = 0,
    val isFinished: Boolean = false,
    val score: Int? = null,
    val isLoading: Boolean = true,
    val disciplineTitle: String = "",
    // ИИ проверяет все ответы после завершения теста
    val isChecking: Boolean = false,
    val checkedCount: Int = 0,
    val totalToCheck: Int = 0,
    val results: List<QuestionResult> = emptyList(),
    // ID начатой попытки в БД.
    val attemptId: String? = null,
    // Почему тест не удалось начать или завершить.
    val errorMessage: String? = null,
    // Сервер ещё не подтвердил баллы, поэтому показываем «ожидает проверки», а не оценку.
    val needsReview: Boolean = false,
    // Оценка с сервера (5/4/3/2), важнее локального расчёта.
    val gradeCode: String? = null,
    // Баллы из ответа сервера.
    val earnedPoints: Double? = null,
    val maxPoints: Double? = null
)

// Результат проверки одного вопроса после завершения теста.
data class QuestionResult(
    val questionId: String,
    val score: Double,
    val maxScore: Int,
    val feedback: String,
    val hasAnswer: Boolean,
    val points: List<PointEvaluation> = emptyList()
)
