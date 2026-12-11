# Веб-версия: паритет с Android

Веб (`frontend/app.vue`, Nuxt 3) повторяет экраны и действия Android-приложений
`app-vt` и `app-ritg`. Данные общие: веб и приложения работают с одним API и
одной базой, поэтому изменения видны везде без отдельной синхронизации.

## Экраны

| Экран | Что делает | Android-аналог |
|---|---|---|
| Обзор | приветствие, каталог дисциплин, статистика (для staff) | `DisciplinesScreen` |
| Дисциплина | материалы с скачиванием, лучший результат, история, старт | `DisciplineDetailScreen` |
| Экзамен | таймер, навигатор, ответ/пропуск, голос, журнал диалога, завершение | `ExamScreen` |
| Результаты | список попыток, фильтры, экспорт CSV, разбор по вопросам | `ExamScreen` (итог), `AdminResultsTab` |
| Профиль | ФИО, направление, пароль, удаление аккаунта | `ProfileScreen` |
| Вход/регистрация | вход, регистрация с кодом, согласие на ПД | `LoginScreen`, `RegisterScreen`, `VerifyEmailScreen` |
| Предметы | CRUD, статусы, дедлайн, «доступ с», проходной балл | `AdminPanelScreen`, `EditSubjectDialog` |
| Вопросы и ИИ | банк вопросов, правка пунктов и весов, материалы, генерация с прогрессом, модели и промпты | `AdminPanelScreen`, `GenerateQuestionsDialog`, `MaterialsDialog`, `AiSettingsTab` |
| Пользователи | создание, роли, направления, удаление | `AdminPanelScreen` |

## Какие API использует веб

- сессия: `/api/login`, `/api/register/*`, `/api/me`;
- профиль: `PATCH /api/mobile/me`, `POST /api/mobile/me/password`,
  `POST /api/mobile/auth/delete-account`;
- студент: `/api/subjects`, `/api/subjects/{id}/attempts`,
  `/api/mobile/subjects/{id}/materials`, `/api/attempts*`;
- админ: `/api/admin/*` и `/api/mobile/admin/*` — те же маршруты, что у Android,
  включая `PATCH .../questions/{qid}` и `POST .../questions/generate`.

## Проверка

```powershell
# сборка веба
cd frontend; npm run build

# бэкенд
cd backend; php artisan test
```

Ручной сценарий: войти админом → создать предмет и вопрос → выдать студенту →
студент проходит попытку → в «Результатах» открыть разбор (балл, комментарий
модели, покрытые пункты) → изменить вопрос на вебе и убедиться, что в Android
после обновления тот же текст.

## Что осталось из Android-функций

- отмена и история фоновой генерации (на сервере пока нет отмены);
- группировка статистики по направлениям (в Android — `ResultsAggregator`);
- demo-код подтверждения на вебе (сервер отдаёт его только мобильному
  debug-режиму);
- офлайн-режим — только для приложений, вебу не нужен.
