# Каноническая схема БД ai-assessment-platform

**Версия:** 1.0  
**Дата:** 02.12.2026  
**Для кого:** web, iOS, Android, backend  
**Статус:** логическая спецификация. SQL-миграции пишутся отдельно по этому документу.

---

## 0. Как читать этот документ

Это каноническая серверная схема.

Принятые решения:

1. **Одна схема — две физические БД:** `aiplat_vt` и `aiplat_ritg`. Схема, миграции и код общие; данные, бэкапы и доступ — раздельные.
2. **`organization_id` / `tenant_id` нет.** Каждая БД обслуживает один бренд. Если когда-нибудь появится третья организация или общая БД на два бренда, `organization_id` придётся добавить во все контентные таблицы — это отдельная миграция, не текущая.
3. **Сервер — источник истины.** Android и iOS держат только кэш и очередь неотправленных действий. Они не хранят пароли, коды подтверждения, AI-ключи и полный аудит.
4. **Все ID — UUID.** Никаких автоинкрементных целых ID в API.
5. **Все даты и время — UTC** (`timestamptz` на сервере, ISO-8601 UTC на клиентах). Часовой пояс пользователя/теста хранится отдельно.
6. **Мягкое удаление** для пользователей, предметов, тестов, вопросов и материалов. Историю попыток нельзя терять из-за удаления справочника.
7. **В БД не хранятся URL файлов.** Только `storage_key`, диск и контрольная сумма. Ссылка генерируется приложением на время.
8. **Оценки и шкалы — данные, а не код.** У ВТ шкала 2–5, у РИТГ A–D; это строки в `grade_scales` / `grade_scale_items`.
9. **JSON — только для снимков и конфигов.** Ключевые пункты, оценки и связи — нормальные таблицы.

Для Ios/Android: им нужен **раздел 10** (что кэшировать) и раздел 11 (контракт API).

---

## 1. Типы и общие правила

### 1.1. Логические типы

| Логический тип | PostgreSQL | SQLite / мобильный кэш | Swift / Kotlin |
|---|---|---|---|
| `uuid` | `uuid` | `TEXT` | `UUID` / `String` |
| `string(n)` | `varchar(n)` | `TEXT` | `String` |
| `text` | `text` | `TEXT` | `String` |
| `bool` | `boolean` | `INTEGER` 0/1 | `Bool` |
| `int` | `integer` | `INTEGER` | `Int` |
| `bigint` | `bigint` | `INTEGER` | `Int64` |
| `decimal(p,s)` | `numeric(p,s)` | `REAL` или `TEXT` | `Decimal` / `Double` |
| `timestamp` | `timestamptz` | `TEXT` ISO-8601 UTC или `INTEGER` epoch ms | `Date` / `Instant` |
| `json` | `jsonb` | `TEXT` с JSON-валидацией | `Codable` / `JsonObject` |
| `inet` | `inet` | не нужно | не нужно |
| `enum` | `varchar(30)` + `CHECK` | `TEXT` + проверка на клиенте | `String`-константы |

Нативные PostgreSQL-`ENUM` не используем: с ними тяжелее миграции и перенос на SQLite. Везде `varchar + CHECK` с одинаковыми строковыми значениями.

### 1.2. Служебные поля

Если в таблице ниже не указано иное:

- `id uuid PRIMARY KEY` — UUID v7 или `gen_random_uuid()`;
- `created_at timestamptz NOT NULL` — время создания;
- `updated_at timestamptz NOT NULL` — время последнего изменения;
- `deleted_at timestamptz NULL` — только для таблиц с мягким удалением.

В таблицах-логах (`verification_codes`, `personal_access_tokens`, `user_consents`, `attempt_events`, `dialog_messages`, `evaluation_points`, `audit_logs`) нет `updated_at` и `deleted_at`: это append-only.

Исключения по первичному ключу: `app_settings` использует `key` (string) как PK, `sessions` — `id` (string). Это технические таблицы, не доменные сущности.

### 1.3. Именование

- В БД — `snake_case`.
- В API — `camelCase`.
- Одинаковые понятия во всех клиентах: `subject` (предмет), `assessment` (тест/аттестация), `attempt` (попытка), `question_point` (ключевой пункт), `answer_evaluation` (оценка ответа).
- Не использовать `disciplineId`, `examId`, `testId` как разные имена одного и того же. В API — `assessmentId`, `subjectId`, `attemptId`.

---

## 2. Карта доменов

```mermaid
erDiagram
  DIRECTIONS ||--o{ USERS : "direction"
  USERS ||--o{ ATTEMPTS : "takes"
  USERS ||--o{ USER_CONSENTS : "accepts"
  LEGAL_DOCUMENTS ||--o{ USER_CONSENTS : "version"
  USERS ||--o{ PERSONAL_ACCESS_TOKENS : "has"
  USERS ||--o{ VERIFICATION_CODES : "verifies"

  SUBJECTS ||--o{ ASSESSMENTS : "contains"
  SUBJECTS ||--o{ QUESTIONS : "bank"
  SUBJECTS ||--o{ MATERIALS : "has"
  ASSESSMENTS ||--o{ ATTEMPTS : "produces"
  ASSESSMENTS ||--o{ ASSESSMENT_QUESTIONS : "curates"
  QUESTIONS ||--o{ QUESTION_POINTS : "points"
  QUESTIONS ||--o{ ASSESSMENT_QUESTIONS : "selected"
  ASSESSMENTS ||--o{ ASSESSMENT_ASSIGNMENTS : "assigns"

  GRADE_SCALES ||--o{ GRADE_SCALE_ITEMS : "items"
  GRADE_SCALES ||--o{ ASSESSMENTS : "default"
  GRADE_SCALES ||--o{ ATTEMPTS : "snapshot"

  ATTEMPTS ||--o{ ATTEMPT_QUESTIONS : "includes"
  QUESTIONS ||--o{ ATTEMPT_QUESTIONS : "snapshot"
  ATTEMPT_QUESTIONS ||--|| ATTEMPT_ANSWERS : "answer"
  ATTEMPTS ||--o{ ATTEMPT_EVENTS : "events"
  ATTEMPTS ||--o{ DIALOG_MESSAGES : "dialogue"
  ATTEMPTS ||--o{ ANSWER_EVALUATIONS : "evaluated"
  ATTEMPT_ANSWERS ||--o{ ANSWER_EVALUATIONS : "receives"
  ANSWER_EVALUATIONS ||--o{ EVALUATION_POINTS : "points"
  QUESTION_POINTS ||--o{ EVALUATION_POINTS : "snapshot"

  AI_MODELS ||--o{ AI_MODEL_SETTINGS : "configured"
  AI_MODELS ||--o{ PROMPT_VERSIONS : "used_by"
  AI_MODELS ||--o{ AI_RUNS : "runs"
  PROMPT_TEMPLATES ||--o{ PROMPT_VERSIONS : "versions"
  PROMPT_VERSIONS ||--o{ AI_RUNS : "used"
  AI_RUNS ||--o{ DIALOG_MESSAGES : "produced"
  AI_RUNS ||--o{ ANSWER_EVALUATIONS : "produced"

  USERS ||--o{ AUDIT_LOGS : "actor"
```

