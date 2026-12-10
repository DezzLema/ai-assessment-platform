package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update

@Dao
interface DirectionDao {
    @Insert
    suspend fun insert(direction: DirectionEntity): Long

    @Update
    suspend fun update(direction: DirectionEntity)

    @Query("SELECT * FROM directions ORDER BY sortOrder ASC, title ASC")
    suspend fun getAll(): List<DirectionEntity>

    @Query("SELECT * FROM directions WHERE externalId = :externalId AND externalId != '' LIMIT 1")
    suspend fun getByExternalId(externalId: String): DirectionEntity?

    @Query("SELECT * FROM directions WHERE code = :code AND code != '' LIMIT 1")
    suspend fun getByCode(code: String): DirectionEntity?

    @Query("SELECT * FROM directions WHERE title = :title LIMIT 1")
    suspend fun getByTitle(title: String): DirectionEntity?
}
