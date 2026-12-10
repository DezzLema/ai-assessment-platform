package ru.ritg.assessmentritg.utils

fun roleLabel(role: String): String = when (role) {
    "ADMIN" -> "Администратор"
    "TEACHER" -> "Методист"
    "STUDENT" -> "Сотрудник"
    else -> role
}