Текстовая карта, если Mermaid не откроется:

```
Справочники: directions, grade_scales, grade_scale_items, app_settings
Люди: users, verification_codes, personal_access_tokens, sessions,
       legal_documents, user_consents, account_deletion_requests
Контент: subjects, assessments, assessment_assignments,
         questions, question_points, assessment_questions,
         materials, material_chunks
AI: ai_models, ai_model_settings, prompt_templates, prompt_versions, ai_runs
Попытка: attempts, attempt_questions, attempt_answers, attempt_events
Диалог и оценка: dialog_messages, answer_evaluations, evaluation_points
Служебное: audit_logs
```

---

## 3. Enum-значения

Все значения хранятся строками в нижнем регистре и проверяются `CHECK`.

| Enum | Значения | Комментарий |
|---|---|---|
| `user_role` | `student`, `teacher`, `admin` | В РИТГ `student` отображается как «Сотрудник», `teacher` — как «Методист» |
| `user_status` | `active`, `blocked` | Удаление — через `deleted_at` |
| `assessment_type` | `exam`, `test`, `attestation` | Для UI и отчётов |
| `assessment_status` | `draft`, `published`, `archived` | Студент видит только `published` |
| `question_type` | `open`, `single_choice`, `multiple_choice` | Сейчас реально используется `open` |
| `question_status` | `active`, `archived` | Не удалять вопросы, которые уже были в попытках |
| `material_status` | `uploaded`, `extracting`, `ready`, `failed` | Статус обработки для AI |
| `chunk_status` | `pending`, `ready`, `skipped`, `failed` | Для нарезки материала |
| `attempt_status` | `in_progress`, `submitted`, `grading`, `graded`, `expired`, `abandoned` | `expired` — истекло время, `abandoned` — брошена |
| `answer_status` | `not_answered`, `draft`, `submitted`, `skipped` | Прогресс и возврат к вопросу |
| `answer_format` | `text`, `voice` | Голосовой ответ |
| `attempt_event_type` | `started`, `question_viewed`, `answer_saved`, `answer_updated`, `skipped`, `navigated`, `submitted`, `expired`, `graded` | Полный журнал действий |
| `evaluation_type` | `ai`, `teacher`, `system` | `system` — например, 0 за пустой ответ |
| `evaluation_status` | `pending`, `completed`, `failed`, `needs_review` | `needs_review` — на преподавателя |
| `point_status` | `full`, `partial`, `none` | Как модель/преподаватель закрыл ключевой пункт |
| `message_role` | `user`, `assistant`, `system` | Кто автор сообщения в диалоге |
| `message_type` | `question`, `answer`, `feedback`, `system` | Тип сообщения |
| `content_format` | `text`, `markdown`, `json` | Формат содержимого |
| `verification_purpose` | `email_verify`, `password_reset`, `email_change` | Назначение кода |
| `ai_purpose` | `generation`, `evaluation`, `other` | Назначение вызова модели |
| `ai_run_status` | `pending`, `succeeded`, `failed` | Статус вызова |
| `legal_document_type` | `privacy_policy`, `terms`, `personal_data_consent` | Версии документов |
| `deletion_request_status` | `pending`, `cancelled`, `completed` | Удаление аккаунта |
| `client_platform` | `android`, `ios`, `web` | Для токенов |

---

## 4. Таблицы

### 4.1. Пользователи и доступ

#### `directions` — направления

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `code` | string(50) | нет | — | Уникальный код, например `09.03.01` |
| `title` | string(200) | нет | — | Отображаемое название |
| `description` | text | да | — | |
| `sort_order` | int | нет | 0 | Порядок в выпадающем списке |
| `is_active` | bool | нет | true | Скрытые направления не показываются новым пользователям |

Индексы: `UNIQUE (code)`, `(is_active, sort_order)`.

#### `users` — пользователи

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `email` | string(320) | нет | — | Хранится в нижнем регистре, `UNIQUE` |
| `email_verified_at` | timestamp | да | — | Заполняется после кода |
| `password_hash` | string(255) | нет | — | Argon2id/bcrypt; пароль в открытом виде не хранить |
| `full_name` | string(300) | нет | — | ФИО |
| `role` | enum `user_role` | нет | `student` | |
| `status` | enum `user_status` | нет | `active` | |
| `direction_id` | uuid | да | — | FK `directions.id` → `SET NULL` |
| `is_protected` | bool | нет | false | Защита последнего админа от удаления/понижения |
| `locale` | string(10) | нет | `ru` | |
| `last_login_at` | timestamp | да | — | |
| `password_changed_at` | timestamp | да | — | |
| `failed_login_attempts` | int | нет | 0 | |
| `locked_until` | timestamp | да | — | Блокировка после неудачных входов |
| `deletion_requested_at` | timestamp | да | — | Запрос удаления аккаунта |
| `purge_after` | timestamp | да | — | Когда можно физически удалить/анонимизировать |
| `created_by` | uuid | да | — | FK `users.id` → `SET NULL` |

Служебные: `created_at`, `updated_at`, `deleted_at`.

Проверки:

- `email = lower(email)`.
- Для роли `student` желательно требовать `direction_id IS NOT NULL` (можно проверкой в API, если нужен импорт без направления).
- Нельзя удалить/понизить пользователя с `is_protected = true`, если он последний админ.

Индексы: `UNIQUE (email)`, `(direction_id)`, `(role, status)`, `(deleted_at)`.

Разграничение прав — по `role` в API:

- `admin` — всё, включая пользователей и предметы;
- `teacher` — тесты, вопросы, материалы, результаты, ручная проверка; **без** создания/удаления пользователей и предметов;
- `student` — только свои доступные тесты и попытки.

Для трёх фиксированных ролей таблица `permissions` не нужна. Если права станут настраиваемыми, добавятся `permissions` и `role_permissions`.

#### `app_settings` — настройки экземпляра

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `key` | string(100) | нет | — | PK, например `brand.name` |
| `value` | json | нет | — | Значение |
| `description` | text | да | — | |
| `created_at` | timestamp | нет | — | |
| `updated_at` | timestamp | нет | — | |
| `updated_by` | uuid | да | — | FK `users.id` → `SET NULL` |

Примеры ключей: `brand.code`, `brand.name`, `brand.logo_storage_key`, `brand.primary_color`, `roles.student_label`, `roles.teacher_label`, `grading.default_scale_id`, `ai.log_retention_days`.

Секреты (пароли, API-ключи, токены) здесь не хранятся — только env/секрет-хранилище.

#### `verification_codes` — коды подтверждения

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `user_id` | uuid | да | — | FK `users.id` → `CASCADE` |
| `email` | string(320) | нет | — | Нижний регистр |
| `purpose` | enum `verification_purpose` | нет | — | |
| `code_hash` | string(255) | нет | — | Хеш кода, не сам код |
| `expires_at` | timestamp | нет | — | Обычно 10–15 минут |
| `consumed_at` | timestamp | да | — | |
| `attempts` | int | нет | 0 | |
| `max_attempts` | int | нет | 5 | |
| `ip` | inet | да | — | |
| `created_at` | timestamp | нет | — | |

