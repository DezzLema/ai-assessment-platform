package ru.ritg.assessmentritg.data.model

data class ExamState(
    val questions: List<Question> = emptyList(),
    val answers: Map<String, String> = emptyMap(),
    /** Вопросы, отмеченные «Пропустить» — их статус хранится и уходит на сервер. */
    val skippedQuestionIds: Set<String> = emptySet(),
    /** Просмотренные вопросы: нужны, чтобы восстановить прогресс после закрытия. */
    val visitedQuestionIds: Set<String> = emptySet(),
    val currentQuestionIndex: Int = 0,
    val timeLeftSeconds: Int = 0,
    val isFinished: Boolean = false,
    val score: Int? = null,
    val isLoading: Boolean = true,
    val disciplineTitle: String = "",

    val isChecking: Boolean = false,
    val checkedCount: Int = 0,
    val totalToCheck: Int = 0,
    val results: List<QuestionResult> = emptyList(),

    /** Сервер ещё не подтвердил баллы: показываем «ожидает проверки», а не оценку. */
    val needsReview: Boolean = false,
    /** Оценка с сервера (A/B/C/D или 5/4/3/2 — как принято в контуре). */
    val gradeCode: String? = null,
    val earnedPoints: Double? = null,
    val maxPoints: Double? = null,
    /** Попытка сохранена локально, но не ушла на сервер (нет сети). */
    val isOffline: Boolean = false,
    val errorMessage: String? = null
)

data class QuestionResult(
    val questionId: String,
    val score: Int,
    val maxScore: Int,
    val feedback: String,
    val hasAnswer: Boolean,
    val skipped: Boolean = false
)
