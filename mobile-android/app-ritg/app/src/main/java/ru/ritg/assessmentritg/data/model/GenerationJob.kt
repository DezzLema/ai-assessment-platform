package ru.ritg.assessmentritg.data.model

import ru.ritg.assessmentritg.data.remote.GenerationJobDto

/**
 * Фоновая генерация вопросов на сервере.
 *
 * `POST /admin/subjects/{id}/questions/generate` отвечает 202 и сразу отдаёт `jobId`,
 * дальше приложение опрашивает `GET /admin/questions/generate/{jobId}`. Генерация
 * выполняется на сервере в очереди, поэтому приложение можно свернуть или закрыть:
 * задание не теряется, а по возвращении опрос продолжается с сохранённого `jobId`.
 */
data class GenerationJob(
    val jobId: String,
    val status: String,
    val requested: Int,
    val created: Int,
    val error: String? = null
) {

    /** Задание ещё в очереди или выполняется — опрос продолжается. */
    val isActive: Boolean get() = status == STATUS_QUEUED || status == STATUS_RUNNING

    val isDone: Boolean get() = status == STATUS_DONE

    val isFailed: Boolean get() = status == STATUS_FAILED

    /**
     * Доля готовности для `LinearProgressIndicator`: `created / requested`.
     * `null` означает неопределённый прогресс (задание в очереди, счётчик ещё не сдвинулся).
     */
    val progress: Float?
        get() {
            if (requested <= 0) return null
            if (created <= 0 && status == STATUS_QUEUED) return null
            return (created.toFloat() / requested.toFloat()).coerceIn(0f, 1f)
        }

    /** Подпись прогресса для диалога и баннера. */
    fun progressLabel(): String = "Создано $created из $requested"

    companion object {
        const val STATUS_QUEUED = "queued"
        const val STATUS_RUNNING = "running"
        const val STATUS_DONE = "done"
        const val STATUS_FAILED = "failed"

        /**
         * Неизвестный статус считаем «в очереди»: задание на сервере уже создано,
         * поэтому безопаснее продолжить опрос, чем показать ложную ошибку.
         */
        fun normalizeStatus(raw: String?): String = when (raw?.trim()?.lowercase()) {
            STATUS_DONE -> STATUS_DONE
            STATUS_FAILED -> STATUS_FAILED
            STATUS_RUNNING -> STATUS_RUNNING
            STATUS_QUEUED -> STATUS_QUEUED
            else -> STATUS_QUEUED
        }

        fun from(dto: GenerationJobDto): GenerationJob = GenerationJob(
            jobId = dto.jobId,
            status = normalizeStatus(dto.status),
            requested = dto.requested.coerceAtLeast(0),
            created = dto.created.coerceAtLeast(0),
            error = dto.error?.takeIf { it.isNotBlank() }
        )

        /**
         * Задание, восстановленное из хранилища после перезапуска процесса: серверный
         * статус неизвестен, его покажет первый же опрос.
         */
        fun restored(jobId: String): GenerationJob = GenerationJob(
            jobId = jobId,
            status = STATUS_QUEUED,
            requested = 0,
            created = 0,
            error = null
        )
    }
}
