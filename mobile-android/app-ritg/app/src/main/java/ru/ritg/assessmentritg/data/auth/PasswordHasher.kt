package ru.ritg.assessmentritg.data.auth

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Хеширование паролей через PBKDF2, без сторонних библиотек.
 * Формат строки: pbkdf2_sha256$<итерации>$<hex-соль>$<hex-хеш>.
 */
class PasswordHasher(private val iterations: Int = DEFAULT_ITERATIONS) {

    private val random = SecureRandom()

    // Считает хеш пароля со случайной солью.
    fun hash(password: String): String {
        require(password.isNotEmpty()) { "Пароль не может быть пустым" }
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val algorithm = pickAlgorithm()
        val hash = derive(password, salt, iterations, KEY_BITS, algorithm.jcaName)
        return listOf(
            algorithm.prefix,
            iterations.toString(),
            salt.toHex(),
            hash.toHex()
        ).joinToString("$")
    }

    // Сверяет пароль с сохранённой строкой.
    fun verify(password: String, stored: String): Boolean {
        if (password.isEmpty()) return false
        val parts = stored.split('$')
        if (parts.size != 4) return false
        val algorithm = when (parts[0]) {
            ALGORITHM_SHA256 -> Algorithm.SHA256
            ALGORITHM_SHA1 -> Algorithm.SHA1
            else -> return false
        }
        val rounds = parts[1].toIntOrNull()?.takeIf { it in 1..MAX_ITERATIONS } ?: return false
        val salt = parts[2].hexToBytes() ?: return false
        val expected = parts[3].hexToBytes() ?: return false
        if (expected.isEmpty()) return false

        val actual = runCatching {
            derive(password, salt, rounds, expected.size * 8, algorithm.jcaName)
        }.getOrNull() ?: return false

        return MessageDigest.isEqual(expected, actual)
    }

    // Нужно ли перехешировать пароль: параметры в строке устарели.
    fun needsRehash(stored: String): Boolean {
        val parts = stored.split('$')
        return parts.size != 4 ||
            parts[0] != ALGORITHM_SHA256 ||
            (parts[1].toIntOrNull() ?: 0) < iterations
    }

    // Считает PBKDF2-хеш с заданными параметрами.
    private fun derive(
        password: String,
        salt: ByteArray,
        rounds: Int,
        bits: Int,
        algorithm: String
    ): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, rounds, bits)
        try {
            val factory = SecretKeyFactory.getInstance(algorithm)
            return factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    // SHA-256, если платформа его поддерживает, иначе SHA-1.
    private fun pickAlgorithm(): Algorithm =
        try {
            SecretKeyFactory.getInstance(Algorithm.SHA256.jcaName)
            Algorithm.SHA256
        } catch (e: Exception) {
            Algorithm.SHA1
        }

    private enum class Algorithm(val prefix: String, val jcaName: String) {
        // PBKDF2WithHmacSHA256 появился в Android 8.0 (API 26), на API 24–25 — SHA-1.
        SHA256(ALGORITHM_SHA256, "PBKDF2WithHmacSHA256"),
        SHA1(ALGORITHM_SHA1, "PBKDF2WithHmacSHA1")
    }

    // Байты в hex.
    private fun ByteArray.toHex(): String = joinToString("") { byte -> "%02x".format(byte) }

    // Разбирает hex; null, если строка битая.
    private fun String.hexToBytes(): ByteArray? {
        if (length % 2 != 0) return null
        val result = ByteArray(length / 2)
        for (index in result.indices) {
            val high = Character.digit(this[index * 2], 16)
            val low = Character.digit(this[index * 2 + 1], 16)
            if (high < 0 || low < 0) return null
            result[index] = ((high shl 4) + low).toByte()
        }
        return result
    }

    companion object {
        const val ALGORITHM_SHA256 = "pbkdf2_sha256"
        const val ALGORITHM_SHA1 = "pbkdf2_sha1"

        /** 120 000 итераций — компромисс скорости на телефоне и стойкости. */
        const val DEFAULT_ITERATIONS = 120_000
        private const val MAX_ITERATIONS = 5_000_000
        private const val SALT_BYTES = 16
        private const val KEY_BITS = 256

        /** Минимальная длина пароля, которую проверяет валидация регистрации. */
        const val MIN_PASSWORD_LENGTH = 8
    }
}
