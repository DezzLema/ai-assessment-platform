package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** ИИ-модели, промпты и журнал вызовов — раздел 4.3 docs/database-schema.md. */

@Entity(
    tableName = "ai_models",
    indices = [
        Index(value = ["code"], unique = true),
        Index(value = ["isActive"])
    ]
)
data class AiModelEntity(
    @PrimaryKey val id: String = newId(),
    /** Код модели в приложении, он же id в AiModelRegistry. */
    val code: String,
    val provider: String,
    val modelKey: String,
    val displayName: String,
    val capabilities: String = "{}",
    val defaultParameters: String = "{}",
    val isActive: Boolean = true,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)

@Entity(
    tableName = "ai_model_settings",
    foreignKeys = [
        ForeignKey(
            entity = AiModelEntity::class,
            parentColumns = ["id"],
            childColumns = ["modelId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["updatedBy"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["purpose", "isActive"]),
        Index(value = ["modelId"]),
        Index(value = ["updatedBy"])
    ]
)
data class AiModelSettingEntity(
    @PrimaryKey val id: String = newId(),
    val purpose: AiPurpose,
    val modelId: String,
    val parameters: String = "{}",
    val isActive: Boolean = true,
    val updatedBy: String? = null,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)

@Entity(
    tableName = "prompt_templates",
    indices = [
        Index(value = ["code"], unique = true),
        Index(value = ["purpose", "isActive"])
    ]
)
data class PromptTemplateEntity(
    @PrimaryKey val id: String = newId(),
    val code: String,
    val purpose: AiPurpose,
    val title: String,
    val description: String? = null,
    val isActive: Boolean = true,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)

@Entity(
    tableName = "prompt_versions",
    foreignKeys = [
        ForeignKey(
            entity = PromptTemplateEntity::class,
            parentColumns = ["id"],
            childColumns = ["promptTemplateId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AiModelEntity::class,
            parentColumns = ["id"],
            childColumns = ["modelId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["createdBy"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["promptTemplateId", "version"], unique = true),
        Index(value = ["promptTemplateId", "isActive"]),
        Index(value = ["modelId"]),
        Index(value = ["createdBy"])
    ]
)
data class PromptVersionEntity(
    @PrimaryKey val id: String = newId(),
    val promptTemplateId: String,
    val version: Int,
    /** Текст промпта с переменными {language} и т.п. Никогда не перезаписывается. */
    val body: String,
    val variables: String = "[]",
    val modelId: String? = null,
    val isActive: Boolean = false,
    val createdBy: String? = null,
    val createdAt: Long = nowMillis()
)

@Entity(
    tableName = "ai_runs",
    foreignKeys = [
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
            entity = SubjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["subjectId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = MaterialEntity::class,
            parentColumns = ["id"],
            childColumns = ["materialId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = AssessmentEntity::class,
            parentColumns = ["id"],
            childColumns = ["assessmentId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = AttemptEntity::class,
            parentColumns = ["id"],
            childColumns = ["attemptId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["createdBy"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["attemptId"]),
        Index(value = ["subjectId"]),
        Index(value = ["assessmentId"]),
        Index(value = ["createdAt"]),
        Index(value = ["modelId"]),
        Index(value = ["promptVersionId"]),
        Index(value = ["materialId"]),
        Index(value = ["createdBy"])
    ]
)
data class AiRunEntity(
    @PrimaryKey val id: String = newId(),
    val purpose: AiPurpose,
    val modelId: String? = null,
    val promptVersionId: String? = null,
    val subjectId: String? = null,
    val materialId: String? = null,
    val assessmentId: String? = null,
    val attemptId: String? = null,
    /** Что именно отправлено модели: параметры запроса без секретов. */
    val requestPayload: String,
    /** Что вернула модель: оценка, комментарий, служебные поля. */
    val responsePayload: String? = null,
    val status: AiRunStatus = AiRunStatus.PENDING,
    val errorMessage: String? = null,
    val promptTokens: Int? = null,
    val completionTokens: Int? = null,
    val latencyMs: Int? = null,
    val createdBy: String? = null,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)
