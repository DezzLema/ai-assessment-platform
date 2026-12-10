# Экзаменационное ядро: контракт v2

Документ фиксирует, как устроена попытка после переработки: вопросы, прогресс,
пропуски, сроки, оценка и логирование диалога. Он обязателен для backend, web,
Android (оба приложения) и iOS — все клиенты работают с одной моделью.

## 1. Принципы

1. **Сервер выбирает вопросы и считает баллы.** Клиент показывает UI, отправляет
   ответы и получает авторитетный результат. Клиентские `percent`/`earned_points`/
   `grade_code` больше не принимаются как истина.
2. **Попытка — это набор вопросов**, а не один вопрос. У каждого вопроса свой
   статус: `not_answered`, `answered`, `skipped`.
3. **Можно пропускать и возвращаться.** Пропуск фиксируется статусом, возврат —
   повторным ответом на тот же вопрос, пока попытка не завершена.
4. **Сроки проверяет сервер:** окно доступа, длительность, лимит попыток.
5. **Диалог логируется:** вопрос (assistant), ответ пользователя (user),
   комментарий модели (assistant) — в `attempt_messages`.
6. **Офлайн допустим, но не авторитетен:** клиент может завершить попытку
   локально и дослать снимок; сервер пересчитает баллы сам.

## 2. Модель данных

`attempt_questions` (новая таблица):

| Поле | Тип | Смысл |
|---|---|---|
| `id` | uuid | публичный id вопроса попытки |
| `assessment_attempt_id` | fk | попытка |
| `question_id` | fk nullable | вопрос из банка (null для сгенерированного) |
| `position` | int | 1..N, порядок в попытке |
| `text` | text | снимок формулировки |
| `points` | json | снимок ключевых пунктов `[{position,text,quote,weight}]` |
| `max_score` | decimal | максимум за вопрос |
| `status` | string | `not_answered` / `answered` / `skipped` |
| `answer` | text nullable | ответ пользователя |
| `score` | decimal nullable | балл после проверки |
| `feedback` | text nullable | комментарий модели |
| `answered_at`, `skipped_at`, `visited_at` | timestamps | история действий |
| `source` | string | `bank` / `generated` / `client` |

Снимок нужен, чтобы попытка не зависела от последующих правок банка.

## 3. Общие правила

- Попытка активна, пока `now < expires_at`; после — `expired`.
- `expires_at = min(started_at + duration_minutes, available_until)`.
- Окно доступа: `now >= available_from` и `now <= available_until` (если заданы).
- Лимит попыток: количество завершённых попыток < `max_attempts` (если задано).
- Если есть незавершённая активная попытка — возвращается она (не создаётся новая).
- Вопросы: активные вопросы предмета (`status=active`, не удалённые), перемешанные
  при `shuffle_questions`, в количестве `questions_count`; если банк пуст —
  генерируются через ai-agent по фрагментам материала (до `questions_count`),
  если материала нет — 422 `no_questions`.
- Ответ на вопрос проверяет облачная модель (`/answers/grade`): по каждому
  ключевому пункту она возвращает `full/partial/none` и короткую цитату.
  Балл = сумма весов зачтённых пунктов / сумма всех весов × `max_score`.
  Если ИИ недоступен, для вопросов с пунктами работает детерминированная
  сверка по словам; без пунктов балл `null`, `needs_review=true`.
- Итог: `earned_points` = сумма баллов, `max_points` = сумма `max_score`,
  `percent` = earned/max×100, `grade_code` по порогам (`passing_score`, шкала
  5/4/3/2 — для РИТГ тот же процент, отображение бренда на клиенте).
- Завершение: неотвеченные вопросы получают 0; `status=graded`.

## 4. Web API (`/api`)

### 4.1. Старт попытки

`POST /api/subjects/{subject}/attempts` — существующий путь, новое поведение.

Ответ `201` (или `200`, если вернулась незавершённая попытка):

```json
{"data": {
  "id": "<uuid>", "subjectId": "<uuid>", "status": "in_progress",
  "startedAt": "2026-12-10T10:00:00Z", "expiresAt": "2026-12-10T10:20:00Z",
  "questionsCount": 10, "answeredCount": 0, "skippedCount": 0,
  "currentPosition": 1,
  "questions": [
    {"position": 1, "id": "<uuid>", "text": "...", "maxScore": 1.0,
     "status": "not_answered", "answer": null, "score": null, "feedback": null}
  ]
}}
```

Ошибки: `422` `window_closed`, `422` `no_questions`, `422` `attempts_exhausted`,
`503` `ai_unavailable`.

### 4.2. Ответ / пропуск

`PATCH /api/attempts/{attempt}/questions/{position}`

```json
{"answer": "текст ответа"}    // ответить
{"skip": true}                // пропустить
```

Правила: только владелец, только `in_progress`, только до `expires_at`.
Повторный ответ перезаписывает предыдущий и пересчитывает балл.
Ответ `200` — обновлённый вопрос + новые счётчики:

```json
{"data": {
  "question": {"position": 1, "status": "answered", "score": 0.75,
               "feedback": "...", "answer": "..."},
  "answeredCount": 1, "skippedCount": 0, "currentPosition": 2
}}
```

### 4.3. Получение попытки

`GET /api/attempts/{attempt}` — та же структура, что в §4.1, плюс `messages`
(лог диалога) и `remainingSeconds`.

### 4.4. Завершение

`POST /api/attempts/{attempt}/complete`

```json
{"data": {
  "id": "<uuid>", "status": "graded",
  "earnedPoints": 7.5, "maxPoints": 10, "percent": 75, "gradeCode": "4",
  "needsReview": false, "questionsCount": 10, "answeredCount": 8,
  "skippedCount": 1, "unansweredCount": 1,
  "questions": [ "...как в §4.2..." ]
}}
```

