package ru.ritg.assessmentvt.data.model

data class User(
    val id: String,
    val fullName: String,
    val email: String,
    val role: String, // "STUDENT" (Пользак), "TEACHER" (Препод), "ADMIN" (Админ)
    val direction: String = "" // Направление (для пользака)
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
    val materials: List<Material>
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
    val maxScore: Int = 1
)

data class Answer(
    val questionId: String,
    val text: String
)