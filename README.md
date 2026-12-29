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
iOS ВТ/РИТГ ┘                                        └── ai-agent ──► API DeepSeek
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

**Ошибки.** Пользователь видит только понятные сообщения на русском (без
`GET http...` и английских текстов Laravel). Технические детали — HTTP-статус,
машинный код, метод и путь запроса — пишутся в лог для отладки: backend —
`docker compose logs backend` (Laravel пишет в stderr; при запуске без Docker —
`storage/logs/laravel.log`), веб — консоль браузера (`[API]`), Android —
logcat с тегом `AiPlatError`, iOS — unified log (`aiplat`).

**Роли.**
- *Пользователь/студент* — ФИО, направление, вход по коду из письма, свои
  попытки, статистика, удаление аккаунта.
- *Админ* — всё: пользователи, предметы, материалы, вопросы, дедлайн и время,
  результаты и статистика.
- *Преподаватель/сотрудник* — то же, кроме создания/удаления предметов,
  пользователей и смены ролей.

**Данные.** Материал, загруженный в любом клиенте, виден во всех: один банк
`materials`, одна таблица вопросов, одна история попыток. Изменения подхватываются
обновлением (веб опрашивает сервер каждые 25 с, Android — при старте и возврате
в приложение, iOS — pull-to-refresh).

**ИИ.** Модель работает в облаке (OpenAI-совместимый API), локальной модели нет.
По умолчанию — официальный API DeepSeek; модель задаётся на сервере, в интерфейсе
она не выбирается. Backend передаёт модель в ai-agent, а промпты и схему проверки
ai-agent берёт из своего кода. Ключ доступа задаётся только в `.env` (`LLM_API_KEY`):
в интерфейсе админки и в приложениях он не вводится.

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

При первом старте backend применяет миграции и создаёт двух администраторов:
`admin@ritg.ru` (РИТГ) и `admin@ulstu.ru` (ВТ). Пароль у обоих по умолчанию —
**`Admin12345`**, его нужно сменить после первого входа. Переопределить
адреса и пароли можно через `RITG_ADMIN_EMAIL`/`RITG_ADMIN_PASSWORD` и
`MOBILE_FIRST_ADMIN_EMAIL`/`MOBILE_FIRST_ADMIN_PASSWORD`. `APP_KEY` генерируется
один раз и сохраняется в томе, поэтому сессии не теряются при рестартах.

### Реальная почта вместо mailpit

По умолчанию письма с кодами складываются в mailpit. Чтобы они уходили на настоящую почту, нужен SMTP-доступ провайдера (обычно логин — полный адрес почты, пароль — пароль приложения).

В `.env` раскомментируйте и заполните блок почты:

```env
MAIL_MAILER=smtp
MAIL_HOST=smtp.yandex.ru
MAIL_PORT=465
MAIL_USERNAME=robot@your-domain.ru
MAIL_PASSWORD=<пароль приложения>
MAIL_SCHEME=smtps
MAIL_FROM_ADDRESS=robot@your-domain.ru
MAIL_FROM_NAME=AI Assessment Platform
```

Перезапустите backend и worker: `docker compose up -d --force-recreate backend worker`. Контейнер `mailpit` при этом больше не нужен, его можно остановить (`docker compose stop mailpit`).

Проверка: `docker compose exec backend php artisan mail:test you@example.ru`. Письмо должно прийти на указанный адрес; затем можно проверить регистрацию на сайте. Если команда пишет ошибку SMTP, смотрите текст ошибки в выводе и `docker compose logs backend`.

Примеры провайдеров:

- Яндекс 360: `smtp.yandex.ru`, порт 465, `MAIL_SCHEME=smtps`, логин — адрес целиком, пароль — пароль приложения из Яндекс ID (Безопасность → Пароли приложений), двухфакторная аутентификация должна быть включена.
- Mail.ru: `smtp.mail.ru`, порт 465, пароль приложения.
- Gmail: `smtp.gmail.com`, порт 465, пароль приложения (нужна двухфакторная аутентификация).
- Корпоративная или университетская почта: запросите у администратора SMTP-сервер, порт, логин и пароль; часто требуется, чтобы исходящий адрес был в разрешённых.

Адрес в `MAIL_FROM_ADDRESS` должен совпадать с разрешённым адресом отправителя у провайдера, иначе письма будут отклоняться. Для домена желательно настроить SPF/DKIM, иначе письма могут попасть в спам.

Без Docker (PHP 8.4 + SQLite, Node 20+):

```powershell
cd backend; copy .env.example .env; php artisan key:generate; php artisan migrate:fresh --seed; php artisan serve
cd frontend; npm ci; $env:NUXT_PUBLIC_API_BASE='http://127.0.0.1:8000'; $env:NUXT_PUBLIC_BRAND='ritg'; npm run dev
```

