# ai-assessment-platform

Платформа для зачётов и аттестации. Один Laravel-бэкенд, одна PostgreSQL и несколько клиентов: веб-кабинет, два Android-приложения (кафедра ВТ и РИТГ) и iOS с двумя брендами. Сервер решает, какие вопросы выдать, сколько времени дать на попытку и как считать баллы. Клиенты только показывают интерфейс и отправляют ответы.

Стек: Laravel 12 + Sanctum, Nuxt 3, PostgreSQL 16, Python/FastAPI для ai-agent, Kotlin/Compose для Android, SwiftUI для iOS. Модель работает в облаке через официальный API DeepSeek, локальной модели нет.

## Что нужно для запуска

- Docker Engine или Docker Desktop с плагином compose. Проверить можно так:

```bash
docker compose version
```

- Свободные порты 3000, 3001, 8000, 8026 и 5433.
- Ключ DeepSeek, если хочешь, чтобы работала генерация вопросов и проверка ответов. Без ключа остальное приложение запускается и работает.

## Запуск через Docker

Сначала скопируй шаблон окружения:

```bash
cp .env.example .env
```

На Windows в PowerShell:

```powershell
Copy-Item .env.example .env
```

Открой `.env` и заполни обязательные значения:

- `POSTGRES_PASSWORD` — пароль базы. Сгенерировать: `openssl rand -hex 24`.
- `AI_AGENT_TOKEN` — внутренний токен между backend и ai-agent. Тоже можно сгенерировать через `openssl rand -hex 24`.
- `LLM_API_KEY` — ключ DeepSeek вида `sk-...`. Если оставить пустым, приложение запустится, но генерация и проверка через ИИ работать не будут.

Остальные переменные уже имеют значения по умолчанию. Для локального запуска их можно не трогать.

Подними стек:

```bash
docker compose up --build -d
```

Первая сборка занимает примерно 5–15 минут: собираются backend, frontend и ai-agent, ставятся зависимости. Посмотреть, что происходит:

```bash
docker compose logs -f backend
```

Дождись, пока контейнеры станут healthy:

```bash
docker compose ps
```

После запуска открываются:

- веб РИТГ: http://localhost:3000
- веб кафедры ВТ: http://localhost:3001
- API: http://localhost:8000/api/health
- Mailpit с письмами: http://localhost:8026
- PostgreSQL: localhost:5433

Поднимается семь контейнеров: `db`, `backend`, `worker`, `frontend-ritg`, `frontend-vt`, `ai-agent` и `mailpit`. `worker` нужен для фоновой генерации вопросов: задачу можно запустить, закрыть браузер или приложение, а она продолжит выполняться на сервере.

При первом старте backend применяет миграции и создаёт двух администраторов:

- `admin@ritg.ru` / `Admin12345`
- `admin@ulstu.ru` / `Admin12345`

Пароль у обоих стандартный, после первого входа его лучше сменить. Почта и пароль задаются в `.env` переменными `RITG_ADMIN_EMAIL`, `RITG_ADMIN_PASSWORD`, `MOBILE_FIRST_ADMIN_EMAIL`, `MOBILE_FIRST_ADMIN_PASSWORD`. Сид выполняется при каждом старте backend, но новых админов создаёт только если таких адресов ещё нет. Если поменять пароль в `.env` после первого запуска, у существующего админа он не изменится — нужно менять в базе или пересоздавать её.

Остановить стек:

```bash
docker compose down
```

Остановить и удалить базу вместе с данными:

```bash
docker compose down -v
```

Второе делать только если действительно нужна чистая база: при следующем старте всё создастся заново, включая администраторов.

## Почта

Для локальной разработки письма никуда не уходят. Их складывает Mailpit, поэтому коды подтверждения смотри на http://localhost:8026. Это удобно и не требует SMTP.

Если нужна настоящая отправка, заполни в `.env` блок `MAIL_*`. Для Яндекс 360 это выглядит так:

```env
MAIL_HOST=smtp.yandex.ru
MAIL_PORT=465
MAIL_USERNAME=robot@your-domain.ru
MAIL_PASSWORD=<пароль приложения>
MAIL_SCHEME=smtps
MAIL_FROM_ADDRESS=robot@your-domain.ru
MAIL_FROM_NAME=AI Assessment Platform
```

Пароль нужен именно от приложения, а не от почтового ящика. После изменения перезапусти backend и worker:

```bash
docker compose up -d --force-recreate backend worker
```

Проверить отправку можно командой:

```bash
docker compose exec backend php artisan mail:test you@example.ru
```

Если письмо не пришло, сначала смотри вывод команды и `docker compose logs backend`, потом папку «Спам». Для своего домена лучше настроить SPF и DKIM, иначе письма часто попадают в спам.

## ИИ

Ключ DeepSeek задаётся только в `.env`:

