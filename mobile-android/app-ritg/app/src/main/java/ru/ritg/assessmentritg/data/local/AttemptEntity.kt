package ru.ritg.assessmentritg.data.local

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Попытка прохождения аттестации.
 *
 * - [externalId] — UUID, который клиент создаёт сам и отправляет серверу; повторная отправка
 *   идемпотентна по этому ключу;
 * - [syncedAt] — когда попытка успешно ушла на сервер (`null` = ещё не отправлена);
 * - [percent], [gradeCode], [earnedPoints], [maxPoints] — авторитетные цифры сервера:
 *   он пересчитывает снимок ответов сам, клиент их только показывает;
 * - [needsReview] — сервер ещё не подтвердил баллы (нет связи или проверка не завершена);
 * - [resultJson] — снимок вопросов/ответов/оценок в формате мобильного API, чтобы повторная
 *   отправка из офлайна не теряла детали.
 */
@Entity(tableName = "attempts")
data class AttemptEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val userId: Int,
    val disciplineId: Int,
    val score: Int,
    val questionsTotal: Int,
    val questionsAnswered: Int,
    val startedAt: Long,
    val finishedAt: Long = System.currentTimeMillis(),
    val externalId: String = "",
    val syncedAt: Long? = null,
    val resultJson: String = "",
    val percent: Double? = null,
    val gradeCode: String? = null,
    val earnedPoints: Double? = null,
    val maxPoints: Double? = null,
    @ColumnInfo(defaultValue = "0") val needsReview: Boolean = false
)
