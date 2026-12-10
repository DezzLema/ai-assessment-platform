package ru.ritg.assessmentritg.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Аттестация (в API — subject). [externalId] — UUID сервера, [id] — локальный ключ Room.
 * [availableFrom] — «доступ с» в человеческом виде (ДД.ММ.ГГГГ), как и [deadline].
 */
@Entity(tableName = "subjects")
data class SubjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val description: String = "",
    val deadline: String = "",
    @ColumnInfo(defaultValue = "''") val availableFrom: String = "",
    val timeLimitMinutes: Int = 20,
    val questionsCount: Int = 10,
    val externalId: String = ""
)
