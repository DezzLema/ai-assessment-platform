# iOS-клиент ai-assessment-platform

Нативное приложение на SwiftUI для iPhone — **один код на два бренда** и тот же
backend, что у веб-версии и Android. Все данные идут через Laravel `/api/mobile`
с Bearer-токеном Sanctum: успех — `{data: ...}`, ошибка — `{code, message, details}`,
идентификаторы — публичные UUID (`external_id`), даты — ISO-8601 UTC.

## Структура

```
ios/
├── AssessmentApp.xcodeproj/            # один проект, два app-таргета + тесты
│   └── xcshareddata/xcschemes/         # AssessmentApp_VT.xcscheme, AssessmentApp_RITG.xcscheme
├── AssessmentApp-VT-Info.plist         # Info.plist бренда «Кафедра ВТ» (Release)
├── AssessmentApp-RITG-Info.plist       # Info.plist бренда «РИТГ» (Release)
├── AssessmentApp-VT-Info-Debug.plist   # Debug-вариант: + локальный http для разработки
├── AssessmentApp-RITG-Info-Debug.plist
├── PrivacyInfo.xcprivacy               # privacy-manifest, копируется в оба бандла
├── AssessmentApp/
│   ├── App/                            # @main, AppEnvironment (бренд, base URL), Assets
│   ├── Core/Network/APIClient.swift    # URLSession, JSON, Bearer, разбор ошибок
│   ├── Core/Storage/                   # Keychain (токен) и SwiftData (кэш данных)
│   ├── Core/Theme/                     # палитры брендов
│   ├── Core/Voice/                     # запись и распознавание речи (Speech.framework)
│   ├── Data/API/                       # MobileDTO + Remote{Auth,Subject,TestSession,Admin}Service
│   ├── Data/Mocks/                     # заглушки только под #if DEBUG (не в продовой сборке)
│   ├── Domain/Models/Models.swift      # доменные модели и enum'ы = wire-значения API
│   ├── Domain/Protocols/               # протоколы сервисов
│   └── Features/                       # Auth, Dashboard, Testing, Admin, Profile
├── AssessmentAppTests/                 # unit-тесты (Swift Testing), хост — AssessmentApp_VT
└── AssessmentAppUITests/               # UI-тесты (XCTest), шаблон
```

Минимальная версия — iOS 18.0: `IPHONEOS_DEPLOYMENT_TARGET = 18.0` у проекта,
обоих app-таргетов и тест-таргета (раньше на уровне проекта стояло 27.0).

## Два бренда — две схемы

Кодовая база одна, бренд выбирается таргетом и схемой:

| Схема / таргет | Bundle ID | Название на экране | Отличие в коде |
|---|---|---|---|
| `AssessmentApp_VT` | `ru.vt.AssessmentApp` | «Кафедра ВТ» | `OrganizationBrand.vtDepartment` |
| `AssessmentApp_RITG` | `ru.ritg.AssessmentApp` | «РИТГ» | `SWIFT_ACTIVE_COMPILATION_CONDITIONS` → `#if RITG` → `OrganizationBrand.ritg` |

Условия компиляции заданы у обоих app-таргетов явно и наследуют проектные
(раньше у РИТГ стояло `SWIFT_ACTIVE_COMPILATION_CONDITIONS[arch=*] = RITG`, из-за
чего `#if DEBUG` в брендовой сборке не работал):

| Таргет | Debug | Release |
|---|---|---|
| `AssessmentApp_VT` | `DEBUG $(inherited)` | `$(inherited)` |
| `AssessmentApp_RITG` | `DEBUG $(inherited) RITG` | `$(inherited) RITG` |

Бренд влияет на тему, подписи («Дисциплины» / «Модули», «Зачёт/Экзамен» /
«Аттестация»), иконку (`AppIcon` / `AppIcon_RITG`), Info.plist и Release-домен
сервера. Локальные кэши брендов не пересекаются: SwiftData хранит
`AssessmentCache_<бренд>.sqlite`.

