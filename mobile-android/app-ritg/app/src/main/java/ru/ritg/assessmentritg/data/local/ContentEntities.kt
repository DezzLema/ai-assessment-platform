package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Контент — раздел 4.2 docs/database-schema.md: предметы, тесты, вопросы, материалы. */

@Entity(
    tableName = "subjects",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["createdBy"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["code"], unique = true),
        Index(value = ["title"]),
        Index(value = ["isActive"]),
        Index(value = ["createdBy"]),
        Index(value = ["deletedAt"])
    ]
)
data class SubjectEntity(
    @PrimaryKey val id: String = newId(),
    val code: String? = null,
    val title: String,
    val description: String? = null,
    val isActive: Boolean = true,
    val createdBy: String? = null,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis(),
    val deletedAt: Long? = null
)

@Entity(
    tableName = "grade_scales",
    indices = [
        Index(value = ["code"], unique = true),
        Index(value = ["isDefault"])
    ]
)
data class GradeScaleEntity(
    @PrimaryKey val id: String = newId(),
    val code: String,
    val title: String,
    val isDefault: Boolean = false,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)

@Entity(
    tableName = "grade_scale_items",
    foreignKeys = [
        ForeignKey(
            entity = GradeScaleEntity::class,
            parentColumns = ["id"],
            childColumns = ["gradeScaleId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["gradeScaleId", "gradeCode"], unique = true),
        Index(value = ["gradeScaleId", "sortOrder"], unique = true)
    ]
)
data class GradeScaleItemEntity(
    @PrimaryKey val id: String = newId(),
    val gradeScaleId: String,
    val gradeCode: String,
    val label: String,
    val minPercent: Double,
    val maxPercent: Double,
    val sortOrder: Int = 0,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)

@Entity(
    tableName = "assessments",
    foreignKeys = [
        ForeignKey(
            entity = SubjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["subjectId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = GradeScaleEntity::class,
            parentColumns = ["id"],
            childColumns = ["gradeScaleId"],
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
        Index(value = ["subjectId", "status"]),
        Index(value = ["status", "availableUntil"]),
        Index(value = ["availableFrom"]),
        Index(value = ["gradeScaleId"]),
        Index(value = ["createdBy"]),
        Index(value = ["deletedAt"])
    ]
)
data class AssessmentEntity(
    @PrimaryKey val id: String = newId(),
    val subjectId: String,
    /** Тест по умолчанию — обёртка предмета; студенту не показывается. */
    val isDefault: Boolean = false,
    val title: String,
    val description: String? = null,
    val type: AssessmentType = AssessmentType.TEST,
    val status: AssessmentStatus = AssessmentStatus.DRAFT,
    /** Сколько вопросов выдавать в попытке. */
    val questionsCount: Int = 10,
    /** Всего вопросов в банке теста (сервер). 0 — тест ещё пуст. */
    val questionsTotal: Int = 0,
    /** Сколько минут длится попытка. */
    val durationMinutes: Int = 20,
    /** Начало доступа: раньше этого момента начать нельзя. */
    val availableFrom: Long? = null,
    /** Дедлайн: после него начать попытку нельзя. */
    val availableUntil: Long? = null,
    val timezone: String = "Europe/Samara",
    /** NULL — без ограничения. */
    val maxAttempts: Int? = null,
    val passingScore: Double = 60.0,
    val gradeScaleId: String? = null,
    val shuffleQuestions: Boolean = true,
    val showResultsImmediately: Boolean = true,
    val publishedAt: Long? = null,
    val createdBy: String? = null,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis(),
    val deletedAt: Long? = null
)

@Entity(
    tableName = "assessment_assignments",
    foreignKeys = [
        ForeignKey(
            entity = AssessmentEntity::class,
            parentColumns = ["id"],
            childColumns = ["assessmentId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = DirectionEntity::class,
            parentColumns = ["id"],
            childColumns = ["directionId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["createdBy"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["assessmentId", "userId"], unique = true),
        Index(value = ["assessmentId", "directionId"], unique = true),
        Index(value = ["assessmentId"]),
        Index(value = ["userId"]),
        Index(value = ["directionId"]),
        Index(value = ["createdBy"])
    ]
)
data class AssessmentAssignmentEntity(
    @PrimaryKey val id: String = newId(),
    val assessmentId: String,
    /** Ровно одно из полей userId / directionId заполнено (проверяется в репозитории). */
    val userId: String? = null,
    val directionId: String? = null,
    val availableFrom: Long? = null,
    val availableUntil: Long? = null,
    val maxAttempts: Int? = null,
    val createdBy: String? = null,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)

@Entity(
    tableName = "questions",
    foreignKeys = [
        ForeignKey(
            entity = SubjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["subjectId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = AiModelEntity::class,
            parentColumns = ["id"],
            childColumns = ["generationModelId"],
            onDelete = ForeignKey.SET_NULL
        ),
        ForeignKey(
            entity = PromptVersionEntity::class,
            parentColumns = ["id"],
            childColumns = ["promptVersionId"],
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
        Index(value = ["subjectId", "status"]),
        Index(value = ["isGenerated"]),
        Index(value = ["generationModelId"]),
        Index(value = ["promptVersionId"]),
        Index(value = ["createdBy"]),
        Index(value = ["deletedAt"])
    ]
)
data class QuestionEntity(
    @PrimaryKey val id: String = newId(),
    val subjectId: String,
    val text: String,
    val type: QuestionType = QuestionType.OPEN,
    val maxScore: Double = 1.0,
    val explanation: String? = null,
    val isGenerated: Boolean = false,
    val generationModelId: String? = null,
    val promptVersionId: String? = null,
    val status: QuestionStatus = QuestionStatus.ACTIVE,
    val version: Int = 1,
    val createdBy: String? = null,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis(),
    val deletedAt: Long? = null
)

@Entity(
    tableName = "question_points",
    foreignKeys = [
        ForeignKey(
            entity = QuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["questionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["questionId", "position"], unique = true),
        Index(value = ["questionId"])
    ]
)
data class QuestionPointEntity(
    @PrimaryKey val id: String = newId(),
    val questionId: String,
    val position: Int,
    val text: String,
    val quote: String? = null,
    val weight: Double = 1.0,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)

@Entity(
    tableName = "assessment_questions",
    foreignKeys = [
        ForeignKey(
            entity = AssessmentEntity::class,
            parentColumns = ["id"],
            childColumns = ["assessmentId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = QuestionEntity::class,
            parentColumns = ["id"],
            childColumns = ["questionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["assessmentId", "questionId"], unique = true),
        Index(value = ["assessmentId", "position"], unique = true),
        Index(value = ["questionId"])
    ]
)
data class AssessmentQuestionEntity(
    @PrimaryKey val id: String = newId(),
    val assessmentId: String,
    val questionId: String,
    val position: Int,
    val maxScoreOverride: Double? = null,
    val createdAt: Long = nowMillis()
)

@Entity(
    tableName = "materials",
    foreignKeys = [
        ForeignKey(
            entity = SubjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["subjectId"],
            onDelete = ForeignKey.RESTRICT
        ),
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["uploadedBy"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [
        Index(value = ["storageKey"], unique = true),
        Index(value = ["subjectId", "status"]),
        Index(value = ["uploadedBy"]),
        Index(value = ["deletedAt"])
    ]
)
data class MaterialEntity(
    @PrimaryKey val id: String = newId(),
    val subjectId: String,
    val uploadedBy: String? = null,
    val originalName: String,
    val storageDisk: String = "local",
    /** Только ключ в хранилище, никаких URL. Физически — filesDir/<storageKey>. */
    val storageKey: String,
    val mimeType: String,
    val sizeBytes: Long,
    val checksumSha256: String,
    val version: Int = 1,
    val status: MaterialStatus = MaterialStatus.UPLOADED,
    val errorMessage: String? = null,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis(),
    val deletedAt: Long? = null
)

@Entity(
    tableName = "material_chunks",
    foreignKeys = [
        ForeignKey(
            entity = MaterialEntity::class,
            parentColumns = ["id"],
            childColumns = ["materialId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["materialId", "position"], unique = true),
        Index(value = ["materialId", "status"])
    ]
)
data class MaterialChunkEntity(
    @PrimaryKey val id: String = newId(),
    val materialId: String,
    val position: Int,
    val text: String,
    val tokenCount: Int? = null,
    val status: ChunkStatus = ChunkStatus.PENDING,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)
