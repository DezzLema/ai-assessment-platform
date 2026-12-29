package ru.ritg.assessmentvt.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

// Направления подготовки: активные и все, включая отключённые.
@Dao
interface DirectionDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(direction: DirectionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(direction: DirectionEntity)

    @Query("SELECT * FROM directions WHERE isActive = 1 ORDER BY sortOrder, title")
    suspend fun listActive(): List<DirectionEntity>

    @Query("SELECT * FROM directions ORDER BY sortOrder, title")
    suspend fun listAll(): List<DirectionEntity>

    @Query("SELECT * FROM directions WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DirectionEntity?

    @Query("SELECT * FROM directions WHERE code = :code LIMIT 1")
    suspend fun getByCode(code: String): DirectionEntity?

    @Query("SELECT * FROM directions WHERE title = :title LIMIT 1")
    suspend fun getByTitle(title: String): DirectionEntity?

    @Query("SELECT COUNT(*) FROM directions")
    suspend fun count(): Int
}
