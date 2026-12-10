package ru.ritg.assessmentritg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ritg.assessmentritg.data.model.GenerationJob
import ru.ritg.assessmentritg.data.model.GenerationPolling
import ru.ritg.assessmentritg.data.remote.GenerationJobDto
import ru.ritg.assessmentritg.data.remote.GenerationJobResponse
import ru.ritg.assessmentritg.data.remote.MobileJson

/**
 * Разбор статуса фоновой генерации и отображение прогресса.
 *
 * Сервер отвечает `queued|running|done|failed`; прогресс — `created / requested`.
 * Пока задание в очереди и счётчик не сдвинулся, прогресс неопределённый.
 */
class GenerationJobTest {

    @Test
    fun `dto is mapped with normalized status`() {
        val job = GenerationJob.from(
            GenerationJobDto(
                jobId = "job-1",
                status = " RUNNING ",
                requested = 5,
                created = 2,
                error = null
            )
        )

        assertEquals("job-1", job.jobId)
        assertEquals(GenerationJob.STATUS_RUNNING, job.status)
        assertTrue(job.isActive)
        assertFalse(job.isDone)
        assertFalse(job.isFailed)
        assertNull(job.error)
    }

    @Test
    fun `queued job without progress is indeterminate`() {
        val job = GenerationJob(
            jobId = "job-1",
            status = GenerationJob.STATUS_QUEUED,
            requested = 5,
            created = 0
        )

        assertNull(job.progress)
        assertTrue(job.isActive)
        assertEquals("Создано 0 из 5", job.progressLabel())
    }

    @Test
    fun `running job reports created of requested`() {
        val job = GenerationJob(
            jobId = "job-1",
            status = GenerationJob.STATUS_RUNNING,
            requested = 5,
            created = 2
        )

        assertEquals(0.4f, job.progress!!, 0.0001f)
        assertEquals("Создано 2 из 5", job.progressLabel())
    }

    @Test
    fun `done job is fully progressed and inactive`() {
        val job = GenerationJob(
            jobId = "job-1",
            status = GenerationJob.STATUS_DONE,
            requested = 5,
            created = 5
        )

        assertEquals(1f, job.progress!!, 0.0001f)
        assertFalse(job.isActive)
        assertTrue(job.isDone)
    }

    @Test
    fun `progress is clamped and safe without requested count`() {
        val overflow = GenerationJob(
            jobId = "job-1",
            status = GenerationJob.STATUS_RUNNING,
            requested = 2,
            created = 4
        )
        assertEquals(1f, overflow.progress!!, 0.0001f)

        val unknownCount = GenerationJob(
            jobId = "job-1",
            status = GenerationJob.STATUS_RUNNING,
            requested = 0,
            created = 0
        )
        assertNull(unknownCount.progress)
    }

    @Test
    fun `unknown status keeps polling instead of failing`() {
        assertEquals(GenerationJob.STATUS_QUEUED, GenerationJob.normalizeStatus(null))
        assertEquals(GenerationJob.STATUS_QUEUED, GenerationJob.normalizeStatus(""))
        assertEquals(GenerationJob.STATUS_QUEUED, GenerationJob.normalizeStatus("weird"))
        assertEquals(GenerationJob.STATUS_FAILED, GenerationJob.normalizeStatus("FAILED"))
        assertEquals(GenerationJob.STATUS_DONE, GenerationJob.normalizeStatus("Done"))
    }

    @Test
    fun `failed job exposes server error`() {
        val job = GenerationJob.from(
            GenerationJobDto(
                jobId = "job-1",
                status = "failed",
                requested = 5,
                created = 0,
                error = "ai-agent недоступен"
            )
        )

        assertTrue(job.isFailed)
        assertFalse(job.isActive)
        assertEquals("ai-agent недоступен", job.error)
    }

    @Test
    fun `blank error is dropped`() {
        val job = GenerationJob.from(
            GenerationJobDto(jobId = "job-1", status = "done", requested = 1, created = 1, error = "  ")
        )

        assertNull(job.error)
    }

    @Test
    fun `restored job polls again from stored id`() {
        val job = GenerationJob.restored("job-1")

        assertEquals("job-1", job.jobId)
        assertTrue(job.isActive)
        assertNull(job.progress)
    }

    @Test
    fun `skipped duplicates are mapped from payload`() {
        val job = GenerationJob.from(
            GenerationJobDto(
                jobId = "job-1",
                status = "done",
                requested = 3,
                created = 2,
                skipped = 1
            )
        )

        assertEquals(2, job.created)
        assertEquals(1, job.skipped)
        assertEquals("Готово: добавлено 2 из 3, 1 уже были в банке", job.doneMessage())
    }

    @Test
    fun `done message without duplicates keeps short wording`() {
        val job = GenerationJob(
            jobId = "job-1",
            status = GenerationJob.STATUS_DONE,
            requested = 3,
            created = 2
        )

        assertEquals("Готово: добавлено 2 из 3", job.doneMessage())
        assertEquals(0, job.skipped)
    }

    @Test
    fun `partial done appends server explanation`() {
        val job = GenerationJob(
            jobId = "job-1",
            status = GenerationJob.STATUS_DONE,
            requested = 3,
            created = 2,
            skipped = 1,
            error = "Часть вопросов не создана: модель вернула ошибку"
        )

        assertTrue(job.isDone)
        assertTrue(job.isPartial)
        assertFalse(job.isFailed)
        assertEquals(
            "Готово: добавлено 2 из 3, 1 уже были в банке. " +
                "Часть вопросов не создана: модель вернула ошибку",
            job.doneMessage()
        )
    }

