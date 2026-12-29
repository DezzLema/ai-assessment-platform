package ru.ritg.assessmentritg.data.model

// Политика опроса статуса генерации.
// Обрыв связи не считается провалом: опрос идёт, пока сервер не скажет done или failed.
object GenerationPolling {

    /** Интервал между запросами статуса. */
    const val INTERVAL_MS = 2_000L

    // Сколько всего ждём задание: очередь на сервере ограничена 30 минутами.
    const val MAX_WAIT_MS = 30 * 60_000L

    // Сколько терпим полное молчание сервера, дальше опрос останавливаем.
    // jobId остаётся в хранилище, опрос продолжится при возврате на вкладку.
    const val MAX_SILENCE_MS = 10 * 60_000L

    /** Страховка от «плотного» цикла: 900 опросов при шаге 2 с — это те же 30 минут. */
    const val MAX_POLLS = 900

    // Продолжать ли опрос: задание активно и лимиты по времени и числу запросов не вышли.
    fun shouldContinue(
        job: GenerationJob,
        elapsedMs: Long,
        silenceMs: Long,
        polls: Int
    ): Boolean = job.isActive &&
        elapsedMs < MAX_WAIT_MS &&
        silenceMs < MAX_SILENCE_MS &&
        polls < MAX_POLLS
}
