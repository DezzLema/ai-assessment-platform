package ru.ritg.assessmentritg.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * Коды подтверждения, документы и согласия, токены и запросы на удаление аккаунта.
 * Журналы здесь append-only: update разрешён только для служебных полей кода.
 */
@Dao
interface AccessDao {

    // --- Коды подтверждения ---

    @Insert
    suspend fun insertCode(code: VerificationCodeEntity)

    @Query(
        """
        SELECT * FROM verification_codes
        WHERE email = :email AND purpose = :purpose AND consumedAt IS NULL
        ORDER BY createdAt DESC
        LIMIT 1
        """
    )
    suspend fun latestCode(email: String, purpose: VerificationPurpose): VerificationCodeEntity?

    @Query("UPDATE verification_codes SET consumedAt = :at WHERE id = :id")
    suspend fun consumeCode(id: String, at: Long)

    @Query("UPDATE verification_codes SET attempts = attempts + 1 WHERE id = :id")
    suspend fun incrementCodeAttempts(id: String)

    @Query("DELETE FROM verification_codes WHERE createdAt < :before")
    suspend fun deleteCodesCreatedBefore(before: Long)

    // --- Токены мобильного API ---

    @Insert
    suspend fun insertToken(token: PersonalAccessTokenEntity)

    @Query("UPDATE personal_access_tokens SET revokedAt = :at WHERE userId = :userId AND revokedAt IS NULL")
    suspend fun revokeTokensForUser(userId: String, at: Long)

    @Query("SELECT * FROM personal_access_tokens WHERE tokenHash = :tokenHash AND revokedAt IS NULL LIMIT 1")
    suspend fun findByTokenHash(tokenHash: String): PersonalAccessTokenEntity?

    // --- Юридические документы и согласия ---

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertLegalDocument(document: LegalDocumentEntity)

    @Query(
        """
        SELECT * FROM legal_documents
        WHERE type = :type AND effectiveAt <= :now
        ORDER BY effectiveAt DESC
        LIMIT 1
        """
    )
    suspend fun currentDocument(type: LegalDocumentType, now: Long): LegalDocumentEntity?

    @Query("SELECT COUNT(*) FROM legal_documents")
    suspend fun countLegalDocuments(): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertConsent(consent: UserConsentEntity)

    @Query("SELECT COUNT(*) FROM user_consents WHERE userId = :userId AND legalDocumentId = :documentId")
    suspend fun countConsent(userId: String, documentId: String): Int

    @Query("SELECT * FROM user_consents WHERE userId = :userId")
    suspend fun consentsForUser(userId: String): List<UserConsentEntity>

    // --- Удаление аккаунта ---

    @Insert
    suspend fun insertDeletionRequest(request: AccountDeletionRequestEntity)

    @Query("SELECT * FROM account_deletion_requests WHERE userId = :userId AND status = 'pending' LIMIT 1")
    suspend fun pendingDeletionRequest(userId: String): AccountDeletionRequestEntity?

    @Query("UPDATE account_deletion_requests SET status = :status, completedAt = :at, updatedAt = :at WHERE id = :id")
    suspend fun closeDeletionRequest(id: String, status: DeletionRequestStatus, at: Long)
}
