package ru.ritg.assessmentritg.data.model

/**
 * Направления подготовки кафедры ВТ, которые создаются при инициализации БД.
 *
 * В самой БД направления лежат в таблице `directions` и могут редактироваться
 * администратором; этот список — только первоначальное наполнение (docs §9).
 */
data class DirectionSeed(
    val code: String,
    val title: String
)

object DirectionsCatalog {

    val vt: List<DirectionSeed> = listOf(
        DirectionSeed(code = "admin", title = "Административное управление"),
        DirectionSeed(code = "finance", title = "Финансы и бухгалтерский учёт"),
        DirectionSeed(code = "it", title = "Информационные технологии"),
        DirectionSeed(code = "method", title = "Методическая работа"),
        DirectionSeed(code = "hr", title = "Управление персоналом"),
        DirectionSeed(code = "project", title = "Проектная деятельность"),
        DirectionSeed(code = "legal", title = "Правовое обеспечение")
    )

    val default: DirectionSeed get() = vt.first()
}
