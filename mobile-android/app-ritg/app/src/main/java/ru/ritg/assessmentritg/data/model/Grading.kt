package ru.ritg.assessmentritg.data.model

object Grading {

    const val PASS_SCORE = 60

    fun gradeFor(score: Int): Grade = when {
        score >= 85 -> Grade.A
        score >= 70 -> Grade.B
        score >= PASS_SCORE -> Grade.C
        else -> Grade.D
    }
}

enum class Grade(val shortLabel: String, val label: String) {
    A("A", "Высокий уровень"),
    B("B", "Достаточный уровень"),
    C("C", "Базовый уровень"),
    D("D", "Не пройдено")
}
