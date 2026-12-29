package ru.ritg.assessmentvt.data.model

// Правила опроса статуса генерации.
// Обрыв связи или 5xx на одном запросе ещё не провал: опрашиваем, пока сервер
// не скажет done/failed. Лимиты нужны только чтобы не опрашивать вечно.
object GenerationPolling {

    // Пауза между запросами статуса.
    const val INTERVAL_MS = 2_000L

    // Сколько всего ждём задание. Сервер сам режет очередь 30 минутами.
    const val MAX_WAIT_MS = 30 * 60_000L

    // Сколько терпим полное молчание сервера. Генерация при этом не прерывается,
    // jobId остаётся в хранилище и опрос возобновится при возврате на вкладку.
    const val MAX_SILENCE_MS = 10 * 60_000L

    // Страховка от плотного цикла: 900 опросов по 2 с - те же 30 минут.
    const val MAX_POLLS = 900

    // Продолжать ли опрос: задание активно и не вышли ни по времени, ни по числу попыток.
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
