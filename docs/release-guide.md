# Сборка и публикация: Android и iOS

Короткий чек-лист, как получить подписанные сборки и что проверить перед
загрузкой в RuStore, Google Play и App Store. Юридические документы (политика
конфиденциальности, согласия) и тексты карточек магазинов — отдельный этап,
здесь только техника.

## 1. Android

### 1.1. Ключ подписи

Ключ и пароли **никогда не коммитятся**. Есть два равнозначных способа передать
их сборке.

Способ А — файл `keystore.properties` в корне приложения
(`mobile-android/app-vt/keystore.properties` или `.../app-ritg/keystore.properties`;
он в `.gitignore`):

```properties
storeFile=C:/keys/assessment-vt-release.jks
storePassword=...
keyAlias=assessment-vt
keyPassword=...
```

Способ Б — переменные окружения: `ANDROID_KEYSTORE_PATH`,
`ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`.

Создать ключ (один раз на бренд, хранить в защищённом месте и сделать бэкап):

```bash
keytool -genkeypair -v -keystore assessment-vt-release.jks \
  -alias assessment-vt -keyalg RSA -keysize 4096 -validity 10000
```

Если ключа нет, `assembleRelease` соберёт `app-release-unsigned.apk` и напишет
предупреждение — debug-сборки это не затрагивает.

### 1.2. Сборка

```powershell
# APK для RuStore / ручной установки
cd mobile-android/app-vt
.\gradlew.bat :app:assembleRelease -PAPI_BASE_URL=https://vt.example.ru

# AAB для Google Play
.\gradlew.bat :app:bundleRelease -PAPI_BASE_URL=https://vt.example.ru
```

То же для `app-ritg` (`ru.ritg.assessmentritg`). Артефакты:
`app/build/outputs/apk/release/` и `app/build/outputs/bundle/release/`.

`API_BASE_URL` для релиза обязателен: без него подставляется заглушка
`https://api.example.invalid`, и приложение не сможет связаться с сервером.
Cleartext HTTP в релизе запрещён (`network_security_config.xml`), поэтому адрес
должен быть `https://`.

### 1.3. Чек-лист перед загрузкой (Google Play / RuStore)

- [ ] `versionCode` увеличивается при каждой загрузке, `versionName` осмысленный.
- [ ] Сборка подписана ключом бренда; ключ и пароли не в git.
- [ ] `API_BASE_URL` указывает на рабочий HTTPS-домен.
- [ ] Иконка 512×512 и feature-graphic 1024×500 лежат в `store/` (у обоих
      приложений), скриншоты сняты на реальном флоу (вход, экзамен, результат).
- [ ] Удаление аккаунта доступно в приложении (Профиль → «Удалить аккаунт»).
- [ ] Разрешение на микрофон спрашивается только по действию пользователя, с
      объяснением; в манифесте `uses-feature microphone required="false"`.
- [ ] Нет рекламного идентификатора и трекинга — в консоли отметить
      «рекламный идентификатор не используется».
- [ ] Data safety (GP) и карточка данных (RuStore) заполнены: ФИО, e-mail,
      ответы и лог диалога, токен; шифрование в транзите.
- [ ] Возрастной рейтинг заполнен.
- [ ] Проверена установка release-сборки на чистом устройстве: вход, экзамен с
      пропусками, возврат, завершение, результат, удаление аккаунта.

## 2. iOS

Сборка выполняется только на macOS с Xcode; в этом репозитории она не
проверялась (нет macOS) — ниже то, что уже подготовлено в проекте и что нужно
сделать руками.

### 2.1. Что уже в проекте

- Два таргета из одной кодовой базы: `AssessmentApp_VT` (`ru.vt.AssessmentApp`) и
  `AssessmentApp_RITG` (`ru.ritg.AssessmentApp`).
- Иконки 1024×1024 для обоих таргетов (`Assets.xcassets/AppIcon*.appiconset`,
  PNG без альфы) — генерируются скриптом `tools/make_app_icons.py`.
- `PrivacyInfo.xcprivacy` (без трекинга, `UserDefaults`/CA92.1) подключён в оба
  таргета.
- `ITSAppUsesNonExemptEncryption = NO` в plist — вопрос экспортного контроля
  снимается при загрузке.
- `NSMicrophoneUsageDescription` и `NSSpeechRecognitionUsageDescription` — и в
  plist, и в build settings.
- Debug-конфигурация использует отдельные plist с `NSAllowsLocalNetworking`;
  Release — без послаблений ATS, только HTTPS.
- `override_api_base_url` (смена адреса сервера в рантайме) работает только в
  DEBUG.
- Тестовый таргет собирается против `AssessmentApp_VT`.

### 2.2. Сборка

```bash
cd ios
open AssessmentApp.xcodeproj
# 1. Выбрать схему AssessmentApp_VT или AssessmentApp_RITG
# 2. Signing & Capabilities: своя команда (DEVELOPMENT_TEAM) и профиль
# 3. Product → Archive → Distribute App → App Store Connect
```

`API_BASE_URL` для Release пуст — приложение уходит на прод-домен бренда
(`https://vt.ai-assessment.ru` / `https://ritg.ai-assessment.ru`,
`App/AppEnvironment.swift`). Если домены другие, задайте `API_BASE_URL` в
build settings схемы.

### 2.3. Чек-лист перед загрузкой (App Store)

- [ ] Иконка приложения видна в Xcode (не пустая) и совпадает с брендом.
- [ ] `CFBundleVersion` (build) увеличивается при каждой загрузке.
- [ ] Подпись и профиль настроены, архив собирается без ошибок.
- [ ] В App Store Connect заполнены Privacy Policy URL, App Privacy,
      возрастной рейтинг, язык, скриншоты, экспортный контроль.
- [ ] Удаление аккаунта доступно в приложении.
- [ ] Микрофон запрашивается по действию пользователя; тексты разрешений
      совпадают с реальным использованием (голосовой ответ и озвучка вопроса).
- [ ] Проверено на маленьком экране (iPhone SE / mini) и с крупным
      Dynamic Type: длинные вопросы и навигатор не ломают вёрстку.

## 3. Сервер

Перед публикацией приложений:

```bash
docker compose -f compose.yaml -f compose.prod.yaml up -d --build
```

- домены брендов и HTTPS — через Caddy (`RITG_DOMAIN`, `VT_DOMAIN`, `ACME_EMAIL`);
- `POSTGRES_PASSWORD`, `AI_AGENT_TOKEN` заданы и не дефолтные;
- `LLM_API_KEY` (ключ DeepSeek) задан, `LLM_API_URL` и `LLM_MODEL` — рабочие;
- `MOBILE_DEBUG_CODES=false` (иначе код подтверждения возвращается в API);
- пароли администраторов (`admin@ritg.ru`, `admin@ulstu.ru`) сменены со стандартного `Admin12345`;
- почта проверена реальным письмом с кодом;
- приложения указывают на домен своего бренда (`API_BASE_URL` при сборке).
