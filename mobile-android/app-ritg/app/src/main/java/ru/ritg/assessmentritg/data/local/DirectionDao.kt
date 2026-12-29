package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface DirectionDao {

    // Добавляет направление, если записи с таким id ещё нет.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(direction: DirectionEntity)

    // Сохраняет направление: вставляет новое или заменяет существующее.
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(direction: DirectionEntity)

    // Активные направления по порядку сортировки.
    @Query("SELECT * FROM directions WHERE isActive = 1 ORDER BY sortOrder, title")
    suspend fun listActive(): List<DirectionEntity>

    // Все направления по порядку сортировки.
    @Query("SELECT * FROM directions ORDER BY sortOrder, title")
    suspend fun listAll(): List<DirectionEntity>

    // Направление по id.
    @Query("SELECT * FROM directions WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): DirectionEntity?

    // Направление по коду.
    @Query("SELECT * FROM directions WHERE code = :code LIMIT 1")
    suspend fun getByCode(code: String): DirectionEntity?

    // Направление по названию.
    @Query("SELECT * FROM directions WHERE title = :title LIMIT 1")
    suspend fun getByTitle(title: String): DirectionEntity?

    // Сколько всего направлений.
    @Query("SELECT COUNT(*) FROM directions")
    suspend fun count(): Int
}
