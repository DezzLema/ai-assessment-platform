package ru.ritg.assessmentritg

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
import ru.ritg.assessmentritg.data.remote.MobileApi
import ru.ritg.assessmentritg.data.remote.MobileJson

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

    @Test
    fun `attempt upload exposes server authoritative grading`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "data": {
                    "id": "a-1",
                    "status": "graded",
                    "earnedPoints": 7.5,
                    "maxPoints": 10.0,
                    "percent": 75.0,
                    "gradeCode": "4",
                    "needsReview": false
                  }
                }
                """.trimIndent()
            )
        )

        val data = api.uploadAttempt(buildJsonObject { put("id", "a-1") }).data

        assertEquals(7.5, data.earnedPoints)
        assertEquals(10.0, data.maxPoints)
        assertEquals(75.0, data.percent)
        assertEquals("4", data.gradeCode)
        assertEquals(false, data.needsReview)
    }

    @Test
    fun `missing server grading means needs review`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"data": {"id": "a-1", "status": "graded", "needsReview": true}}"""
            )
        )

        val data = api.uploadAttempt(buildJsonObject { put("id", "a-1") }).data

        assertEquals(true, data.needsReview)
        assertEquals(null, data.percent)
    }

    @Test
    fun `subject materials are parsed`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "data": [
                    {
                      "id": "m-1",
                      "subjectId": "s-1",
                      "originalName": "Инструкция.pdf",
                      "mimeType": "application/pdf",
                      "sizeBytes": 1024,
                      "checksumSha256": "abc",
                      "createdAt": "2026-12-10T10:00:00Z",
                      "downloadUrl": "/api/mobile/materials/m-1/download"
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val material = api.subjectMaterials("s-1").data.single()

        assertEquals("m-1", material.id)
        assertEquals("Инструкция.pdf", material.originalName)
        assertEquals(1024L, material.sizeBytes)
        assertEquals("/api/mobile/materials/m-1/download", material.downloadUrl)
        assertEquals("/api/mobile/subjects/s-1/materials", server.takeRequest().path)
    }

    @Test
    fun `account deletion posts to auth endpoint`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody("""{"message": "Аккаунт удалён"}""")
        )

        val response = api.deleteAccount(buildJsonObject { })

        assertEquals("Аккаунт удалён", response.message)
        val request = server.takeRequest()
        assertEquals("/api/mobile/auth/delete-account", request.path)
        assertEquals("POST", request.method)
    }

    @Test
    fun `attempt dialogue messages endpoint is parsed`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "data": [
                    {"sequence": 1, "role": "assistant", "messageType": "question", "content": "Вопрос"},
                    {"sequence": 2, "role": "user", "messageType": "answer", "content": "Ответ"},
                    {"sequence": 3, "role": "assistant", "messageType": "feedback", "content": "Комментарий"}
                  ]
                }
                """.trimIndent()
            )
        )

        val messages = api.attemptMessages("a-1").data

        assertEquals(3, messages.size)
        assertEquals("feedback", messages[2].messageType)
        assertEquals("Комментарий", messages[2].content)
        assertEquals("/api/mobile/attempts/a-1/messages", server.takeRequest().path)
    }

    @Test
    fun `exam question bank comes from the server`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "data": [
                    {
                      "id": "q-1",
                      "subjectId": "s-1",
                      "text": "Что такое регрессионное тестирование?",
                      "maxScore": 2.0,
                      "points": [
                        {"position": 1, "text": "Проверка после изменений", "weight": 1.0}
                      ]
                    }
                  ]
                }
                """.trimIndent()
            )
        )

        val questions = api.subjectQuestions("s-1").data

        assertEquals(1, questions.size)
        assertEquals("q-1", questions.single().id)
        assertEquals("Что такое регрессионное тестирование?", questions.single().text)
        assertEquals(2.0, questions.single().maxScore, 0.001)
        assertEquals("Проверка после изменений", questions.single().points.single().text)
        assertEquals("/api/mobile/subjects/s-1/questions", server.takeRequest().path)
    }

    @Test
    fun `question generation start returns job id and posts count`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(202).setBody(
                """
                {
                  "data": {
                    "jobId": "job-1",
                    "status": "queued",
                    "requested": 3,
                    "created": 0,
                    "error": null
                  }
                }
                """.trimIndent()
            )
        )

        val job = api.startQuestionGeneration(
            "s-1",
            buildJsonObject { put("count", 3) }
        ).data

        val request = server.takeRequest()
        assertEquals("/api/mobile/admin/subjects/s-1/questions/generate", request.path)
        assertEquals("POST", request.method)
        assertTrue(request.body.readUtf8().contains("\"count\":3"))
        assertEquals("job-1", job.jobId)
        assertEquals("queued", job.status)
        assertEquals(3, job.requested)
        assertEquals(0, job.created)
        assertEquals(null, job.error)
    }

    @Test
    fun `generation status reports created and skipped of requested`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "data": {
                    "jobId": "job-1",
                    "status": "running",
                    "requested": 3,
                    "created": 1,
                    "skipped": 2,
                    "error": null
                  }
                }
                """.trimIndent()
            )
        )

        val job = api.generationStatus("job-1").data

        val request = server.takeRequest()
        assertEquals("/api/mobile/admin/questions/generate/job-1", request.path)
        assertEquals("GET", request.method)
        assertEquals("running", job.status)
        assertEquals(1, job.created)
        assertEquals(2, job.skipped)
        assertEquals(3, job.requested)
    }

    @Test
    fun `generation status without skipped field still parses`() = runBlocking {
        // Старые сборки сервера не присылают skipped: DTO должен подставить 0.
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "data": {
                    "jobId": "job-1",
                    "status": "done",
                    "requested": 2,
                    "created": 1,
                    "error": "Часть вопросов не создана: таймаут модели"
                  }
                }
                """.trimIndent()
            )
        )

        val job = api.generationStatus("job-1").data

        assertEquals(1, job.created)
        assertEquals(0, job.skipped)
        assertEquals("done", job.status)
        assertTrue(job.error!!.startsWith("Часть вопросов не создана"))
    }

    @Test
    fun `attempt refresh reads server grading`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "data": {
                    "id": "a-1",
                    "status": "graded",
                    "percent": 0.0,
                    "needsReview": false,
                    "questions": [
                      {
                        "position": 1,
                        "text": "Что такое нормализация?",
                        "maxScore": 1.0,
                        "status": "graded",
                        "score": 0.0,
                        "feedback": "Студент не ответил на вопрос по источнику «Нормальные формы»."
                      }
                    ],
                    "messages": []
                  }
                }
                """.trimIndent()
            )
        )

        val attempt = api.attempt("a-1").data

        assertEquals("/api/mobile/attempts/a-1", server.takeRequest().path)
        assertEquals("a-1", attempt.id)
        assertEquals(0.0, attempt.percent!!, 0.001)
        assertTrue(!attempt.needsReview)
        assertEquals(1, attempt.questions.size)
        assertEquals(
            "Студент не ответил на вопрос по источнику «Нормальные формы».",
            attempt.questions.single().feedback
        )
        assertEquals(0.0, attempt.questions.single().score!!, 0.001)
    }

    @Test
    fun `attempt upload parses per-question server feedback`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "data": {
                    "id": "a-1",
                    "status": "graded",
                    "percent": 50.0,
                    "gradeCode": "3",
                    "needsReview": false,
                    "questions": [
                      {
                        "position": 1,
                        "text": "Что такое регрессионное тестирование?",
                        "maxScore": 2.0,
                        "status": "graded",
                        "score": 1.0,
                        "feedback": "Не хватает примера."
                      }
                    ]
                  }
                }
                """.trimIndent()
            )
        )

        val data = api.uploadAttempt(buildJsonObject { put("id", "a-1") }).data

        assertEquals(50.0, data.percent!!, 0.001)
        assertEquals(1, data.questions.size)
        assertEquals(1, data.questions.single().position)
        assertEquals(1.0, data.questions.single().score!!, 0.001)
        assertEquals("Не хватает примера.", data.questions.single().feedback)
    }
}
