<?php

return [

    /*
    |--------------------------------------------------------------------------
    | Third Party Services
    |--------------------------------------------------------------------------
    |
    | This file is for storing the credentials for third party services such
    | as Mailgun, Postmark, AWS and more. This file provides the de facto
    | location for this type of information, allowing packages to have
    | a conventional file to locate each service.
    |
    */

    'postmark' => [
        'key' => env('POSTMARK_API_KEY'),
    ],

    'resend' => [
        'key' => env('RESEND_API_KEY'),
    ],

    'ses' => [
        'key' => env('AWS_ACCESS_KEY_ID'),
        'secret' => env('AWS_SECRET_ACCESS_KEY'),
        'region' => env('AWS_DEFAULT_REGION', 'us-east-1'),
    ],

    'slack' => [
        'notifications' => [
            'bot_user_oauth_token' => env('SLACK_BOT_USER_OAUTH_TOKEN'),
            'channel' => env('SLACK_BOT_USER_DEFAULT_CHANNEL'),
        ],
    ],

    'ai_agent' => [
        'base_url' => env('AI_AGENT_URL', 'http://ai-agent:8100'),
        'token' => env('AI_AGENT_TOKEN'),
        'timeout' => (int) env('AI_AGENT_TIMEOUT', 1800),
        // Планирование генерации: те же значения, что в ai-agent/config.py.
        'questions_per_chunk' => (int) env('AI_QUESTIONS_PER_CHUNK', 3),
        'chars_per_question' => (int) env('AI_CHARS_PER_QUESTION', 600),
        'workers' => (int) env('AI_WORKERS', 4),
        // Сколько секунд фоновой задаче можно добирать вопросы по новым фрагментам.
        'job_budget_seconds' => (int) env('AI_JOB_BUDGET_SECONDS', 900),
    ],

    /*
     * Облачная модель (OpenAI-совместимый API). Ключ задаётся в .env, чтобы
     * развёртывание на чужом сервере не требовало ручных действий в админке;
     * ключ, сохранённый в админке, имеет приоритет и перекрывает значение
     * из окружения.
     */
    'llm' => [
        'api_url' => env('LLM_API_URL', 'https://api.deepseek.com'),
        'api_key' => env('LLM_API_KEY'),
        'model' => env('LLM_MODEL', 'deepseek-flash'),
    ],

];
