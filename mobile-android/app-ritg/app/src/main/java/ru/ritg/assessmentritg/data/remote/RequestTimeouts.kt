package ru.ritg.assessmentritg.data.remote

/**
 * Таймауты «долгих» запросов.
 *
 * Проверка ответов облачной моделью занимает минуты (наблюдалось ~3 минуты на снимок
 * из пяти ответов), а обычный таймаут чтения — 45 секунд. Поэтому запросы, которые
 * уходят в очередь к модели, должны ждать дольше: иначе клиент обрывает соединение,
 * сервер продолжает проверку, а приложение остаётся с заглушкой «Ожидает проверки».
 */
object RequestTimeouts {

    /** Сколько ждём ответ модели на долгих операциях. */
    const val LONG_READ_TIMEOUT_SECONDS = 600

    /**
     * Нужен ли запросу увеличенный таймаут чтения.
     *
     * Долгие операции:
     * - генерация вопросов (старт и опрос статуса);
     * - загрузка снимка попытки (`POST /mobile/attempts`);
     * - ответ/пропуск вопроса (`PATCH /mobile/attempts/{id}/questions/{position}`);
     * - завершение серверной попытки (`POST /mobile/attempts/{id}/complete`).
     *
     * Списочные и статусные GET-запросы остаются с обычным таймаутом.
     */
    fun requiresLongReadTimeout(method: String, encodedPath: String): Boolean {
        if (encodedPath.contains("/questions/generate")) return true
        if (!encodedPath.contains("/mobile/attempts")) return false

        return when (method.uppercase()) {
            // Снимок попытки: ровно `POST /api/mobile/attempts` (start идёт отдельным путём).
            "POST" -> encodedPath.endsWith("/mobile/attempts") ||
                encodedPath.endsWith("/complete")

            // Ответ или пропуск вопроса в серверной попытке.
            "PATCH" -> encodedPath.contains("/questions/")

            else -> false
        }
    }
}
