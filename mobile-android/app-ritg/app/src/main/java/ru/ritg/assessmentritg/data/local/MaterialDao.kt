package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query

@Dao
interface MaterialDao {
    @Insert
    suspend fun insert(material: MaterialEntity): Long

    @Query("SELECT * FROM materials WHERE subjectId = :subjectId ORDER BY addedAt DESC")
    suspend fun getForSubject(subjectId: Int): List<MaterialEntity>

    @Query("SELECT COUNT(*) FROM materials WHERE subjectId = :subjectId")
    suspend fun countForSubject(subjectId: Int): Int

    @Delete
    suspend fun delete(material: MaterialEntity)

    @Query("DELETE FROM materials WHERE subjectId = :subjectId")
    suspend fun deleteForSubject(subjectId: Int)
}
