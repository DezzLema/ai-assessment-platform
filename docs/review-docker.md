# Запуск готовых Docker-образов (для проверки)

Версия: `v1.0-review`. Этот способ не требует исходников, Node.js, PHP и Android Studio —
только Docker. Всё, что нужно, лежит в двух файлах из релиза:

| Файл | Что внутри |
| --- | --- |
| `aiplat-images-v1.0-review.tar.gz` | образы `aiplat-backend`, `aiplat-worker`, `aiplat-frontend-ritg`, `aiplat-frontend-vt`, `aiplat-ai-agent`, `postgres:16-alpine`, `axllent/mailpit` |
| `compose.review.yaml` + `.env.review.example` | описание запуска (в репозитории, в корне) |

Если есть доступ к репозиторию — файлы `compose.review.yaml` и `.env.review.example` уже в нём.

## Что нужно

- Docker Desktop 4.x (Windows/macOS) или Docker Engine 24+ (Linux), запущенный;
- ~3 ГБ свободного места и ~2 ГБ оперативной памяти;
- архиватор `tar` (в Windows 10+ и macOS он встроен) — либо 7-Zip.

Образы собраны под `linux/amd64`. На Apple Silicon они запускаются через эмуляцию:
в Docker Desktop → Settings → General включите «Use Rosetta for x86_64/amd64 emulation»
(скорость ниже, функциональность та же).

## Запуск

### Windows (PowerShell)

```powershell
mkdir aiplat-review; cd aiplat-review
# положите сюда aiplat-images-v1.0-review.tar.gz, compose.review.yaml, .env.review.example
tar -xzf aiplat-images-v1.0-review.tar.gz
docker load -i aiplat-images-v1.0-review.tar
Copy-Item .env.review.example .env
docker compose -f compose.review.yaml up -d
```

### Linux / macOS

```bash
mkdir aiplat-review && cd aiplat-review
tar -xzf aiplat-images-v1.0-review.tar.gz
docker load -i aiplat-images-v1.0-review.tar
cp .env.review.example .env
docker compose -f compose.review.yaml up -d
```

Первый старт занимает 1–2 минуты: база поднимается, бэкенд сам применяет миграции
и заполняет демонстрационные данные. Дождитесь статуса `healthy`:

```powershell
docker compose -f compose.review.yaml ps
```

## Куда заходить

| Адрес | Что это |
| --- | --- |
| http://localhost:3000 | веб-приложение, площадка РИТГ |
| http://localhost:3001 | веб-приложение, площадка ВТ |
| http://localhost:8000/api | API (JSON) |
| http://localhost:8026 | Mailpit — перехваченные письма (коды подтверждения) |

Вход администратора (при первом запуске сид создаёт обе учётные записи):

- РИТГ: `admin@ritg.ru`, пароль `Admin12345`
- ВТ: `admin@ulstu.ru`, пароль `Admin12345`

База общая, поэтому любой из администраторов может войти на любой бренд. Пароль
по умолчанию можно задать заранее в `.env` (`RITG_ADMIN_PASSWORD` /
`MOBILE_FIRST_ADMIN_PASSWORD`) — он применится при создании учётной записи.
Смените пароли после первого входа; сид не перезаписывает существующие пароли.

Мобильное приложение из релиза (`app-debug.apk`) по умолчанию смотрит на заглушку
`https://api.example.invalid`. Чтобы связать его с этим стендом, нужна сборка с
`-PapiBaseUrl=http://<ip-компьютера>:8000` (Android Studio, см. `docs/quickstart.md`);
либо на устройстве с ADB — `adb reverse tcp:8000 tcp:8000` и сборка с `http://127.0.0.1:8000`.

## Что посмотреть за 10 минут

1. Вход администратором → «Пользователи»: список, создание студента, редактирование.
2. «Предметы» → «Тесты» → «Вопросы»: структура билета, добавление вопроса вручную.
3. «Результаты»: попытки студентов, баллы, статус «Ожидает проверки» у ответов,
   которые не удалось оценить автоматически.
4. Студенческий вход (второй браузер/инкогнито): прохождение билета, диалог с ИИ
   в попытке, завершение и повторный вход — ответы и таймер сохраняются.
5. Смена площадки: :3000 (РИТГ) и :3001 (ВТ) — один и тот же API и одни данные.

Без ключа ИИ (`LLM_API_KEY`) доступны все экраны, кроме генерации вопросов моделью
и автоматической проверки открытых ответов.

## Остановка и сброс

```powershell
docker compose -f compose.review.yaml down          # остановить, данные сохранить
docker compose -f compose.review.yaml down -v       # остановить и удалить базу (чистый старт)
```

## Если что-то не так

- `port is already allocated` — занят 3000/3001/8000/8026; поменяйте порты в `.env`
  (`FRONTEND_RITG_PORT`, `FRONTEND_VT_PORT`, `BACKEND_PORT`, `MAILPIT_UI_PORT`).
- `image ... not found` при `up` — не выполнен `docker load` (или архив распакован в другую папку).
- Страница открывается, но API отвечает ошибкой — проверьте `docker compose -f compose.review.yaml ps`:
  контейнер `backend` должен быть `healthy`; логи: `... logs backend`.
- Пустая база после `down -v` — это нормально: при следующем старте миграции и демо-данные
  создаются заново.
- Сменили `APP_KEY` вручную — старые сессии и зашифрованные настройки перестанут читаться;
  для проверки ключ трогать не нужно, бэкенд создаёт его сам в volume `backend_storage`.

## Обновление на новую версию

```powershell
tar -xzf aiplat-images-v1.0-review.tar.gz      # новый архив
docker load -i aiplat-images-v1.0-review.tar
docker compose -f compose.review.yaml up -d --force-recreate
```

Данные в volume `postgres_data` сохраняются; миграции применяются автоматически при старте.
