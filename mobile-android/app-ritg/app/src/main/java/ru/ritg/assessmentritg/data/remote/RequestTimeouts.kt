package ru.ritg.assessmentritg.data.remote

// Таймауты долгих запросов.
// Проверка ответов моделью идёт минутами, обычного таймаута чтения не хватает.
object RequestTimeouts {

    /** Сколько ждём ответ модели на долгих операциях. */
    const val LONG_READ_TIMEOUT_SECONDS = 600

    // Нужен ли запросу увеличенный таймаут чтения.
    // Долгие операции: генерация вопросов, снимок попытки, ответ на вопрос, завершение попытки.
    fun requiresLongReadTimeout(method: String, encodedPath: String): Boolean {
        if (encodedPath.contains("/questions/generate")) return true
        if (!encodedPath.contains("/mobile/attempts")) return false

        return when (method.uppercase()) {
            // Снимок попытки: ровно POST /api/mobile/attempts (start идёт отдельным путём).
            "POST" -> encodedPath.endsWith("/mobile/attempts") ||
                encodedPath.endsWith("/complete")

            // Ответ или пропуск вопроса в серверной попытке.
            "PATCH" -> encodedPath.contains("/questions/")

            else -> false
        }
    }
}
