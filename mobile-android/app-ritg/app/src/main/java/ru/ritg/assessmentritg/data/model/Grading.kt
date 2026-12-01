package ru.ritg.assessmentritg.data.model

/**
 * Общие правила оценки сотрудников.
 *
 * Уровни A–D вместо школьных «5/4/3/2»: в портале оценивается не успеваемость,
 * а подтверждённый уровень знаний по аттестации.
 */
object Grading {
    /** Минимальный процент, с которого аттестация считается пройденной. */
    const val PASS_SCORE = 60

    /** Уровень по проценту выполнения. */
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
