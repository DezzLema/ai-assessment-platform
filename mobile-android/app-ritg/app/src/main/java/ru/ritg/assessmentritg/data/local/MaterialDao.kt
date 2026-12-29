package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert

/** Материалы предмета: метаданные и ключ хранилища, без URL. */
@Dao
interface MaterialDao {

    // Сохраняет новый материал.
    @Insert
    suspend fun insert(material: MaterialEntity)

    // Вставляет материал или обновляет существующий.
    @Upsert
    suspend fun upsert(material: MaterialEntity)

    // Обновляет метаданные материала.
    @Update
    suspend fun update(material: MaterialEntity)

    // Материал по id.
    @Query("SELECT * FROM materials WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): MaterialEntity?

    // Материалы предмета, новые сверху.
    @Query(
        """
        SELECT * FROM materials
        WHERE subjectId = :subjectId AND deletedAt IS NULL
        ORDER BY createdAt DESC
        """
    )
    suspend fun getForSubject(subjectId: String): List<MaterialEntity>

    // Сколько материалов у предмета.
    @Query("SELECT COUNT(*) FROM materials WHERE subjectId = :subjectId AND deletedAt IS NULL")
    suspend fun countForSubject(subjectId: String): Int

    // Помечает материал удалённым.
    @Query("UPDATE materials SET deletedAt = :at, updatedAt = :at WHERE id = :id")
    suspend fun softDelete(id: String, at: Long)

    // Помечает удалёнными все материалы предмета.
    @Query("UPDATE materials SET deletedAt = :at, updatedAt = :at WHERE subjectId = :subjectId AND deletedAt IS NULL")
    suspend fun softDeleteForSubject(subjectId: String, at: Long)

    // Материал по ключу в хранилище.
    @Query("SELECT * FROM materials WHERE storageKey = :storageKey LIMIT 1")
    suspend fun byStorageKey(storageKey: String): MaterialEntity?

    // Сохраняет нарезку материала по частям.
    @Insert
    suspend fun insertChunks(chunks: List<MaterialChunkEntity>)

    // Части материала по порядку.
    @Query("SELECT * FROM material_chunks WHERE materialId = :materialId ORDER BY position")
    suspend fun chunks(materialId: String): List<MaterialChunkEntity>

    // Удаляет нарезку материала.
    @Query("DELETE FROM material_chunks WHERE materialId = :materialId")
    suspend fun deleteChunks(materialId: String)

    // Сколько частей у материала.
    @Query("SELECT COUNT(*) FROM material_chunks WHERE materialId = :materialId")
    suspend fun countChunks(materialId: String): Int
}
