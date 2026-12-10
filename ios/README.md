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
├── AssessmentApp-VT-Info.plist         # Info.plist бренда «Кафедра ВТ»
├── AssessmentApp-RITG-Info.plist       # Info.plist бренда «РИТГ»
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
├── AssessmentAppTests/                 # unit-тесты (Swift Testing)
└── AssessmentAppUITests/               # UI-тесты (XCTest)
```

Минимальная версия — iOS 18.0 (`IPHONEOS_DEPLOYMENT_TARGET` таргетов приложения).

## Два бренда — две схемы

Кодовая база одна, бренд выбирается таргетом и схемой:

| Схема / таргет | Bundle ID | Название на экране | Отличие в коде |
|---|---|---|---|
| `AssessmentApp_VT` | `ru.vt.AssessmentApp` | «Кафедра ВТ» | `OrganizationBrand.vtDepartment` (без флага) |
| `AssessmentApp_RITG` | `ru.ritg.AssessmentApp` | «РИТГ» | `SWIFT_ACTIVE_COMPILATION_CONDITIONS = RITG` → `#if RITG` → `OrganizationBrand.ritg` |

Бренд влияет на тему, подписи («Дисциплины» / «Модули», «Зачёт/Экзамен» / «Аттестация»),
иконку (`AppIcon` / `AppIcon_RITG`), Info.plist и Release-домен сервера.
Локальные кэши брендов не пересекаются: SwiftData хранит
`AssessmentCache_<бренд>.sqlite`.

## Как указать адрес backend

Приоритет (первое найденное значение побеждает), см. `App/AppEnvironment.swift`:

1. **`UserDefaults` → `override_api_base_url`** — рантайм-переопределение. Удобно
   подсунуть через аргумент запуска в Xcode (Edit Scheme → Run → Arguments →
   Arguments Passed On Launch): `-override_api_base_url http://192.168.1.20:8000`.
   Пустая строка игнорируется.
2. **Info.plist → `API_BASE_URL`** = `$(API_BASE_URL)`: плейсхолдер раскрывается
   build-настройкой при сборке (`GENERATE_INFOPLIST_FILE` + `INFOPLIST_FILE`).
3. **Build setting `API_BASE_URL`** (User-Defined, у каждого app-таргета отдельно):
   - Debug — `http://127.0.0.1:8000` (симулятор видит backend на хосте);
   - Release — пусто (`""`), тогда `AppEnvironment` берёт прод-домен бренда:
     `https://vt.ai-assessment.ru` или `https://ritg.ai-assessment.ru`.

Release-сборка должна ходить только по HTTPS; в Debug локальный `http://127.0.0.1`
разрешён блоком `NSAppTransportSecurity → NSAllowsLocalNetworking` в обоих plist.

Для физического устройства укажите LAN-адрес машины (`http://<ip>:8000`) через
build setting или `override_api_base_url` — `127.0.0.1` на телефоне указывает на сам телефон.

## Запуск

```bash
cp .env.example .env
docker compose up --build
```

Проверьте API: <http://localhost:8000/api/health>, веб: <http://localhost:3000>.
Первый администратор создаётся сидером: **`admin@ulstu.ru` / `Vt#Admin2026`**
(переопределяется `MOBILE_FIRST_ADMIN_EMAIL/PASSWORD`; смените пароль).

На macOS:

1. Откройте `ios/AssessmentApp.xcodeproj`.
2. Выберите схему `AssessmentApp_VT` или `AssessmentApp_RITG`.
3. Выберите симулятор iPhone и нажмите Run (⌘R).

`MOBILE_DEBUG_CODES=true` (только local/testing) возвращает код подтверждения
в ответе `POST /api/mobile/auth/register/request-code` (`debugCode`), и приложение
показывает его на экране ввода кода как «Dev-код сервера» — только в DEBUG-сборке.

## Что уже работает через `/api/mobile`

- вход, регистрация с 6-значным кодом, выход, удаление аккаунта;
- дашборд: `/bootstrap` (направления, дисциплины, банк вопросов, ИИ для менеджеров);
- прохождение попытки, отправка снимка и диалога в `POST /attempts`,
  экран результата с процентом, оценкой и разбором с сервера;
- попытка, завершённая в iOS, видна в веб-админке: процент, оценка и ответы
  (`result.questions[].answer/score` пишутся в общем для Android и веба формате);
- история попыток `GET /attempts`;
- профиль (ФИО, почта, роль, направление);
- админ-панель: дисциплины (создание/удаление/настройки), вопросы и ключевые пункты
  (CRUD), материалы (загрузка/скачивание/удаление), модели и промпты ИИ,
  пользователи (создание/удаление), результаты попыток;
- pull-to-refresh на дашборде, истории, админке и экране дисциплины.

## Ограничения и известные пробелы backend

- **Материалы для студента.** В `/api/mobile` есть только менеджерский маршрут
  `GET /admin/subjects/{id}/materials`; публичного `GET /api/mobile/subjects/{id}/materials`
  нет, поэтому студент видит пустой список (iOS использует менеджерский путь).
- **Промежуточная проверка ответа ИИ.** iOS вызывает `POST /api/mobile/ai/evaluate-answer`,
  которого в backend нет: ответ фиксируется локально, приложение показывает
  подсказку, а итог считается при завершении попытки.
- **Банк вопросов.** Студент получает вопросы только из `/bootstrap`; отдельного
  `GET /api/mobile/subjects/{id}/questions` нет.
- **Число вопросов в билете.** iOS показывает весь активный банк дисциплины;
  `questions_count` и `shuffle_questions` из настроек учитываются в карточке, но не
  ограничивают выборку (Android выбирает случайные N).
- **Оценка считается на клиенте.** Сервер сохраняет присланные `earned_points`,
  `percent`, `result` и не пересчитывает их; `source` попытки всегда `android`.
- **Список попыток.** `GET /api/mobile/attempts` не фильтрует по `subject_id`
  (iOS фильтрует локально); отдельного `GET /api/mobile/admin/attempts` нет.
- **Направления при регистрации.** Публичного справочника направлений в `/api/mobile`
  нет: до первого входа показывается кэш прошлой сессии или локальный список бренда,
  и такой «локальный» id на сервер не отправляется (иначе 422 «Направление не найдено»).
- Нет push-уведомлений, фоновой синхронизации и оффлайн-отправки попыток:
  завершённая попытка уходит на сервер сразу, при ошибке — при следующем завершении.
- Сборка не проверялась в среде без macOS/Xcode: `xcodebuild` здесь не запускался,
  корректность проверена статически по коду.

## Сборка и тесты (macOS)

```bash
xcodebuild -project ios/AssessmentApp.xcodeproj -scheme AssessmentApp_VT \
  -destination 'generic/platform=iOS Simulator' build

xcodebuild -project ios/AssessmentApp.xcodeproj -scheme AssessmentApp_VT \
  -destination 'generic/platform=iOS Simulator' test
```

Подпись: `CODE_SIGN_STYLE = Automatic`, `DEVELOPMENT_TEAM = 5ZUW2Y5H3P`; для своего
аккаунта замените team в Signing & Capabilities обоих app-таргетов.
