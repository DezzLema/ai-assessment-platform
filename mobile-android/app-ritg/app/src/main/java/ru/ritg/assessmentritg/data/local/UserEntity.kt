package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "users")
data class UserEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val fullName: String,
    val email: String,
    val password: String, // В реальном проекте нужно хешировать!
    val role: String, // STUDENT, TEACHER, ADMIN
    val direction: String = ""
)