Индексы: `(email, purpose, created_at DESC)`, `(user_id)`, `(expires_at)`.

#### `personal_access_tokens` — токены мобильных и API

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `user_id` | uuid | нет | — | FK `users.id` → `CASCADE` |
| `name` | string(100) | нет | — | Имя устройства |
| `token_hash` | char(64) | нет | — | SHA-256 от токена, `UNIQUE` |
| `abilities` | json | нет | `[]` | Права токена |
| `platform` | enum `client_platform` | нет | — | |
| `last_used_at` | timestamp | да | — | |
| `expires_at` | timestamp | да | — | |
| `revoked_at` | timestamp | да | — | |
| `created_at` | timestamp | нет | — | |

Индексы: `UNIQUE (token_hash)`, `(user_id)`, `(expires_at)`.

На клиенте хранится **сам токен** в Keychain/Keystore, а не эта таблица.

Если нужен refresh-flow, добавьте отдельную `refresh_tokens` (user_id, token_hash, platform, expires_at, revoked_at, created_at). В v1 можно обойтись токеном с `expires_at` и повторным входом.

#### `sessions` — веб-сессии

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | string(100) | нет | — | PK |
| `user_id` | uuid | да | — | FK `users.id` → `CASCADE` |
| `ip` | inet | да | — | |
| `user_agent` | text | да | — | |
| `payload` | text | нет | — | Сериализованная сессия |
| `last_activity` | int | нет | — | Unix-время |

Индексы: `(user_id)`, `(last_activity)`.

Таблица нужна, если веб использует серверные сессии Laravel. Если везде токены — можно не создавать.

#### `legal_documents` — версии документов

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `type` | enum `legal_document_type` | нет | — | |
| `version` | string(20) | нет | — | Например `1.0` |
| `title` | string(200) | нет | — | |
| `url` | text | нет | — | Публичная страница документа |
| `content_hash` | char(64) | да | — | Чтобы понимать, что версия не менялась |
| `effective_at` | timestamp | нет | — | |
| `created_at` | timestamp | нет | — | |

Индексы: `UNIQUE (type, version)`.

`url` — это публичная страница документа (политика/соглашение), а не ссылка на файл материала. Для материалов правило «только `storage_key`» остаётся.

#### `user_consents` — согласия

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `user_id` | uuid | нет | — | FK `users.id` → `CASCADE` |
| `legal_document_id` | uuid | нет | — | FK `legal_documents.id` → `RESTRICT` |
| `accepted_at` | timestamp | нет | — | |
| `ip` | inet | да | — | |
| `user_agent` | text | да | — | |
| `created_at` | timestamp | нет | — | |

Индексы: `UNIQUE (user_id, legal_document_id)`, `(user_id)`.

#### `account_deletion_requests` — удаление аккаунта

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `user_id` | uuid | нет | — | FK `users.id` → `CASCADE` |
| `requested_at` | timestamp | нет | — | |
| `scheduled_for` | timestamp | нет | — | Дата физического удаления/анонимизации |
| `status` | enum `deletion_request_status` | нет | `pending` | |
| `completed_at` | timestamp | да | — | |
| `reason` | text | да | — | |
| `created_at`, `updated_at` | timestamp | нет | — | |

Индексы: `(user_id)`, `(status)`, частичный уникальный `(user_id) WHERE status = 'pending'`.

---

### 4.2. Контент

#### `subjects` — предметы

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `code` | string(50) | да | — | `UNIQUE`, если задан |
| `title` | string(200) | нет | — | |
| `description` | text | да | — | |
| `is_active` | bool | нет | true | |
| `created_by` | uuid | да | — | FK `users.id` → `SET NULL` |

Служебные: `created_at`, `updated_at`, `deleted_at`.

Индексы: `UNIQUE (code)`, `(title)`, `(is_active)`.

#### `grade_scales` — шкалы оценок

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `code` | string(50) | нет | — | Например `vt_5point`, `ritg_abcd` |
| `title` | string(100) | нет | — | |
| `is_default` | bool | нет | false | Одна шкала по умолчанию |
| `created_at`, `updated_at` | timestamp | нет | — | |

Индексы: `UNIQUE (code)`, частичный уникальный `(is_default) WHERE is_default = true`.

#### `grade_scale_items` — пороги оценок

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `grade_scale_id` | uuid | нет | — | FK `grade_scales.id` → `CASCADE` |
| `grade_code` | string(10) | нет | — | `5`, `4`, `3`, `2` или `A`, `B`, `C`, `D` |
| `label` | string(100) | нет | — | «Отлично», «Высокий уровень» и т.п. |
| `min_percent` | decimal(5,2) | нет | — | 0–100 |
| `max_percent` | decimal(5,2) | нет | — | 0–100 |
| `sort_order` | int | нет | 0 | |
| `created_at`, `updated_at` | timestamp | нет | — | |

Индексы: `UNIQUE (grade_scale_id, grade_code)`, `UNIQUE (grade_scale_id, sort_order)`.

Проверки: `0 <= min_percent <= max_percent <= 100`.

Пример ВТ:

| grade_code | label | min | max |
|---|---|---|---|
| `5` | Отлично | 85.00 | 100.00 |
| `4` | Хорошо | 70.00 | 84.99 |
| `3` | Удовлетворительно | 60.00 | 69.99 |
| `2` | Неудовлетворительно | 0.00 | 59.99 |

Пример РИТГ: `A` / `B` / `C` / `D` с теми же границами и своими подписями.

#### `assessments` — тесты и аттестации

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `subject_id` | uuid | нет | — | FK `subjects.id` → `RESTRICT` |
| `title` | string(200) | нет | — | |
| `description` | text | да | — | |
| `type` | enum `assessment_type` | нет | `test` | |
| `status` | enum `assessment_status` | нет | `draft` | |
| `questions_count` | int | нет | 10 | Сколько вопросов выдавать |
| `duration_minutes` | int | нет | 20 | Время на выполнение |
| `available_from` | timestamp | да | — | Начало доступа |
| `available_until` | timestamp | да | — | Дедлайн: после него начать нельзя |
| `timezone` | string(64) | нет | `Europe/Samara` | Для ввода/отображения дат |
| `max_attempts` | int | да | — | `NULL` — без ограничения |
| `passing_score` | decimal(5,2) | нет | 60.00 | Проходной процент |
| `grade_scale_id` | uuid | да | — | FK `grade_scales.id` → `SET NULL`; `NULL` — шкала по умолчанию |
| `shuffle_questions` | bool | нет | true | |
| `show_results_immediately` | bool | нет | true | |
| `published_at` | timestamp | да | — | |
| `created_by` | uuid | да | — | FK `users.id` → `SET NULL` |

Служебные: `created_at`, `updated_at`, `deleted_at`.

Проверки:

