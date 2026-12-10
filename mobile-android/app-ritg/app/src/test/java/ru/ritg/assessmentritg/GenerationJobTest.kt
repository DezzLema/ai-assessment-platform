package ru.ritg.assessmentritg

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ritg.assessmentritg.data.model.GenerationJob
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
    fun `laravel job payload is parsed`() {
        val response = MobileJson.decodeFromString<GenerationJobResponse>(
            """
            {
              "data": {
                "jobId": "0f0a6c9e-1111-2222-3333-444455556666",
                "status": "done",
                "requested": 2,
                "created": 2,
                "error": null
              }
            }
            """.trimIndent()
        )

        val job = GenerationJob.from(response.data)
        assertEquals("0f0a6c9e-1111-2222-3333-444455556666", job.jobId)
        assertTrue(job.isDone)
        assertEquals(1f, job.progress!!, 0.0001f)
    }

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
}
