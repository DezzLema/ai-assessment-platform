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

    @Query("DELETE FROM dialog_logs")
    suspend fun clearAllLogs()
}
