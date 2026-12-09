# ai-assessment-platform

Платформа оценки знаний для кафедры ВТ УлГТУ: веб-версия (Nuxt + Laravel),
Android-приложение и общий API с PostgreSQL.

## Структура

| Каталог | Что это |
|---|---|
| `frontend/` | Nuxt 3: вход, попытки, админка (предметы, пользователи, вопросы, материалы, ИИ) |
| `backend/` | Laravel 12: веб-API, мобильный API `/api/mobile`, Sanctum |
| `ai-agent/` | Python-сервис: нарезка материалов, генерация вопросов, проверка ответов через Ollama |
| `mobile-android/app-vt/` | Android-приложение кафедры ВТ (Jetpack Compose, Room, Hilt) |
| `docs/` | каноническая схема БД и описание интеграции |
| `compose.yaml` | PostgreSQL + backend + frontend + ai-agent одной командой |

## Быстрый старт

```bash
cp .env.example .env
docker compose up --build
```

Веб: <http://localhost:3000> · API: <http://localhost:8000/api/health>

Первый администратор: `admin@ulstu.ru` / `Vt#Admin2026` — смените пароль.

Подробности — в [docs/mobile-web-integration.md](docs/mobile-web-integration.md), инструкция по серверу — в [docs/deployment-timeweb.md](docs/deployment-timeweb.md).

## Android

Адрес API задаётся при сборке, а не хранится в исходниках:

```powershell
cd mobile-android/app-vt
.\gradlew.bat :app:assembleDebug -PAPI_BASE_URL=http://10.0.2.2:8000
```

Для физического устройства: `adb reverse tcp:8000 tcp:8000` и
`-PAPI_BASE_URL=http://127.0.0.1:8000`.

## Тесты

```bash
cd backend && php artisan test
cd frontend && npm run build
cd mobile-android/app-vt && .\gradlew.bat :app:testDebugUnitTest
```
## Тесты+

Тесты Laravel запускаются в отдельном контейнере с SQLite в памяти. Не запускайте
их через `docker compose exec backend`: основной backend подключён к PostgreSQL.

Собрать тестовый образ:

```powershell
docker compose -f compose.yaml -f compose.test.yaml build test
