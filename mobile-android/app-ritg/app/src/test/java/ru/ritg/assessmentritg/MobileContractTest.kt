package ru.ritg.assessmentritg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ritg.assessmentritg.data.remote.ApiErrorDto
import ru.ritg.assessmentritg.data.remote.BootstrapResponse
import ru.ritg.assessmentritg.data.remote.MobileJson
import ru.ritg.assessmentritg.data.repository.RemoteTime

/**
 * Контракт мобильного API: имена полей приходят от Laravel-пресентера в camelCase,
 * ID — UUID-строки, даты — ISO-8601 UTC. Тест ловит расхождение DTO с бэкендом
 * без запуска устройства.
 */
class MobileContractTest {

    private val bootstrapJson = """
        {
          "data": {
            "serverTime": "2026-12-10T10:00:00Z",
            "user": {
              "id": "11111111-1111-1111-1111-111111111111",
              "email": "employee@ritg.ru",
              "fullName": "Иванов Иван Иванович",
              "role": "student",
              "status": "active",
              "directionId": "22222222-2222-2222-2222-222222222222",
              "direction": {
                "id": "22222222-2222-2222-2222-222222222222",
                "code": "it",
                "title": "Информационные технологии",
                "sortOrder": 3,
                "isActive": true
              },
              "emailVerified": true,
              "isProtected": false,
              "createdAt": "2026-01-01T00:00:00Z",
              "updatedAt": "2026-01-02T00:00:00Z",
              "deletedAt": null,
              "extraServerField": "ignored"
            },
            "directions": [
              {
                "id": "22222222-2222-2222-2222-222222222222",
                "code": "it",
                "title": "Информационные технологии",
                "sortOrder": 3,
                "isActive": true
              }
            ],
            "subjects": [
              {
                "id": "33333333-3333-3333-3333-333333333333",
                "assessmentId": "44444444-4444-4444-4444-444444444444",
                "code": "ot",
                "title": "Аттестация по охране труда",
                "description": "Ежегодная проверка",
                "isActive": true,
                "status": "published",
                "maxAttempts": 3,
                "availableFrom": "2026-12-01T00:00:00Z",
                "availableUntil": "2026-12-28T23:59:59Z",
                "durationMinutes": 30,
                "questionsCount": 10,
                "timezone": "Europe/Samara",
                "passingScore": 60,
                "shuffleQuestions": true,
                "showResultsImmediately": true,
                "questionsTotal": 1,
                "questions": [
                  {
                    "id": "55555555-5555-5555-5555-555555555555",
                    "subjectId": "33333333-3333-3333-3333-333333333333",
                    "text": "Какие действия предусмотрены при пожаре?",
                    "type": "open",
                    "maxScore": 2.0,
                    "explanation": null,
                    "isGenerated": false,
                    "status": "active",
                    "version": 1,
                    "points": [
                      { "position": 1, "text": "Вызов 112", "quote": null, "weight": 1.0 }
                    ]
                  }
                ]
              }
            ],
            "ai": null
          }
        }
    """.trimIndent()

    @Test
    fun `bootstrap payload from Laravel presenter is parsed`() {
        val bootstrap = MobileJson.decodeFromString<BootstrapResponse>(bootstrapJson).data

        assertEquals("11111111-1111-1111-1111-111111111111", bootstrap.user.id)
        assertEquals("employee@ritg.ru", bootstrap.user.email)
        assertEquals("student", bootstrap.user.role)
        assertTrue(bootstrap.user.emailVerified)
        assertEquals("it", bootstrap.user.direction?.code)

        assertEquals(1, bootstrap.directions.size)
        assertEquals("Информационные технологии", bootstrap.directions.first().title)

        val subject = bootstrap.subjects.single()
        assertEquals("Аттестация по охране труда", subject.title)
        assertEquals(30, subject.durationMinutes)
        assertEquals(10, subject.questionsCount)
        assertEquals("2026-12-28T23:59:59Z", subject.availableUntil)

        val question = subject.questions.single()
        assertEquals("55555555-5555-5555-5555-555555555555", question.id)
        assertEquals(2.0, question.maxScore, 0.0)
        assertEquals(1, question.points.size)
        assertEquals("Вызов 112", question.points.first().text)

        assertNull(bootstrap.ai)
    }

    @Test
    fun `server error payload is parsed`() {
        val error = MobileJson.decodeFromString<ApiErrorDto>(
            """{"code":"cannot_delete_self","message":"Нельзя удалить свою учётную запись.","details":null}"""
        )

        assertEquals("cannot_delete_self", error.code)
        assertEquals("Нельзя удалить свою учётную запись.", error.message)
    }

    @Test
    fun `iso time is converted to millis and back`() {
        val iso = "2026-12-28T10:15:30Z"
        val millis = RemoteTime.toMillis(iso)

        assertEquals(iso, RemoteTime.toIso(millis))
        assertNull(RemoteTime.toMillis(null))
        assertNull(RemoteTime.toMillis(""))
        assertNull(RemoteTime.toIso(null))
    }

    @Test
    fun `deadline from admin form is stored as end of day utc`() {
        val millis = RemoteTime.fromDisplayDate("28.12.2026")

        assertEquals("2026-12-28T23:59:59Z", RemoteTime.toIso(millis))
        assertEquals("28.12.2026", RemoteTime.toDisplayDate(millis!!))
    }

    @Test
    fun `iso deadline from server is rendered in app format`() {
        val millis = RemoteTime.toMillis("2026-12-28T23:59:59Z")

        assertEquals("28.12.2026", RemoteTime.toDisplayDate(millis!!))
        assertEquals("2026-12-28T23:59:59Z", RemoteTime.toIso(RemoteTime.fromDisplayDate("28.12.2026")))
    }

    @Test
    fun `blank deadline is not sent to server`() {
        assertNull(RemoteTime.fromDisplayDate(""))
        assertNull(RemoteTime.fromDisplayDate("   "))
        assertNull(RemoteTime.fromDisplayDate(null))
    }
}