### Тесты

- `AssessmentAppTests` собран против **`AssessmentApp_VT`**:
  `TEST_HOST = $(BUILT_PRODUCTS_DIR)/AssessmentApp_VT.app/$(BUNDLE_EXECUTABLE_FOLDER_PATH)/AssessmentApp_VT`,
  `BUNDLE_LOADER = $(TEST_HOST)`, импорт — `@testable import AssessmentApp_VT`
  (имя модуля = `PRODUCT_NAME` = имя таргета).
- `AssessmentAppUITests` нацелен на `AssessmentApp_VT` (`TEST_TARGET_NAME`).
- Схема `AssessmentApp_VT` запускает оба таргета тестов, схема `AssessmentApp_RITG`
  — только сборку/запуск приложения: отдельных юнит-тестов для бренда РИТГ нет
  (это осознанное упрощение, чтобы не дублировать тест-таргет).

## Как указать адрес backend

Приоритет (первое найденное значение побеждает), см. `App/AppEnvironment.swift`:

1. **`UserDefaults` → `override_api_base_url`** — рантайм-переопределение, работает
   **только в DEBUG-сборке**: в Release этот ключ игнорируется, чтобы токен нельзя
   было увести на произвольный http-хост. Удобно подсунуть через аргумент запуска
   в Xcode (Edit Scheme → Run → Arguments → Arguments Passed On Launch):
   `-override_api_base_url http://192.168.1.20:8000`. Пустая строка игнорируется.
2. **Info.plist → `API_BASE_URL`** = `$(API_BASE_URL)`: плейсхолдер раскрывается
   build-настройкой при сборке (`GENERATE_INFOPLIST_FILE` + `INFOPLIST_FILE`).
3. **Build setting `API_BASE_URL`** (User-Defined, у каждого app-таргета отдельно):
   - Debug — `http://127.0.0.1:8000` (симулятор видит backend на хосте);
   - Release — пусто (`""`), тогда `AppEnvironment` берёт прод-домен бренда:
     `https://vt.ai-assessment.ru` или `https://ritg.ai-assessment.ru`.

Сетевые исключения разделены по конфигурациям сборки:
`INFOPLIST_FILE` Debug указывает на `AssessmentApp-<бренд>-Info-Debug.plist`
(в нём есть `NSAppTransportSecurity → NSAllowsLocalNetworking`), а Release — на
`AssessmentApp-<бренд>-Info.plist` без ATS-послаблений. Оба Release-плейлиста
содержат полный набор ключей App Store; Debug-варианты отличаются только ATS.
Для физического устройства укажите LAN-адрес машины (`http://<ip>:8000`) через
build setting или `override_api_base_url` — `127.0.0.1` на телефоне указывает на сам телефон.

## Запуск

```bash
cp .env.example .env
docker compose up --build
```

Проверьте API: <http://localhost:8000/api/health>, веб: <http://localhost:3000>.
Администраторы создаются сидером: `admin@ritg.ru` (РИТГ) и `admin@ulstu.ru` (ВТ),
пароль по умолчанию у обоих — `Admin12345` (переопределяется
`RITG_ADMIN_PASSWORD` / `MOBILE_FIRST_ADMIN_PASSWORD`; смените после первого входа).

На macOS:

1. Откройте `ios/AssessmentApp.xcodeproj`.
2. Выберите схему `AssessmentApp_VT` или `AssessmentApp_RITG`.
3. Выберите симулятор iPhone и нажмите Run (⌘R).

`MOBILE_DEBUG_CODES=true` (только local/testing) возвращает код подтверждения
в ответе `POST /api/mobile/auth/register/request-code` (`debugCode`), и приложение
показывает его на экране ввода кода как «Dev-код сервера» — только в DEBUG-сборке.

## Чего стоит упаковка для App Store

