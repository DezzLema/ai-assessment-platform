package ru.ritg.assessmentritg.data.repository

import kotlinx.coroutines.delay
import ru.ritg.assessmentritg.data.model.Discipline
import ru.ritg.assessmentritg.data.model.Material
import ru.ritg.assessmentritg.data.model.Question
import ru.ritg.assessmentritg.data.model.User

/**
 * Демонстрационные данные портала РИТГ.
 * Используются только для предпросмотра интерфейса без наполненной базы.
 */
class MockRepository {

    suspend fun login(email: String, password: String): Result<User> {
        delay(1000)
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
                title = "Аттестация по охране труда",
                description = "Ежегодная проверка знаний требований охраны труда и действий при чрезвычайных ситуациях.",
                deadline = "28.12.2026",
                timeLimitMinutes = 20,
                questionsCount = 4,
                bestScore = 85,
                status = "COMPLETED",
                materials = listOf(
                    Material("1", "Инструкция по охране труда", "PDF", "https://example.com/pdf"),
                    Material("2", "Памятка при эвакуации", "DOCX", "https://example.com/docx")
                )
            ),
            Discipline(
                id = "2",
                title = "Регламент работы с обращениями",
                description = "Порядок приёма, регистрации и сроки ответа на обращения граждан и организаций.",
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
            Question("1", "Какие действия предусмотрены при обнаружении возгорания в рабочем помещении?"),
            Question("2", "В какой срок необходимо ответить на обращение гражданина?"),
            Question("3", "Кто отвечает за сохранность персональных данных в подразделении?"),
            Question("4", "Опишите порядок согласования исходящего документа.")
        )
    }
}
