package ru.ritg.assessmentvt.data.model

// Направление подготовки из начального наполнения БД.
data class DirectionSeed(
    val code: String,
    val title: String
)

// Список направлений кафедры ВТ. В БД они лежат в таблице directions и правятся админом,
// здесь только значения по умолчанию для первичного заполнения.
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
