package ru.ritg.assessmentritg.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Реплика диалога попытки (только для чтения после завершения).
 *
 * Хранит и вопрос, и ответ сотрудника, и комментарий модели — так же, как серверный
 * `attempt_messages`: журнал доступен студенту и администратору без обращения к сети.
 * [skipped] — вопрос пропущен («Пропустить»), [modelFeedback] — вердикт проверки.
 */
@Entity(tableName = "dialog_logs")
data class DialogLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: Int = 0,
    val disciplineId: String,
    val questionId: String,
    val questionText: String,
    val userAnswer: String,
    @ColumnInfo(defaultValue = "''") val modelFeedback: String = "",
    @ColumnInfo(defaultValue = "0") val skipped: Boolean = false,
    val timestamp: Long = System.currentTimeMillis()
)
