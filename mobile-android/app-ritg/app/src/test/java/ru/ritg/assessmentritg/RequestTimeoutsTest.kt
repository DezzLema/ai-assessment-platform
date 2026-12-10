package ru.ritg.assessmentritg

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ritg.assessmentritg.data.remote.RequestTimeouts

/**
 * Политика таймаутов: проверка ответов моделью занимает минуты, поэтому загрузка
 * снимка, ответ и завершение попытки должны ждать дольше обычных 45 секунд.
 * Списочные/статусные GET-запросы остаются быстрыми.
 */
class RequestTimeoutsTest {

    @Test
    fun `attempt snapshot upload waits for model grading`() {
        assertTrue(
            RequestTimeouts.requiresLongReadTimeout(
                method = "POST",
                encodedPath = "/api/mobile/attempts"
            )
        )
    }

    @Test
    fun `answer and complete calls wait for model grading`() {
        assertTrue(
            RequestTimeouts.requiresLongReadTimeout(
                method = "PATCH",
                encodedPath = "/api/mobile/attempts/abc/questions/3"
            )
        )
        assertTrue(
            RequestTimeouts.requiresLongReadTimeout(
                method = "POST",
                encodedPath = "/api/mobile/attempts/abc/complete"
            )
        )
    }

    @Test
    fun `attempt reads stay on the normal timeout`() {
        assertFalse(
            RequestTimeouts.requiresLongReadTimeout(
                method = "GET",
                encodedPath = "/api/mobile/attempts"
            )
        )
        assertFalse(
            RequestTimeouts.requiresLongReadTimeout(
                method = "GET",
                encodedPath = "/api/mobile/attempts/abc"
            )
        )
        assertFalse(
            RequestTimeouts.requiresLongReadTimeout(
                method = "GET",
                encodedPath = "/api/mobile/attempts/abc/messages"
            )
        )
        // Старт серверной попытки не ждёт модель.
        assertFalse(
            RequestTimeouts.requiresLongReadTimeout(
                method = "POST",
                encodedPath = "/api/mobile/attempts/start"
            )
        )
    }

    @Test
    fun `question generation keeps its long timeout`() {
        assertTrue(
            RequestTimeouts.requiresLongReadTimeout(
                method = "POST",
                encodedPath = "/api/mobile/admin/subjects/s-1/questions/generate"
            )
        )
        assertTrue(
            RequestTimeouts.requiresLongReadTimeout(
                method = "GET",
                encodedPath = "/api/mobile/admin/questions/generate/job-1"
            )
        )
    }

    @Test
    fun `other endpoints keep the default timeout`() {
        assertFalse(
            RequestTimeouts.requiresLongReadTimeout(
                method = "GET",
                encodedPath = "/api/mobile/bootstrap"
            )
        )
        assertFalse(
            RequestTimeouts.requiresLongReadTimeout(
                method = "POST",
                encodedPath = "/api/mobile/auth/login"
            )
        )
    }
}
