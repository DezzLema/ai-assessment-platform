package ru.ritg.assessmentritg.data.model

import ru.ritg.assessmentritg.data.remote.GenerationJobDto

// Фоновая генерация вопросов на сервере.
// Сервер отдаёт jobId, приложение опрашивает статус, задание не теряется при сворачивании.
data class GenerationJob(
    val jobId: String,
    val status: String,
    val requested: Int,
    val created: Int,
    val skipped: Int = 0,
    val error: String? = null,
    // Локальное состояние: последний опрос не удался, но задание считается на сервере.
    // Это не ошибка генерации, поэтому показываем спокойную подпись.
    val connectionUnstable: Boolean = false
) {

    /** Задание ещё в очереди или выполняется — опрос продолжается. */
    val isActive: Boolean get() = status == STATUS_QUEUED || status == STATUS_RUNNING

    // Задание завершено.
    val isDone: Boolean get() = status == STATUS_DONE

    // Задание завершилось ошибкой.
    val isFailed: Boolean get() = status == STATUS_FAILED

    /** Задание отменено; created остаются в банке. */
    val isCancelled: Boolean get() = status == STATUS_CANCELLED

    /** done с пояснением сервера: часть вопросов не создана, но сохранённые есть. */
    val isPartial: Boolean get() = isDone && !error.isNullOrBlank()

    // Доля готовности created / requested.
    // null — прогресс неопределённый.
    val progress: Float?
        get() {
            if (requested <= 0) return null
            if (created <= 0 && status == STATUS_QUEUED) return null
            return (created.toFloat() / requested.toFloat()).coerceIn(0f, 1f)
        }

    /** Подпись прогресса для диалога и баннера. */
    fun progressLabel(): String = "Создано $created из $requested"

    // Итог задания для пользователя: сколько добавлено и сколько уже было в банке.
    // Пояснение сервера при частичном успехе не считается провалом.
    fun doneMessage(): String {
        val base = "Готово: добавлено $created из $requested"
        val withSkipped = if (skipped > 0) "$base, $skipped уже были в банке" else base
        return when {
            error.isNullOrBlank() -> withSkipped
            else -> "$withSkipped. $error"
        }
    }

    /** Спокойная подпись вместо ошибки, пока связь с сервером нестабильна. */
    fun connectionHint(): String? = if (connectionUnstable) UNSTABLE_HINT else null

    companion object {
        const val STATUS_QUEUED = "queued"
        const val STATUS_RUNNING = "running"
        const val STATUS_DONE = "done"
        const val STATUS_FAILED = "failed"
    const val STATUS_CANCELLED = "cancelled"

        /** Не пугаем пользователя: генерация идёт на сервере, опрос просто повторяется. */
        const val UNSTABLE_HINT = "Связь нестабильна — продолжаем ждать ответ сервера…"

        // Неизвестный статус считаем очередью: задание на сервере уже создано.
        // Лучше продолжить опрос, чем показать ложную ошибку.
        fun normalizeStatus(raw: String?): String = when (raw?.trim()?.lowercase()) {
            STATUS_DONE -> STATUS_DONE
            STATUS_FAILED -> STATUS_FAILED
            STATUS_CANCELLED -> STATUS_CANCELLED
            STATUS_RUNNING -> STATUS_RUNNING
            STATUS_QUEUED -> STATUS_QUEUED
            else -> STATUS_QUEUED
        }

        // Собирает задание из ответа сервера.
        fun from(dto: GenerationJobDto): GenerationJob = GenerationJob(
            jobId = dto.jobId,
            status = normalizeStatus(dto.status),
            requested = dto.requested.coerceAtLeast(0),
            created = dto.created.coerceAtLeast(0),
            skipped = dto.skipped.coerceAtLeast(0),
            error = dto.error?.takeIf { it.isNotBlank() }
        )

        // Задание из хранилища после перезапуска: статус покажет первый опрос.
        fun restored(jobId: String): GenerationJob = GenerationJob(
            jobId = jobId,
            status = STATUS_QUEUED,
            requested = 0,
            created = 0,
            error = null
        )
    }
}