- `questions_count > 0`;
- `duration_minutes > 0`;
- `passing_score BETWEEN 0 AND 100`;
- `available_until IS NULL OR available_from IS NULL OR available_until > available_from`.

Индексы: `(subject_id, status)`, `(status, available_until)`, `(available_from)`.

#### `assessment_assignments` — индивидуальные/групповые окна

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `assessment_id` | uuid | нет | — | FK `assessments.id` → `CASCADE` |
| `user_id` | uuid | да | — | FK `users.id` → `CASCADE` |
| `direction_id` | uuid | да | — | FK `directions.id` → `CASCADE` |
| `available_from` | timestamp | да | — | Переопределяет тест |
| `available_until` | timestamp | да | — | Переопределяет тест |
| `max_attempts` | int | да | — | Переопределяет тест |
| `created_by` | uuid | да | — | FK `users.id` → `SET NULL` |
| `created_at`, `updated_at` | timestamp | нет | — | |

Правило: ровно один из `user_id` / `direction_id` заполнен.

Индексы: частичный уникальный `(assessment_id, user_id) WHERE user_id IS NOT NULL`, частичный уникальный `(assessment_id, direction_id) WHERE direction_id IS NOT NULL`, `(assessment_id)`.

Таблица опциональна: если у всех одно окно, строк нет. Если у направлений/людей разные дедлайны — используется.

#### `questions` — банк вопросов

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `subject_id` | uuid | нет | — | FK `subjects.id` → `RESTRICT` |
| `text` | text | нет | — | |
| `type` | enum `question_type` | нет | `open` | |
| `max_score` | decimal(6,2) | нет | 1.00 | |
| `explanation` | text | да | — | Эталон/пояснение, если нужно |
| `is_generated` | bool | нет | false | |
| `generation_model_id` | uuid | да | — | FK `ai_models.id` → `SET NULL` |
| `prompt_version_id` | uuid | да | — | FK `prompt_versions.id` → `SET NULL` |
| `status` | enum `question_status` | нет | `active` | |
| `version` | int | нет | 1 | Увеличивается при редактировании |
| `created_by` | uuid | да | — | FK `users.id` → `SET NULL` |

Служебные: `created_at`, `updated_at`, `deleted_at`.

Проверки: `max_score > 0`.

Индексы: `(subject_id, status)`, `(is_generated)`.

#### `question_points` — ключевые пункты ответа

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `question_id` | uuid | нет | — | FK `questions.id` → `CASCADE` |
| `position` | int | нет | — | С 1 |
| `text` | text | нет | — | Полное утверждение |
| `quote` | text | да | — | Дословная цитата из материала |
| `weight` | decimal(5,2) | нет | 1.00 | Вес пункта |
| `created_at`, `updated_at` | timestamp | нет | — | |

Индексы: `UNIQUE (question_id, position)`, `(question_id)`.

Проверки: `weight >= 0`. Сумма весов не обязана быть 1; при оценке используется нормировка.

#### `assessment_questions` — отобранные вопросы теста

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `assessment_id` | uuid | нет | — | FK `assessments.id` → `CASCADE` |
| `question_id` | uuid | нет | — | FK `questions.id` → `CASCADE` |
| `position` | int | нет | — | |
| `max_score_override` | decimal(6,2) | да | — | Если в тесте другой вес |
| `created_at` | timestamp | нет | — | |

Индексы: `UNIQUE (assessment_id, question_id)`, `UNIQUE (assessment_id, position)`.

Если тест собирается случайно, таблица может быть пустой: выборка делается при старте попытки и фиксируется в `attempt_questions`.

#### `materials` — материалы

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `subject_id` | uuid | нет | — | FK `subjects.id` → `RESTRICT` |
| `uploaded_by` | uuid | да | — | FK `users.id` → `SET NULL` |
| `original_name` | string(255) | нет | — | Имя файла для пользователя |
| `storage_disk` | string(50) | нет | `local` | `local`, `s3`, `minio` |
| `storage_key` | text | нет | — | `UNIQUE`; не URL |
| `mime_type` | string(150) | нет | — | |
| `size_bytes` | bigint | нет | — | |
| `checksum_sha256` | char(64) | нет | — | |
| `version` | int | нет | 1 | |
| `status` | enum `material_status` | нет | `uploaded` | |
| `error_message` | text | да | — | При `failed` |
| `created_at`, `updated_at`, `deleted_at` | timestamp | — | — | |

Проверки: `size_bytes > 0`.

Индексы: `UNIQUE (storage_key)`, `(subject_id, status)`.

#### `material_chunks` — нарезка для AI

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `material_id` | uuid | нет | — | FK `materials.id` → `CASCADE` |
| `position` | int | нет | — | |
| `text` | text | нет | — | |
| `token_count` | int | да | — | |
| `status` | enum `chunk_status` | нет | `pending` | |
| `created_at`, `updated_at` | timestamp | нет | — | |

Индексы: `UNIQUE (material_id, position)`, `(material_id, status)`.

Опционально, если AI-сервис сам режет материал. Если нарезка на сервере — таблица нужна.

---

### 4.3. AI-модели и промпты

Промпты и схему проверки задаёт ai-agent в своём коде; из веба и мобильных
клиентов они не редактируются. Таблицы `prompt_templates` и `prompt_versions`
сохранены для истории и старых ссылок.

#### `ai_models` — доступные модели

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `code` | string(100) | нет | — | `UNIQUE`, например `cloud_qwen37` |
| `provider` | string(50) | нет | — | `openai`-совместимый шлюз (например `openai.bothub.chat`) |
| `model_key` | string(150) | нет | — | Имя модели у провайдера |
| `display_name` | string(150) | нет | — | |
| `capabilities` | json | нет | `{}` | Например `{"generation": true, "evaluation": true}` |
| `default_parameters` | json | нет | `{}` | Температура, лимиты и т.п. |
| `is_active` | bool | нет | true | |
| `created_at`, `updated_at` | timestamp | нет | — | |

Индексы: `UNIQUE (code)`, `(is_active)`.

#### `ai_model_settings` — выбранная модель

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `purpose` | enum `ai_purpose` | нет | — | `generation` / `evaluation` |
| `model_id` | uuid | нет | — | FK `ai_models.id` → `RESTRICT` |
| `parameters` | json | нет | `{}` | Переопределения |
| `is_active` | bool | нет | true | |
| `updated_by` | uuid | да | — | FK `users.id` → `SET NULL` |
| `created_at`, `updated_at` | timestamp | нет | — | |

Индексы: частичный уникальный `(purpose) WHERE is_active = true`.

#### `prompt_templates` — шаблоны промптов

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `code` | string(100) | нет | — | `UNIQUE`, например `question_generation` |
| `purpose` | enum `ai_purpose` | нет | — | |
| `title` | string(150) | нет | — | |
| `description` | text | да | — | |
| `is_active` | bool | нет | true | |
| `created_at`, `updated_at` | timestamp | нет | — | |

Индексы: `UNIQUE (code)`, `(purpose, is_active)`.

