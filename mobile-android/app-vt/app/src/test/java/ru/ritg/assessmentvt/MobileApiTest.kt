package ru.ritg.assessmentvt

import com.jakewharton.retrofit2.converter.kotlinx.serialization.asConverterFactory
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import ru.ritg.assessmentvt.data.remote.MobileApi
import ru.ritg.assessmentvt.data.remote.MobileJson

/**
 * Контракт с Laravel: проверяем, что DTO разбираются без падений и что
 * клиент отправляет токен/JSON так, как ожидает бэкенд.
 */
class MobileApiTest {

    private lateinit var server: MockWebServer
    private lateinit var api: MobileApi

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()

        api = Retrofit.Builder()
            .baseUrl(server.url("/"))
            .client(OkHttpClient())
            .addConverterFactory(MobileJson.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(MobileApi::class.java)
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `bootstrap parses shared subject and question bank`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "data": {
                    "serverTime": "2026-12-06T08:00:00Z",
                    "user": {
                      "id": "u-1",
                      "email": "admin@ulstu.ru",
                      "fullName": "Администратор",
                      "role": "admin",
                      "emailVerified": true
                    },
                    "directions": [
                      {"id": "d-1", "code": "09.03.01", "title": "ИВТ"}
                    ],
                    "subjects": [
                      {
                        "id": "s-1",
                        "assessmentId": "a-1",
                        "title": "Базы данных",
                        "questionsCount": 15,
                        "durationMinutes": 45,
                        "availableUntil": "2026-12-20T20:59:00Z",
                        "questions": [
                          {
                            "id": "q-1",
                            "text": "Что такое НФ?",
                            "maxScore": 2.0,
                            "points": [
                              {"position": 1, "text": "Определение", "weight": 1.0}
                            ]
                          }
                        ]
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val response = api.bootstrap().data

        assertEquals("admin", response.user.role)
        assertEquals(1, response.directions.size)
        assertEquals("s-1", response.subjects.first().id)
        assertEquals(15, response.subjects.first().questionsCount)
        assertEquals("q-1", response.subjects.first().questions.first().id)
        assertEquals("Определение", response.subjects.first().questions.first().points.first().text)
    }

    @Test
    fun `login parses bearer token and user`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "data": {
                    "token": "1|secret-token",
                    "tokenType": "Bearer",
                    "user": {"id": "u-1", "email": "admin@ulstu.ru", "fullName": "Админ", "role": "admin"}
                  }
                }
                """.trimIndent()
            )
        )

        val response = api.login(
            buildJsonObject {
                put("email", "admin@ulstu.ru")
                put("password", "secret")
                put("device_name", "JUnit")
            }
        )

        val request = server.takeRequest()
        assertEquals("/api/mobile/auth/login", request.path)
        assertTrue(request.body.readUtf8().contains("admin@ulstu.ru"))
        assertEquals("1|secret-token", response.data.token)
    }

    @Test
    fun `attempt upload keeps dialogue messages`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """
                {
                  "data": {
                    "id": "a-1",
                    "status": "graded",
                    "percent": 80.0,
                    "messages": [
                      {"id": "m-1", "sequence": 1, "role": "assistant", "messageType": "question", "content": "Вопрос"},
                      {"id": "m-2", "sequence": 2, "role": "user", "messageType": "answer", "content": "Ответ"}
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val response = api.uploadAttempt(
            buildJsonObject {
                put("id", "a-1")
                put("subject_id", "s-1")
                put("status", "graded")
            }
        )

        assertEquals(80.0, response.data.percent)
        assertEquals(2, response.data.messages.size)
        assertEquals("Ответ", response.data.messages[1].content)
    }
}
