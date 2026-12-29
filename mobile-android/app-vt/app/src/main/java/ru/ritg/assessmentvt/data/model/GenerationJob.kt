package ru.ritg.assessmentvt.data.model

import ru.ritg.assessmentvt.data.remote.GenerationJobDto

// Задание фоновой генерации вопросов на сервере.
// Сервер отвечает 202 и отдаёт jobId, дальше приложение опрашивает статус.
// created - сколько вопросов добавлено, skipped - сколько повторов сервер отбросил.
data class GenerationJob(
    val jobId: String,
    val status: String,
    val requested: Int,
    val created: Int,
    val skipped: Int = 0,
    val error: String? = null,
    // Локальный флаг: последний опрос не прошёл, но задание на сервере живо.
    // Это не ошибка генерации, поэтому в UI спокойная подпись, а не красный текст.
    val connectionUnstable: Boolean = false
) {

    // Задание в очереди или выполняется, опрос продолжаем.
    val isActive: Boolean get() = status == STATUS_QUEUED || status == STATUS_RUNNING

    val isDone: Boolean get() = status == STATUS_DONE

    val isFailed: Boolean get() = status == STATUS_FAILED

    // Задание отменено, созданные вопросы остаются в банке.
    val isCancelled: Boolean get() = status == STATUS_CANCELLED

    // done с пояснением сервера: часть вопросов не создана, но сохранённые есть.
    val isPartial: Boolean get() = isDone && !error.isNullOrBlank()

    // Доля готовности для LinearProgressIndicator. null - прогресс неопределённый.
    val progress: Float?
        get() {
            if (requested <= 0) return null
            if (created <= 0 && status == STATUS_QUEUED) return null
            return (created.toFloat() / requested.toFloat()).coerceIn(0f, 1f)
        }

    // Подпись прогресса для диалога и баннера.
    fun progressLabel(): String = "Создано $created из $requested"

    // Итог задания: сколько добавлено, сколько было в банке и что сказал сервер.
    fun doneMessage(): String {
        val base = "Готово: добавлено $created из $requested"
        val withSkipped = if (skipped > 0) "$base, $skipped уже были в банке" else base
        return when {
            error.isNullOrBlank() -> withSkipped
            else -> "$withSkipped. $error"
        }
    }

    // Спокойная подпись вместо ошибки, пока связь с сервером нестабильна.
    fun connectionHint(): String? = if (connectionUnstable) UNSTABLE_HINT else null

    companion object {
        const val STATUS_QUEUED = "queued"
        const val STATUS_RUNNING = "running"
        const val STATUS_DONE = "done"
        const val STATUS_FAILED = "failed"
    const val STATUS_CANCELLED = "cancelled"

        // Генерация идёт на сервере, поэтому просто повторяем опрос.
        const val UNSTABLE_HINT = "Связь нестабильна — продолжаем ждать ответ сервера…"

        // Неизвестный статус считаем "в очереди": задание уже создано,
        // так что лучше продолжить опрос, чем показать ложную ошибку.
        fun normalizeStatus(raw: String?): String = when (raw?.trim()?.lowercase()) {
            STATUS_DONE -> STATUS_DONE
            STATUS_FAILED -> STATUS_FAILED
            STATUS_CANCELLED -> STATUS_CANCELLED
            STATUS_RUNNING -> STATUS_RUNNING
            STATUS_QUEUED -> STATUS_QUEUED
            else -> STATUS_QUEUED
        }

        // Собирает задание из ответа сервера, попутно чистя отрицательные счётчики.
        fun from(dto: GenerationJobDto): GenerationJob = GenerationJob(
            jobId = dto.jobId,
            status = normalizeStatus(dto.status),
            requested = dto.requested.coerceAtLeast(0),
            created = dto.created.coerceAtLeast(0),
            skipped = dto.skipped.coerceAtLeast(0),
            error = dto.error?.takeIf { it.isNotBlank() }
        )

        // Задание из хранилища после перезапуска: реальный статус покажет первый опрос.
        fun restored(jobId: String): GenerationJob = GenerationJob(
            jobId = jobId,
            status = STATUS_QUEUED,
            requested = 0,
            created = 0,
            error = null
        )
    }
}