    @Test
    fun `done with zero created is not a crash and shows explanation`() {
        val job = GenerationJob.from(
            GenerationJobDto(
                jobId = "job-1",
                status = "done",
                requested = 2,
                created = 0,
                skipped = 2,
                error = "Модель предложила только вопросы, которые уже есть в банке."
            )
        )

        assertTrue(job.isDone)
        assertTrue(job.isPartial)
        assertEquals(
            "Готово: добавлено 0 из 2, 2 уже были в банке. " +
                "Модель предложила только вопросы, которые уже есть в банке.",
            job.doneMessage()
        )
    }

    @Test
    fun `unstable connection shows calm hint instead of error`() {
        val job = GenerationJob(
            jobId = "job-1",
            status = GenerationJob.STATUS_RUNNING,
            requested = 3,
            created = 1
        )

        assertNull(job.connectionHint())

        val unstable = job.copy(connectionUnstable = true)
        assertEquals(GenerationJob.UNSTABLE_HINT, unstable.connectionHint())
        assertTrue(unstable.isActive)
        // Подпись прогресса при этом не меняется: счётчик остаётся серверным.
        assertEquals("Создано 1 из 3", unstable.progressLabel())
    }

    @Test
    fun `polling continues through transient errors until server settles`() {
        val running = GenerationJob(
            jobId = "job-1",
            status = GenerationJob.STATUS_RUNNING,
            requested = 2,
            created = 0
        )

        // 5, 50 и почти 300 неудачных опросов подряд больше не останавливают ожидание.
        assertTrue(
            GenerationPolling.shouldContinue(
                running,
                elapsedMs = 10_000L,
                silenceMs = 10_000L,
                polls = 5
            )
        )
        assertTrue(
            GenerationPolling.shouldContinue(
                running,
                elapsedMs = 9 * 60_000L,
                silenceMs = 9 * 60_000L,
                polls = 270
            )
        )

        val done = running.copy(status = GenerationJob.STATUS_DONE, created = 2)
        val failed = running.copy(status = GenerationJob.STATUS_FAILED, error = "ai-agent недоступен")

        assertFalse(
            GenerationPolling.shouldContinue(done, elapsedMs = 1_000L, silenceMs = 0L, polls = 1)
        )
        assertFalse(
            GenerationPolling.shouldContinue(failed, elapsedMs = 1_000L, silenceMs = 0L, polls = 1)
        )
    }

    @Test
    fun `polling survives silence shorter than ten minutes`() {
        val running = GenerationJob(
            jobId = "job-1",
            status = GenerationJob.STATUS_RUNNING,
            requested = 2,
            created = 0
        )

        // Сервер молчит 9 минут, но задание ещё живо — продолжаем ждать.
        assertTrue(
            GenerationPolling.shouldContinue(
                running,
                elapsedMs = 9 * 60_000L,
                silenceMs = 9 * 60_000L,
                polls = 250
            )
        )
        // Молчание дольше 10 минут — прекращаем опрос до возврата на вкладку.
        assertFalse(
            GenerationPolling.shouldContinue(
                running,
                elapsedMs = 12 * 60_000L,
                silenceMs = GenerationPolling.MAX_SILENCE_MS,
                polls = 300
            )
        )
    }

    @Test
    fun `long job is polled until server queue timeout`() {
        val running = GenerationJob(
            jobId = "job-1",
            status = GenerationJob.STATUS_RUNNING,
            requested = 2,
            created = 0
        )

        // Наблюдались задания длиной ~11 минут: 10-минутный потолок их бы обрывал.
        assertTrue(
            GenerationPolling.shouldContinue(
                running,
                elapsedMs = 11 * 60_000L,
                silenceMs = 2_000L,
                polls = 330
            )
        )
        assertFalse(
            GenerationPolling.shouldContinue(
                running,
                elapsedMs = GenerationPolling.MAX_WAIT_MS,
                silenceMs = 2_000L,
                polls = 1
            )
        )
        assertFalse(
            GenerationPolling.shouldContinue(
                running,
                elapsedMs = 1_000L,
                silenceMs = 2_000L,
                polls = GenerationPolling.MAX_POLLS
            )
        )
    }
}

/**
 * Контракт с Laravel: `skipped` приходит в payload, но старые сборки сервера
 * могут его не присылать — DTO обязан подставить 0.
 */
class GenerationJobPayloadTest {

    @Test
    fun `payload with skipped is parsed`() {
        val response = MobileJson.decodeFromString<GenerationJobResponse>(
            """
            {
              "data": {
                "jobId": "0f0a6c9e-1111-2222-3333-444455556666",
                "status": "done",
                "requested": 3,
                "created": 2,
                "skipped": 1,
                "error": "Часть вопросов не создана: таймаут модели"
              }
            }
            """.trimIndent()
        )

        val job = GenerationJob.from(response.data)
        assertEquals(2, job.created)
        assertEquals(1, job.skipped)
        assertTrue(job.isDone)
        assertTrue(job.isPartial)
        assertEquals(
            "Готово: добавлено 2 из 3, 1 уже были в банке. " +
                "Часть вопросов не создана: таймаут модели",
            job.doneMessage()
        )
    }

    @Test
    fun `payload without skipped field still parses`() {
        val response = MobileJson.decodeFromString<GenerationJobResponse>(
            """
            {
              "data": {
                "jobId": "job-legacy",
                "status": "done",
                "requested": 1,
                "created": 1,
                "error": null
              }
            }
            """.trimIndent()
        )

        val job = GenerationJob.from(response.data)
        assertEquals(0, job.skipped)
        assertEquals("Готово: добавлено 1 из 1", job.doneMessage())
    }
}