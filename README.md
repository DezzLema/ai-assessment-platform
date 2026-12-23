# ai-assessment-platform

Платформа аттестации и зачётов: **один backend, одна база данных, три
платформы** — веб, Android (два приложения: кафедра ВТ и РИТГ) и iOS (два
бренда из одной кодовой базы). Сервер — единственный источник истины: он
выдаёт вопросы, считает баллы, проверяет сроки и лимиты, а клиенты показывают
результат.

```
web (Nuxt) ─┐
Android ВТ ─┼──► Laravel 12 /api (+ /api/mobile) ──► PostgreSQL
Android РИТГ┤                                        ▲
iOS ВТ/РИТГ ┘                                        └── ai-agent ──► облачная LLM
```

## Что уже работает

**Экзамен.** Попытка — это билет из N вопросов (`questions_count`), а не один
вопрос. Есть «Вопрос N из M», прогресс, навигатор, пропуск и возврат к
пропущенным, таймер от сервера, автозавершение по времени. Вопросы берутся из
банка (перемешивание при `shuffle_questions`) или генерируются по материалу
через ai-agent. Окно доступа (`available_from`/`available_until`), длительность
и лимит попыток проверяет сервер: обойти сменой часов клиента нельзя.
Баллы считает сервер (ключевые пункты детерминированно, без пунктов — через
ai-agent); клиентские оценки игнорируются.

**Диалог.** Каждый вопрос, ответ и комментарий модели сохраняются в
`attempt_messages` и видны студенту, преподавателю и в веб-админке.

**Роли.**
- *Пользователь/студент* — ФИО, направление, вход по коду из письма, свои
  попытки, статистика, удаление аккаунта.
- *Админ* — всё: пользователи, предметы, материалы, вопросы, модель ИИ,
  дедлайн и время, результаты и статистика.
- *Преподаватель/сотрудник* — то же, кроме создания/удаления предметов,
  пользователей и смены ролей.

**Данные.** Материал, загруженный в любом клиенте, виден во всех: один банк
`materials`, одна таблица вопросов, одна история попыток. Изменения подхватываются
обновлением (веб опрашивает сервер каждые 25 с, Android — при старте и возврате
в приложение, iOS — pull-to-refresh).

**ИИ.** Модель работает в облаке (OpenAI-совместимый API), локальной модели нет.
По умолчанию — официальный API DeepSeek; админ выбирает модель в админке, backend
передаёт её в ai-agent, а промпты и схему проверки ai-agent берёт из своего кода.
Ключ доступа задаётся в `.env` (`LLM_API_KEY`) и в приложения не попадает; ключ,
сохранённый в админке, перекрывает значение из окружения. Модели хранятся в БД.

## Структура

| Каталог | Что это |
|---|---|
| `backend/` | Laravel 12: `/api` для веба, `/api/mobile` для приложений, Sanctum, роли, экзаменационное ядро, статистика |
| `frontend/` | Nuxt 3: вход/регистрация, экзамен с прогрессом и пропусками, попытки, админка и панель преподавателя, статистика, голосовой ввод |
| `ai-agent/` | Python-сервис: нарезка материалов, генерация вопросов и проверка ответов через облачную модель (OpenAI-совместимый API) |
| `ai-agent/legacy-standalone/` | архив первой автономной итерации ИИ-части (не используется) |
| `mobile-android/app-vt/` | Android-приложение кафедры ВТ (Kotlin, Compose, Room, Hilt) |
| `mobile-android/app-ritg/` | Android-приложение РИТГ (аттестация сотрудников) |
| `ios/` | iOS: два таргета (ВТ и РИТГ), SwiftUI + SwiftData |
| `docs/` | архитектура, контракт экзамена, схема БД, развёртывание, релиз |
| `tools/` | вспомогательные скрипты (генерация иконок) |
| `compose.yaml`, `compose.prod.yaml` | запуск всего стека |

## Быстрый старт

```bash
cp .env.example .env
# в .env задайте POSTGRES_PASSWORD, AI_AGENT_TOKEN и LLM_API_KEY
# (первые два: openssl rand -hex 24; LLM_API_KEY — ключ DeepSeek:
#  platform.deepseek.com → API keys, строка sk-...)
docker compose up --build
```

- веб РИТГ: <http://localhost:3000>, веб кафедры ВТ: <http://localhost:3001>
- API: <http://localhost:8000/api/health>
- почта (mailpit): <http://localhost:8026> — письма с кодами подтверждения
- воркер очереди (`worker`) — фоновая генерация вопросов: её можно запустить
  и закрыть экран/приложение, задача продолжится на сервере
