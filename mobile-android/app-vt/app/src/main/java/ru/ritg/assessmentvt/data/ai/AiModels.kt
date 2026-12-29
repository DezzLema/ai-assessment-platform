package ru.ritg.assessmentvt.data.ai

// Описание модели для выбора в настройках админа.
// Генерация и проверка идут на сервере, поэтому тут только код и подпись модели,
// без адреса и ключа доступа.
data class AiModelInfo(
    val id: String,
    val title: String,
    val description: String
)
