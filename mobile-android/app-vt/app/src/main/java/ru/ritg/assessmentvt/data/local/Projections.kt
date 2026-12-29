package ru.ritg.assessmentvt.data.local

// Проекции для экранов: JOIN-запросы возвращают готовые строки, а не сущности.
// Имена полей совпадают с алиасами в DAO.

// Пользователь вместе с названием направления (список админа, профиль).
data class UserRow(
    val id: String,
    val fullName: String,
    val email: String,
    val role: UserRole,
    val status: UserStatus,
    val directionId: String?,
    val directionTitle: String?,
    val isProtected: Boolean,
    val emailVerifiedAt: Long?,
    val lastLoginAt: Long?
)

// Тест, доступный студенту: тест, предмет и лучший результат.
data class AssessmentCard(
    val assessmentId: String,
    val subjectId: String,
    val title: String,
    val description: String?,
    val availableUntil: Long?,
    val durationMinutes: Int,
    val questionsCount: Int,
    val status: AssessmentStatus,
    val passingScore: Double,
    val bestPercent: Int?
)

// Предмет глазами студента: название и число доступных тестов.
data class StudentSubjectCard(
    val subjectId: String,
    val title: String,
    val description: String?,
    val testsCount: Int
)

// Предмет вместе с основным тестом, для панели администратора.
data class SubjectCard(
    val subjectId: String,
    val assessmentId: String,
    val title: String,
    val description: String?,
    val availableUntil: Long?,
    val durationMinutes: Int,
    val questionsCount: Int,
    val status: AssessmentStatus,
    val isSubjectActive: Boolean
)

// Финальная оценка ответа со снимком вопроса, для разбора в админке.
data class AnswerReviewRow(
    val evaluationId: String,
    val attemptId: String,
    val userId: String,
    val assessmentId: String,
    val questionId: String?,
    // Позиция вопроса в попытке: разбор идёт в порядке теста, а не проверки.
    val position: Int = 0,
    val questionText: String,
    val userAnswer: String,
    val score: Double?,
    val maxScore: Double,
    val feedback: String?,
    val needsReview: Boolean,
    val createdAt: Long
)

// Оценка одного ключевого пункта (evaluation_points) для разбора ответа.
data class EvaluationPointRow(
    val evaluationId: String,
    val position: Int,
    val pointText: String,
    val status: PointStatus,
    val evidence: String?
)

// Сводка для профиля студента.
data class StudentStats(
    val attempts: Int,
    val passedAssessments: Int,
    val averagePercent: Int?
)
