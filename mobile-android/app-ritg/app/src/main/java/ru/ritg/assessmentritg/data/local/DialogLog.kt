package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "dialog_logs")
data class DialogLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: Int = 0,
    val disciplineId: String,
    val questionId: String,
    val questionText: String,
    val userAnswer: String,
    val timestamp: Long = System.currentTimeMillis()
)
