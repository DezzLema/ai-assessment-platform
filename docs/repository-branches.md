# Как собрана единая ветка

До объединения проект жил в пяти независимых ветках, каждая из которых знала
только свою часть. Сейчас всё собрано в одну ветку — **`main`**
(рабочее имя при сборке: `integration/all-clients`). В ней лежат backend,
web, ai-agent, оба Android-приложения и iOS.

## Что и откуда пришло

| Ветка-источник | Что дала | Куда попала |
|---|---|---|
| `feature/project-setup` | Laravel 12 + Nuxt 3 + PostgreSQL + Docker Compose, роли, предметы, попытки | `backend/`, `frontend/`, `compose.yaml` |
| `feature/android-vt` | Android-приложение ВТ | `mobile-android/app-vt/` |
| `feature/android-ritg` | Android-приложение РИТГ | `mobile-android/app-ritg/` |
| `feature/android-web-integration` | связка Android ВТ с backend: `/api/mobile`, `MobileSyncRepository`, Room-кэш, миграции 9→10→11, документация интеграции | база для объединения; `backend/app/Http/Controllers/Api/Mobile*`, `mobile-android/app-vt/.../data/remote/`, `docs/mobile-web-integration.md` |
| `feature/ios-app` | iOS-приложение (SwiftUI, два таргета ВТ/РИТГ) | `ios/` |
| `feature/ai-agent` | автономный прототип ИИ-агента (облачная модель + SQLite) | `ai-agent/legacy-standalone/` (архив, в работе не участвует) |
| `main` | только `README.md` | переписан |

Итоговая история сохраняет все исходные коммиты: слияния сделаны через
`git merge --no-ff`, поэтому `git log --graph` показывает, откуда пришла каждая
часть.

## Что было доделано после слияния

Слияние само по себе не делает клиенты совместимыми. После него:

1. **Android РИТГ подключён к общему API.** Раньше приложение работало только
   на `MockRepository` и Room. Добавлены слой `data/remote/` (Retrofit,
   Sanctum-токен в `EncryptedSharedPreferences`), `MobileSyncRepository`,
   миграция Room 7→8 (`externalId`, `syncedAt`, `resultJson`, таблица
   `directions`) и обновление данных при запуске и возврате в приложение.
   Адрес API задаётся при сборке (`-PAPI_BASE_URL`).
2. **iOS приведён к реальному контракту backend.** Запросы были в camelCase,
   а Laravel ждёт snake_case (регистрация не проходила вовсе, часть полей
   предмета молча игнорировалась). Исправлены DTO, пути admin-эндпоинтов,
   значения `purpose` ИИ (`evaluation` вместо несуществующего `grading`),
   формат снимка попытки — теперь ответы iOS видны в веб-панели. Убрана
   «markdown-порча» в `API_BASE_URL` (`project.pbxproj`) и добавлен ключ
   `API_BASE_URL` в `Info.plist`.
3. **Материалы перестали «раздваиваться».** Загрузка из веб-админки писала
   только поля предмета, а мобильные клиенты читают таблицу `materials` (и
   наоборот). Теперь оба пути пишут обе стороны, а нарезка материала для ИИ
   включена по умолчанию.
4. **Каталог предметов одинаков для всех.** Веб-каталог фильтровал только
   `is_active`, мобильный — ещё и `status = published`, поэтому архивный
   предмет оставался у веба и исчезал на телефоне. Условия выровнены.
5. **Добавлены недостающие мобильные маршруты:** публичный справочник
   направлений с UUID, вопросы и материалы предмета для студента, фильтр
   попыток по предмету/статусу, поле `source` (android/ios/web).
6. **Свежесть данных.** Веб-админка опрашивает сервер каждые 25 с (только при
   активной вкладке) и имеет кнопку обновления; Android обновляется при старте,
   при возврате в приложение и по таймеру, пока экран активен; iOS —
   pull-to-refresh.
7. **iOS- и Android-приложения не используют моки в рабочих сценариях:**
   авторизация, данные и админские операции идут через `Remote*`/`MobileSync`
   слои; локальные заглушки остались только для превью и тестов.

## Что делать со старыми ветками

Они больше не нужны для работы и остаются только как история:

```bash
# локальные копии
git branch -D feature/android-web-integration feature/android-vt feature/android-ritg feature/ios-app feature/ai-agent feature/project-setup
# удалённые (если не нужны как архив)
git push origin --delete feature/android-web-integration feature/android-vt feature/android-ritg feature/ios-app feature/ai-agent feature/project-setup
```

Удалять удалённые ветки не обязательно: содержимое уже в `main`, а история
коммитов сохранена в слияниях. Перед удалением убедитесь, что `main` запушен.

## Ветка `main`

`main` был «Initial commit» и являлся предком всех веток, поэтому объединение
выполнено без force-push: `main` перемотнут на итоговую ветку.

```bash
git switch main
git merge --ff-only integration/all-clients   # уже выполнено
git push origin main
```
