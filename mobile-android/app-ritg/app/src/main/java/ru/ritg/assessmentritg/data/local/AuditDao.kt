package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

/** Аудит действий администраторов и преподавателей (раздел 4.6). Append-only. */
@Dao
interface AuditDao {

    @Insert
    suspend fun insert(log: AuditLogEntity)

    @Query("SELECT * FROM audit_logs ORDER BY createdAt DESC LIMIT :limit")
    suspend fun recent(limit: Int = 200): List<AuditLogEntity>

    @Query("SELECT * FROM audit_logs WHERE entityType = :entityType AND entityId = :entityId ORDER BY createdAt DESC")
    suspend fun forEntity(entityType: String, entityId: String): List<AuditLogEntity>

    @Query("DELETE FROM audit_logs WHERE createdAt < :before")
    suspend fun deleteCreatedBefore(before: Long)

    @Query("SELECT COUNT(*) FROM audit_logs")
    suspend fun count(): Int
}
