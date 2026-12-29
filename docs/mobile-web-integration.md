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
| Создан/изменён/удалён пользователь | вкладка «Пользователи» |
| Создан/изменён предмет, дедлайн, время, число вопросов | вкладка «Предметы» |
| Добавлены/изменены/архивированы вопросы и ключевые пункты | вкладка «Вопросы» |
| Загружен материал | вкладка «Вопросы» → «Вопросы, материалы и ИИ» → материалы |
| Выбрана модель генерации/проверки | вкладка «ИИ» → «Искусственный интеллект» |
| Студент прошёл попытку | вкладка «Результаты»: процент, оценка, ответы, лог диалога |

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
  `questions_count`, `earned_points`, `max_points`, `percent`, `grade_code`,
  `needs_review`, `source`, `result` (снимок вопросов/ответов/оценок),
  `settings`;
- `attempt_questions`: вопросы попытки — `external_id`, `position`, `text`,
  `points` (снимок пунктов), `max_score`, `status`, `answer`, `score`,
  `feedback`, `answered_at`/`skipped_at`/`visited_at`, `source`
  (`bank` / `generated` / `client`);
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

`direction_id` при регистрации принимает UUID из `/directions` (веб-форма
использует именно его), целый id старой формы или `direction_code`
(`09.03.01`); неизвестное направление даёт 422 с ошибкой поля `direction_id`.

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
| GET/POST/PATCH/DELETE | `/admin/subjects…` | admin — всё, teacher — просмотр и изменения, но не создание/удаление |
| GET/POST/PATCH/DELETE | `/admin/subjects/{id}/questions…` | admin/teacher |
| POST | `/admin/subjects/{id}/questions/batch` | массовая загрузка банка |
| POST | `/admin/subjects/{id}/questions/generate` | `{count}` — генерация по материалу, admin/teacher |
| GET/POST/DELETE | `/admin/subjects/{id}/materials`, `/admin/materials/{id}` | admin/teacher |
| GET | `/materials/{id}/download` | авторизованный; студенту — только материалы опубликованного и активного предмета |
| GET | `/ai`, PATCH `/ai/settings` | admin/teacher |
| POST | `/attempts/start` | `{subject_id}` — серверный экзамен (вопросы выбирает сервер) |
| PATCH | `/attempts/{id}/questions/{position}` | `{answer}` или `{skip:true}` — ответ/пропуск |
| GET | `/attempts/{id}` | карточка попытки с вопросами, логом и таймером |
| POST | `/attempts/{id}/complete` | завершение и серверный итог |
| GET | `/attempts/{id}/messages` | лог диалога попытки |
| GET | `/attempts`, `/attempts/{id}` | студент — свои, менеджеры — все; фильтры `?subject_id=<uuid>&status=<...>&user_id=<uuid>&limit=` |
| POST | `/attempts` | офлайн-снимок: сервер перепроверяет все ответы и игнорирует клиентские баллы |
| DELETE | `/attempts/{id}` | admin — любую; автор — только незавершённую; teacher чужие не удаляет |
| POST | `/me/password` | смена своего пароля, отзыв остальных токенов |

### 3.3. Экзаменационный поток и оценка

Каноническое описание — [`exam-flow.md`](exam-flow.md). Кратко:

- попытка — набор из N вопросов (`questions_count` предмета, по умолчанию 10);
  банк предмета (`status=active`, не удалён) перемешивается при
  `shuffle_questions`, при пустом банке вопросы генерируются по материалу;
- у вопроса свой статус `not_answered` / `answered` / `skipped`; пропуск можно
  вернуть, ответив на тот же вопрос до завершения;
- сроки (`available_from` / `available_until` / `duration_minutes`) и лимит
  попыток проверяет сервер; активная незавершённая попытка возвращается вместо
  создания новой, просроченная закрывается как `expired`;
- балл вопроса считает облачная модель: по каждому ключевому пункту она
  возвращает `full/partial/none`, балл = сумма весов зачтённых пунктов / сумма
  всех весов × `max_score`. Если ИИ недоступен, для вопросов с пунктами
  работает детерминированная сверка по словам (регистр, пунктуация, «ё»,
  падежи); без пунктов балл `null`, `needs_review=true`;
- итог: `earned_points`, `max_points`, `percent`, `grade_code`
  (`passing_score` — порог «3», «4» с 75%, «5» с 90%), `needs_review`;
- клиент обязан показывать `percent` / `grade_code` из ответа сервера.
  Офлайн-снимок (`POST /attempts`) больше не авторитетен: сервер сам создаёт
  `attempt_questions` (`source=client`), проверяет ответы и возвращает
  пересчитанные цифры.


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

- веб РИТГ: <http://localhost:3000>, веб кафедры ВТ: <http://localhost:3001>
- API: <http://localhost:8000/api/health>
- PostgreSQL: `localhost:5433`
- mailpit: поднимается вместе с compose, UI <http://localhost:8026>

