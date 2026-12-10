package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/** Доступ к черновику попытки (см. [ExamProgressEntity]). */
@Dao
interface ExamProgressDao {

    @Query("SELECT * FROM exam_progress WHERE subjectId = :subjectId LIMIT 1")
    suspend fun bySubject(subjectId: Int): ExamProgressEntity?

    @Query("SELECT * FROM exam_progress WHERE attemptExternalId = :attemptExternalId AND attemptExternalId != '' LIMIT 1")
    suspend fun byAttempt(attemptExternalId: String): ExamProgressEntity?

    @Query("SELECT * FROM exam_progress ORDER BY updatedAt DESC")
    suspend fun all(): List<ExamProgressEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(progress: ExamProgressEntity)

    @Query("DELETE FROM exam_progress WHERE subjectId = :subjectId")
    suspend fun clear(subjectId: Int)

    @Query("DELETE FROM exam_progress")
    suspend fun clearAll()
}
