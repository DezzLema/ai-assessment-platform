package ru.ritg.assessmentritg.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Пользователи и доступ — раздел 4.1 docs/database-schema.md.
 *
 * Мягкое удаление: строки не удаляются физически, у них заполняется `deletedAt`.
 * Пароль хранится только в виде хеша (см. PasswordHasher).
 */

@Entity(
    tableName = "directions",
    indices = [
        Index(value = ["code"], unique = true),
        Index(value = ["isActive", "sortOrder"])
    ]
)
data class DirectionEntity(
    @PrimaryKey val id: String = newId(),
    val code: String,
    val title: String,
    val description: String? = null,
    val sortOrder: Int = 0,
    val isActive: Boolean = true,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)

@Entity(
    tableName = "users",
    foreignKeys = [
        ForeignKey(
            entity = DirectionEntity::class,
            parentColumns = ["id"],
            childColumns = ["directionId"],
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
        Index(value = ["email"], unique = true),
        Index(value = ["directionId"]),
        Index(value = ["role", "status"]),
        Index(value = ["deletedAt"]),
        Index(value = ["createdBy"])
    ]
)
data class UserEntity(
    @PrimaryKey val id: String = newId(),
    val email: String,
    val emailVerifiedAt: Long? = null,
    val passwordHash: String,
    val fullName: String,
    val role: UserRole = UserRole.STUDENT,
    val status: UserStatus = UserStatus.ACTIVE,
    val directionId: String? = null,
    val isProtected: Boolean = false,
    val locale: String = "ru",
    val lastLoginAt: Long? = null,
    val passwordChangedAt: Long? = null,
    val failedLoginAttempts: Int = 0,
    val lockedUntil: Long? = null,
    val deletionRequestedAt: Long? = null,
    val purgeAfter: Long? = null,
    val createdBy: String? = null,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis(),
    val deletedAt: Long? = null
)

@Entity(
    tableName = "app_settings",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["updatedBy"],
            onDelete = ForeignKey.SET_NULL
        )
    ],
    indices = [Index(value = ["updatedBy"])]
)
data class AppSettingEntity(
    @PrimaryKey val key: String,
    val value: String,
    val description: String? = null,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis(),
    val updatedBy: String? = null
)

@Entity(
    tableName = "verification_codes",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["email", "purpose", "createdAt"]),
        Index(value = ["userId"]),
        Index(value = ["expiresAt"])
    ]
)
data class VerificationCodeEntity(
    @PrimaryKey val id: String = newId(),
    val userId: String? = null,
    val email: String,
    val purpose: VerificationPurpose,
    /** SHA-256 от кода: сам код в БД не хранится. */
    val codeHash: String,
    val expiresAt: Long,
    val consumedAt: Long? = null,
    val attempts: Int = 0,
    val maxAttempts: Int = 5,
    val ip: String? = null,
    val createdAt: Long = nowMillis()
)

@Entity(
    tableName = "personal_access_tokens",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["tokenHash"], unique = true),
        Index(value = ["userId"]),
        Index(value = ["expiresAt"])
    ]
)
data class PersonalAccessTokenEntity(
    @PrimaryKey val id: String = newId(),
    val userId: String,
    val name: String,
    val tokenHash: String,
    val abilities: String = "[]",
    val platform: ClientPlatform,
    val lastUsedAt: Long? = null,
    val expiresAt: Long? = null,
    val revokedAt: Long? = null,
    val createdAt: Long = nowMillis()
)

@Entity(
    tableName = "sessions",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["userId"]), Index(value = ["lastActivity"])]
)
data class SessionEntity(
    @PrimaryKey val id: String,
    val userId: String? = null,
    val ip: String? = null,
    val userAgent: String? = null,
    val payload: String,
    val lastActivity: Int
)

@Entity(
    tableName = "legal_documents",
    indices = [Index(value = ["type", "version"], unique = true)]
)
data class LegalDocumentEntity(
    @PrimaryKey val id: String = newId(),
    val type: LegalDocumentType,
    val version: String,
    val title: String,
    /** Публичная страница документа; не ссылка на файл материала. */
    val url: String,
    val contentHash: String? = null,
    val effectiveAt: Long,
    val createdAt: Long = nowMillis()
)

@Entity(
    tableName = "user_consents",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = LegalDocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["legalDocumentId"],
            onDelete = ForeignKey.RESTRICT
        )
    ],
    indices = [
        Index(value = ["userId", "legalDocumentId"], unique = true),
        Index(value = ["userId"]),
        Index(value = ["legalDocumentId"])
    ]
)
data class UserConsentEntity(
    @PrimaryKey val id: String = newId(),
    val userId: String,
    val legalDocumentId: String,
    val acceptedAt: Long,
    val ip: String? = null,
    val userAgent: String? = null,
    val createdAt: Long = nowMillis()
)

@Entity(
    tableName = "account_deletion_requests",
    foreignKeys = [
        ForeignKey(
            entity = UserEntity::class,
            parentColumns = ["id"],
            childColumns = ["userId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["userId"]), Index(value = ["status"])]
)
data class AccountDeletionRequestEntity(
    @PrimaryKey val id: String = newId(),
    val userId: String,
    val requestedAt: Long,
    val scheduledFor: Long,
    val status: DeletionRequestStatus = DeletionRequestStatus.PENDING,
    val completedAt: Long? = null,
    val reason: String? = null,
    val createdAt: Long = nowMillis(),
    val updatedAt: Long = nowMillis()
)
