package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Направление/отдел из серверного справочника `/api/mobile/bootstrap`.
 * Локальная копия нужна, чтобы отправлять на сервер `direction_code` / `direction_id`
 * при регистрации, создании пользователя и изменении профиля.
 */
@Entity(tableName = "directions")
data class DirectionEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val externalId: String = "",
    val code: String = "",
    val title: String = "",
    val sortOrder: Int = 0,
    val isActive: Boolean = true
)
