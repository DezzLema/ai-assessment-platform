package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Учётная запись. [externalId] — публичный UUID на сервере (Laravel), он же идентификатор
 * в мобильном API. Локальный [id] остаётся целочисленным ключом Room и связывает таблицы.
 */
@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val fullName: String,
    val email: String,
    val password: String,
    val role: String,
    val direction: String = "",
    val externalId: String = ""
)
