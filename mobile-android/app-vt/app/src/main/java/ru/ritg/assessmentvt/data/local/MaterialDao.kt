package ru.ritg.assessmentvt.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert

// Материалы предмета: метаданные и ключ хранилища, без URL.
@Dao
interface MaterialDao {

    @Insert
    suspend fun insert(material: MaterialEntity)

    @Upsert
    suspend fun upsert(material: MaterialEntity)

    @Update
    suspend fun update(material: MaterialEntity)

    @Query("SELECT * FROM materials WHERE id = :id LIMIT 1")
    suspend fun byId(id: String): MaterialEntity?

    @Query(
        """
        SELECT * FROM materials
        WHERE subjectId = :subjectId AND deletedAt IS NULL
        ORDER BY createdAt DESC
        """
    )
    suspend fun getForSubject(subjectId: String): List<MaterialEntity>

    @Query("SELECT COUNT(*) FROM materials WHERE subjectId = :subjectId AND deletedAt IS NULL")
    suspend fun countForSubject(subjectId: String): Int

    // Ставит отметку удаления вместо физического удаления строки.
    @Query("UPDATE materials SET deletedAt = :at, updatedAt = :at WHERE id = :id")
    suspend fun softDelete(id: String, at: Long)

    @Query("UPDATE materials SET deletedAt = :at, updatedAt = :at WHERE subjectId = :subjectId AND deletedAt IS NULL")
    suspend fun softDeleteForSubject(subjectId: String, at: Long)

    @Query("SELECT * FROM materials WHERE storageKey = :storageKey LIMIT 1")
    suspend fun byStorageKey(storageKey: String): MaterialEntity?

    // Материал, порезанный на куски для ИИ.

    @Insert
    suspend fun insertChunks(chunks: List<MaterialChunkEntity>)

    @Query("SELECT * FROM material_chunks WHERE materialId = :materialId ORDER BY position")
    suspend fun chunks(materialId: String): List<MaterialChunkEntity>

    @Query("DELETE FROM material_chunks WHERE materialId = :materialId")
    suspend fun deleteChunks(materialId: String)

    @Query("SELECT COUNT(*) FROM material_chunks WHERE materialId = :materialId")
    suspend fun countChunks(materialId: String): Int
}
