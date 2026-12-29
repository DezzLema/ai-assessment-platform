# Быстрый старт: Docker и Android APK

Инструкция для нового ноутбука: поднять весь backend + веб + ИИ в Docker и
собрать Android-приложение. Для iOS нужен Mac с Xcode — см.
[`release-guide.md`](release-guide.md).

---

## Часть 1. Запуск в Docker

### 1.1. Что понадобится

- Windows 10/11 (или macOS/Linux), 8 ГБ RAM минимум, лучше 16 ГБ, 10+ ГБ диска;
- интернет: скачиваются Docker-образы, зависимости и идут запросы к облачной модели;
- ключ DeepSeek `LLM_API_KEY` (platform.deepseek.com → API keys, строка `sk-...`;
  ключ из `.env` на старом ноутбуке подойдёт, если он ещё действует);
- свободные порты `3000`, `3001`, `8000`, `5433`, `8026`.

### 1.2. Установить Docker Desktop

1. Скачать **Docker Desktop** с <https://www.docker.com/products/docker-desktop/>
   и установить, оставив включённым **Use WSL 2 based engine**.
2. Если WSL не установлен — в PowerShell **от администратора**:

   ```powershell
   wsl --install
   ```

   и перезагрузить ноутбук. В BIOS должна быть включена виртуализация
   (VT-x/AMD-V), иначе Docker не стартует.
3. Запустить **Docker Desktop** и дождаться статуса **Engine running**
   (иконка в трее зелёная).
4. Проверить в новом окне PowerShell:

   ```powershell
   docker --version
   docker compose version
   docker info
   ```

   `docker info` должен показать версию сервера. Если пишет «cannot connect» —
   Docker Desktop ещё не запущен.

### 1.3. Получить проект

```powershell
git clone https://github.com/DezzLema/ai-assessment-platform.git
cd ai-assessment-platform
git checkout main
```

Если git нет — скачать архив репозитория и распаковать, либо скопировать папку
`aiplat` целиком (без `node_modules`, `vendor`, `.gradle`, `build`).

### 1.4. Создать `.env`

```powershell
copy .env.example .env
notepad .env
```

Заполнить минимум:

| Переменная | Что указать |
|---|---|
| `POSTGRES_PASSWORD` | длинный случайный пароль |
| `AI_AGENT_TOKEN` | длинный случайный токен (внутренний, backend ↔ ai-agent) |
| `LLM_API_KEY` | ключ DeepSeek (`sk-...`); без него ИИ не работает |
| `APP_KEY` | можно оставить пустым — backend создаст ключ один раз и сохранит в томе |
| `RITG_ADMIN_EMAIL`, `RITG_ADMIN_PASSWORD` | администратор РИТГ; по умолчанию `admin@ritg.ru` / `Admin12345` |
| `MOBILE_FIRST_ADMIN_EMAIL`, `MOBILE_FIRST_ADMIN_PASSWORD` | администратор ВТ; по умолчанию `admin@ulstu.ru` / `Admin12345` |
| `MOBILE_DEBUG_CODES` | `true` для локальной разработки (код подтверждения виден в ответе API) |
| `RITG_DOMAIN`, `VT_DOMAIN` | оставить пустыми для локального запуска; в production — домены брендов без `https://` |

Сгенерировать случайные значения:

```powershell
# в PowerShell
-join ((1..48) | ForEach-Object { '{0:x}' -f (Get-Random -Max 16) })
```

Если есть доступ к старому ноутбуку — проще скопировать готовый `.env` оттуда
(он в git не хранится, но содержит все нужные секреты).

### 1.5. Запустить

```powershell
docker compose up -d --build
```

Первый запуск: 5–15 минут (собираются образы PHP, Node, Python, скачиваются
зависимости). Дальше — секунды.

Проверить состояние:

```powershell
docker compose ps
curl http://localhost:8000/api/health
```

Ожидается `{"status":"ok","service":"ai-assessment-platform"}` и статусы
`healthy` у контейнеров.

Что поднимется:

| Сервис | Адрес |
|---|---|
| Веб РИТГ | <http://localhost:3000> |
| Веб кафедры ВТ | <http://localhost:3001> |
| API | <http://localhost:8000> |
| Письма (Mailpit) | <http://localhost:8026> |
| PostgreSQL | `localhost:5433` (наружу не публикуется) |
| ai-agent | внутри Docker, наружу не публикуется |

### 1.6. Первый вход

При первом запуске сид создаёт двух администраторов:

- РИТГ: `admin@ritg.ru`, пароль `Admin12345`
- ВТ: `admin@ulstu.ru`, пароль `Admin12345`

