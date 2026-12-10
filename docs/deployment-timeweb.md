# Развёртывание на Timeweb Cloud

Инструкция для одного сервера: Nuxt + Laravel + PostgreSQL + ai-agent + Ollama + Caddy (HTTPS).
Всё поднимается через Docker Compose.

## 0. Что купить в Timeweb

На странице <https://timeweb.cloud/my/servers>:

1. Нажмите **«Создать сервер»**.
2. Тип — **«Облачный сервер»** (VPS).
3. Локация — Москва или Санкт-Петербург.
4. ОС — **Ubuntu 24.04 LTS x64**.
5. Конфигурация:
   - backend + frontend + PostgreSQL без Ollama: **4–8 vCPU, 8–16 ГБ RAM, 160 ГБ NVMe**;
   - если Ollama на этом же сервере: **8 vCPU, 32 ГБ RAM, 200 ГБ NVMe**.
6. SSH-ключ: добавьте публичный ключ (`~/.ssh/id_ed25519.pub`) или задайте пароль.
7. Имя сервера: `aiplat-prod`.
8. Создайте сервер и скопируйте **публичный IP**.

Для GPU-варианта берите отдельный GPU-сервер (24 ГБ VRAM) и оставьте Ollama на нём;
на основном VPS тогда хватит 8 ГБ RAM.

## 1. Домен

В Timeweb → «Домены» (или у регистратора) добавьте A-запись:

```
app.example.ru  A  <IP сервера>
```

Подождите 5–15 минут и проверьте:

```bash
nslookup app.example.ru
```

Домен должен указывать на IP сервера. Caddy сам получит сертификат Let's Encrypt,
но только если DNS уже работает, а порты 80/443 открыты.

## 2. Подключение и базовые пакеты

```bash
ssh root@<IP>
```

```bash
apt update && apt upgrade -y
apt install -y ca-certificates curl git ufw
```

Swap на 4 ГБ (особенно если 16 ГБ RAM и Ollama):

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
Порты 3000, 8000, 5432, 8100, 11434 наружу не открывайте.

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

Публичный репозиторий:

```bash
mkdir -p /opt && cd /opt
git clone -b feature/android-web-integration \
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
  git clone -b feature/android-web-integration \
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
DOMAIN=app.example.ru
ACME_EMAIL=you@example.ru

APP_ENV=production
APP_DEBUG=false
APP_URL=https://app.example.ru
FRONTEND_URL=https://app.example.ru
PUBLIC_API_BASE=https://app.example.ru
CORS_ALLOWED_ORIGINS=https://app.example.ru
SANCTUM_STATEFUL_DOMAINS=app.example.ru

POSTGRES_PASSWORD=<длинный случайный пароль>
AI_AGENT_TOKEN=<длинный случайный токен>
MOBILE_DEBUG_CODES=false
# Пароль первого администратора: оставьте пустым — backend сгенерирует
# надёжный пароль и напечатает его в логах один раз (см. логи backend).
MOBILE_FIRST_ADMIN_PASSWORD=
# Бренд веб-версии: ritg (сотрудники) или vt (студенты).
NUXT_PUBLIC_BRAND=ritg

MAIL_MAILER=smtp
MAIL_HOST=smtp.yandex.ru
MAIL_PORT=465
MAIL_USERNAME=<почта>
MAIL_PASSWORD=<пароль приложения>
MAIL_ENCRYPTION=ssl
MAIL_FROM_ADDRESS=<почта>

OLLAMA_MODEL=qwen3.5:4b
```

`POSTGRES_PASSWORD` и `AI_AGENT_TOKEN` обязательны: `docker compose` не стартует
с пустыми значениями (это защита от деплоя с дефолтными секретами).

`APP_KEY` можно не задавать: при `APP_ENV=production` контейнер сгенерирует ключ
один раз и сохранит его в томе `backend_storage` (`storage/app/.app_key`), поэтому
сессии не теряются при рестартах. Если хотите управлять ключом вручную:

```bash
docker run --rm php:8.4-cli php -r "echo 'base64:'.base64_encode(random_bytes(32)).PHP_EOL;"
```

и вставьте результат в `.env` как `APP_KEY=base64:...`.

`DOMAIN` указывается **без** `https://`, только домен.

## 6. Запуск

```bash
cd /opt/aiplat
docker compose -f compose.yaml -f compose.prod.yaml up -d --build
```

Первый build занимает 5–15 минут. Проверка:

```bash
docker compose -f compose.yaml -f compose.prod.yaml ps
docker compose -f compose.yaml -f compose.prod.yaml logs -f backend
```

Дождитесь миграций и seed. Затем скачайте модель в Ollama:

```bash
docker compose -f compose.yaml -f compose.prod.yaml exec ollama \
  ollama pull qwen3.5:4b
```

Проверка приложения:

```bash
curl https://app.example.ru/api/health
```

Должно вернуться:

```json
{"status":"ok","service":"ai-assessment-platform"}
```

Откройте `https://app.example.ru`, войдите первым админом:

- `admin@ulstu.ru`
- пароль печатается в логах backend при первом старте (или задайте `MOBILE_FIRST_ADMIN_PASSWORD`)

Сразу смените пароль.

## 7. Проверка AI

```bash
docker compose -f compose.yaml -f compose.prod.yaml logs ai-agent

docker compose -f compose.yaml -f compose.prod.yaml exec ai-agent \
  python -c "import urllib.request; print(urllib.request.urlopen('http://ollama:11434/api/tags').read().decode())"
```

Если `/api/tags` отдаёт модель — ai-agent её видит. Если нет — проверьте имя модели
(`OLLAMA_MODEL`) и `docker compose logs ollama`.

Для GPU:

1. Установите драйвер NVIDIA и NVIDIA Container Toolkit на сервер.
2. В `compose.prod.yaml` раскомментируйте блок `deploy.resources.reservations.devices`.
3. Перезапустите:

```bash
docker compose -f compose.yaml -f compose.prod.yaml up -d
```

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
docker compose -f compose.yaml -f compose.prod.yaml logs --tail=200 caddy
```

## 9. Частые проблемы

| Симптом | Что проверить |
|---|---|
| Caddy не выдаёт сертификат | DNS A-запись, порты 80/443, `docker compose logs caddy` |
| 502 от Caddy | `docker compose ps`, логи `backend`/`frontend` |
| Ошибка БД | `POSTGRES_PASSWORD`, `docker compose logs db` |
| Не работает вход в вебе | `SANCTUM_STATEFUL_DOMAINS` = домен без `https://`, `CORS_ALLOWED_ORIGINS` |
| Android не подключается | APK собран с `-PAPI_BASE_URL=https://app.example.ru`, домен доступен |
| AI отвечает 503 | `ollama list`, `ai-agent` видит `http://ollama:11434` |
| Письма с кодом не приходят | SMTP-логин/пароль приложения, `MAIL_*`, папка «Спам» |
