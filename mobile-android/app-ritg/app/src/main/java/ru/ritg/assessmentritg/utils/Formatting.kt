package ru.ritg.assessmentritg.utils

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun initialsOf(fullName: String): String {
    val parts = fullName.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
    val letters = when {
        parts.isEmpty() -> "?"
        parts.size == 1 -> parts.first().take(1)
        else -> parts[0].take(1) + parts[1].take(1)
    }
    return letters.uppercase()
}

fun formatDateTime(timestamp: Long): String =
    SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(timestamp))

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
