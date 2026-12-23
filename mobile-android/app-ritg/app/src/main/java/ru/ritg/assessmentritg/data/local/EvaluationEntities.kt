package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Диалог, оценка ответов и аудит — разделы 4.5 и 4.6 docs/database-schema.md. */

@Entity(
    tableName = "dialog_messages",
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
        ),
        ForeignKey(
            entity = AiModelEntity::class,
            parentColumns = ["id"],
            childColumns = ["modelId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = PromptVersionEntity::class,
            parentColumns = ["id"],
            childColumns = ["promptVersionId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = AiRunEntity::class,
            parentColumns = ["id"],
            childColumns = ["aiRunId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["attemptId", "sequence"], unique = true),
        Index(value = ["attemptId", "createdAt"]),
        Index(value = ["questionId"]),
        Index(value = ["userId"]),
        Index(value = ["modelId"]),
        Index(value = ["promptVersionId"]),
        Index(value = ["aiRunId"])
    ]
)
data class DialogMessageEntity(
    @PrimaryKey val id: String = newId(),
    val attemptId: String,
    val userId: String,
    val questionId: String? = null,
    /** Порядок сообщения внутри попытки. */
    val sequence: Int,
    val role: MessageRole,
    val messageType: MessageType,
    /** Текст сообщения или транскрипт голосового ответа. */
    val content: String,
    val contentFormat: ContentFormat = ContentFormat.TEXT,
    val modelId: String? = null,
    val promptVersionId: String? = null,
    val aiRunId: String? = null,
    val metadata: String? = null,
    val createdAt: Long = nowMillis()
)

@Entity(
    tableName = "answer_evaluations",
    foreignKeys = [
        ForeignKey(
            entity = AttemptEntity::class,
            parentColumns = ["id"],
            childColumns = ["attemptId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AttemptAnswerEntity::class,
            parentColumns = ["id"],
            childColumns = ["attemptAnswerId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = QuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["questionId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = AiModelEntity::class,
            parentColumns = ["id"],
            childColumns = ["modelId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = PromptVersionEntity::class,
            parentColumns = ["id"],
            childColumns = ["promptVersionId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = AiRunEntity::class,
            parentColumns = ["id"],
            childColumns = ["aiRunId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["reviewedBy"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["attemptId"]),
        Index(value = ["attemptAnswerId"]),
        Index(value = ["questionId"]),
        Index(value = ["status"]),
        Index(value = ["attemptAnswerId", "isFinal"]),
        Index(value = ["modelId"]),
        Index(value = ["promptVersionId"]),
        Index(value = ["aiRunId"]),
        Index(value = ["reviewedBy"])
    ]
)
data class AnswerEvaluationEntity(
    @PrimaryKey val id: String = newId(),
    val attemptId: String,
    val attemptAnswerId: String,
    val questionId: String? = null,
    val evaluatorType: EvaluationType,
    val modelId: String? = null,
    val promptVersionId: String? = null,
    val aiRunId: String? = null,
    val status: EvaluationStatus = EvaluationStatus.PENDING,
    val score: Double? = null,
    val maxScore: Double,
    val feedback: String? = null,
    val rawResponse: String? = null,
    val needsReview: Boolean = false,
    /** Финальная оценка одна на ответ; смена финальности — в репозитории. */
    val isFinal: Boolean = false,
    val reviewedBy: String? = null,
    val reviewedAt: Long? = null,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)

@Entity(
    tableName = "evaluation_points",
    foreignKeys = [
        ForeignKey(
            entity = AnswerEvaluationEntity::class,
            parentColumns = ["id"],
            childColumns = ["evaluationId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = QuestionPointEntity::class,
            parentColumns = ["id"],
            childColumns = ["questionPointId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["evaluationId", "position"], unique = true),
        Index(value = ["evaluationId"]),
        Index(value = ["questionPointId"])
    ]
)
data class EvaluationPointEntity(
    @PrimaryKey val id: String = newId(),
    val evaluationId: String,
    val questionPointId: String? = null,
    val position: Int,
    val pointTextSnapshot: String,
    val status: PointStatus = PointStatus.NONE,
    val weight: Double = 1.0,
    val evidence: String? = null,
    val createdAt: Long = nowMillis()
)

@Entity(
    tableName = "audit_logs",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["actorId"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["actorId"]),
        Index(value = ["entityType", "entityId"]),
        Index(value = ["createdAt"])
    ]
)
data class AuditLogEntity(
    @PrimaryKey val id: String = newId(),
    val actorId: String? = null,
    val action: String,
    val entityType: String? = null,
    val entityId: String? = null,
    val beforeState: String? = null,
    val afterState: String? = null,
    val ip: String? = null,
    val userAgent: String? = null,
    val createdAt: Long = nowMillis()
)
