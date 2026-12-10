package ru.ritg.assessmentritg.data.ai

/**
 * Описание модели для экрана настроек.
 *
 * Генерация вопросов и проверка ответов выполняются на сервере (ai-agent) облачной
 * моделью, поэтому приложение хранит только описание и код модели, а не адрес
 * подключения и не ключ. Ключ API живёт на сервере и в приложение не попадает.
 */
data class AiModelInfo(
    val id: String,
    val title: String,
    val description: String
)
