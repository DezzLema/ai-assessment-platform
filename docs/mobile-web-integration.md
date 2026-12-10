# Связка Android/iOS ↔ веб ↔ backend

Ветка: `main` (единая; собрана слиянием `feature/project-setup` +
`feature/android-vt` + `feature/android-ritg` + `feature/ios-app` +
`feature/ai-agent`). Карта слияния — в
[`repository-branches.md`](repository-branches.md), общая архитектура — в
[`architecture.md`](architecture.md).

Клиенты: веб-админка (Nuxt), Android `app-vt`, Android `app-ritg`, iOS
(схемы ВТ/РИТГ). Все ходят в один Laravel и одну PostgreSQL.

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
| GET | `/directions` | публичный справочник направлений (UUID `id`, `code`, `title`) — нужен до входа |
| GET | `/subjects` | менеджеры: все предметы |
| GET | `/subjects/{id}/questions` | авторизованный пользователь; студенту — только опубликованный и активный предмет |
| GET | `/subjects/{id}/materials` | авторизованный пользователь; те же условия видимости |
| GET | `/admin/users` | admin/teacher (просмотр) |
| POST/PATCH/DELETE | `/admin/users…` | только admin |
| GET/POST/PATCH/DELETE | `/admin/subjects…` | admin — всё, teacher — изменения |
| GET/POST/PATCH/DELETE | `/admin/subjects/{id}/questions…` | admin/teacher |
| POST | `/admin/subjects/{id}/questions/batch` | массовая загрузка банка |
| GET/POST/DELETE | `/admin/subjects/{id}/materials`, `/admin/materials/{id}` | admin/teacher |
| GET | `/materials/{id}/download` | авторизованный пользователь |
| GET | `/ai`, PATCH `/ai/settings`, PUT `/ai/prompts/{code}` | admin/teacher |
| GET/POST | `/attempts`, `/attempts/{id}` | студент — свои, менеджеры — все; фильтры `?subject_id=<uuid>&status=<...>&limit=` |
| POST | `/attempts` | принимает `source`: `android` \| `ios` \| `web` (иначе `android`) |

Попытка загружается один раз после завершения (идемпотентно по `id`):
клиент присылает снимок вопросов, ответы, оценки и сообщения диалога.
Повторная отправка обновляет ту же запись и не дублирует сообщения.

## 4. Как это работает на клиентах

### 4.1. Android ВТ (`mobile-android/app-vt`)

- `data/remote/` — Retrofit-клиент, DTO, `TokenStore` (Keystore).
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
- Обновление: `bootstrap` при запуске, при возврате приложения на передний
  план и по таймеру (60 с), пока активность видима; админ-панель
  перезапрашивает данные при каждом возврате на экран.

### 4.2. Android РИТГ (`mobile-android/app-ritg`)

Раньше приложение работало целиком на `MockRepository`. Теперь у него тот же
сетевой слой, что у app-vt (файлы `data/remote/` и `MobileSyncRepository`
скопированы с адаптацией под свои DAO):

- `TokenStore` — Sanctum-токен в `EncryptedSharedPreferences`;
- Room v8 — аддитивная миграция 7→8: `externalId` у пользователей, предметов,
  вопросов, попыток и материалов, `attempts.syncedAt`, `attempts.resultJson`,
  таблица `directions`; деструктивная миграция убрана;
- сервер — источник истины: админские операции идут на сервер первыми,
  локальная запись только после успеха; при сетевой ошибке допускается
  офлайн-режим на кэше;
- обновление — при запуске, входе и возврате на передний план (20-секундный
  троттлинг), экраны перечитывают кэш после `refresh()`;
- адрес API — `-PAPI_BASE_URL` при сборке, cleartext разрешён только для
  `10.0.2.2`/`127.0.0.1`/`localhost`.

### 4.3. iOS (`ios/`)

Один код, две схемы: `AssessmentApp_VT` и `AssessmentApp_RITG`.
`Remote*Service` работают с `/api/mobile`, токен — в Keychain, кэш — SwiftData.
Моки остались только для превью и тестов. Адрес API — build-настройка
`API_BASE_URL` (Debug `http://127.0.0.1:8000`), переопределяется ключом
`override_api_base_url` в `UserDefaults`. Обновление — `.refreshable` на
экранах, данные подтягиваются при появлении.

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
который задаётся при сборке. Команды одинаковы для `app-vt` и `app-ritg`:

```powershell
# эмулятор: 10.0.2.2 — это хост-машина
cd mobile-android/app-vt      # или mobile-android/app-ritg
.\gradlew.bat :app:assembleDebug

# физическое устройство + adb reverse
adb reverse tcp:8000 tcp:8000
.\gradlew.bat :app:assembleDebug -PAPI_BASE_URL=http://127.0.0.1:8000

# сервер в локальной сети / прод
.\gradlew.bat :app:assembleRelease -PAPI_BASE_URL=https://api.example.ru
```

`network_security_config.xml` (в обоих приложениях) запрещает cleartext для
всего, кроме `10.0.2.2/127.0.0.1/localhost`, поэтому релизная сборка обязана
использовать HTTPS.

### iOS

```bash
docker compose up --build            # backend :8000
open ios/AssessmentApp.xcodeproj     # macOS + Xcode
# схема AssessmentApp_VT или AssessmentApp_RITG → Run
```

В Debug приложение ходит на `http://127.0.0.1:8000` (build-настройка
`API_BASE_URL`). Для устройства в локальной сети задайте адрес в
`API_BASE_URL` схемы или в `UserDefaults` ключом `override_api_base_url`.

## 6. Проверки

```powershell
# backend
cd backend
php artisan test

# android unit (JVM) — для каждого приложения
cd mobile-android/app-vt
.\gradlew.bat :app:testDebugUnitTest
cd ../app-ritg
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
сохраняются; регистрация по коду выдаёт токен; справочник направлений
доступен до входа; студент читает вопросы и материалы опубликованного
предмета; `source` попытки сохраняется, работает фильтр по предмету;
материал, загруженный через веб-админку, виден мобильному клиенту.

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
  «боевого» экзамена оценку нужно перенести на сервер (или в ai-agent):
  у iOS уже есть деградация на локальную оценку, эндпоинта
  `/api/mobile/ai/evaluate-answer` пока нет.
- Полная каноническая схема из `docs/database-schema.md` пока не развёрнута
  в PostgreSQL: используется совместимое расширение текущей схемы.
  Переход — отдельная миграция по §12.1 документа.
- Настройки ИИ (модели/промпты) синхронизируются только у app-vt и веба;
  app-ritg использует локальный реестр моделей (`TODO(ai)` в `AppModule`),
  iOS берёт их из bootstrap для отображения.
- app-ritg не скачивает материалы: он видит метаданные и загружает свои файлы;
  для генерации вопросов нужен локальный файл. У app-vt и iOS скачивание есть.
- Нет фоновой очереди/WorkManager: попытки досылаются при следующем
  запуске/входе, админские действия требуют сети.
- Обновление данных — опрос при возврате к экрану/приложению и по таймеру,
  без WebSocket/SSE: худшая задержка ~25 с (веб) и ~60 с (Android).
- Веб- и Android-версии показывают оценки по-разному: веб читает
  `result` JSON, Android — локальные `attempt_questions`/`answers`.