- `PrivacyInfo.xcprivacy` лежит в корне `ios/` и добавлен в **оба** app-таргета
  (PBXFileReference + два PBXBuildFile + фаза Resources каждого таргета).
  В нём: `NSPrivacyTracking = false`, `NSPrivacyAccessedAPITypes` →
  `NSPrivacyAccessedAPICategoryUserDefaults` с причиной **CA92.1**
  (`UserDefaults.standard` в `AppEnvironment.swift`, `@AppStorage` в `ThemeManager.swift`),
  и `NSPrivacyCollectedDataTypes` (имя, e-mail, пользовательский контент — только
  для работы приложения, без трекинга).
- `ITSAppUsesNonExemptEncryption = NO` — во всех четырёх Info.plist, избавляет
  от вопроса об экспортном шифровании при каждой загрузке билда.
- `NSMicrophoneUsageDescription` и `NSSpeechRecognitionUsageDescription` есть и
  в plist, и в `INFOPLIST_KEY_*`: если один источник потеряется, ключ в бандле
  всё равно останется (иначе приложение падает при старте записи).
- `ios/.gitignore` исключает `*.p12`, `*.mobileprovision`, `.env*`.

## Что уже работает через `/api/mobile`

- вход, регистрация с 6-значным кодом, выход, удаление аккаунта;
- **направления на регистрации** — публичный `GET /api/mobile/directions`
  (UUID), выбранный `direction_id` уходит в `/auth/register/verify`; офлайн —
  кэш прошлой сессии из SwiftData. **Смена направления** — в профиле
  (`PATCH /api/mobile/me` с `direction_id`);
- дашборд: `/bootstrap` (направления, дисциплины, банк вопросов, ИИ для менеджеров);
- прохождение попытки: банк вопросов предмета
  (`/bootstrap`, иначе `GET /api/mobile/subjects/{id}/questions`, иначе кэш),
  `questions_count` и `shuffle_questions` применяются при старте билета;
- лог диалога переживает перезапуск приложения: сообщения пишутся в SwiftData
  (`OutboxDialogMessageEntity`) и поднимаются в `TestSessionViewModel.startSession()`
  и при переходе между вопросами, а затем уходят в снимок попытки;
- экран результата показывает **только серверные** `percent`, `gradeCode`,
  `earnedPoints`, `maxPoints`, `needsReview`; локальная оценка не считается.
  Если сервер ещё не оценил попытку, процент показывается как «—», а подпись
  сообщает, что итог появится после проверки;
- отдельный вид журнала диалога (`DialogLogView`: вопрос → ответ → комментарий ИИ)
  на экране результата студента и в карточке попытки у преподавателя
  (`AdminAttemptDetailView`, `GET /api/mobile/attempts/{id}` с `messages`);
- навигация по вопросам: сетка «Вопрос N из M» + полоса прогресса у обоих брендов
  (в РИТГ появилась такая же сетка, как в ВТ, — пропущенные вопросы можно открыть
  повторно), флажки вопросов и таймер;
- история попыток `GET /api/mobile/attempts`, профиль (ФИО, почта, роль, направление);
- материалы: студент читает `GET /api/mobile/subjects/{id}/materials` (не
  менеджерский маршрут, 403 больше нет), скачивание — `/materials/{id}/download`;
  в админ-панели материал можно скачать и открыть в share sheet из карточки
  дисциплины;
- админ-панель: дисциплины (создание/удаление/настройки), вопросы и ключевые пункты
  (CRUD), материалы (загрузка/скачивание/удаление), модели и промпты ИИ,
  пользователи (создание/удаление), результаты попыток с разбором и журналом;
- pull-to-refresh на дашборде, истории, админке и экране дисциплины.

## Контракт экзамена v2 (`docs/exam-flow.md`) — что iOS делает и чего ждёт

Реализовано на клиенте:

