package ru.ritg.assessmentritg.utils

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Инициалы для аватарки: «Иванов Иван Иванович» -> «ИИ». */
fun initialsOf(fullName: String): String {
    val parts = fullName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    val letters = when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts.first().take(1)
        else -> parts[0].take(1) + parts[1].take(1)
    }
    return letters.uppercase()
}

/** Дата и время попытки в локальном формате. */
fun formatDateTime(timestamp: Long): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(timestamp))

/** Только дата: дедлайн в карточке теста. */
fun formatDate(timestamp: Long): String =
    SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date(timestamp))

/** Дата из поля «ДД.ММ.ГГГГ»; null, если формат не распознан. */
fun parseDate(text: String): Date? {
    if (text.isBlank()) return null
    val format = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).apply { isLenient = false }
    return runCatching { format.parse(text.trim()) }.getOrNull()
}

/**
 * Дедлайн из договорённости интерфейса: дата «ДД.ММ.ГГГГ» означает конец этого дня
 * в часовом поясе устройства. В БД сохраняется UTC-момент.
 */
fun deadlineEndOfDay(text: String): Long? {
    val date = parseDate(text) ?: return null
    val calendar = Calendar.getInstance().apply {
        time = date
        set(Calendar.HOUR_OF_DAY, 23)
        set(Calendar.MINUTE, 59)
        set(Calendar.SECOND, 59)
        set(Calendar.MILLISECOND, 999)
    }
    return calendar.timeInMillis
}

/** Строка для поля ввода дедлайна из UTC-момента. */
fun deadlineInput(epochMillis: Long?): String =
    if (epochMillis == null) "" else formatDate(epochMillis)

/** Русская форма слова в зависимости от числа: 1 попытка, 2 попытки, 5 попыток. */
fun pluralRu(count: Int, one: String, few: String, many: String): String {
    val mod100 = count % 100
    val mod10 = count % 10
    return when {
        mod100 in 11..14 -> many
        mod10 == 1 -> one
        mod10 in 2..4 -> few
        else -> many
    }
}

/** Балл за вопрос: 1.0 -> «1», 0.5 -> «0,5». */
fun formatScore(value: Double): String =
    if (value % 1.0 == 0.0) {
        value.toInt().toString()
    } else {
        String.format(Locale.getDefault(), "%.1f", value)
    }
