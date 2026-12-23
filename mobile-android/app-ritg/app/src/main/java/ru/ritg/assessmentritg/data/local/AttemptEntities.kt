package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Попытки и прогресс — раздел 4.4 docs/database-schema.md. */

@Entity(
    tableName = "attempts",
    foreignKeys = [
        ForeignKey(
            entity = AssessmentEntity::class,
            parentColumns = ["id"],
            childColumns = ["assessmentId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["userId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = GradeScaleEntity::class,
            parentColumns = ["id"],
            childColumns = ["gradeScaleId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = AiModelEntity::class,
            parentColumns = ["id"],
            childColumns = ["gradingModelId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = PromptVersionEntity::class,
            parentColumns = ["id"],
            childColumns = ["gradingPromptVersionId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["assessmentId", "userId", "attemptNumber"], unique = true),
        Index(value = ["clientAttemptId"], unique = true),
        Index(value = ["userId", "finishedAt"]),
        Index(value = ["assessmentId", "status", "percent"]),
        Index(value = ["status"]),
        Index(value = ["gradeScaleId"]),
        Index(value = ["gradingModelId"]),
        Index(value = ["gradingPromptVersionId"])
    ]
)
data class AttemptEntity(
    @PrimaryKey val id: String = newId(),
    val assessmentId: String,
    val userId: String,
    /** С 1, уникально в рамках «студент + тест». */
    val attemptNumber: Int,
    /** Идемпотентность повторного старта с мобильного клиента. */
    val clientAttemptId: String? = null,
    val status: AttemptStatus = AttemptStatus.IN_PROGRESS,
    val startedAt: Long,
    /** Серверный дедлайн попытки; клиент его не продлевает. */
    val expiresAt: Long,
    val submittedAt: Long? = null,
    val finishedAt: Long? = null,
    val durationSeconds: Int? = null,
    val earnedPoints: Double? = null,
    val maxPoints: Double? = null,
    val percent: Double? = null,
    val gradeCode: String? = null,
    val gradeScaleId: String? = null,
    val needsReview: Boolean = false,
    val gradingModelId: String? = null,
    val gradingPromptVersionId: String? = null,
    val ip: String? = null,
    val userAgent: String? = null,
    /** Когда попытка успешно отправлена на сервер; null — ещё не отправлена. */
    val syncedAt: Long? = null,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)

@Entity(
    tableName = "attempt_questions",
    foreignKeys = [
        ForeignKey(
            entity = AttemptEntity::class,
            parentColumns = ["id"],
            childColumns = ["attemptId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = QuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["questionId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["attemptId", "position"], unique = true),
        Index(value = ["attemptId", "questionId"], unique = true),
        Index(value = ["questionId"])
    ]
)
data class AttemptQuestionEntity(
    @PrimaryKey val id: String = newId(),
    val attemptId: String,
    val questionId: String? = null,
    val position: Int,
    /** Снимок вопроса на момент старта: правка банка не меняет старую попытку. */
    val questionTextSnapshot: String,
    val questionTypeSnapshot: QuestionType = QuestionType.OPEN,
    val maxScoreSnapshot: Double = 1.0,
    /** JSON-массив {position, text, quote, weight}. */
    val pointsSnapshot: String = "[]",
    val firstViewedAt: Long? = null,
    val lastViewedAt: Long? = null,
    val visitCount: Int = 0,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)

@Entity(
    tableName = "attempt_answers",
    foreignKeys = [
        ForeignKey(
            entity = AttemptEntity::class,
            parentColumns = ["id"],
            childColumns = ["attemptId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AttemptQuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["attemptQuestionId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = QuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["questionId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["attemptQuestionId"], unique = true),
        Index(value = ["attemptId", "status"]),
        Index(value = ["questionId"])
    ]
)
data class AttemptAnswerEntity(
    @PrimaryKey val id: String = newId(),
    val attemptId: String,
    val attemptQuestionId: String,
    val questionId: String? = null,
    val answerText: String? = null,
    val answerFormat: AnswerFormat = AnswerFormat.TEXT,
    val audioStorageKey: String? = null,
    val transcriptConfidence: Double? = null,
    val status: AnswerStatus = AnswerStatus.NOT_ANSWERED,
    val answeredAt: Long? = null,
    val timeSpentSeconds: Int? = null,
    /** Увеличивается при каждой правке ответа. */
    val revision: Int = 1,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)

@Entity(
    tableName = "attempt_events",
    foreignKeys = [
        ForeignKey(
            entity = AttemptEntity::class,
            parentColumns = ["id"],
            childColumns = ["attemptId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = QuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["questionId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["attemptId", "createdAt"]),
        Index(value = ["userId", "createdAt"]),
        Index(value = ["questionId"])
    ]
)
data class AttemptEventEntity(
    @PrimaryKey val id: String = newId(),
    val attemptId: String,
    val userId: String,
    val type: AttemptEventType,
    val questionId: String? = null,
    val payload: String? = null,
    val createdAt: Long = nowMillis()
)