- `GET /api/mobile/directions` — регистрация и смена направления;
- `GET /api/mobile/subjects/{id}/questions` — банк вопросов студента;
- `GET /api/mobile/subjects/{id}/materials` и `/api/mobile/materials/{id}/download`;
- `GET /api/mobile/attempts` (фильтр `subject_id`), `GET /api/mobile/attempts/{id}`
  (карточка + `messages`); вопросы попытки читаются из серверного `questions`
  (модель v2), а при его отсутствии — из снимка `result.questions`
  (совместимость с Android/веб и старыми сборками);
- `POST /api/mobile/attempts` — офлайн-снимок: клиент присылает вопросы, ответы,
  статусы и `messages`, но **не** присылает `percent`/`grade_code`/
  `earned_points`; показывает то, что вернёт сервер (§5.2).

Серверный сценарий (§5.1) — переход запланирован, но iOS его пока не использует,
чтобы не ломать работающий офлайн-путь:

- `POST /api/mobile/attempts/start` (`{"subject_id": ...}`),
  `PATCH /api/mobile/attempts/{id}/questions/{position}` (`{"answer": ...}` или
  `{"skip": true}`), `POST /api/mobile/attempts/{id}/complete`,
  `GET /api/mobile/attempts/{id}/messages` — серверный экзамен с N вопросами,
  пропусками и возвратом к вопросу. Пока билет собирается на клиенте: если банк
  меньше `questions_count`, показываются все доступные вопросы (генерацию
  недостающих вопросов по материалу делает сервер, §3);
- лог диалога iOS сейчас читает внутри `GET /api/mobile/attempts/{id}`
  (`messages`), отдельный `/messages` не вызывает.

## Ограничения и известные пробелы

- **Оценка считается на сервере, и iOS на это рассчитывает.** Приложение больше
  не отправляет `percent`/`grade_code`/`earned_points` и не считает их само.
  Backend обязан пересчитать попытку при `POST /api/mobile/attempts` и вернуть
  их (§5.2); иначе в веб-админке и в истории попытка останется без процента
  (iOS при этом честно показывает «Ожидает проверки»).
- **Серверный старт попытки не используется.** Маршруты `POST /api/mobile/attempts/start`,
  `PATCH .../questions/{position}`, `POST .../complete` описаны в §5.1 контракта;
  iOS пока работает через офлайн-снимок (`POST /api/mobile/attempts`), потому что
  это единственный путь, который поддерживается и старыми сборками приложения.
  Переход на серверные вопросы/пропуски — отдельная задача.
- **Локальной проверки ответа ИИ нет.** iOS не вызывает
  `/api/mobile/evaluate-answer` и `/api/mobile/ai/evaluate-answer`: ответы
  сохраняются локально, а итоговую проверку выполняет сервер после
  `POST /api/mobile/attempts`. До получения баллов вопрос и итог попытки
  показываются как «Ожидает проверки».
- `GET /api/mobile/attempts` фильтрует по `subject_id` на сервере — iOS больше
  не фильтрует список локально для истории, но в админке оставлена страховка.
- Нет push-уведомлений, фоновой синхронизации и оффлайн-отправки попыток:
  завершённая попытка уходит на сервер сразу, при ошибке — при следующем завершении.
- **Сборка не проверялась в среде без macOS/Xcode**: `xcodebuild` здесь не
  запускался, корректность проверена статически по коду (правки `.pbxproj`
  сверены с окружением: секции, ссылки, фазы сборки).

## Сборка и тесты (macOS)

```bash
xcodebuild -project ios/AssessmentApp.xcodeproj -scheme AssessmentApp_VT \
  -destination 'generic/platform=iOS Simulator' build

xcodebuild -project ios/AssessmentApp.xcodeproj -scheme AssessmentApp_VT \
  -destination 'generic/platform=iOS Simulator' test

xcodebuild -project ios/AssessmentApp.xcodeproj -scheme AssessmentApp_RITG \
  -destination 'generic/platform=iOS Simulator' build
```

Подпись: `CODE_SIGN_STYLE = Automatic`, `DEVELOPMENT_TEAM = 5ZUW2Y5H3P`; для своего
аккаунта замените team в Signing & Capabilities обоих app-таргетов.
