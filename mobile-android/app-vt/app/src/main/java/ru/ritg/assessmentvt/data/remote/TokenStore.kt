package ru.ritg.assessmentvt.data.remote

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

// Токен сессии лежит в EncryptedSharedPreferences (KeyStore).
// В Room, логах и обычных настройках токен не появляется.
class TokenStore(context: Context) {

    // Если KeyStore недоступен, токен живёт только в памяти до перезапуска:
    // plaintext-фолбэк в SharedPreferences для магазинов недопустим.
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

    // Текущий токен или null.
    fun token(): String? =
        (prefs?.getString(KEY_TOKEN, null) ?: memoryToken)?.takeIf { it.isNotBlank() }

    fun save(token: String) {
        memoryToken = token
        prefs?.edit()?.putString(KEY_TOKEN, token)?.apply()
    }

    fun clear() {
        memoryToken = null
        prefs?.edit()?.remove(KEY_TOKEN)?.apply()
    }

    fun hasToken(): Boolean = token() != null

    private companion object {
        const val KEY_TOKEN = "bearer_token"
    }
}
