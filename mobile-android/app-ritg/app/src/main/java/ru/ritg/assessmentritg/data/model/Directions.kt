package ru.ritg.assessmentritg.data.model

object Directions {
    val list = listOf(
        "Административное управление",
        "Финансы и бухгалтерский учёт",
        "Информационные технологии",
        "Методическая работа",
        "Управление персоналом",
        "Проектная деятельность",
        "Правовое обеспечение"
    )

    val default: String get() = list.first()
}
