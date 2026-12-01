package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "subjects")
data class SubjectEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val description: String = "",
    val deadline: String = "",
    val timeLimitMinutes: Int = 20,
    val questionsCount: Int = 10
)
