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

class MobileApiFactory(
    private val tokenStore: TokenStore
) {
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
            /*
             * Генерация вопросов в облаке занимает десятки секунд на один вопрос.
             * Пути старта (`POST .../questions/generate`) и опроса статуса
             * (`GET .../questions/generate/{jobId}`) получают повышенный таймаут чтения,
             * чтобы клиент не обрывал соединение раньше, чем ответит сервер.
             */
            .addInterceptor { chain ->
                val request = chain.request()
                val path = request.url.encodedPath
                if (path.contains("/questions/generate")) {
                    chain.withReadTimeout(600, TimeUnit.SECONDS).proceed(request)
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
