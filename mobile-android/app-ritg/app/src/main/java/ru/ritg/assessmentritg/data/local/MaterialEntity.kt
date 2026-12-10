package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Материал аттестации. Файл лежит в приватном хранилище приложения,
 * [externalId] — UUID материала на сервере (после успешной загрузки).
 */
@Entity(
    tableName = "materials",
    indices = [Index(value = ["subjectId"])]
)
data class MaterialEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val subjectId: Int,
    val originalName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val storedFileName: String,
    val addedAt: Long = System.currentTimeMillis(),
    val externalId: String = ""
)
