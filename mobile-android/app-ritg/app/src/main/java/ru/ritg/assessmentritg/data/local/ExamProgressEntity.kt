package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Черновик незавершённой попытки: закрытие приложения не должно терять прогресс.
 *
 * Хранится по одной строке на аттестацию: вопросы (снимок на момент старта), ответы,
 * пропущенные и просмотренные вопросы, текущая позиция и сроки попытки.
 * После завершения попытки строка удаляется — итог живёт в `attempts`.
 */
@Entity(tableName = "exam_progress")
data class ExamProgressEntity(
    @PrimaryKey val subjectId: Int,
    val attemptExternalId: String = "",
    /** JSON-массив `{id, text, maxScore}` — тот же порядок, что видит студент. */
    val questionsJson: String = "[]",
    /** JSON-объект `{questionId: answer}`. */
    val answersJson: String = "{}",
    /** JSON-массив id пропущенных вопросов. */
    val skippedJson: String = "[]",
    /** JSON-массив id просмотренных вопросов. */
    val visitedJson: String = "[]",
    val currentIndex: Int = 0,
    val startedAt: Long = System.currentTimeMillis(),
    val expiresAt: Long = 0L,
    val updatedAt: Long = System.currentTimeMillis()
)
