package ru.ritg.assessmentritg.data.remote

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Токен мобильной сессии хранится в EncryptedSharedPreferences (KeyStore-backed).
 * В Room, логах и обычных настройках токен не появляется.
 */
class TokenStore(context: Context) {

    // При отказе KeyStore токен живёт только в памяти до перезапуска.
    // Plaintext-фолбэк в SharedPreferences недопустим.
    private var memoryToken: String? = null

    private val prefs = runCatching {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        EncryptedSharedPreferences.create(
            context,
            "mobile_auth",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }.getOrNull()

    // Токен из зашифрованных настроек или из памяти.
    fun token(): String? =
        (prefs?.getString(KEY_TOKEN, null) ?: memoryToken)?.takeIf { it.isNotBlank() }

    // Сохраняет токен после входа.
    fun save(token: String) {
        memoryToken = token
        prefs?.edit()?.putString(KEY_TOKEN, token)?.apply()
    }

    // Удаляет токен при выходе.
    fun clear() {
        memoryToken = null
        prefs?.edit()?.remove(KEY_TOKEN)?.apply()
    }

    // Есть ли сохранённый токен.
    fun hasToken(): Boolean = token() != null

    private companion object {
        const val KEY_TOKEN = "bearer_token"
    }
}
