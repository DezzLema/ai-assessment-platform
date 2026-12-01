package ru.ritg.assessmentritg.utils

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Срок прохождения хранится строкой в формате ДД.ММ.ГГГГ.
 * Если формат другой или строка пустая — ограничения по дате нет.
 */
fun isDeadlinePassed(deadline: String): Boolean {
    if (deadline.isBlank()) return false
    val format = SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).apply { isLenient = false }
    val deadlineDate = try {
        format.parse(deadline.trim())
    } catch (e: Exception) {
        null
    } ?: return false

    val todayStart = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.time

    return deadlineDate.before(todayStart)
}