#### `prompt_versions` — версии промптов

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `prompt_template_id` | uuid | нет | — | FK `prompt_templates.id` → `CASCADE` |
| `version` | int | нет | — | |
| `body` | text | нет | — | Текст промпта с переменными |
| `variables` | json | нет | `[]` | Список переменных |
| `model_id` | uuid | да | — | FK `ai_models.id` → `SET NULL` |
| `is_active` | bool | нет | false | |
| `created_by` | uuid | да | — | FK `users.id` → `SET NULL` |
| `created_at` | timestamp | нет | — | |

Индексы: `UNIQUE (prompt_template_id, version)`, частичный уникальный `(prompt_template_id) WHERE is_active = true`.

Промпт никогда не перезаписывается: исторически правка создавала новую версию. Попытка и оценка могут ссылаться на конкретную версию.

#### `ai_runs` — журнал вызовов модели

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `purpose` | enum `ai_purpose` | нет | — | |
| `model_id` | uuid | да | — | FK `ai_models.id` → `SET NULL` |
| `prompt_version_id` | uuid | да | — | FK `prompt_versions.id` → `SET NULL` |
| `subject_id` | uuid | да | — | FK `subjects.id` → `SET NULL` |
| `material_id` | uuid | да | — | FK `materials.id` → `SET NULL` |
| `assessment_id` | uuid | да | — | FK `assessments.id` → `SET NULL` |
| `attempt_id` | uuid | да | — | FK `attempts.id` → `SET NULL` |
| `request_payload` | json | нет | — | Полный запрос |
| `response_payload` | json | да | — | Полный ответ |
| `status` | enum `ai_run_status` | нет | `pending` | |
| `error_message` | text | да | — | |
| `prompt_tokens` | int | да | — | |
| `completion_tokens` | int | да | — | |
| `latency_ms` | int | да | — | |
| `created_by` | uuid | да | — | FK `users.id` → `SET NULL` |
| `created_at`, `updated_at` | timestamp | нет | — | |

Индексы: `(attempt_id)`, `(subject_id)`, `(assessment_id)`, `(created_at)`.

В `request_payload`/`response_payload` могут быть персональные данные и текст ответов. Срок хранения задаётся в `app_settings` (`ai.log_retention_days`) и должен быть ограничен.

---

### 4.4. Попытки и прогресс

#### `attempts` — попытка

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `assessment_id` | uuid | нет | — | FK `assessments.id` → `RESTRICT` |
| `user_id` | uuid | нет | — | FK `users.id` → `RESTRICT` |
| `attempt_number` | int | нет | — | С 1 |
| `client_attempt_id` | uuid | да | — | `UNIQUE`, идемпотентность мобильного старта |
| `status` | enum `attempt_status` | нет | `in_progress` | |
| `started_at` | timestamp | нет | — | |
| `expires_at` | timestamp | нет | — | Серверный дедлайн попытки |
| `submitted_at` | timestamp | да | — | |
| `finished_at` | timestamp | да | — | |
| `duration_seconds` | int | да | — | |
| `earned_points` | decimal(8,2) | да | — | Сумма финальных оценок |
| `max_points` | decimal(8,2) | да | — | Сумма максимумов |
| `percent` | decimal(5,2) | да | — | 0–100 |
| `grade_code` | string(10) | да | — | Снимок оценки |
| `grade_scale_id` | uuid | да | — | FK `grade_scales.id` → `SET NULL` |
| `needs_review` | bool | нет | false | |
| `grading_model_id` | uuid | да | — | FK `ai_models.id` → `SET NULL` |
| `grading_prompt_version_id` | uuid | да | — | FK `prompt_versions.id` → `SET NULL` |
| `ip` | inet | да | — | |
| `user_agent` | text | да | — | |
| `created_at`, `updated_at` | timestamp | нет | — | |

Индексы: `UNIQUE (assessment_id, user_id, attempt_number)`, `(user_id, finished_at DESC)`, `(assessment_id, status, percent)`, `(status)`.

Проверки: `attempt_number > 0`, `percent BETWEEN 0 AND 100`, `earned_points >= 0`, `max_points > 0` (если заполнено).

#### `attempt_questions` — зафиксированные вопросы попытки

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `attempt_id` | uuid | нет | — | FK `attempts.id` → `CASCADE` |
| `question_id` | uuid | да | — | FK `questions.id` → `SET NULL` |
| `position` | int | нет | — | |
| `question_text_snapshot` | text | нет | — | Текст на момент старта |
| `question_type_snapshot` | enum `question_type` | нет | — | |
| `max_score_snapshot` | decimal(6,2) | нет | — | |
| `points_snapshot` | json | нет | `[]` | Массив `{position, text, quote, weight}` |
| `first_viewed_at` | timestamp | да | — | |
| `last_viewed_at` | timestamp | да | — | |
| `visit_count` | int | нет | 0 | |
| `created_at`, `updated_at` | timestamp | нет | — | |

Индексы: `UNIQUE (attempt_id, position)`, частичный уникальный `(attempt_id, question_id) WHERE question_id IS NOT NULL`.

Снимок обязателен: если админ отредактирует вопрос или удалит пункт, старая попытка не должна измениться.

#### `attempt_answers` — ответы и прогресс

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `attempt_id` | uuid | нет | — | FK `attempts.id` → `CASCADE` |
| `attempt_question_id` | uuid | нет | — | FK `attempt_questions.id` → `CASCADE`, `UNIQUE` |
| `question_id` | uuid | да | — | FK `questions.id` → `SET NULL` |
| `answer_text` | text | да | — | |
| `answer_format` | enum `answer_format` | нет | `text` | |
| `audio_storage_key` | text | да | — | Только для голосового ответа |
| `transcript_confidence` | decimal(4,3) | да | — | 0–1 |
| `status` | enum `answer_status` | нет | `not_answered` | |
| `answered_at` | timestamp | да | — | |
| `time_spent_seconds` | int | да | — | |
| `revision` | int | нет | 1 | Увеличивается при правке |
| `created_at`, `updated_at` | timestamp | нет | — | |

Индексы: `UNIQUE (attempt_question_id)`, `(attempt_id, status)`.

Правило: одна актуальная строка на вопрос. При старте попытки можно создать строки со статусом `not_answered`. Пропуск — `skipped`; возврат — снова `draft`/`submitted`. Черновик сохраняется при каждом изменении.

#### `attempt_events` — журнал действий

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `attempt_id` | uuid | нет | — | FK `attempts.id` → `CASCADE` |
| `user_id` | uuid | нет | — | FK `users.id` → `CASCADE` |
| `type` | enum `attempt_event_type` | нет | — | |
| `question_id` | uuid | да | — | FK `questions.id` → `SET NULL` |
| `payload` | json | да | — | Детали события |
| `created_at` | timestamp | нет | — | |

Индексы: `(attempt_id, created_at)`, `(user_id, created_at)`.

---

### 4.5. Диалог и оценка