Для второго бренда запустите Nuxt ещё раз с `NUXT_PUBLIC_BRAND='vt'` и
`--port 3001`: один процесс обслуживает один бренд.

## Развёртывание на сервере

Весь стек поднимается на одном Linux-сервере через `docker compose`: PostgreSQL,
backend, воркер очереди, ai-agent, два веб-фронтенда (РИТГ и ВТ) и Caddy с
автоматическим HTTPS. Наружу открываются только порты 80 и 443; PostgreSQL,
backend, фронтенды и ai-agent слушают `127.0.0.1`/внутреннюю Docker-сеть.
Подробный пошаговый вариант с примером на Timeweb Cloud —
[`docs/deployment-timeweb.md`](docs/deployment-timeweb.md).

### Что нужно до начала

- сервер с Linux (например, Ubuntu 24.04), 4–8 vCPU, 8–16 ГБ RAM, 160 ГБ диска;
- Docker Engine и плагин `docker compose` (проверка: `docker compose version`);
- два домена (например `ritg.example.ru` и `vt.example.ru`) с A-записями на
  IP сервера — Caddy получит на них сертификаты Let's Encrypt. Сценарий из
  `compose.prod.yaml` рассчитан именно на два домена;
- исходящий HTTPS на `api.deepseek.com:443` — официальный API DeepSeek;
- ключ DeepSeek: `platform.deepseek.com` → **API keys** → строка `sk-...`;
  пополнить баланс там можно зарубежной картой или через Alipay/WeChat;
- SMTP-доступ для писем с кодами подтверждения (например, Яндекс 360:
  `smtp.yandex.ru`, порт 465, SSL, пароль приложения). Без почты регистрация и
  подтверждение адресов не работают.

### Шаги

1. **DNS.** Добавьте две A-записи на IP сервера и дождитесь обновления:
   `nslookup ritg.example.ru`.

2. **Docker и unzip.** Установите Docker Engine и `docker compose` по официальной
   инструкции <https://docs.docker.com/engine/install/ubuntu/>; архив распаковывается
   через `apt install -y unzip`.

3. **Код.** Проект передаётся архивом `aiplat-docker.zip` (в нём весь код,
   `compose.yaml`, `compose.prod.yaml`, Dockerfile и `docs/`) или доступом к
   git-репозиторию:
   ```bash
   sudo mkdir -p /opt/aiplat && cd /opt/aiplat
   sudo unzip ~/aiplat-docker.zip           # вариант с архивом
   # или, если есть доступ к репозиторию: sudo git clone -b main <адрес> .
   ```
   В архиве нет `.env` и секретов — они создаются на сервере на следующем шаге.

4. **`.env`.**
   ```bash
   cp .env.example .env
   nano .env
   ```
   Обязательно заполните:

   | Переменная | Значение |
   |---|---|
   | `RITG_DOMAIN`, `VT_DOMAIN` | домены брендов **без** `https://` |
   | `ACME_EMAIL` | e-mail для Let's Encrypt |
   | `APP_ENV=production`, `APP_DEBUG=false` | как в шаблоне |
   | `APP_URL`, `FRONTEND_URL` | `https://<домен РИТГ>` |
   | `CORS_ALLOWED_ORIGINS` | `https://<домен РИТГ>,https://<домен ВТ>` |
   | `SANCTUM_STATEFUL_DOMAINS` | `<домен РИТГ>,<домен ВТ>` (без `https://`) |
   | `POSTGRES_PASSWORD` | `openssl rand -hex 24` |
   | `AI_AGENT_TOKEN` | `openssl rand -hex 24` |
   | `LLM_API_KEY` | ключ DeepSeek `sk-...` (задаётся только здесь) |
   | `LLM_API_URL`, `LLM_MODEL` | уже стоят `https://api.deepseek.com` и `deepseek-flash` |
   | `MAIL_*` | реальный SMTP: хост, порт, логин, пароль, encryption |
   | `MOBILE_DEBUG_CODES=false` | в production коды не должны возвращаться в API |
   | `RITG_ADMIN_EMAIL`, `RITG_ADMIN_PASSWORD` | администратор РИТГ; по умолчанию `admin@ritg.ru` / `Admin12345` |
   | `MOBILE_FIRST_ADMIN_EMAIL`, `MOBILE_FIRST_ADMIN_PASSWORD` | администратор ВТ; по умолчанию `admin@ulstu.ru` / `Admin12345` |

   `APP_KEY` можно не заполнять: при `APP_ENV=production` контейнер создаст
   его один раз и сохранит в томе `backend_storage` — сессии не потеряются при
   рестартах.

