package ru.ritg.assessmentvt.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Сохранённый разбор одного ответа: что ответил студент и как это оценила модель.
 * Нужен администратору, чтобы видеть не только итоговый процент, но и сами ответы.
 */
@Entity(
    tableName = "answer_reviews",
    indices = [Index(value = ["userId", "subjectId"]), Index(value = ["attemptId"])]
)
data class AnswerReviewEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val attemptId: Long,
    val userId: Int,
    val subjectId: Int,
    val questionId: String,
    val questionText: String,
    val userAnswer: String,
    val score: Double,
    val maxScore: Int,
    val feedback: String,
    val pointsJson: String,
    val createdAt: Long = System.currentTimeMillis()
)