#### `dialog_messages` — полный лог диалога

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `attempt_id` | uuid | нет | — | FK `attempts.id` → `CASCADE` |
| `user_id` | uuid | нет | — | FK `users.id` → `CASCADE` |
| `question_id` | uuid | да | — | FK `questions.id` → `SET NULL` |
| `sequence` | int | нет | — | Порядок в рамках попытки |
| `role` | enum `message_role` | нет | — | `user`, `assistant`, `system` |
| `message_type` | enum `message_type` | нет | — | |
| `content` | text | нет | — | Текст сообщения/транскрипт |
| `content_format` | enum `content_format` | нет | `text` | |
| `model_id` | uuid | да | — | FK `ai_models.id` → `SET NULL` |
| `prompt_version_id` | uuid | да | — | FK `prompt_versions.id` → `SET NULL` |
| `ai_run_id` | uuid | да | — | FK `ai_runs.id` → `SET NULL` |
| `metadata` | json | да | — | Дополнительно |
| `created_at` | timestamp | нет | — | |

Индексы: `UNIQUE (attempt_id, sequence)`, `(attempt_id, created_at)`, `(question_id)`.

Это и есть требование «логировать вопросы и ответы пользака и модели»: вопрос ассистента, ответ пользователя, обратная связь модели — отдельными строками с ролями.

#### `answer_evaluations` — оценки ответа

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `attempt_id` | uuid | нет | — | FK `attempts.id` → `CASCADE` |
| `attempt_answer_id` | uuid | нет | — | FK `attempt_answers.id` → `CASCADE` |
| `question_id` | uuid | да | — | FK `questions.id` → `SET NULL` |
| `evaluator_type` | enum `evaluation_type` | нет | — | `ai`, `teacher`, `system` |
| `model_id` | uuid | да | — | FK `ai_models.id` → `SET NULL` |
| `prompt_version_id` | uuid | да | — | FK `prompt_versions.id` → `SET NULL` |
| `ai_run_id` | uuid | да | — | FK `ai_runs.id` → `SET NULL` |
| `status` | enum `evaluation_status` | нет | `pending` | |
| `score` | decimal(6,2) | да | — | |
| `max_score` | decimal(6,2) | нет | — | |
| `feedback` | text | да | — | Комментарий студенту |
| `raw_response` | json | да | — | Сырой ответ модели |
| `needs_review` | bool | нет | false | |
| `is_final` | bool | нет | false | Одна финальная оценка на ответ |
| `reviewed_by` | uuid | да | — | FK `users.id` → `SET NULL` |
| `reviewed_at` | timestamp | да | — | |
| `created_at`, `updated_at` | timestamp | нет | — | |

Индексы: `(attempt_id)`, `(attempt_answer_id)`, `(question_id)`, `(status)`, частичный уникальный `(attempt_answer_id) WHERE is_final = true`.

Правила:

- AI создаёт оценку с `evaluator_type = 'ai'`.
- Преподаватель может создать новую с `evaluator_type = 'teacher'` и `is_final = true`; прежняя финальная снимается.
- Пустой ответ получает `system`-оценку 0, чтобы результат был воспроизводимым.

#### `evaluation_points` — разбор по пунктам

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `evaluation_id` | uuid | нет | — | FK `answer_evaluations.id` → `CASCADE` |
| `question_point_id` | uuid | да | — | FK `question_points.id` → `SET NULL` |
| `position` | int | нет | — | Снимок позиции |
| `point_text_snapshot` | text | нет | — | Снимок текста пункта |
| `status` | enum `point_status` | нет | `none` | |
| `weight` | decimal(5,2) | нет | 1.00 | Снимок веса |
| `evidence` | text | да | — | Цитата из ответа |
| `created_at` | timestamp | нет | — | |

Индексы: `UNIQUE (evaluation_id, position)`, `(evaluation_id)`.

---

### 4.6. Аудит

#### `audit_logs` — действия администраторов

| Поле | Тип | Null | По умолчанию | Правило |
|---|---|---|---|---|
| `id` | uuid | нет | — | PK |
| `actor_id` | uuid | да | — | FK `users.id` → `SET NULL` |
| `action` | string(100) | нет | — | `user.created`, `subject.deleted`, `prompt.updated` |
| `entity_type` | string(100) | да | — | |
| `entity_id` | uuid | да | — | |
| `before_state` | json | да | — | |
| `after_state` | json | да | — | |
| `ip` | inet | да | — | |
| `user_agent` | text | да | — | |
| `created_at` | timestamp | нет | — | |

Индексы: `(actor_id)`, `(entity_type, entity_id)`, `(created_at)`.

---

## 5. Ключевые индексы

Все FK индексируются. Дополнительно:

| Таблица | Индекс | Зачем |
|---|---|---|
| `users` | `UNIQUE (email)` | Вход и уникальность |
| `users` | `(direction_id)` | Фильтр по направлению |
| `users` | `(role, status)` | Списки админки |
| `verification_codes` | `(email, purpose, created_at DESC)` | Проверка последнего кода |
| `personal_access_tokens` | `UNIQUE (token_hash)` | Аутентификация |
| `assessments` | `(subject_id, status)` | Список тестов предмета |
| `assessments` | `(status, available_until)` | Доступные сейчас |
| `questions` | `(subject_id, status)` | Банк вопросов |
| `materials` | `(subject_id, status)` | Материалы предмета |
| `attempts` | `(user_id, finished_at DESC)` | Профиль/статистика |
| `attempts` | `(assessment_id, status, percent)` | Результаты теста |
| `attempt_questions` | `UNIQUE (attempt_id, position)` | Порядок вопросов |
| `attempt_answers` | `UNIQUE (attempt_question_id)` | Один актуальный ответ |
| `attempt_answers` | `(attempt_id, status)` | Прогресс |
| `dialog_messages` | `UNIQUE (attempt_id, sequence)` | Порядок диалога |
| `dialog_messages` | `(attempt_id, created_at)` | Чтение лога |
| `answer_evaluations` | `(attempt_id, question_id)` | Результаты |
| `answer_evaluations` | частичный `(attempt_answer_id) WHERE is_final` | Одна финальная оценка |
| `ai_runs` | `(attempt_id)` | Связь с попыткой |
| `ai_runs` | `(created_at)` | Retention/аудит |
| `audit_logs` | `(entity_type, entity_id)` | История объекта |

---

## 6. Ограничения и правила целостности

### 6.1. Уникальность

- `users.email` — глобально в рамках БД.
- `directions.code`, `subjects.code` (если задан), `grade_scales.code`, `ai_models.code`, `prompt_templates.code`.
- `grade_scale_items (grade_scale_id, grade_code)`.
- `question_points (question_id, position)`.
- `materials.storage_key`.
- `attempts (assessment_id, user_id, attempt_number)`.
- `attempt_questions (attempt_id, position)`.
- `attempt_answers (attempt_question_id)`.
- `dialog_messages (attempt_id, sequence)`.
- `evaluation_points (evaluation_id, position)`.
- `user_consents (user_id, legal_document_id)`.
- `prompt_versions (prompt_template_id, version)`.

### 6.2. Проверки

