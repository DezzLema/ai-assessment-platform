package ru.ritg.assessmentvt.data.model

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
        DirectionSeed(
            code = "09.03.01",
            title = "09.03.01 Информатика и вычислительная техника"
        ),
        DirectionSeed(
            code = "09.03.02",
            title = "09.03.02 Информационные системы и технологии"
        ),
        DirectionSeed(
            code = "09.03.03",
            title = "09.03.03 Прикладная информатика"
        ),
        DirectionSeed(
            code = "09.03.04",
            title = "09.03.04 Программная инженерия"
        )
    )

    val default: DirectionSeed get() = vt.first()
}
