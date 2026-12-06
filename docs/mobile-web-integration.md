# Связка Android ↔ веб ↔ backend

Ветка: `feature/android-web-integration`  
База: `origin/feature/project-setup` (Laravel + Nuxt + ai-agent) + `origin/feature/android-vt` (`mobile-android/app-vt`).

## 1. Зачем это

До интеграции Android-приложение `app-vt` было полностью офлайн: Room был
источником истины, веб-версия жила в своей PostgreSQL и ничего не знала
о телефоне. Теперь у них один Laravel API и одна БД:

```
Android (Room-кэш)  ──Bearer──►  Laravel /api/mobile  ──►  PostgreSQL
        ▲                                      │
        └──────── bootstrap/pull ──────────────┘
                                               │
Nuxt-админка  ──session/CSRF──►  Laravel /api  ─┘
```

Что видно в веб-админке после действия на Android:

| Действие на Android | Где смотреть в вебе |
|---|---|
| Создан/изменён/удалён пользователь | «Управление пользователями» |
| Создан/изменён предмет, дедлайн, время, число вопросов | «Управление предметами» |
| Добавлены/изменены/архивированы вопросы и ключевые пункты | «Вопросы, материалы и ИИ» |
| Загружен материал | «Вопросы, материалы и ИИ» → материалы |
| Выбрана модель генерации/проверки, изменён промпт | «Модели и промпты» |
| Студент прошёл попытку | «Все попытки»: процент, оценка, ответы, лог диалога |

Обратно, изменения из веба приходят на Android при следующем входе/старте:
`bootstrap` обновляет направления, предметы, вопросы, банк и настройки ИИ,
`/api/mobile/admin/users` — список пользователей.

## 2. Модель данных и совместимость

Схема веб-версии не переименовывалась, поэтому текущие страницы и тесты
продолжают работать. Добавлены поля и таблицы:

- `users`: `external_id` (UUID для Android), `status`, `is_protected`,
  `last_login_at`, `deletion_requested_at`, `purge_after`, soft delete;
- `directions`: `external_id`, `code`, `sort_order`, `is_active`;
- `subjects`: `external_id`, `assessment_external_id`, дедлайн
  (`available_until`), `duration_minutes`, `questions_count`, `timezone`,
  `passing_score`, `status`, soft delete;
- `assessment_attempts`: `external_id`, `attempt_number`, `expires_at`,
  `percent`, `grade_code`, `needs_review`, `source = android`, `result` (снимок
  вопросов/ответов/оценок), `settings`;
- `attempt_messages`: `sequence`, `message_type`, `question_external_id`,
  `content_format` — полный лог диалога;
- новые таблицы: `questions`, `question_points`, `materials`,
  `ai_models`, `ai_model_settings`, `prompt_templates`, `prompt_versions`,
  `audit_logs`, `personal_access_tokens` (Sanctum).

Правила соответствия:

- **ID в API — UUID.** Android создаёт UUID сам (`external_id`), сервер
  принимает его идемпотентно. Внутренние целочисленные `id` в API не выходят.
- **Роли.** В БД веба остались `user/staff/admin`; мобильный API отдаёт и
  принимает канонические `student/teacher/admin` и маппит их:
  `student ↔ user`, `teacher ↔ staff`.
- **Время.** В API — ISO-8601 UTC, в Room — миллисекунды UTC.
- **Секреты.** Пароль, `password_hash`, коды подтверждения и токены не
  копируются в Room. Токен Android лежит только в EncryptedSharedPreferences.

## 3. Мобильный API

Префикс: `/api/mobile`. Ошибки: `{code, message, details}`.
Успех: `{data: ...}`. Защищённые вызовы — `Authorization: Bearer <token>`.

### 3.1. Аутентификация

| Метод | Путь | Назначение |
|---|---|---|
| POST | `/auth/login` | вход, возвращает Sanctum-токен и профиль |
| POST | `/auth/register/request-code` | код на почту (в dev — `debugCode`) |
| POST | `/auth/register/verify` | код + ФИО + пароль → аккаунт `student` + токен |
| GET | `/me` | профиль |
| PATCH | `/me` | ФИО/направление |
| POST | `/auth/logout` | отзыв текущего токена |
| POST | `/auth/delete-account` | удаление аккаунта (требование GP/App Store) |

### 3.2. Данные

| Метод | Путь | Кто |
|---|---|---|
| GET | `/bootstrap` | все: направления, предметы, вопросы, ИИ (менеджерам) |
| GET | `/subjects` | менеджеры: все предметы |
| GET | `/admin/users` | admin/teacher (просмотр) |
| POST/PATCH/DELETE | `/admin/users…` | только admin |
| GET/POST/PATCH/DELETE | `/admin/subjects…` | admin — всё, teacher — изменения |
| GET/POST/PATCH/DELETE | `/admin/subjects/{id}/questions…` | admin/teacher |
| POST | `/admin/subjects/{id}/questions/batch` | массовая загрузка банка |
| GET/POST/DELETE | `/admin/subjects/{id}/materials`, `/admin/materials/{id}` | admin/teacher |
| GET | `/materials/{id}/download` | авторизованный пользователь |
| GET | `/ai`, PATCH `/ai/settings`, PUT `/ai/prompts/{code}` | admin/teacher |
| GET/POST | `/attempts`, `/attempts/{id}` | студент — свои, менеджеры — все |

