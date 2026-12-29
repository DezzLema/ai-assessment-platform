package ru.ritg.assessmentritg.utils

import android.util.Log

/**
 * Тексты ошибок для пользователя: только по-русски.
 * Технические подробности (статус, код, тип исключения, исходное сообщение)
 * пишутся в logcat с тегом [TAG] — по ним ошибку можно найти при отладке.
 */
object ErrorText {
    private const val TAG = "AiPlatError"
    private const val FALLBACK = "Не удалось выполнить действие. Попробуйте ещё раз."

    fun isRussian(text: String?): Boolean =
        text?.any { it in 'А'..'я' || it == 'Ё' || it == 'ё' } == true

    /** Русский текст для пользователя; иначе — запасной вариант. */
    fun forUser(message: String?, fallback: String = FALLBACK): String {
        val trimmed = message?.trim()
        return if (isRussian(trimmed)) trimmed!! else fallback
    }

    fun forUser(error: Throwable, fallback: String = FALLBACK, context: String? = null): String {
        log(context ?: "Ошибка", error)
        return forUser(error.message, fallback)
    }

    /** Техническая запись в logcat (пользователю не показывается). */
    fun log(
        context: String,
        error: Throwable? = null,
        status: Int? = null,
        code: String? = null,
        detail: String? = null
    ) {
        val parts = buildList {
            add(context)
            status?.let { add("status=$it") }
            code?.takeIf { it.isNotBlank() }?.let { add("code=$it") }
            error?.let {
                add("error=${it.javaClass.simpleName}")
                add("message=${it.message.orEmpty()}")
            }
            detail?.takeIf { it.isNotBlank() }?.let { add("detail=" + it.take(500)) }
        }
        val line = parts.joinToString(" | ")
        if (error != null) Log.e(TAG, line, error) else Log.w(TAG, line)
    }

    /** Русский текст по HTTP-статусу, если сервер не прислал понятного сообщения. */
    fun httpStatusMessage(status: Int): String = when (status) {
        400 -> "Некорректный запрос. Проверьте введённые данные."
        401 -> "Требуется вход в систему. Войдите снова."
        403 -> "Недостаточно прав для этого действия."
        404 -> "Запрошенные данные не найдены."
        405 -> "Это действие сейчас недоступно."
        409 -> "Не удалось выполнить действие из-за конфликта данных. Обновите экран."
        419, 422 -> "Проверьте правильность заполнения полей."
        423 -> "Аккаунт заблокирован."
        429 -> "Слишком много запросов. Попробуйте позже."
        in 500..599 -> "Сервер временно недоступен. Попробуйте позже."
        else -> "Не удалось выполнить запрос. Попробуйте позже."
    }
}
