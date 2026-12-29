# Развёртывание на Timeweb Cloud

Инструкция для одного сервера: два Nuxt-фронтенда (РИТГ и ВТ) + Laravel + PostgreSQL + ai-agent + Caddy (HTTPS).
ИИ работает в облаке: локальная модель и GPU не нужны.
Всё поднимается через Docker Compose.

## 0. Что купить в Timeweb

На странице <https://timeweb.cloud/my/servers>:

1. Нажмите **«Создать сервер»**.
2. Тип — **«Облачный сервер»** (VPS).
3. Локация — Москва или Санкт-Петербург.
4. ОС — **Ubuntu 24.04 LTS x64**.
5. Конфигурация:
   - два frontend + backend + PostgreSQL + ai-agent: **4–8 vCPU, 8–16 ГБ RAM, 160 ГБ NVMe**.
6. SSH-ключ: добавьте публичный ключ (`~/.ssh/id_ed25519.pub`) или задайте пароль.
7. Имя сервера: `aiplat-prod`.
8. Создайте сервер и скопируйте **публичный IP**.

Модель работает в облаке, поэтому GPU не нужен; достаточно 8 ГБ RAM.

## 1. Домен

В Timeweb → «Домены» (или у регистратора) добавьте две A-записи — по одной
на бренд. Оба домена ведут на один сервер и один backend:

```
ritg.example.ru  A  <IP сервера>
vt.example.ru    A  <IP сервера>
```

Подождите 5–15 минут и проверьте:

```bash
nslookup ritg.example.ru
nslookup vt.example.ru
```

Домены должны указывать на IP сервера. Caddy сам получит сертификаты Let's
Encrypt на оба домена, но только если DNS уже работает, а порты 80/443 открыты.

## 2. Подключение и базовые пакеты

```bash
ssh root@<IP>
```

```bash
apt update && apt upgrade -y
apt install -y ca-certificates curl git ufw
```

Swap на 4 ГБ:

```bash
fallocate -l 4G /swapfile
chmod 600 /swapfile
mkswap /swapfile
swapon /swapfile
echo '/swapfile none swap sw 0 0' >> /etc/fstab
```

Firewall:

```bash
ufw allow OpenSSH
ufw allow 80/tcp
ufw allow 443/tcp
ufw enable
```

В панели Timeweb также включите firewall и оставьте только **22, 80, 443**.
Порты 3000/3001 (фронтенды), 8000 (backend), 5433 (PostgreSQL) и 8026
(mailpit) наружу не открывайте: они опубликованы только на `127.0.0.1`.
`ai-agent` доступен лишь внутри docker-сети (`expose: 8100`) и снаружи
не публикуется. Снаружи доступны только 80/443 через Caddy.

## 3. Docker

```bash
install -m 0755 -d /etc/apt/keyrings
curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
chmod a+r /etc/apt/keyrings/docker.asc

echo \
  "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu \
  $(. /etc/os-release && echo "$VERSION_CODENAME") stable" | \
  tee /etc/apt/sources.list.d/docker.list > /dev/null

apt update
apt install -y docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
systemctl enable --now docker
docker compose version
```

## 4. Код проекта

Проще всего передать проект архивом (в нём нет `.env` и секретов):

```bash
apt install -y unzip
mkdir -p /opt/aiplat && cd /opt/aiplat
unzip ~/aiplat-docker.zip
```

Если есть доступ к публичному репозиторию:

```bash
mkdir -p /opt && cd /opt
git clone -b main \
  https://github.com/DezzLema/ai-assessment-platform.git aiplat
```

Приватный — создайте deploy key:

```bash
ssh-keygen -t ed25519 -C "aiplat-server" -f ~/.ssh/aiplat_deploy
cat ~/.ssh/aiplat_deploy.pub
```

Добавьте ключ в GitHub → Settings → Deploy keys (read-only), затем:

```bash
GIT_SSH_COMMAND="ssh -i ~/.ssh/aiplat_deploy" \
  git clone -b main \
  git@github.com:DezzLema/ai-assessment-platform.git /opt/aiplat
```

## 5. Настройки `.env`

```bash
cd /opt/aiplat
cp .env.example .env
nano .env
```

Обязательно поменяйте:

```env
RITG_DOMAIN=ritg.example.ru
VT_DOMAIN=vt.example.ru
ACME_EMAIL=you@example.ru

APP_ENV=production
APP_DEBUG=false
APP_URL=https://ritg.example.ru
FRONTEND_URL=https://ritg.example.ru
CORS_ALLOWED_ORIGINS=https://ritg.example.ru,https://vt.example.ru
SANCTUM_STATEFUL_DOMAINS=ritg.example.ru,vt.example.ru

POSTGRES_PASSWORD=<длинный случайный пароль>
AI_AGENT_TOKEN=<длинный случайный токен>
MOBILE_DEBUG_CODES=false
# Администраторы при первом запуске: РИТГ и ВТ. Пароль по умолчанию у обоих —
# Admin12345, его нужно сменить после первого входа.
RITG_ADMIN_EMAIL=admin@ritg.ru
RITG_ADMIN_PASSWORD=Admin12345
MOBILE_FIRST_ADMIN_EMAIL=admin@ulstu.ru
MOBILE_FIRST_ADMIN_PASSWORD=Admin12345
# Бренд не задаётся в .env: compose.yaml поднимает два сервиса из одного
# образа — frontend-ritg (RITG_DOMAIN) и frontend-vt (VT_DOMAIN).

# Порты локальной публикации (production-домены обслуживает Caddy):
FRONTEND_RITG_PORT=3000
FRONTEND_VT_PORT=3001
MAILPIT_UI_PORT=8026

MAIL_MAILER=smtp
MAIL_HOST=smtp.yandex.ru
MAIL_PORT=465
MAIL_USERNAME=<почта>
MAIL_PASSWORD=<пароль приложения>
MAIL_SCHEME=smtps
MAIL_FROM_ADDRESS=<почта>
MAIL_FROM_NAME=AI Assessment Platform

LLM_API_URL=https://api.deepseek.com
LLM_API_KEY=<ключ DeepSeek: platform.deepseek.com → API keys → sk-...>
LLM_MODEL=deepseek-flash
LLM_JSON_MODE=object
LLM_THINKING=disabled
```