Сразу смените пароли (в профиле) или задайте свои заранее через
`RITG_ADMIN_PASSWORD` и `MOBILE_FIRST_ADMIN_PASSWORD`.

### 1.7. Проверить, что всё работает (5 минут)

1. Войти админом → создать предмет → загрузить материал (`.txt`/`.pdf`/`.docx`).
2. Нажать «Сгенерировать вопросы» — вопросы создаст облачная модель
   (это занимает десятки секунд).
3. Выйти, зарегистрировать студента: письмо с кодом смотреть в Mailpit
   (<http://localhost:8026>). При `MOBILE_DEBUG_CODES=true` код также приходит
   в ответе API.
4. Студентом начать попытку: ответить, пропустить вопрос, вернуться к нему,
   завершить.
5. Админом открыть «Результаты», «Статистику», скачать CSV.
6. Открыть веб в другом окне — изменение, сделанное в одном месте, видно везде
   (веб обновляется каждые ~25 с, приложения — при возврате на экран).

### 1.8. Остановка и обновление

```powershell
docker compose down            # остановить, данные сохраняются
docker compose up -d           # запустить снова
docker compose down -v         # ОСТОРОЖНО: удаляет БД и загруженные материалы
git pull                       # обновить код
docker compose up -d --build   # пересобрать и поднять
```

Логи: `docker compose logs -f backend`, `docker compose logs -f ai-agent`.

### 1.9. Если что-то не так

| Симптом | Причина и решение |
|---|---|
| `docker` не распознаётся | Docker Desktop не установлен или перезапустите терминал после установки |
| `docker info` — cannot connect | Docker Desktop не запущен / engine ещё грузится |
| `WSL 2 installation is incomplete` | `wsl --install`, перезагрузка, обновить WSL: `wsl --update` |
| `port is already allocated` | занят 3000/3001/8000/5433/8026 — закройте старое приложение или поменяйте порты в `.env` |
| Сборка падает на скачивании пакетов | прокси/VPN, повторить: `docker compose build --no-cache backend` |
| «не задан ключ облачной модели» | пуст `LLM_API_KEY` в `.env` (или неверный ключ DeepSeek) |
| Вопросы не генерируются (503) | `docker compose logs ai-agent`: неверный/просроченный ключ, лимит провайдера, неверное имя модели (`LLM_MODEL`) |
| Письмо с кодом не пришло | смотрите Mailpit: <http://localhost:8026> |
| Веб: «Сессия истекла»/419 | откройте бренд по его адресу (`http://localhost:3000` или `:3001`), а API должен быть `http://localhost:8000` (как в `.env`) |
| Всё сломалось после экспериментов | `docker compose down -v` и снова `up -d --build` (данные удалятся) |

### 1.10. Развернуть на сервере (кратко)

Нужны два домена (РИТГ и ВТ), направленные A-записями на IP сервера, и
открытые порты 80/443.

```bash
cp .env.example .env      # RITG_DOMAIN=ritg.example.ru, VT_DOMAIN=vt.example.ru,
                          # ACME_EMAIL, POSTGRES_PASSWORD, AI_AGENT_TOKEN,
                          # LLM_API_KEY (DeepSeek), реальный SMTP
docker compose -f compose.yaml -f compose.prod.yaml up -d --build
```

Caddy сам получит HTTPS. Подробности — в
[`deployment-timeweb.md`](deployment-timeweb.md).

---

## Часть 2. Сборка Android APK

Есть два приложения, команды одинаковые:

| Приложение | Каталог | Package |
|---|---|---|
| Кафедра ВТ | `mobile-android/app-vt` | `ru.ritg.assessmentvt` |
| РИТГ | `mobile-android/app-ritg` | `ru.ritg.assessmentritg` |

### 2.1. Что установить

**Вариант А (проще): Android Studio** — <https://developer.android.com/studio>.
Внутри уже есть JDK и Android SDK. При первом запуске даст скачать
SDK Platform 37 и Build-Tools.

**Вариант Б: без IDE**

- JDK 17 или новее (`java -version`);
- Android SDK: переменная `ANDROID_HOME` (например
  `C:\Users\<user>\AppData\Local\Android\Sdk`);
- в SDK Manager установить **Android SDK Platform 37** и **Build-Tools 36+**.

Gradle-обёртка сама скачает Gradle 9.6 (нужен интернет).

### 2.2. Какой адрес API указать

Адрес задаётся **при сборке** (в код не зашит):

| Где запущен backend | Что указать |
|---|---|
| Эмулятор на этом же ноутбуке | `http://10.0.2.2:8000` (10.0.2.2 = хост-машина) |
| Телефон по USB к этому ноутбуку | `adb reverse tcp:8000 tcp:8000` + `http://127.0.0.1:8000` |
| Телефон по Wi-Fi, backend на другом ноутбуке | `http://192.168.х.х:8000` — **только debug-сборка** (в ней HTTP разрешён) |
| Сервер с доменом | `https://ваш-домен` (обязательно для release) |

> В release-сборке HTTP запрещён: только HTTPS. Исключения для локальной
> отладки — `10.0.2.2`, `127.0.0.1`, `localhost`; в debug-сборке HTTP разрешён
> к любому адресу, чтобы тестировать на телефоне в локальной сети.

### 2.3. Отладочный APK

```powershell
cd mobile-android\app-vt
.\gradlew.bat :app:assembleDebug -PAPI_BASE_URL=http://10.0.2.2:8000
```

Готовый файл:

```
mobile-android\app-vt\app\build\outputs\apk\debug\app-debug.apk
```

Установить на подключённый телефон (USB-отладка включена):

```powershell
adb devices
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

Для второго приложения:

```powershell
cd ..\app-ritg
.\gradlew.bat :app:assembleDebug -PAPI_BASE_URL=http://10.0.2.2:8000
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

**Через Android Studio:** откройте папку `mobile-android/app-vt` (именно её, не
корень репозитория), дождитесь Gradle Sync, в Run/Debug Configurations добавьте
переменную окружения `API_BASE_URL=http://10.0.2.2:8000` и нажмите Run.

Проверить, что сборка не сломана:

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

### 2.4. Release APK и AAB для магазина

Release подписывается вашим ключом (ключ в git не попадает).

1. Создать ключ один раз (хранить в защищённом месте, сделать бэкап):

   ```powershell
   keytool -genkeypair -v -keystore assessment-vt-release.jks `
     -alias assessment-vt -keyalg RSA -keysize 4096 -validity 10000
   ```

2. В корне приложения создать `keystore.properties` (он в `.gitignore`):

   ```properties
   storeFile=C:/keys/assessment-vt-release.jks
   storePassword=...
   keyAlias=assessment-vt
   keyPassword=...
   ```

   Путь к файлу для `app-ritg` — `mobile-android\app-ritg\keystore.properties`.

3. Собрать:

   ```powershell
   cd mobile-android\app-vt
   .\gradlew.bat :app:assembleRelease -PAPI_BASE_URL=https://ваш-домен
   .\gradlew.bat :app:bundleRelease   -PAPI_BASE_URL=https://ваш-домен
   ```

   Результат:
   - `app\build\outputs\apk\release\app-release.apk` — для RuStore и ручной установки;
   - `app\build\outputs\bundle\release\app-release.aab` — для Google Play.

4. Проверить подпись:

   ```powershell
   & "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --print-certs `
     app\build\outputs\apk\release\app-release.apk
   ```

Если `keystore.properties` нет, `assembleRelease` соберёт
`app-release-unsigned.apk` — для магазина он не подойдёт.

Чек-лист перед загрузкой в магазины —
[`release-guide.md`](release-guide.md).

### 2.5. Частые ошибки сборки

| Ошибка | Решение |
|---|---|
| `SDK location not found` | создайте `mobile-android\app-vt\local.properties` со строкой `sdk.dir=C\:\\Users\\<user>\\AppData\\Local\\Android\\Sdk` или задайте `ANDROID_HOME` |
| `JAVA_HOME is not set` | установите JDK 17+ или откройте проект в Android Studio (там свой JDK) |
| `Unsupported class file major version` | слишком старый JDK — нужен 17+ |
| Gradle долго скачивается | прокси/VPN, повторить `.\gradlew.bat --stop` и запустить снова |
| `cleartext ... not permitted` | release-сборка ходит только по HTTPS; для HTTP используйте debug |
| Приложение не подключается к backend | проверьте один адрес: эмулятор — `10.0.2.2`, телефон по USB — `adb reverse`, Wi-Fi — IP ноутбука и общий firewall/сеть |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | на телефоне уже стоит сборка с другим ключом: `adb uninstall ru.ritg.assessmentvt` |

### 2.6. Мини-проверка после установки

1. Войти админом (`admin@ritg.ru` для РИТГ или `admin@ulstu.ru` для ВТ, пароль `Admin12345`).
2. Открыть предмет — вопросы должны прийти с сервера.
3. Если вопросов нет: админ → «Сгенерировать вопросы» (облако) или загрузить материал.
4. Пройти билет: ответ, пропуск, возврат, завершение, результат с сервера.
5. Сверить: попытка видна в веб-админке в «Результатах».
