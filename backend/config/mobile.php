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

    /*
    |--------------------------------------------------------------------------
    | Администраторы при первом запуске
    |--------------------------------------------------------------------------
    |
    | Создаются сидом один раз; существующие учётные записи и их пароли не
    | перезаписываются. Пароль по умолчанию для обоих — Admin12345, его нужно
    | сменить после первого входа. Пустое значение в env тоже даёт стандартный
    | пароль (см. DatabaseSeeder). Для ВТ сохранены исторические имена
    | переменных MOBILE_FIRST_ADMIN_*.
    |
    */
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