Попытка загружается один раз после завершения (идемпотентно по `id`):
клиент присылает снимок вопросов, ответы, оценки и сообщения диалога.
Повторная отправка обновляет ту же запись и не дублирует сообщения.

## 4. Как это работает на Android

- `data/remote/` — Retrofit-клиент, DTO, `TokenStore` (Keychain/Keystore).
- `MobileSyncRepository` — вход/регистрация, `bootstrap`, админские вызовы,
  отправка попыток.
- `AuthRepository` сначала пробует сервер, при недоступности — локальный
  кэш (офлайн-режим сохраняется).
- Админские изменения (`AdminViewModel`) уходят на сервер **до** записи в
  Room: если сервер недоступен, действие не применяется локально, чтобы
  веб и телефон не разъехались.
- Завершённая попытка сохраняется локально, затем отправляется. Если сети
  нет, `attempts.syncedAt = NULL`, и `refresh()` при следующем запуске
  дошлёт её.
- Room v11 добавляет только `attempts.syncedAt`; миграция 10→11 проверена
  юнит-тестами и `tools/verify_migration.py`.

## 5. Запуск

### Docker (рекомендуется)

```bash
cp .env.example .env
# замените POSTGRES_PASSWORD, AI_AGENT_TOKEN, APP_KEY
docker compose up --build
```

- веб: <http://localhost:3000>
- API: <http://localhost:8000/api/health>
- PostgreSQL: `localhost:5433`
- mailpit (профиль `dev`): `docker compose --profile dev up`, UI
  <http://localhost:8026>

Первый админ: `admin@ulstu.ru` / `Vt#Admin2026` (меняется через
`MOBILE_FIRST_ADMIN_EMAIL/PASSWORD`). Смените пароль после первого входа.
`MOBILE_DEBUG_CODES=true` только для локальной разработки: код подтверждения
возвращается в ответе API, а не только письмом.

### Без Docker (локальная разработка)

```powershell
# backend (PHP 8.4 + SQLite)
cd backend
copy .env.example .env
php artisan key:generate
php artisan migrate:fresh --seed
php artisan serve --host=127.0.0.1 --port=8000

# frontend
cd frontend
npm ci
$env:NUXT_PUBLIC_API_BASE='http://127.0.0.1:8000'
npm run dev
```

### Android

Адрес API не хранится в коде: он приходит из `BuildConfig.API_BASE_URL`,
который задаётся при сборке.

```powershell
# эмулятор: 10.0.2.2 — это хост-машина
.\gradlew.bat :app:assembleDebug

# физическое устройство + adb reverse
adb reverse tcp:8000 tcp:8000
.\gradlew.bat :app:assembleDebug -PAPI_BASE_URL=http://127.0.0.1:8000

# сервер в локальной сети / прод
.\gradlew.bat :app:assembleRelease -PAPI_BASE_URL=https://api.example.ru
```

`network_security_config.xml` запрещает cleartext для всего, кроме
`10.0.2.2/127.0.0.1/localhost`, поэтому релизная сборка обязана использовать
HTTPS.

## 6. Проверки

```powershell
# backend
cd backend
php artisan test

# android unit (JVM)
cd mobile-android/app-vt
.\gradlew.bat :app:testDebugUnitTest

# android instrumented (нужен подключённый эмулятор/телефон)
.\gradlew.bat :app:connectedDebugAndroidTest

# frontend
cd frontend
npm run build
```

`MobileIntegrationTest` проверяет сквозные сценарии:
пользователь/предмет/вопрос, созданные через мобильный API, видны в
веб-эндпоинтах; попытка с диалогом видна администратору; повторная
отправка не дублирует данные; материал скачивается; выбор модели и промпт
сохраняются; регистрация по коду выдаёт токен.

## 7. Безопасность и требования площадок

- HTTPS в релизе, cleartext только для локальной отладки.
- Токен — в EncryptedSharedPreferences (Android Keystore), не в Room/логах.
- Пароли — bcrypt на сервере, PBKDF2 в офлайн-кэше; в API не возвращаются.
- Публичная регистрация создаёт только `student`, почта подтверждается кодом.
- Роли проверяются на сервере: студент не может вызывать админские методы,
  чужие попытки недоступны.
- Есть удаление аккаунта из приложения (30-дневная мягкая очистка).
- Микрофон: разрешение `RECORD_AUDIO` уже объявлено; запрос — в рантайме,
  перед первым голосовым вводом.
- Секреты (SMTP, AI-токен, БД) — только в env, не в БД и не в APK.

## 8. Ограничения текущей итерации

- Сервер принимает итог попытки с клиента и не пересчитывает баллы. Для
  «боевого» экзамена оценку нужно перенести на сервер (или в ai-agent).
- Полная каноническая схема из `docs/database-schema.md` пока не развёрнута
  в PostgreSQL: используется совместимое расширение текущей схемы.
  Переход — отдельная миграция по §12.1 документа.
- Android не скачивает чужие материалы на устройство: он видит метаданные и
  загружает свои файлы; для генерации вопросов нужен локальный файл.
- Нет фоновой очереди/WorkManager: попытки досылаются при следующем
  запуске/входе, админские действия требуют сети.
- Веб- и Android-версии показывают оценки по-разному: веб читает
  `result` JSON, Android — локальные `attempt_questions`/`answers`.
