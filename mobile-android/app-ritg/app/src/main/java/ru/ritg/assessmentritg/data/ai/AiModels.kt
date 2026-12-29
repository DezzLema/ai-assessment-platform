package ru.ritg.assessmentritg.data.ai

// Описание модели для экрана настроек.
// Генерация и проверка идут на сервере, адрес и ключ здесь не хранятся.
data class AiModelInfo(
    val id: String,
    val title: String,
    val description: String
)
