package ru.ritg.assessmentritg.data.auth

import android.util.Log
import ru.ritg.assessmentritg.data.local.AccessDao
import ru.ritg.assessmentritg.data.local.VerificationCodeEntity
import ru.ritg.assessmentritg.data.local.VerificationPurpose
import ru.ritg.assessmentritg.data.local.nowMillis
import java.security.MessageDigest
import java.security.SecureRandom

/** Код, который нужно ввести пользователю. */
data class IssuedCode(
    val code: String,
    val expiresAt: Long,
    val ttlMinutes: Int
)

sealed interface CodeCheck {
    data object Ok : CodeCheck
    data object NotFound : CodeCheck
    data object Expired : CodeCheck
    data object TooManyAttempts : CodeCheck
    data object Wrong : CodeCheck
}

/**
 * Коды подтверждения почты (docs/database-schema.md, `verification_codes`).
 *
 * В БД лежит только SHA-256 от кода, у кода есть срок жизни и лимит попыток.
 * Сам код передаётся в [VerificationCodeSender]; в офлайн-сборке это локальный
 * отправитель, на сервере — SMTP/провайдер.
 */
class EmailVerificationService(
    private val accessDao: AccessDao,
    private val ttlMinutes: Int = DEFAULT_TTL_MINUTES
) {

    private val random = SecureRandom()

    suspend fun issue(
        userId: String?,
        email: String,
        purpose: VerificationPurpose
    ): IssuedCode {
        val normalized = email.trim().lowercase()
        val code = (random.nextInt(1_000_000)).toString().padStart(6, '0')
        val expiresAt = nowMillis() + ttlMinutes * 60_000L
        accessDao.insertCode(
            VerificationCodeEntity(
                userId = userId,
                email = normalized,
                purpose = purpose,
                codeHash = hashCode(normalized, purpose, code),
                expiresAt = expiresAt
            )
        )
        return IssuedCode(code = code, expiresAt = expiresAt, ttlMinutes = ttlMinutes)
    }

    /**
     * Проверяет код и, если он верный, помечает его использованным.
     * Код одноразовый: повторная проверка того же кода не пройдёт.
     */
    suspend fun consume(email: String, purpose: VerificationPurpose, code: String): CodeCheck {
        val normalized = email.trim().lowercase()
        val row = accessDao.latestCode(normalized, purpose) ?: return CodeCheck.NotFound
        val now = nowMillis()

        if (row.consumedAt != null) return CodeCheck.NotFound
        if (row.attempts >= row.maxAttempts) return CodeCheck.TooManyAttempts
        if (row.expiresAt < now) return CodeCheck.Expired

        val matches = MessageDigest.isEqual(
            row.codeHash.toByteArray(),
            hashCode(normalized, purpose, code.trim()).toByteArray()
        )
        if (!matches) {
            accessDao.incrementCodeAttempts(row.id)
            return CodeCheck.Wrong
        }

        accessDao.consumeCode(row.id, now)
        return CodeCheck.Ok
    }

    private fun hashCode(email: String, purpose: VerificationPurpose, code: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val bytes = digest.digest("$email|${purpose.wire}|$code".toByteArray())
        return bytes.joinToString("") { byte -> "%02x".format(byte) }
    }

    companion object {
        const val DEFAULT_TTL_MINUTES = 15
    }
}

/** Доставка кода пользователю. */
interface VerificationCodeSender {
    suspend fun send(email: String, code: String, purpose: VerificationPurpose)
}

/**
 * Офлайн-реализация: почтовый сервер не подключён, поэтому код пишется в лог
 * и возвращается экрану подтверждения как демонстрационный.
 * Заменяется на SMTP-отправитель без изменений в БД и репозитории.
 */
class LocalVerificationCodeSender : VerificationCodeSender {

    override suspend fun send(email: String, code: String, purpose: VerificationPurpose) {
        Log.i(
            "EmailVerification",
            "Демо-режим: код ${purpose.wire} для $email — $code (почтовый сервер не подключён)"
        )
    }
}