### 4.5. Статистика (admin, teacher)

`GET /api/admin/stats?subject_id=&direction_id=&from=&to=`

```json
{"data": {
  "totals": {"attempts": 42, "students": 17, "averagePercent": 71.4,
             "gradeDistribution": {"5": 8, "4": 15, "3": 12, "2": 7},
             "needsReview": 3},
  "subjects": [{"id": "<uuid>", "title": "...", "attempts": 10,
                "averagePercent": 68.1, "students": 6}],
  "students": [{"id": "<uuid>", "fullName": "...", "attempts": 3,
                "averagePercent": 74.0, "bestPercent": 90, "lastAttemptAt": "..."}]
}}
```

### 4.6. Прочее для web

- `GET /api/attempts` — как раньше (плоский список для экрана «Все попытки»),
  добавить фильтры `subject_id`, `status`, `user_id`, `from`, `to`, `per_page`.
- `GET /api/attempts/export` — выгрузка результатов в CSV с учётом фильтров (admin/teacher).
- `PATCH /api/admin/users/{user}` — ФИО и направление (admin).
- `POST /api/me/password` — смена своего пароля (`current_password`,
  `password`, `password_confirmation`), отзывает остальные токены.
- `GET /api/mobile/directions` — публичный справочник (уже есть), использовать
  на веб-регистрации.

## 5. Mobile API (`/api/mobile`)

### 5.1. Серверный экзамен (предпочтительный путь)

- `POST /api/mobile/attempts/start` `{"subject_id": "<uuid>"}` → как §4.1.
- `PATCH /api/mobile/attempts/{id}/questions/{position}` → как §4.2.
- `GET /api/mobile/attempts/{id}` → как §4.3.
- `POST /api/mobile/attempts/{id}/complete` → как §4.4.

Пути `/api/mobile/attempts` (список) и `/api/mobile/attempts/{id}` (карточка)
сохраняются.

### 5.2. Офлайн-снимок (совместимость, пересчёт на сервере)

`POST /api/mobile/attempts` — клиент присылает готовую попытку (как сейчас),
но сервер:

1. создаёт/обновляет попытку и `attempt_questions` (source=`client`);
2. **сам** проверяет каждый ответ и считает `score`, `earned_points`, `percent`,
   `grade_code`;
3. игнорирует клиентские `earned_points`, `percent`, `grade_code`;
4. сохраняет `messages` (лог диалога) как есть.

В ответе — авторитетные цифры. Клиент обязан показать именно их.

### 5.3. Генерация вопросов по материалу (admin/teacher)

Генерация асинхронная: вопросы создаются в фоне (`GenerateQuestionsJob`,
контейнер `worker`), поэтому экран или приложение можно закрыть.

- `POST /api/mobile/admin/subjects/{id}/questions/generate` `{"count": 5}` →
  **202** `{"data": {"jobId": "...", "status": "queued", "requested": 5,
  "created": 0, "error": null}}`.
- `GET /api/mobile/admin/questions/generate/{jobId}` → статус задачи:
  `queued` / `running` / `done` / `failed`, поля `requested`, `created`
  (сколько вопросов уже сохранено) и `error`.

Клиент опрашивает статус раз в 1–2 секунды и показывает прогресс
`created/requested`; по `done` перечитывает банк. Вопросы создаются группами
по числу воркеров, и каждая группа сохраняется сразу: если следующая группа
упадёт (таймаут или обрыв связи с моделью), уже созданные вопросы останутся в
банке. В этом случае задача завершается `done`, `created` показывает, сколько
сохранено, а `error` — что именно не удалось. `skipped` — сколько вопросов
модель предложила повторно (они уже были в банке).

Вопросов может оказаться меньше запрошенного, если в материале мало фрагментов:
на один фрагмент приходится ограниченное число вопросов (`QUESTIONS_PER_CHUNK`).

### 5.4. Материалы и диалог

- `GET /api/mobile/subjects/{id}/materials` — материалы предмета для студентов
  (только опубликованный и активный предмет).
- `GET /api/mobile/materials/{id}/download` — скачивание; студенту доступны
  только материалы опубликованных предметов.
- `GET /api/mobile/attempts/{id}/messages` — лог диалога попытки.

## 6. Правила ролей

| Действие | admin | teacher | student |
|---|---|---|---|
| Создать/удалить предмет | ✓ | ✗ | ✗ |
| Изменить предмет, дедлайн, число вопросов | ✓ | ✓ | ✗ |
| Загрузить/скачать материал | ✓ | ✓ | только материалы доступных предметов |
| Вопросы: создать/изменить/удалить/сгенерировать | ✓ | ✓ | ✗ |
| Модель ИИ и промпты | ✓ | ✓ | ✗ |
| Пользователи: создать/удалить/роль | ✓ | ✗ | ✗ |
| Пользователи: просмотр списка | ✓ | ✓ | ✗ |
| Результаты и статистика | ✓ | ✓ | только свои |
| Удалить чужую попытку | ✓ | ✗ | ✗ |

Правила проверяются на сервере; UI лишь скрывает недоступное.

## 7. Что ожидается от клиентов

- Web: экран экзамена с «Вопрос N из M», полосой прогресса, навигацией по
  вопросам (включая пропущенные), таймером и кнопкой «Завершить»; лог диалога;
  панель преподавателя; блок статистики.
- Android/iOS: серверные вопросы и авторитетные баллы; сохранение прогресса
  (черновики), журнал диалога, скачивание материалов.
- Все клиенты: показывать `percent`/`grade_code` из ответа сервера, а не считать
  сами.
