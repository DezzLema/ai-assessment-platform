<?php

// Настройки мобильного клиента и общего API, секреты берутся из env

return [

    // Сколько дней живёт токен мобильного клиента
    'token_expiration_days' => (int) env('MOBILE_TOKEN_EXPIRATION_DAYS', 30),

    // Только для локальной разработки и тестов: отдавать код подтверждения в ответе API
    'debug_verification_codes' => (bool) env('MOBILE_DEBUG_CODES', false),

    // Лимит размера тела запроса с попыткой, КБ
    'max_attempt_payload_kb' => (int) env('MOBILE_MAX_ATTEMPT_PAYLOAD_KB', 1024),

    // Форматы файлов, которые принимаем как материал
    'allowed_material_mimes' => [
        'application/pdf',
        'text/plain',
        'text/markdown',
        'application/msword',
        'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
        'application/vnd.ms-powerpoint',
        'application/vnd.openxmlformats-officedocument.presentationml.presentation',
    ],

    // Максимальный размер файла материала, КБ
    'material_max_kb' => (int) env('MOBILE_MATERIAL_MAX_KB', 51200),

    // Резать материал на части через ai-agent при загрузке с Android.
    // Ошибка ИИ не ломает загрузку.
    'prepare_materials_with_ai' => (bool) env('MOBILE_PREPARE_MATERIALS', true),

    // Админы для сида при первом запуске. Существующие записи не перезаписываются,
    // пароль по умолчанию Admin12345. Имена переменных MOBILE_FIRST_ADMIN_* остались исторически.
    'seed_admins' => [
        [
            'name' => 'Администратор РИТГ',
            'email' => env('RITG_ADMIN_EMAIL', 'admin@ritg.ru'),
            'password' => env('RITG_ADMIN_PASSWORD'),
        ],
        [
            'name' => 'Администратор кафедры ВТ',
            'email' => env('MOBILE_FIRST_ADMIN_EMAIL', 'admin@ulstu.ru'),
            'password' => env('MOBILE_FIRST_ADMIN_PASSWORD'),
        ],
    ],
];
