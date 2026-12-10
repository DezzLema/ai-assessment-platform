package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DialogLogDao {
    @Insert
    suspend fun insertLog(log: DialogLog)

    @Query("SELECT * FROM dialog_logs ORDER BY timestamp DESC")
    fun getAllLogs(): Flow<List<DialogLog>>

    /**
     * Реплики диалога, относящиеся к конкретной попытке: логи пишутся с моментом старта
     * аттестации, поэтому окно «не раньше [since]» отделяет одну попытку от другой.
     */
    @Query(
        "SELECT * FROM dialog_logs WHERE userId = :userId AND disciplineId = :disciplineId " +
            "AND timestamp >= :since ORDER BY timestamp ASC, id ASC"
    )
    suspend fun getForAttempt(userId: Int, disciplineId: String, since: Long): List<DialogLog>

    /** Журнал диалога конкретной попытки (по её локальному id, см. attempts.id). */
    @Query(
        "SELECT * FROM dialog_logs WHERE userId = :userId AND disciplineId = :disciplineId " +
            "AND timestamp >= :since AND timestamp <= :until ORDER BY timestamp ASC, id ASC"
    )
    suspend fun getForWindow(
        userId: Int,
        disciplineId: String,
        since: Long,
        until: Long
    ): List<DialogLog>

    /** Обновляет комментарий модели к вопросу (после проверки на сервере). */
    @Query(
        "UPDATE dialog_logs SET modelFeedback = :feedback " +
            "WHERE userId = :userId AND disciplineId = :disciplineId " +
            "AND timestamp >= :since AND questionId = :questionId"
    )
    suspend fun updateFeedback(
        userId: Int,
        disciplineId: String,
        since: Long,
        questionId: String,
        feedback: String
    )

    @Query("DELETE FROM dialog_logs")
    suspend fun clearAllLogs()
}