- `users.email = lower(users.email)`.
- `assessments.questions_count > 0`, `duration_minutes > 0`, `passing_score` 0–100.
- `assessments.available_until > available_from`, если обе даты заданы.
- `grade_scale_items.min_percent <= max_percent`, обе 0–100.
- `question_points.weight >= 0`.
- `attempts.percent` 0–100; `earned_points >= 0`; `max_points > 0`.
- `answer_evaluations.score <= max_score`.
- `materials.size_bytes > 0`.
- `assessment_assignments`: ровно один из `user_id` / `direction_id`.
- `attempt_answers.answer_format = 'voice'` → `audio_storage_key` не пустой (проверка в API, если БД не позволяет условные ограничения).

### 6.3. Удаление

- `users`, `subjects`, `assessments`, `questions`, `materials` — мягкое удаление (`deleted_at`).
- `attempts.user_id` → `RESTRICT`: нельзя физически удалить пользователя, у которого есть попытки. Сначала анонимизация.
- `attempts.assessment_id` → `RESTRICT`.
- `attempt_questions`, `attempt_answers`, `dialog_messages`, `answer_evaluations`, `evaluation_points` → `CASCADE` от попытки.
- `materials.subject_id` → `RESTRICT`; файл удаляется отдельным сервисом после проверки.
- `audit_logs` не удаляются администратором; только retention-политика.

---

## 7. Правила расчёта

Эти правила должны быть одинаковыми на сервере, iOS и Android. Клиент не считает итог сам, он отображает серверный.

### 7.1. Старт попытки

1. Проверить доступ: тест `published`, окно `available_from`/`available_until` (с учётом `assessment_assignments`), лимит попыток, роль.
2. Выбрать вопросы:
   - если есть `assessment_questions` — взять их;
   - иначе случайно выбрать `questions_count` активных вопросов предмета.
3. Создать `attempts` со `started_at = now()`, `status = in_progress`. `expires_at`:
   - если `available_until` задан: `min(started_at + duration, available_until)`;
   - если `available_until` не задан: `started_at + duration`.
   Если для пользователя/направления есть `assessment_assignments` с более ранним `available_until`, использовать его.
4. Создать `attempt_questions` со снимками текста, типа, максимума и `points_snapshot`.
5. Создать `attempt_answers` со статусом `not_answered` для каждого вопроса.
6. Записать `attempt_events` типа `started`.

### 7.2. Прогресс

- `not_answered` — вопрос не открывался или ответа нет.
- `draft` — ответ сохранён, но не отправлен.
- `submitted` — ответ отправлен (можно вернуться, пока попытка активна).
- `skipped` — пропущен; можно вернуться и изменить.
- `attempt_questions.first_viewed_at` / `last_viewed_at` / `visit_count` — для прогресса и аналитики.
- Прогресс прохождения: `(submitted + skipped) / totalQuestions`.
- Прогресс ответов: `submitted / totalQuestions` (пропуски не считаются отвеченными).

### 7.3. Завершение

1. Проверить `status = in_progress` и `now() <= expires_at` (или принудительное истечение).
2. Все `draft` → `submitted`; `not_answered` остаются.
3. `attempts.status = submitted`, `submitted_at = now()`.
4. Записать `attempt_events` `submitted`/`expired`.

### 7.4. Оценка

- Для каждого ответа создаётся `answer_evaluations`:
  - пустой/пропущенный — `system`, score 0;
  - непустой — `ai` (или `teacher`).
- По каждому `question_points` создаётся `evaluation_points`:
  - `full` — 1.0;
  - `partial` — 0.5;
  - `none` — 0.0.
- Балл за вопрос: `max_score_snapshot * (sum(weight * statusWeight) / sum(weight))`.
- Итог попытки: `earned_points = sum(final scores)`, `max_points = sum(max_score_snapshot)`, `percent = earned_points / max_points * 100`.
- `grade_code` — по `grade_scale_items` выбранной шкалы.
- `needs_review = true`, если хотя бы одна оценка имеет `needs_review`.
- `is_final` — ровно одна оценка на ответ. AI-оценка может быть финальной; преподаватель может заменить её.

### 7.5. Дедлайн и время

- `available_until` — последний момент, когда можно **начать** попытку.
- `duration_minutes` — сколько длится попытка.
- `attempts.expires_at` фиксируется при старте и не продлевается клиентом.
- Если `available_until` наступил во время попытки, сервер завершает её по `expires_at` (он уже учитывает дедлайн).
- Часовой пояс — только для ввода/отображения; в БД всё UTC.

---

## 8. Аудит, приватность и хранение

- `audit_logs` пишутся на: создание/удаление пользователей и предметов, смену ролей, изменение тестов/вопросов/моделей, публикацию тестов, ручную оценку.
- `user_consents` фиксируют версию политики и согласия; без согласия регистрация не завершается.
- `account_deletion_requests` + `users.deleted_at`/`purge_after`: аккаунт скрывается, данные анонимизируются/удаляются по расписанию.
- `ai_runs` и `dialog_messages` содержат текст ответов и могут содержать ПДн. Срок хранения — в `app_settings`, по умолчанию 90 дней для сырых логов, 1 год для аудита.
- Резервные копии — отдельно для каждой БД, шифрование включено.
- Секреты (SMTP, S3, API-ключи моделей) — только в env/секрет-хранилище, не в `app_settings`.

---

## 9. Что заполняется при инициализации (seed)

Для каждой БД:

1. `directions` — список направлений своего бренда.
2. `grade_scales` + `grade_scale_items` — шкала ВТ (2–5) или РИТГ (A–D).
3. Первый `users` с `role = 'admin'`, `is_protected = true`, `email_verified_at = now()`.
4. `legal_documents` — политика конфиденциальности, пользовательское соглашение, согласие на обработку ПДн.
5. `ai_models` — облачные модели (OpenAI-совместимый API); mock-модели из сида удалены.
6. `ai_model_settings` — выбранная модель для generation/evaluation.
7. `prompt_templates` + `prompt_versions` — исторические шаблоны; активные промпты задаёт ai-agent в своём коде.
8. `app_settings` — бренд, подписи ролей, шкала по умолчанию, retention.

Первый админ создаётся **не через публичную регистрацию**, а seed/CLI. Публичная регистрация создаёт только `student` и только после подтверждения почты.

---

## 10. Что кэшируют iOS и Android

Мобильные не копируют серверную схему целиком. Им нужен кэш и очередь.

### 10.1. Обязательный кэш

| Серверная таблица | На клиенте | Что хранить |
|---|---|---|
| `users` | да, только свой профиль | `id`, `email`, `full_name`, `role`, `direction_id`, `status`; без пароля |
| `directions` | да | Справочник для выбора/отображения |
| `subjects` | да | Список предметов |
| `assessments` | да | Доступные тесты, окно, длительность |
| `questions` / `question_points` | да, только выданные | Для офлайн-показа; сервер всё равно фиксирует снимок |
| `attempts` | да | Свои попытки |
| `attempt_questions` | да | Вопросы попытки и снимок |
| `attempt_answers` | да | Черновики, пропуски, голосовой транскрипт |
| `dialog_messages` | только outbox | Неотправленные сообщения/события |
| `materials` | метаданные | Имя, тип, размер; файл — по запросу |

