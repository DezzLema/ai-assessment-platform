package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Коды подтверждения, документы и согласия, токены и запросы на удаление аккаунта.
 * Журналы append-only: обновляются только служебные поля кода.
 */
@Dao
interface AccessDao {

    // Сохраняет новый код подтверждения.
    @Insert
    suspend fun insertCode(code: VerificationCodeEntity)

    // Последний неиспользованный код на эту почту и назначение.
    @Query(
        """
        SELECT * FROM verification_codes
        WHERE email = :email AND purpose = :purpose AND consumedAt IS NULL
        ORDER BY createdAt DESC
        LIMIT 1
        """
    )
    suspend fun latestCode(email: String, purpose: VerificationPurpose): VerificationCodeEntity?

    // Помечает код использованным.
    @Query("UPDATE verification_codes SET consumedAt = :at WHERE id = :id")
    suspend fun consumeCode(id: String, at: Long)

    // Считает неудачную попытку ввода кода.
    @Query("UPDATE verification_codes SET attempts = attempts + 1 WHERE id = :id")
    suspend fun incrementCodeAttempts(id: String)

    // Удаляет старые коды.
    @Query("DELETE FROM verification_codes WHERE createdAt < :before")
    suspend fun deleteCodesCreatedBefore(before: Long)

    // Сохраняет токен доступа к мобильному API.
    @Insert
    suspend fun insertToken(token: PersonalAccessTokenEntity)

    // Отзывает все активные токены пользователя.
    @Query("UPDATE personal_access_tokens SET revokedAt = :at WHERE userId = :userId AND revokedAt IS NULL")
    suspend fun revokeTokensForUser(userId: String, at: Long)

    // Ищет активный токен по хешу.
    @Query("SELECT * FROM personal_access_tokens WHERE tokenHash = :tokenHash AND revokedAt IS NULL LIMIT 1")
    suspend fun findByTokenHash(tokenHash: String): PersonalAccessTokenEntity?

    // Добавляет юридический документ, если такого ещё нет.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLegalDocument(document: LegalDocumentEntity)

    // Действующая на момент now версия документа.
    @Query(
        """
        SELECT * FROM legal_documents
        WHERE type = :type AND effectiveAt <= :now
        ORDER BY effectiveAt DESC
        LIMIT 1
        """
    )
    suspend fun currentDocument(type: LegalDocumentType, now: Long): LegalDocumentEntity?

    // Сколько всего документов.
    @Query("SELECT COUNT(*) FROM legal_documents")
    suspend fun countLegalDocuments(): Int

    // Фиксирует согласие пользователя с документом.
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertConsent(consent: UserConsentEntity)

    // Есть ли согласие с этим документом.
    @Query("SELECT COUNT(*) FROM user_consents WHERE userId = :userId AND legalDocumentId = :documentId")
    suspend fun countConsent(userId: String, documentId: String): Int

    // Все согласия пользователя.
    @Query("SELECT * FROM user_consents WHERE userId = :userId")
    suspend fun consentsForUser(userId: String): List<UserConsentEntity>

    // Создаёт запрос на удаление аккаунта.
    @Insert
    suspend fun insertDeletionRequest(request: AccountDeletionRequestEntity)

    // Незакрытый запрос на удаление аккаунта.
    @Query("SELECT * FROM account_deletion_requests WHERE userId = :userId AND status = 'pending' LIMIT 1")
    suspend fun pendingDeletionRequest(userId: String): AccountDeletionRequestEntity?

    // Закрывает запрос на удаление с новым статусом.
    @Query("UPDATE account_deletion_requests SET status = :status, completedAt = :at, updatedAt = :at WHERE id = :id")
    suspend fun closeDeletionRequest(id: String, status: DeletionRequestStatus, at: Long)
}
