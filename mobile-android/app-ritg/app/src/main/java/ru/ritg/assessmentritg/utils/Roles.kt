package ru.ritg.assessmentritg.utils

/** Подписи ролей в интерфейсе портала РИТГ. */
fun roleLabel(role: String): String = when (role) {
    "ADMIN" -> "Администратор"
    "TEACHER" -> "Методист"
    "STUDENT" -> "Сотрудник"
    else -> role
}