### 10.2. Не копировать на клиент

- `password_hash`;
- `verification_codes`;
- `personal_access_tokens` (хранить только сам токен в Keychain/Keystore);
- `sessions`;
- `ai_models`, `ai_model_settings`, `prompt_templates`, `prompt_versions`;
- `ai_runs`;
- `audit_logs`;
- `user_consents` (достаточно флага «согласие отправлено»);
- чужие `users`, чужие `attempts`, чужие `answer_evaluations`.

Если админ работает с мобильного, он получает списки пользователей/предметов по API, но не хранит их постоянно.

### 10.3. Если офлайн-режим обязателен

Добавить только на клиенте:

- `sync_state` (`synced`, `pending`, `conflict`);
- `server_version` / `local_updated_at`;
- `client_id` для новых записей;
- outbox-таблицу для `attempt_answers`, `dialog_messages`, `attempt_events`.

На сервере для идемпотентности уже есть `attempts.client_attempt_id` и уникальные ключи. Этого достаточно для повторной отправки старта попытки и ответов.

---

## 11. Контракт API (чтобы клиенты не разъехались)

- ID — строки UUID.
- Даты — ISO-8601 с `Z` (`2026-12-02T10:00:00Z`).
- Enum — строки ровно как в разделе 3 (`student`, `in_progress`, `full`).
- Деньги/баллы — числа с двумя знаками; на iOS использовать `Decimal`, не `Double`, где важна точность.
- JSON-поля (`points_snapshot`, `metadata`) — объекты/массивы, не строки.
- Список вопросов попытки отдаётся в порядке `position`.
- Ответ на старт попытки содержит `attempt`, `attemptQuestions`, `expiresAt`; клиент не вычисляет `expiresAt` сам.
- Завершение попытки идемпотентно по `attemptId`; повтор не создаёт новую попытку.
- Ошибки — единый формат `{code, message, details}`; коды не менять между платформами.
- Пагинация — `limit`/`cursor`, не `page` для больших списков.

---

## 12. Порядок внедрения

1. Заморозить этот документ как `schema v1`.
2. Создать серверные миграции в порядке зависимостей:
   `directions` → `users` → `app_settings` → `verification_codes` → `personal_access_tokens` → `sessions` → `legal_documents` → `user_consents` → `account_deletion_requests` → `grade_scales` → `grade_scale_items` → `ai_models` → `prompt_templates` → `prompt_versions` → `subjects` → `assessments` → `assessment_assignments` → `questions` → `question_points` → `assessment_questions` → `materials` → `material_chunks` → `attempts` → `attempt_questions` → `attempt_answers` → `attempt_events` → `ai_runs` → `dialog_messages` → `answer_evaluations` → `evaluation_points` → `audit_logs`.
3. Заполнить seed (раздел 9).
4. Описать API и сгенерировать DTO для iOS/Android.
5. Перевести Android с локальной авторизации на API-токен; Room оставить кэшем.
6. Создать iOS-кэш по разделу 10.
7. Прогнать сценарии: регистрация с кодом, старт/пауза/возврат, пропуск, завершение, оценка, ручная проверка, удаление аккаунта.
8. Проверить, что ни один клиент не хранит пароль и не считает итоговый балл самостоятельно.

### 12.1. Что меняется в текущем Laravel-бэкенде

- `users.name` → `users.full_name`.
- `users.role`: значения `user` / `staff` / `admin` → `student` / `teacher` / `admin`.
- `users.password` → `password_hash` (хеш; Laravel-каст `hashed` можно сохранить, но имя колонки лучше привести к общему).
- `directions.name` → `directions.title`, добавить `directions.code`.
- `users.direction_id` уже есть — оставить как FK.
- `sessions` и `email_verified_at` уже есть — использовать.
- Встроенный `password_reset_tokens` можно оставить как web-only, но канонический путь — `verification_codes` с `purpose = 'password_reset'`.
- Добавить все таблицы разделов 4.1–4.6.
- Убрать `organization_id`: каждая БД — один бренд.

### 12.2. Что меняется в Android

- Room перестаёт быть источником истины и авторизации.
- Удалить локальные `users.password`, проверку логина по паролю, локальную регистрацию без подтверждения почты.
- Токен хранить в EncryptedSharedPreferences/Keystore, а не в Room.
- Добавить кэш: `directions`, `subjects`, `assessments`, `attempts`, `attempt_questions`, `attempt_answers`, `materials` (метаданные).
- `dialog_logs` → outbox для `dialog_messages`; `answer_reviews` → кэш `answer_evaluations` + `evaluation_points`.
- Локальная версия Room увеличивается; для прототипа допустим сброс локальной БД, для продакшена — миграция или пересоздание кэша.

### 12.3. Что делает iOS

- SwiftData/CoreData-сущности с теми же логическими именами и полями из раздела 10.
- `UUID` для ID, `Date` для timestamp, `String` для enum, `Codable` для JSON-снимков.
- Токен — в Keychain.
- Никаких `password_hash`, `verification_codes`, `ai_*`, `audit_logs` на клиенте.
- Тот же API-контракт из раздела 11; DTO генерируются из одной OpenAPI-спецификации.

---

## 13. Чек-лист приёмки схемы

- [ ] Все ID — UUID, нет автоинкрементов в API.
- [ ] Все даты — UTC; часовой пояс хранится отдельно.
- [ ] Нет открытых паролей: только `password_hash`.
- [ ] Есть `email_verified_at` и `verification_codes`.
- [ ] `email` уникален и в нижнем регистре.
- [ ] `directions` — таблица, а не строка.
- [ ] У теста есть `available_from`, `available_until`, `duration_minutes`, `timezone`.
- [ ] У попытки есть `status`, `expires_at`, снимок вопросов.
- [ ] Ответы сохраняются как `draft`/`skipped`/`submitted` до завершения.
- [ ] Есть `dialog_messages` с ролями и `ai_runs` с сырыми запросами/ответами.
- [ ] Есть `answer_evaluations` и `evaluation_points`, финальная оценка одна.
- [ ] Модели — таблица; промпты и схема проверки — в коде ai-agent.
- [ ] Материалы — `storage_key`, не URL.
- [ ] Мягкое удаление и аудит включены.
- [ ] Первый админ создаётся seed, а не регистрацией.
- [ ] Мобильные не копируют серверные секреты/AI-таблицы.
- [ ] Все FK и критические индексы созданы.

---

## 14. Что осознанно не входит в v1

- Мультитенантность в одной БД (`organization_id`). При двух БД не нужна.
- Полноценная офлайн-синхронизация с разрешением конфликтов. v1 — онлайн-клиент с кэшем.
- Отдельные таблицы статистики/результатов: считаются из `attempts` и оценок.
- Хранение TTS-аудио: озвучка генерируется на клиенте, в БД не пишется.
- Хранение аудио ответа: поле `audio_storage_key` есть, но включать его нужно только если продукт действительно сохраняет голос. Если храните — добавьте политику retention.
- Сложные типы вопросов: `question_type` заложен, но UI v1 может поддерживать только `open`.

---

