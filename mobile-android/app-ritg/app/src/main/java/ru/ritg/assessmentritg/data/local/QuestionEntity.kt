package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Вопрос банка аттестации. [externalId] — UUID сервера, [id] — локальный ключ Room.
 */
@Entity(tableName = "questions")
data class QuestionEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val subjectId: Int,
    val text: String,
    val maxScore: Int = 1,
    val isGenerated: Boolean = false,
    val externalId: String = ""
)
