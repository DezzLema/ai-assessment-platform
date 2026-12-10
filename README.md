# ai-assessment-platform

Платформа оценки знаний (кафедра ВТ УлГТУ и РИТГ): **один backend, одна база
данных, три платформы** — веб, Android и iOS. Изменение, сделанное в одном
клиенте, сохраняется на сервере и появляется во всех остальных.

```
web (Nuxt) ─┐
Android VT ─┼──► Laravel 12 /api (+ /api/mobile) ──► PostgreSQL
Android РИТГ┤                                        ▲
iOS VT/РИТГ ┘                                        └── ai-agent ──► Ollama
```

## Структура

| Каталог | Что это |
|---|---|
| `backend/` | Laravel 12: веб-API, мобильный API `/api/mobile`, Sanctum, роли, вызовы ИИ |
| `frontend/` | Nuxt 3: вход/регистрация, предметы, попытки, админка (пользователи, предметы, вопросы, материалы, ИИ) |
| `ai-agent/` | Python-сервис: нарезка материалов, генерация вопросов, проверка ответов через Ollama |
| `ai-agent/legacy-standalone/` | архив первой (автономной) итерации ИИ-части — в работе не участвует |
| `mobile-android/app-vt/` | Android-приложение кафедры ВТ (Kotlin, Compose, Room, Hilt) |
| `mobile-android/app-ritg/` | Android-приложение РИТГ (аттестация сотрудников) |
| `ios/` | iOS-приложение: два таргета (ВТ и РИТГ) из одной кодовой базы (SwiftUI, SwiftData) |
| `docs/` | архитектура, каноническая схема БД, контракт API, развёртывание |
| `compose.yaml` | PostgreSQL + backend + frontend + ai-agent одной командой |

Все клиенты работают с **одним** экземпляром backend и одной БД; сервер —
единственный источник истины, а Room/SwiftData на устройствах — кэш для
быстрого старта и офлайна. Подробно: [`docs/architecture.md`](docs/architecture.md).

## Быстрый старт (веб + API + ИИ)

```bash
cp .env.example .env          # задайте POSTGRES_PASSWORD, APP_KEY, AI_AGENT_TOKEN
docker compose up --build
```

- веб: <http://localhost:3000>
- API: <http://localhost:8000/api/health>
- PostgreSQL: `localhost:5433` (наружу не публикуется)
- mailpit (письма, профиль `dev`): `docker compose --profile dev up` → <http://localhost:8026>

Backend при старте сам применяет миграции и создаёт первого администратора:
`admin@ulstu.ru` / `Vt#Admin2026` (`MOBILE_FIRST_ADMIN_EMAIL` /
`MOBILE_FIRST_ADMIN_PASSWORD`) — смените пароль после первого входа.

Для локальной разработки без Docker (PHP 8.4 + SQLite, Node 20+):

```powershell
cd backend; copy .env.example .env; php artisan key:generate; php artisan migrate:fresh --seed; php artisan serve
cd frontend; npm ci; $env:NUXT_PUBLIC_API_BASE='http://127.0.0.1:8000'; npm run dev
```

## Android (два приложения)

Адрес API не хранится в исходниках — он задаётся при сборке
(`-PAPI_BASE_URL=...` или переменная окружения `API_BASE_URL`):

```powershell
# кафедра ВТ
cd mobile-android/app-vt
.\gradlew.bat :app:assembleDebug -PAPI_BASE_URL=http://10.0.2.2:8000

# РИТГ
cd mobile-android/app-ritg
.\gradlew.bat :app:assembleDebug -PAPI_BASE_URL=http://10.0.2.2:8000
```

`10.0.2.2` — это хост-машина для эмулятора. Для физического устройства:
`adb reverse tcp:8000 tcp:8000` и `-PAPI_BASE_URL=http://127.0.0.1:8000`.
HTTP разрешён только для `10.0.2.2`/`127.0.0.1`/`localhost`; релиз — только HTTPS.

Оба приложения работают с одним `/api/mobile`: логин/регистрация по коду,
`bootstrap` (направления, предметы, вопросы, профиль, настройки ИИ), админские
CRUD-операции, загрузка/скачивание материалов и отправка завершённых попыток.
Неотправленные попытки доезжают при следующем запуске.

## iOS

Клиент для iPhone (SwiftUI) лежит в `ios/` и работает с тем же `/api/mobile`.
Один код — два бренда, две схемы: `AssessmentApp_VT` («Кафедра ВТ») и
`AssessmentApp_RITG` («РИТГ»). Адрес API — build-настройка `API_BASE_URL`
(Debug — `http://127.0.0.1:8000`, Release — прод-домен бренда), её можно
переопределить в рантайме ключом `override_api_base_url` в `UserDefaults`.

```bash
docker compose up --build          # backend :8000
# macOS: open ios/AssessmentApp.xcodeproj → выбрать схему → Run (⌘R)
```

Структура, настройка адреса API и известные пробелы — в [`ios/README.md`](ios/README.md).

## Что синхронизируется и как

| Действие | Где видно | Как быстро |
|---|---|---|
| Пользователь, предмет, вопрос, материал, промпт, модель ИИ | веб-админка, оба Android-приложения, iOS | сразу у автора; у остальных — при обновлении (веб опрашивает сервер каждые 25 с при активной вкладке, Android обновляется при запуске и возврате в приложение, iOS — pull-to-refresh) |
| Завершённая попытка | веб «Все попытки» (процент, оценка, ответы, лог диалога), админка Android/iOS | сразу после отправки; при офлайне — при следующем запуске |
| Профиль (ФИО, направление) | все клиенты | после обновления данных |

Правила: пишет только сервер; локальная копия обновляется из
`/api/mobile/bootstrap`; админское действие без ответа сервера локально не
применяется, чтобы клиенты не разъехались; повторная отправка попытки
идемпотентна по UUID.

## Тесты

```bash
cd backend && php artisan test                       # 66 тестов, включая сквозную связку клиентов
cd frontend && npm run build
cd mobile-android/app-vt && ./gradlew :app:testDebugUnitTest
cd mobile-android/app-ritg && ./gradlew :app:testDebugUnitTest
```

`MobileIntegrationTest` проверяет требование «изменение в одном месте видно
везде»: пользователь/предмет/вопрос, созданные мобильным API, читаются
веб-эндпоинтами; попытка с диалогом видна администратору; повторная отправка не
дублирует данные; материал, загруженный в вебе, виден мобильным клиентам;
студент получает вопросы и материалы опубликованного предмета; справочник
направлений доступен до входа.

## Документация

- [`docs/architecture.md`](docs/architecture.md) — как связаны клиенты, где источник истины, запуск.
- [`docs/mobile-web-integration.md`](docs/mobile-web-integration.md) — контракт `/api/mobile`, что кэшируется, ограничения.
- [`docs/database-schema.md`](docs/database-schema.md) — каноническая схема БД.
- [`docs/deployment-timeweb.md`](docs/deployment-timeweb.md) — развёртывание на сервере (Docker, Caddy, HTTPS).
- [`docs/repository-branches.md`](docs/repository-branches.md) — как собрана единая ветка из прежних веток.
- [`frontend/README.md`](frontend/README.md), [`ios/README.md`](ios/README.md) — по клиентам.
