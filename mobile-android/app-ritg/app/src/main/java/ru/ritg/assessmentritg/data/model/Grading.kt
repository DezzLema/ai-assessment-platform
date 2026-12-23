package ru.ritg.assessmentritg.data.model

/**
 * Общие правила оценивания.
 */
object Grading {
    /** Минимальный процент, с которого дисциплина считается сданной. */
    const val PASS_SCORE = 60

    /** Оценка по 5-балльной шкале на основе процента. */
    fun gradeFor(score: Int): Grade = when {
        score >= 85 -> Grade.EXCELLENT
        score >= 70 -> Grade.GOOD
        score >= PASS_SCORE -> Grade.SATISFACTORY
        else -> Grade.FAILED
    }
}

enum class Grade(val shortLabel: String, val label: String) {
    EXCELLENT("5", "Отлично"),
    GOOD("4", "Хорошо"),
    SATISFACTORY("3", "Удовлетворительно"),
    FAILED("2", "Неудовлетворительно")
}
