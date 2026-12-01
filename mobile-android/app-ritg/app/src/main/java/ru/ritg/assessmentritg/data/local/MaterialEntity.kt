package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Файл-материал, прикреплённый к конкретной аттестации.
 * Физически лежит в filesDir/materials/<subjectId>/.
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
    val addedAt: Long = System.currentTimeMillis()
)
