# ai-agent

HTTP-сервис ИИ: нарезает учебные материалы, генерирует вопросы и проверяет
ответы. Модель работает **в облаке** через OpenAI-совместимый API; локальная модель
и GPU не требуются.

## Настройки (только окружение)

| Переменная | По умолчанию | Смысл |
|---|---|---|
| `LLM_API_URL` | `https://openai.bothub.chat/v1` | OpenAI-совместимый шлюз |
| `LLM_API_KEY` | — (обязательна) | ключ модели; в git не попадает |
| `LLM_MODEL` | `qwen3.7-plus` | модель по умолчанию |
| `LLM_JSON_MODE` | `schema` | `schema` → `json_schema`, `object` → `json_object` |
| `LLM_TIMEOUT` | `600` | таймаут одного запроса, секунды |
| `LLM_MAX_TOKENS_GENERATION` | `8000` | лимит генерации (вместе с рассуждениями) |
| `LLM_MAX_TOKENS_GRADING` | `4000` | лимит проверки |
| `AI_LANGUAGE` | `Russian` | язык вопросов и комментариев |
| `AI_AGENT_TOKEN` | — | внутренний токен backend ↔ ai-agent |

Модель и промпт может переопределить backend: он передаёт `model`, `prompt` и
`prompt_version` из админки (таблицы `ai_models`, `prompt_versions`).

## Эндпоинты

- `GET /health` — `{status, provider, model, configured}` без ключа.
- `POST /materials/prepare` — загрузка файла, очистка текста, нарезка на фрагменты.
- `POST /questions/generate` — вопрос + 2–4 ключевых пункта с цитатами.
- `POST /answers/grade` — оценка ответа по ключевым пунктам (`full/partial/none`).

Все, кроме `/health`, требуют заголовок `X-Internal-Token`.

## Запуск

```bash
export LLM_API_KEY=...
export AI_AGENT_TOKEN=...
uvicorn api:app --host 0.0.0.0 --port 8100
```

В Docker это делает `compose.yaml`; ключ подставляется из `.env` корня проекта.

## Проверка без запуска сервера

```bash
LLM_API_KEY=... python tools/check_cloud_ai.py
```

Скрипт генерирует вопрос по тестовому фрагменту и проверяет хороший и пустой
ответы — удобно, чтобы убедиться, что ключ и модель рабочие.