5. **Файрвол.** Откройте только 22, 80 и 443 (`ufw allow 22/tcp && ufw allow
   80/tcp && ufw allow 443/tcp && ufw enable`). Порты 3000/3001/8000/5433/8026
   не публикуйте.

6. **Запуск.** Первая сборка занимает 5–15 минут:
   ```bash
   docker compose -f compose.yaml -f compose.prod.yaml up -d --build
   ```
   Контейнер `backend` при старте применит миграции и создаст двух
   администраторов: `admin@ritg.ru` (РИТГ) и `admin@ulstu.ru` (ВТ). Пароль по
   умолчанию у обоих — `Admin12345`; смените его после первого входа.
   Существующие учётные записи сид не перезаписывает.

7. **Проверка.**
   ```bash
   docker compose -f compose.yaml -f compose.prod.yaml ps
   curl https://ritg.example.ru/api/health
   ```
   Ожидаемый ответ `/api/health`: `{"status":"ok","service":"ai-assessment-platform"}`.
   Затем откройте `https://ritg.example.ru` и `https://vt.example.ru`. Вход:
   `admin@ritg.ru` / `admin@ulstu.ru`, пароль `Admin12345`. База общая, поэтому
   оба администратора технически могут войти на любой бренд. Смените пароли
   после первого входа.

8. **Проверка ИИ.**
   ```bash
   docker compose -f compose.yaml -f compose.prod.yaml logs ai-agent
   docker compose -f compose.yaml -f compose.prod.yaml exec ai-agent \
     python -c "import urllib.request; print(urllib.request.urlopen('http://127.0.0.1:8100/health').read().decode())"
   ```
   В `/health` должно быть `"configured": true` и `"provider": "api.deepseek.com"`.
   После этого создайте тестовый вопрос в админке. Ошибки «не задан ключ
   облачной модели» или 503 означают, что `LLM_API_KEY` не задан/неверен или
   контейнер не перезапущен (`docker compose ... up -d ai-agent`). Проверить
   ключ без сервера можно так: `LLM_API_KEY=sk-... python tools/check_cloud_ai.py`.

9. **Клиенты к серверу.** APK для телефонов собирайте с адресом своего домена:
   ```bash
   cd mobile-android/app-vt
   ./gradlew :app:assembleRelease -PAPI_BASE_URL=https://<домен бренда>
   ```
   Android release работает только по HTTPS; подпись — по
   [`docs/release-guide.md`](docs/release-guide.md), для iOS адрес задаётся
   через `API_BASE_URL` (см. [`ios/README.md`](ios/README.md)). Приложения из
   магазинов должны указывать на тот же домен.

10. **Обновление и обслуживание.**
    ```bash
    git pull
    docker compose -f compose.yaml -f compose.prod.yaml up -d --build

    # бэкап базы
    docker compose -f compose.yaml -f compose.prod.yaml exec -T db \
      pg_dump -U assessment assessment > /root/aiplat-$(date +%F).sql
    ```
    Логи: `docker compose -f compose.yaml -f compose.prod.yaml logs --tail=200 backend`.
    Если сервер во внутренней сети без доменов, HTTPS через Caddy не заработает:
    понадобится отдельная схема (свой сертификат или HTTP, адреса API и cookie —
    `SESSION_SECURE_COOKIE=false`). Стандартный сценарий из `compose.prod.yaml`
    рассчитан на два домена с публичным DNS.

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
cd backend && php artisan test
cd frontend && npm run build                       # один образ на оба бренда
cd mobile-android/app-vt && ./gradlew :app:testDebugUnitTest
cd mobile-android/app-ritg && ./gradlew :app:testDebugUnitTest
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
- [`docs/deployment-timeweb.md`](docs/deployment-timeweb.md) — подробное развёртывание на сервере (пример на Timeweb Cloud).
- [docs/quickstart.md](docs/quickstart.md) — как поднять Docker на новом ноутбуке и собрать APK.
- [`docs/review-docker.md`](docs/review-docker.md) — запуск готовых образов без сборки (`compose.review.yaml`) — для проверки без исходников.
- [`docs/release-guide.md`](docs/release-guide.md) — подпись, сборка, чек-лист магазинов.
- [`docs/repository-branches.md`](docs/repository-branches.md) — как собрана единая ветка.
- [`frontend/README.md`](frontend/README.md), [`ios/README.md`](ios/README.md), [`backend/README.md`](backend/README.md).

## Что осталось за рамками кода

Юридические документы (политика конфиденциальности, согласия, 152-ФЗ),
заполнение карточек магазинов (Data safety, App Privacy, возрастной рейтинг,
скриншоты), публикация в RuStore/App Store/Google Play и прогон «в бою» —
отдельный этап. Технически приложения к этому готовы: подпись, иконки,
privacy manifest, удаление аккаунта и запрос микрофона на месте.
