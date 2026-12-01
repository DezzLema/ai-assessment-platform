package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Одна попытка прохождения аттестации конкретным сотрудником.
 * Нужна для статистики в профиле и для просмотра результатов администратором.
 */
@Entity(tableName = "attempts")
data class AttemptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: Int,
    val disciplineId: Int,
    val score: Int, // Итоговый процент 0..100
    val questionsTotal: Int,
    val questionsAnswered: Int,
    val startedAt: Long,
    val finishedAt: Long = System.currentTimeMillis()
)
