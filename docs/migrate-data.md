# Перенос данных на другое устройство

Задача: запустить Docker на другом ноутбуке/сервере так, чтобы остались
пользователи, предметы, вопросы, попытки, материалы, настройки ИИ и пароль
администратора.

Данные проекта живут в двух docker-томах:

| Том | Что внутри |
|---|---|
| `aiplat_postgres_data` | PostgreSQL: пользователи, предметы, вопросы, попытки, статистика |
| `aiplat_backend_storage` | загруженные материалы, логи и `storage/app/.app_key` (ключ приложения) |

Плюс корневой `.env` с паролями и ключом облачной модели. В git он не попадает.

## 1. Сделать бэкап на старом устройстве

```powershell
cd C:\путь\к\aiplat
New-Item -ItemType Directory backup -Force

# база
docker compose exec -T db pg_dump -U assessment -d assessment -Fc -f /tmp/aiplat.dump
docker compose cp db:/tmp/aiplat.dump backup\aiplat.dump

# материалы и APP_KEY
docker run --rm -v aiplat_backend_storage:/data -v "${PWD}\backup:/backup" `
  alpine tar czf /backup/storage.tgz -C /data .

# секреты
Copy-Item .env backup\env.backup
```

Получится три файла:

```
backup\aiplat.dump   — база (custom-format pg_dump)
backup\storage.tgz   — storage/app: материалы и .app_key
backup\env.backup    — .env с паролями и ключами
```

Папку `backup/` не коммитьте: там секреты (она в `.gitignore`).

## 2. Перенести проект и бэкап

```powershell
git clone https://github.com/DezzLema/ai-assessment-platform.git
cd ai-assessment-platform
```

Скопируйте в эту папку:

- `backup\` целиком;
- `backup\env.backup` → `.env` (в корень проекта).

Если `POSTGRES_PASSWORD` в `.env` отличается от старого, либо оставьте старый
пароль, либо после восстановления поменяйте его и в базе:

```sql
ALTER ROLE assessment WITH PASSWORD 'новый-пароль';
```

## 3. Восстановить данные на новом устройстве

```powershell
# 1. Поднять только базу
docker compose up -d db
Start-Sleep -Seconds 8

# 2. Залить дамп
docker compose cp backup\aiplat.dump db:/tmp/aiplat.dump
docker compose exec -T db pg_restore -U assessment -d assessment `
  --clean --if-exists --no-owner /tmp/aiplat.dump

# 3. Вернуть материалы и APP_KEY
docker run --rm -v aiplat_backend_storage:/data -v "${PWD}\backup:/backup" `
  alpine sh -c "cd /data && tar xzf /backup/storage.tgz"

# 4. Поднять всё остальное
docker compose up -d
```

Порядок важен: backend при старте выполняет миграции и сид, но существующие
данные не перезаписывает, а `storage/app/.app_key` должен лежать на месте до
первого запуска — иначе старые сессии и cookie станут недействительными.

## 4. Проверить

```powershell
docker compose ps
curl http://localhost:8000/api/health

# те же цифры, что были на старом устройстве
docker compose exec -T db psql -U assessment -d assessment -c `
  "select (select count(*) from users) users, (select count(*) from subjects) subjects, (select count(*) from questions) questions, (select count(*) from assessment_attempts) attempts;"
```

Затем войдите в веб тем же паролем администратора — он хранится в базе, менять
ничего не нужно. Проверьте, что материалы скачиваются (они в `backend_storage`).

## 5. Перенос без бэкапа (копирование томов целиком)

Если оба устройства доступны одновременно, тома можно скопировать напрямую,
но базу необходимо остановить, иначе копия будет повреждена:

```powershell
# на старом устройстве
docker compose stop backend worker frontend-ritg frontend-vt db
docker run --rm -v aiplat_postgres_data:/data -v "${PWD}\backup:/backup" `
  alpine tar czf /backup/postgres.tgz -C /data .

# на новом: сначала создать пустые тома, затем распаковать
docker compose create
docker run --rm -v aiplat_postgres_data:/data -v "${PWD}\backup:/backup" `
  alpine sh -c "cd /data && tar xzf /backup/postgres.tgz"
docker compose up -d
```

Этот способ быстрее для больших баз, но менее безопасен: `pg_dump`/`pg_restore`
предпочтительнее.

## 6. Если переезжаете на сервер

То же самое, только запуск с production-надстройкой:

```bash
docker compose -f compose.yaml -f compose.prod.yaml up -d
```

Имена томов те же (`name: aiplat` в `compose.yaml`), поэтому восстановление
делается теми же командами. Не забудьте `RITG_DOMAIN`, `VT_DOMAIN` и
`ACME_EMAIL` в `.env`.
