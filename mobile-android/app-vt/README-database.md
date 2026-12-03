# Реализация БД кафедры ВТ (`app-vt`)

Локальная база приложения **повторяет каноническую схему** из
[`docs/database-schema.md`](../../docs/database-schema.md) и заменяет прежние
таблицы прототипа (`users`, `subjects`, `questions`, `attempts`, `materials`,
`dialog_logs`, `answer_reviews`).

Версия Room: **10**. Старые версии (4–9) доходят до неё без потери данных.

## 1. Что где лежит

| Что | Файл |
|---|---|
| Все 32 таблицы (сущности) | `app/src/main/java/.../data/local/*Entities.kt` |
| Enum-значения схемы | `data/local/Enums.kt` |
| Преобразование enum ↔ строка | `data/local/DatabaseConverters.kt` |
| Конвертеры и версия БД | `data/local/AppDatabase.kt` |
| DAO по доменам | `data/local/*Dao.kt` |
| Проекции для экранов (JOIN) | `data/local/Projections.kt` |
| Миграция 9 → 10 | `data/local/migration/Migration9To10.kt` |
| DDL версии 10 (сгенерирован Room) | `data/local/migration/SchemaV10.kt` |
| Схема для контроля изменений | `app/schemas/.../10.json` |
| Наполнение при первом запуске | `data/bootstrap/DatabaseSeeder.kt` |
| Проверка миграции без Android | `tools/verify_migration.py` |

## 2. Состав схемы

Повторены все разделы документа:

- **4.1 Пользователи и доступ:** `directions`, `users`, `app_settings`,
  `verification_codes`, `personal_access_tokens`, `sessions`, `legal_documents`,
  `user_consents`, `account_deletion_requests`.
- **4.2 Контент:** `subjects`, `grade_scales`, `grade_scale_items`, `assessments`,
  `assessment_assignments`, `questions`, `question_points`,
  `assessment_questions`, `materials`, `material_chunks`.
- **4.3 ИИ:** `ai_models`, `ai_model_settings`, `prompt_templates`,
  `prompt_versions`, `ai_runs`.
- **4.4 Попытки:** `attempts`, `attempt_questions`, `attempt_answers`,
  `attempt_events`.
- **4.5 Диалог и оценка:** `dialog_messages`, `answer_evaluations`,
  `evaluation_points`.
- **4.6 Аудит:** `audit_logs`.

Правила документа соблюдены:

- все ID — UUID (`TEXT`), автоинкрементов в API нет;
- всё время — UTC (миллисекунды от эпохи), часовой пояс хранится только в
  `assessments.timezone`;
- enum-ы хранятся строками из §3 документа (`student`, `in_progress`, `full`),
  недопустимые значения отсекает тип-конвертер;
- мягкое удаление — `deleted_at` у пользователей, предметов, тестов, вопросов,
  материалов; попытки и аудит не удаляются;
- материалы — только `storage_key` + размер + SHA-256, без URL;
- JSON — только снимки и конфиги (`points_snapshot`, `capabilities`,
  `request_payload`), ключевые пункты и оценки — отдельными таблицами;
- оценки — данные: `grade_scales` / `grade_scale_items` (у ВТ шкала 2–5).

## 3. Что переносится из версии 9

Миграция `Migration9To10` переименовывает старые таблицы, создаёт схему v10 и
переносит данные:

| Было | Стало |
|---|---|
| `users.password` (открытый текст) | `users.password_hash` (PBKDF2-SHA256, 120 000 итераций) |
| `users.direction` (строка) | `directions` + `users.direction_id` |
| `subjects` | `subjects` + `assessments` (дедлайн, время, число вопросов) |
| `questions.pointsJson` | `question_points` |
| `materials.storedFileName` | `materials.storage_key` (+ размер и SHA-256 файла) |
| `attempts` | `attempts` (статус `graded`, процент, оценка по шкале) |
| `answer_reviews` | `attempt_questions` + `attempt_answers` + `answer_evaluations` + `evaluation_points` |
| `dialog_logs` | `dialog_messages` |

Старые таблицы после переноса удаляются. Файлы материалов не перемещаются:
`storage_key` повторяет прежний путь `materials/<старый id предмета>/<файл>`.