```env
LLM_API_URL=https://api.deepseek.com
LLM_API_KEY=sk-...
LLM_MODEL=deepseek-flash
```

В интерфейсе ключ не вводится и в клиенты не передаётся. После изменения ключа перезапусти ai-agent и backend:

```bash
docker compose up -d --force-recreate ai-agent backend worker
```

Проверка ai-agent:

```bash
docker compose exec ai-agent python -c "import urllib.request; print(urllib.request.urlopen('http://127.0.0.1:8100/health').read().decode())"
```

В ответе должно быть `"configured": true`. Если `false`, ключ не подхватился или контейнер не перезапустился.

## Развёртывание на сервере

Для production нужен Linux-сервер с Docker, два домена и открытые порты 80 и 443. Caddy сам получит HTTPS-сертификаты, остальные сервисы наружу не публикуются.

Минимальный порядок такой:

1. Направь A-записи обоих доменов на IP сервера.
2. Скопируй проект на сервер и создай `.env` из `.env.example`.
3. Заполни в `.env`:
   - `RITG_DOMAIN`, `VT_DOMAIN` — домены без `https://`;
   - `ACME_EMAIL` — почта для Let's Encrypt;
   - `APP_URL`, `FRONTEND_URL` — `https://` и домен РИТГ;
   - `CORS_ALLOWED_ORIGINS` — оба домена через запятую;
   - `SANCTUM_STATEFUL_DOMAINS` — оба домена без `https://`;
   - `POSTGRES_PASSWORD`, `AI_AGENT_TOKEN`, `LLM_API_KEY`;
   - `MAIL_*` — реальный SMTP;
   - `MOBILE_DEBUG_CODES=false`.
4. Открой только 22, 80 и 443. Порты 3000, 3001, 8000, 5433 и 8026 наружу не выставляй.
5. Запусти:

```bash
docker compose -f compose.yaml -f compose.prod.yaml up -d --build
```

Проверка:

```bash
docker compose -f compose.yaml -f compose.prod.yaml ps
curl https://<домен-ритг>/api/health
```

Ожидаемый ответ: `{"status":"ok","service":"ai-assessment-platform"}`.

Подробная инструкция с примером на Timeweb Cloud, обновлением и бэкапами лежит в [docs/deployment-timeweb.md](docs/deployment-timeweb.md).

## Запуск без Docker

Если нужно править код и не хочется каждый раз собирать контейнеры, можно поднять backend и frontend отдельно. Нужны PHP 8.4, Composer, Node 20+ и SQLite.

```powershell
cd backend
Copy-Item .env.example .env
php artisan key:generate
php artisan migrate:fresh --seed
php artisan serve
```

Второй терминал:

```powershell
cd frontend
npm ci
$env:NUXT_PUBLIC_API_BASE='http://127.0.0.1:8000'
$env:NUXT_PUBLIC_BRAND='ritg'
npm run dev
```

Для бренда ВТ запусти Nuxt ещё раз с `NUXT_PUBLIC_BRAND='vt'` на порту 3001. Один процесс обслуживает один бренд, в интерфейсе бренд не переключается.

## Структура проекта

- `backend/` — Laravel: API для веба и мобильных клиентов, роли, экзаменационная логика, статистика.
- `frontend/` — Nuxt: вход, регистрация, экзамен, попытки, админка и панель преподавателя.
- `ai-agent/` — Python-сервис: нарезка материалов, генерация вопросов, проверка ответов через облачную модель.
- `mobile-android/app-vt/` — Android-приложение кафедры ВТ.
- `mobile-android/app-ritg/` — Android-приложение РИТГ.
- `ios/` — iOS-приложение с двумя таргетами.
- `docs/` — архитектура, контракт экзамена, схема базы, развёртывание, релиз.
- `compose.yaml`, `compose.prod.yaml` — локальный и production-запуск.

## Роли

- Студент видит свои предметы, попытки и статистику. Регистрируется сам по коду из письма.
- Преподаватель или сотрудник может создавать вопросы и материалы внутри предмета, редактировать предмет, смотреть результаты.
- Администратор может всё: пользователи, роли, предметы, тесты, вопросы, материалы, результаты.

## Документация

- [docs/architecture.md](docs/architecture.md) — как устроены клиенты и backend.
- [docs/exam-flow.md](docs/exam-flow.md) — контракт экзамена.
- [docs/mobile-web-integration.md](docs/mobile-web-integration.md) — мобильный API и синхронизация.
- [docs/database-schema.md](docs/database-schema.md) — схема базы.
- [docs/deployment-timeweb.md](docs/deployment-timeweb.md) — развёртывание на сервере.
- [docs/quickstart.md](docs/quickstart.md) — быстрый запуск на новом компьютере.
- [docs/review-docker.md](docs/review-docker.md) — запуск готовых образов без сборки.
- [docs/release-guide.md](docs/release-guide.md) — подпись и сборка мобильных приложений.
