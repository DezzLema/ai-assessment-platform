package ru.ritg.assessmentvt.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "questions")
data class QuestionEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val subjectId: Int, // Связь с предметом
    val text: String,
    val maxScore: Int = 1,
    val isGenerated: Boolean = false, // Вопрос создан ИИ-генератором
    val pointsJson: String = "" // Ключевые пункты ответа (JSON), нужны для проверки моделью
)