Администраторы при первом запуске: `admin@ritg.ru` (РИТГ) и `admin@ulstu.ru`
(ВТ), пароль по умолчанию у обоих — `Admin12345` (переопределяется
`RITG_ADMIN_PASSWORD`/`MOBILE_FIRST_ADMIN_PASSWORD`). Смените пароли после
первого входа — сид не перезаписывает пароли существующих записей.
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
# бренд по умолчанию — ritg; для ВТ: $env:NUXT_PUBLIC_BRAND='vt'
npm run dev -- --port 3000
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
веб-эндпоинтах; серверный экзамен (старт, пропуск, возврат, ответ,
завершение) считает баллы на сервере; офлайн-снимок перепроверяется и
игнорирует клиентские `percent`/`grade_code`; попытка с диалогом видна
администратору; повторная отправка не дублирует данные; материал
скачивается с учётом видимости; выбранная модель доезжает до ai-agent;
регистрация по коду выдаёт токен; справочник направлений доступен до входа;
студент читает вопросы и материалы опубликованного предмета; `source`
попытки сохраняется, работают фильтры по предмету и пользователю;
материал, загруженный через веб-админку, виден мобильному клиенту.
Отдельные наборы — `ExamFlowTest` (контракт попытки, статистика, выгрузка,
роли) и `AccountLifecycleTest` (пароль, блокировка, удаление, `accounts:purge`).

## 7. Безопасность и требования площадок

- HTTPS в релизе, cleartext только для локальной отладки.
- Токен — в EncryptedSharedPreferences (Android Keystore), не в Room/логах.
- Пароли — bcrypt на сервере, PBKDF2 в офлайн-кэше; в API не возвращаются.
- Публичная регистрация создаёт только `student`, почта подтверждается кодом.
- Роли проверяются на сервере: студент не может вызывать админские методы,
  чужие попытки недоступны; teacher видит пользователей и правит контент, но
  не создаёт/удаляет предметы и не управляет пользователями.
- Пароль меняется через `POST /api/me/password` и `POST /api/mobile/me/password`
  с проверкой текущего пароля и отзывом остальных токенов/сессий.
- Заблокированные и удалённые аккаунты не проходят вход; удаление аккаунта
  освобождает почту (`deleted+<uuid>@invalid.local`), физическая очистка —
  команда `accounts:purge` по расписанию.
- Частота запросов ограничена глобально (`throttleApi`) и точечно на старт,
  ответ, завершение попытки и загрузку материала.
- За Caddy включены `trustProxies(*)` и принудительный HTTPS по `APP_URL`.
- Есть удаление аккаунта из приложения (30-дневная мягкая очистка).
- Микрофон: разрешение `RECORD_AUDIO` уже объявлено; запрос — в рантайме,
  перед первым голосовым вводом.
- Секреты (SMTP, AI-токен, БД) — только в env, не в БД и не в APK.

## 8. Ограничения текущей итерации

- Серверные баллы авторитетны, но офлайн-снимок старых клиентов может не
  содержать ответов по вопросам: тогда сервер начислит 0 за них. Android/iOS
  должны присылать `questions[]` с `answer` (или пары сообщений
  «вопрос → ответ»), а не только итоговые `percent`.
- Полная каноническая схема из `docs/database-schema.md` пока не развёрнута
  в PostgreSQL: используется совместимое расширение текущей схемы.
  Переход — отдельная миграция по §12.1 документа.
- Настройки ИИ (модели) синхронизируют с сервером app-vt, app-ritg,
  iOS и веб: Android — `pullAi`/`setAiModel`, iOS — `RemoteAdminService`,
  веб — `GET /api/mobile/ai` и `PATCH /api/mobile/ai/settings`. Рабочий список
  моделей приходит с сервера (bootstrap и `/api/mobile/ai`); реестр
  `AiModelRegistry` в app-ritg задаёт только подписи по умолчанию
  (`SERVER_GENERATION_MODEL`/`SERVER_EVALUATION_MODEL`). Сервер передаёт
  выбранную модель в ai-agent; промпты и схему проверки ai-agent берёт из
  своего кода. Старые клиенты получают `prompts: []`, а маршруты промптов
  отвечают 404.
- Материалы скачивают все клиенты: app-vt, app-ritg (`GET
  /api/mobile/subjects/{id}/materials` и `/api/mobile/materials/{id}/download`)
  и iOS. Веб открывает те же файлы через браузер.
- Нет фоновой очереди/WorkManager: попытки досылаются при следующем
  запуске/входе, админские действия требуют сети.
- Обновление данных — опрос при возврате к экрану/приложению и по таймеру,
  без WebSocket/SSE: худшая задержка ~25 с (веб) и ~60 с (Android).
- Веб читает снимок попытки через `AttemptPresenter` (вопросы и лог), Android
  хранит свою копию в Room; расхождение возможно до следующего `bootstrap`.
