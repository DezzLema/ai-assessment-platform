package ru.ritg.assessmentritg.data.model

import kotlinx.serialization.Serializable

data class User(
    val id: String,
    val fullName: String,
    val email: String,
    val role: String, // "student" (Пользак), "teacher" (Препод), "admin" (Админ)
    val direction: String = "" // Направление (для пользака)
)

data class SubjectFolder(
    val id: String,
    val title: String,
    val description: String,
    val testsCount: Int
)

data class Discipline(
    val id: String,
    val title: String,
    val description: String,
    val deadline: String,
    val timeLimitMinutes: Int,
    val questionsCount: Int,
    val bestScore: Int?,
    val status: String,
    val materials: List<Material>,
    /** Дедлайн как UTC-момент: по нему экран решает, доступен ли тест. */
    val availableUntil: Long? = null
)

data class Material(
    val id: String,
    val title: String,
    val type: String,
    val url: String
)

data class Question(
    val id: String,
    val text: String,
    val maxScore: Int = 1,
    val points: List<QuestionPoint> = emptyList()
)

/** Ключевой пункт эталонного ответа с дословной цитатой из материала. */
@Serializable
data class QuestionPoint(
    val id: Int = 0,
    val text: String,
    val quote: String = ""
)

/** Как модель оценила один ключевой пункт ответа студента. */
@Serializable
data class PointEvaluation(
    val id: Int = 0,
    val status: String = "none",
    val evidence: String = ""
)

data class Answer(
    val questionId: String,
    val text: String
)
