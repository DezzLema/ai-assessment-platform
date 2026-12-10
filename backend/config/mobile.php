<?php

return [
    /*
    |--------------------------------------------------------------------------
    | Мобильный клиент
    |--------------------------------------------------------------------------
    |
    | Настройки, которые касаются Android-приложения и общего API.
    | Секретов здесь нет: пароли, SMTP и токены ИИ-сервиса берутся из env.
    |
    */

    'token_expiration_days' => (int) env('MOBILE_TOKEN_EXPIRATION_DAYS', 30),

    // Только для локальной разработки/тестов: возвращать код подтверждения
    // в ответе API. В боевом контуре должно быть false.
    'debug_verification_codes' => (bool) env('MOBILE_DEBUG_CODES', false),

    'max_attempt_payload_kb' => (int) env('MOBILE_MAX_ATTEMPT_PAYLOAD_KB', 1024),

    'allowed_material_mimes' => [
        'application/pdf',
        'text/plain',
        'text/markdown',
        'application/msword',
        'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
        'application/vnd.ms-powerpoint',
        'application/vnd.openxmlformats-officedocument.presentationml.presentation',
    ],

    'material_max_kb' => (int) env('MOBILE_MATERIAL_MAX_KB', 51200),

    // Вызывать ai-agent для нарезки материала при загрузке с Android.
    // Включено по умолчанию: без нарезки сервер не сможет сгенерировать
    // вопросы по загруженному материалу. Ошибка ИИ не ломает загрузку.
    'prepare_materials_with_ai' => (bool) env('MOBILE_PREPARE_MATERIALS', true),

    'first_admin_email' => env('MOBILE_FIRST_ADMIN_EMAIL', 'admin@ulstu.ru'),

    // Пароль первого администратора. Пусто — сид сгенерирует случайный
    // и выведет его один раз в консоль (см. DatabaseSeeder).
    'first_admin_password' => env('MOBILE_FIRST_ADMIN_PASSWORD'),
];
