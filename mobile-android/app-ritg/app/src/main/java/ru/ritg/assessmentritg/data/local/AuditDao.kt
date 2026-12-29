package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

/** Аудит действий администраторов и преподавателей. Только добавление записей. */
@Dao
interface AuditDao {

    // Пишет запись аудита.
    @Insert
    suspend fun insert(log: AuditLogEntity)

    // Последние записи журнала.
    @Query("SELECT * FROM audit_logs ORDER BY createdAt DESC LIMIT :limit")
    suspend fun recent(limit: Int = 200): List<AuditLogEntity>

    // История изменений конкретного объекта.
    @Query("SELECT * FROM audit_logs WHERE entityType = :entityType AND entityId = :entityId ORDER BY createdAt DESC")
    suspend fun forEntity(entityType: String, entityId: String): List<AuditLogEntity>

    // Удаляет записи старше указанной даты.
    @Query("DELETE FROM audit_logs WHERE createdAt < :before")
    suspend fun deleteCreatedBefore(before: Long)

    // Сколько записей в журнале.
    @Query("SELECT COUNT(*) FROM audit_logs")
    suspend fun count(): Int
}
