package ru.ritg.assessmentritg.data.remote

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import ru.ritg.assessmentritg.BuildConfig
import java.util.concurrent.TimeUnit

/** Единая JSON-конфигурация клиента: сервер может добавлять поля без поломки приложения. */
val MobileJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
    coerceInputValues = true
}

// Собирает Retrofit-клиент с токеном, логированием и таймаутами.
class MobileApiFactory(
    private val tokenStore: TokenStore
) {
    // Создаёт клиент мобильного API.
    fun create(): MobileApi {
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val token = tokenStore.token()
                val request = if (token.isNullOrBlank()) {
                    chain.request()
                } else {
                    chain.request().newBuilder()
                        .addHeader("Authorization", "Bearer $token")
                        .build()
                }
                chain.proceed(request)
            }
            .addInterceptor(logging)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            // Для долгих запросов поднимаем таймаут чтения, иначе клиент оборвёт
            // соединение раньше, чем сервер закончит.
            .addInterceptor { chain ->
                val request = chain.request()
                if (RequestTimeouts.requiresLongReadTimeout(
                        method = request.method,
                        encodedPath = request.url.encodedPath
                    )
                ) {
                    chain.withReadTimeout(
                        RequestTimeouts.LONG_READ_TIMEOUT_SECONDS,
                        TimeUnit.SECONDS
                    ).proceed(request)
                } else {
                    chain.proceed(request)
                }
            }
            .build()

        val baseUrl = BuildConfig.API_BASE_URL.trimEnd('/') + "/"

        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(MobileJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(MobileApi::class.java)
    }
}