`POSTGRES_PASSWORD` и `AI_AGENT_TOKEN` при пустом значении не дадут стартовать
(`docker compose` сообщит, что переменная не задана). `LLM_API_KEY` нужен для
работы ИИ: без него платформа запустится, но генерация вопросов и проверка
ответов будут возвращать ошибку «не задан ключ облачной модели».

`APP_KEY` можно не задавать: при `APP_ENV=production` контейнер сгенерирует ключ
один раз и сохранит его в томе `backend_storage` (`storage/app/.app_key`), поэтому
сессии не теряются при рестартах. Если хотите управлять ключом вручную:

```bash
docker run --rm php:8.4-cli php -r "echo 'base64:'.base64_encode(random_bytes(32)).PHP_EOL;"
```

и вставьте результат в `.env` как `APP_KEY=base64:...`.

`RITG_DOMAIN` и `VT_DOMAIN` указываются **без** `https://`, только домены.
Backend общий: CORS и Sanctum принимают оба домена, а Caddy на каждом домене
проксирует `/api` и `/sanctum` на `backend:8000`.

## 6. Запуск

```bash
cd /opt/aiplat
docker compose -f compose.yaml -f compose.prod.yaml up -d --build
```

Первый build занимает 5–15 минут. Поднимаются `db`, `backend`, `worker`,
`ai-agent`, `frontend-ritg`, `frontend-vt` и `caddy`. Проверка:

```bash
docker compose -f compose.yaml -f compose.prod.yaml ps
docker compose -f compose.yaml -f compose.prod.yaml logs -f backend frontend-ritg frontend-vt
```

Дождитесь миграций и seed. Скачивать модель не нужно: она работает в облаке
по ключу `LLM_API_KEY` из `.env`.

Проверка приложения:

```bash
curl https://ritg.example.ru/api/health
curl https://vt.example.ru/api/health
```

Должно вернуться:

```json
{"status":"ok","service":"ai-assessment-platform"}
```

Откройте `https://ritg.example.ru` и `https://vt.example.ru`, войдите
администраторами (база общая для обоих брендов):

- РИТГ: `admin@ritg.ru`, пароль `Admin12345`
- ВТ: `admin@ulstu.ru`, пароль `Admin12345`

Пароль по умолчанию можно изменить в `.env`
(`RITG_ADMIN_PASSWORD`/`MOBILE_FIRST_ADMIN_PASSWORD`) до первого запуска — сид
применит его при создании учётной записи. Сразу смените пароли после входа.

## 7. Проверка AI

```bash
docker compose -f compose.yaml -f compose.prod.yaml logs ai-agent

curl -s https://ritg.example.ru/api/health
```

Ответ `{"status":"ok"}` подтверждает, что API живо. Доступность облачной модели
проверяется первым запросом генерации или проверки: при ошибке `ai-agent` вернёт 503
с причиной, а backend пометит ответ как «требует проверки». Ключ и адрес провайдера —
`LLM_API_KEY` и `LLM_API_URL`, имя модели — `LLM_MODEL`.

GPU не нужен: генерация и проверка выполняются в облаке. Если модель перестала
отвечать, проверьте лимиты и баланс у провайдера и `docker compose logs ai-agent`.

## 8. Обслуживание

Обновление:

```bash
cd /opt/aiplat
git pull
docker compose -f compose.yaml -f compose.prod.yaml up -d --build
```

Бэкап БД:

```bash
docker compose -f compose.yaml -f compose.prod.yaml exec -T db \
  pg_dump -U assessment assessment > /root/aiplat-$(date +%F).sql
```

Включите автоматические снапшоты сервера в панели Timeweb.

Логи:

```bash
docker compose -f compose.yaml -f compose.prod.yaml logs --tail=200 backend
docker compose -f compose.yaml -f compose.prod.yaml logs --tail=200 ai-agent
docker compose -f compose.yaml -f compose.prod.yaml logs --tail=200 frontend-ritg
docker compose -f compose.yaml -f compose.prod.yaml logs --tail=200 frontend-vt
docker compose -f compose.yaml -f compose.prod.yaml logs --tail=200 caddy
```

## 9. Частые проблемы

| Симптом | Что проверить |
|---|---|
| Caddy не выдаёт сертификат | DNS A-запись, порты 80/443, `docker compose logs caddy` |
| 502 от Caddy | `docker compose ps`, логи `backend`/`frontend-ritg`/`frontend-vt` |
| Ошибка БД | `POSTGRES_PASSWORD`, `docker compose logs db` |
| Не работает вход в вебе | `SANCTUM_STATEFUL_DOMAINS` = домен без `https://`, `CORS_ALLOWED_ORIGINS` |
| Android не подключается | APK собран с `-PAPI_BASE_URL=https://<домен бренда>`, домен доступен |
| AI отвечает 503 | `docker compose logs ai-agent`: неверный или просроченный `LLM_API_KEY`, исчерпан лимит провайдера, неизвестное имя `LLM_MODEL` |
| Письма с кодом не приходят | SMTP-логин/пароль приложения, `MAIL_*`, папка «Спам»; проверьте `docker compose -f compose.yaml -f compose.prod.yaml exec backend php artisan mail:test <ваш-адрес>` |