- PostgreSQL: `localhost:5433` (наружу не публикуется)

При первом старте backend применяет миграции, создаёт администратора
`admin@ulstu.ru` и **печатает его пароль в логах** (`docker compose logs backend`)
— задать свой можно через `MOBILE_FIRST_ADMIN_PASSWORD`. `APP_KEY` генерируется
один раз и сохраняется в томе, поэтому сессии не теряются при рестартах.

Без Docker (PHP 8.4 + SQLite, Node 20+):

```powershell
cd backend; copy .env.example .env; php artisan key:generate; php artisan migrate:fresh --seed; php artisan serve
cd frontend; npm ci; $env:NUXT_PUBLIC_API_BASE='http://127.0.0.1:8000'; $env:NUXT_PUBLIC_BRAND='ritg'; npm run dev
```

Для второго бренда запустите Nuxt ещё раз с `NUXT_PUBLIC_BRAND='vt'` и
`--port 3001`: один процесс обслуживает один бренд.

## Клиенты

### Веб

Один деплой — один бренд: `NUXT_PUBLIC_BRAND=ritg` (сотрудники) или `vt`
(студенты). Бренд задаёт подписи, оформление и терминологию и в интерфейсе не
переключается. В `compose.yaml` из одного образа поднимаются два независимых
сервиса — `frontend-ritg` (порт 3000) и `frontend-vt` (порт 3001).

### Android

```powershell
cd mobile-android/app-vt            # или app-ritg
.\gradlew.bat :app:assembleDebug -PAPI_BASE_URL=http://10.0.2.2:8000
```

`10.0.2.2` — хост-машина для эмулятора. Для устройства: `adb reverse tcp:8000
tcp:8000` и `-PAPI_BASE_URL=http://127.0.0.1:8000`. Релиз — только HTTPS,
подпись настраивается через `keystore.properties` (см. `docs/release-guide.md`).

### iOS

```bash
docker compose up --build
open ios/AssessmentApp.xcodeproj   # macOS + Xcode
# схема AssessmentApp_VT или AssessmentApp_RITG → Run
```

Debug ходит на `http://127.0.0.1:8000`, Release — на прод-домен бренда
(`API_BASE_URL`). Подробности — [`ios/README.md`](ios/README.md).

## Проверки

```bash
cd backend && php artisan test                     # 102 теста, 597 проверок
cd frontend && npm run build                       # один образ на оба бренда
cd mobile-android/app-vt && ./gradlew :app:testDebugUnitTest      # 48 тестов
cd mobile-android/app-ritg && ./gradlew :app:testDebugUnitTest    # 22 теста
```

`ExamFlowTest` проверяет билет из N вопросов, пропуск и возврат, завершение,
окно доступа, лимит попыток и серверный пересчёт; `MobileIntegrationTest` —
связку «Android/iOS ↔ веб»: созданное на телефоне видно в вебе и наоборот,
материалы, вопросы, статистика, удаление аккаунта.

## Документация

- [`docs/architecture.md`](docs/architecture.md) — как связаны клиенты, где источник истины.
- [`docs/exam-flow.md`](docs/exam-flow.md) — контракт экзамена (вопросы, пропуски, сроки, оценка, API).
- [`docs/mobile-web-integration.md`](docs/mobile-web-integration.md) — мобильный API, кэш, роли.
- [`docs/database-schema.md`](docs/database-schema.md) — каноническая схема БД.
- [`docs/deployment-timeweb.md`](docs/deployment-timeweb.md) — развёртывание на сервере.
- [docs/quickstart.md](docs/quickstart.md) — как поднять Docker на новом ноутбуке и собрать APK.
- [`docs/release-guide.md`](docs/release-guide.md) — подпись, сборка, чек-лист магазинов.
- [`docs/repository-branches.md`](docs/repository-branches.md) — как собрана единая ветка.
- [`frontend/README.md`](frontend/README.md), [`ios/README.md`](ios/README.md), [`backend/README.md`](backend/README.md).

## Что осталось за рамками кода

Юридические документы (политика конфиденциальности, согласия, 152-ФЗ),
заполнение карточек магазинов (Data safety, App Privacy, возрастной рейтинг,
скриншоты), публикация в RuStore/App Store/Google Play и прогон «в бою» —
отдельный этап. Технически приложения к этому готовы: подпись, иконки,
privacy manifest, удаление аккаунта и запрос микрофона на месте.
