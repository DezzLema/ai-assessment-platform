package ru.ritg.assessmentvt.data.repository

import kotlinx.coroutines.delay
import ru.ritg.assessmentvt.data.model.Question

class MockAiEvaluator : AnswerEvaluator {
    override suspend fun evaluate(question: Question, userAnswer: String): EvaluationResult {
        // Небольшая задержка, имитирующая работу модели при проверке ответа
        delay(350)

        // Простейшая логика: если ответ длиннее 10 символов, считаем его правильным
        return if (userAnswer.length > 10) {
            EvaluationResult(
                score = 1,
                maxScore = 1,
                feedback = "Отличный ответ! Вы хорошо владеете темой."
            )
        } else {
            EvaluationResult(
                score = 0,
                maxScore = 1,
                feedback = "Ответ слишком короткий. Попробуйте раскрыть тему подробнее."
            )
        }
    }
}