## 4. Наполнение (seed)

`DatabaseSeeder` при старте приложения идемпотентно создаёт:

- 4 направления кафедры ВТ;
- шкалу `vt_5point` (5/4/3/2) и её пороги;
- настройки бренда и ролей в `app_settings`;
- три юридических документа (`legal_documents`);
- 4 модели (`ollama-generator`, `mock-generator`, `ollama-evaluator`,
  `mock-evaluator`) и выбранные модели в `ai_model_settings`;
- три шаблона промптов с активными версиями (промпты читаются из БД, встроенный
  текст — только запасной вариант);
- первого администратора, если пользователей нет.

**Первый вход администратора:** `admin@ulstu.ru` / `Vt#Admin2026`.
Пароль нужно сменить после первого входа; в рабочем контуре он задаётся
переменной окружения/CLI, а не константой.

При обновлении со старой версии администратор не создаётся (пользователи уже
есть), а всем старым аккаунтам проставляется `email_verified_at`, чтобы они не
потеряли доступ.

## 5. Аутентификация

- Регистрация создаёт только `student`, пароль — PBKDF2-хеш.
- Почта подтверждается кодом из `verification_codes`: в БД лежит SHA-256 кода,
  срок жизни 15 минут, 5 попыток.
- Без `email_verified_at` вход запрещён; после 5 неудачных паролей аккаунт
  блокируется на 15 минут.
- Согласие на обработку ПДн фиксируется в `user_consents`.
- Удаление аккаунта (требование магазинов приложений) создаёт
  `account_deletion_requests`, скрывает аккаунт и назначает удаление через 30 дней.

**Демо-режим:** почтовый сервер не подключён, поэтому код показывается на экране
подтверждения. На сервере достаточно заменить `LocalVerificationCodeSender` на
SMTP-отправитель — схема и репозиторий не меняются.

## 6. Как проверить

```powershell
# юнит-тесты (JVM): хеширование, доступ к тесту, снимки, агрегация результатов
.\gradlew.bat :app:testDebugUnitTest

# проверка миграции без Android: DDL сверяется с 10.json, SQL — с реальной SQLite
python tools/verify_migration.py

# инструментальные тесты: миграция 9→10 на устройстве и сквозные сценарии
.\gradlew.bat :app:connectedDebugAndroidTest
```

Инструментальные тесты:

- `Migration9To10Test` — создаёт базу версии 9 с данными, открывает её через Room
  с миграцией и проверяет перенос пользователей, паролей, предметов, вопросов,
  попыток, ответов, разборов, материалов и логов, а также наполнение и
  идемпотентность seed.
- `AppFlowTest` — регистрация с кодом и вход, полный цикл попытки
  (черновик → пропуск → проверка → идемпотентное завершение), лимит попыток и
  дедлайн.

> Если `connectedDebugAndroidTest` зависает на некоторых прошивках (TECNO/HiOS,
> MIUI), приложение попадает в системный «фризер» и тест перестаёт получать CPU.
> Помогает запуск с открытым экраном приложения: тест идёт 20–30 секунд вместо
> зависания. Это ограничение прошивки, а не тестов.

## 7. Осознанные ограничения

- `CHECK`-ограничения PostgreSQL на устройстве не создаются: их роль выполняют
  enum-типы и проверки в репозиториях. Серверные миграции всё равно добавят
  `CHECK` при переносе схемы в Postgres.
- Частичные уникальные индексы (`is_default`, `is_active`, `is_final`,
  `user_consents`) заменены обычными индексами и логикой репозитория: SQLite
  в Room не поддерживает `WHERE` в индексах.
- `personal_access_tokens` и `sessions` созданы по схеме, но офлайн-приложение
  не выпускает токены: на клиенте хранится только сессия пользователя.
- Промпты читаются из `prompt_versions`; интерфейса редактирования промптов в
  этой итерации нет — данные и версии уже готовы к нему.
- `ai_runs` пишет то, что реально знает приложение (модель, версия промпта,
  параметры запроса, оценка, задержка). Полные сырые ответы моделей появятся,
  когда их начнёт возвращать серверный AI-сервис.
