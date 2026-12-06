package ru.ritg.assessmentvt.data.repository

import kotlinx.coroutines.delay
import ru.ritg.assessmentvt.data.model.Discipline
import ru.ritg.assessmentvt.data.model.Material
import ru.ritg.assessmentvt.data.model.Question
import ru.ritg.assessmentvt.data.model.User

class MockRepository {

    suspend fun login(email: String, password: String): Result<User> {
        delay(1000) // Имитация загрузки
        return if (email.isNotEmpty() && password.length >= 4) {
            Result.success(User("1", "Иванов Иван Иванович", email, "STUDENT"))
        } else {
            Result.failure(Exception("Неверный логин или пароль (минимум 4 символа)"))
        }
    }

    suspend fun getDisciplines(): List<Discipline> {
        delay(1000)
        return listOf(
            Discipline(
                id = "1",
                title = "1. Тестирование программного обеспечения",
                description = "Зачет по дисциплине: виды тестирования, тест-дизайн, модульное и интеграционное тестирование.",
                deadline = "28.11.2026",
                timeLimitMinutes = 20,
                questionsCount = 4,
                bestScore = 85,
                status = "COMPLETED",
                materials = listOf(
                    Material("1", "Конспект лекций (Модуль 1-3)", "PDF", "https://example.com/pdf"),
                    Material("2", "Методические указания к сдаче", "DOCX", "https://example.com/docx")
                )
            ),
            Discipline(
                id = "2",
                title = "2. АМПС (Экзамен)",
                description = "Архитектура микропроцессорных систем: прерывания, конвейеризация, организация кэш-памяти.",
                deadline = "02.12.2026",
                timeLimitMinutes = 30,
                questionsCount = 4,
                bestScore = null,
                status = "AVAILABLE",
                materials = emptyList()
            )
        )
    }

    suspend fun getQuestions(disciplineId: String): List<Question> {
        delay(800)
        return listOf(
            Question("1", "В чем ключевое отличие верификации от валидации в процессе разработки ПО?"),
            Question("2", "Что такое модульное тестирование?"),
            Question("3", "Опишите жизненный цикл дефекта (bug life cycle)."),
            Question("4", "Что такое регрессионное тестирование?")
        )
    }
}