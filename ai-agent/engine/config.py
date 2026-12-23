"""Настройки ai-agent.

Значения взяты из ветки `feature/ai-agent` (её config.py считаем актуальным
источником настроек): модель, параметры вызовов, размеры фрагментов, число
воркеров и язык. Отличаются только пути к БД — в основном проекте данные
живут в PostgreSQL за backend, а не в локальном SQLite.

Секретов в коде нет. Ключ модели берётся из окружения (`LLM_API_KEY`), а если
администратор задал ключ в админке — он приходит заголовком на время запроса
и перекрывает значение из окружения.
"""

import os
from contextvars import ContextVar


def _int(name: str, default: int) -> int:
    try:
        return int(os.getenv(name, str(default)))
    except ValueError:
        return default


def _float(name: str, default: float) -> float:
    try:
        return float(os.getenv(name, str(default)))
    except ValueError:
        return default


# --- Провайдер модели -------------------------------------------------------
# DeepSeek по умолчанию: официальный OpenAI-совместимый API. Любой другой
# OpenAI-совместимый шлюз подключается заменой LLM_API_URL и LLM_MODEL в .env.
API_URL = os.getenv("LLM_API_URL", "https://api.deepseek.com")
MODEL = os.getenv("LLM_MODEL", "deepseek-flash")
# Ключ из окружения — основной способ настройки при развёртывании.
API_KEY = (os.getenv("LLM_API_KEY") or "").strip()
# Ключ из админки приходит заголовком на время одного HTTP-запроса и
# перекрывает ключ из окружения (нужен, чтобы менять ключ без рестарта).
_request_api_key: ContextVar[str | None] = ContextVar("request_api_key", default=None)


def set_request_api_key(value: str | None):
    return _request_api_key.set((value or "").strip() or None)


def reset_request_api_key(token) -> None:
    _request_api_key.reset(token)


def current_api_key() -> str:
    """Ключ запроса (админка), иначе ключ из окружения."""
    return (_request_api_key.get() or API_KEY or "").strip()
# "object" — json_object: так работают все OpenAI-совместимые провайдеры,
# включая DeepSeek. "schema" — json_schema для тех, кто её поддерживает
# (при отказе сервера клиент сам переходит на "object").
API_JSON_MODE = os.getenv("LLM_JSON_MODE", "object")
TIMEOUT = _int("LLM_TIMEOUT", 600)
REQUEST_ATTEMPTS = _int("LLM_REQUEST_ATTEMPTS", 4)


def _thinking_extra() -> dict:
    """Режим рассуждений для провайдеров, которые его понимают (DeepSeek).

    Пустое значение ничего не отправляет: для прочих шлюзов лишнее поле
    в теле запроса может привести к ошибке 400.
    """
    mode = (os.getenv("LLM_THINKING") or "").strip().lower()

    if mode in {"enabled", "disabled"}:
        return {"thinking": {"type": mode}}

    return {}


THINKING = _thinking_extra()

# Параметры вызовов. max_tokens считается вместе с рассуждениями модели.
GENERATION = {
    "max_tokens": _int("LLM_MAX_TOKENS_GENERATION", 8000),
    "temperature": _float("LLM_TEMPERATURE_GENERATION", 0.6),
    "extra": dict(THINKING),
}

GRADING = {
    "max_tokens": _int("LLM_MAX_TOKENS_GRADING", 4000),
    "temperature": _float("LLM_TEMPERATURE_GRADING", 0.2),
    "extra": dict(THINKING),
}

# --- Обработка материалов ---------------------------------------------------
# Пути относятся к автономному прототипу и в сервисе не используются:
# материалы и вопросы хранит backend (PostgreSQL).
DB_PATH = "exam.db"
PREVIEW_PATH = "preview.txt"
MATERIAL_PATH = "book.pdf"
MATERIAL_ID = None

N_QUESTIONS = _int("AI_N_QUESTIONS", 3)
BANK_QUESTIONS = _int("AI_BANK_QUESTIONS", 12)
QUESTIONS_PER_CHUNK = _int("AI_QUESTIONS_PER_CHUNK", 3)
CHARS_PER_QUESTION = _int("AI_CHARS_PER_QUESTION", 600)

# "the same language as the material" — как в ветке feature/ai-agent.
LANGUAGE = os.getenv("AI_LANGUAGE", "the same language as the material")

CHUNK_MAX_CHARS = _int("AI_CHUNK_MAX_CHARS", 1800)
MIN_CHUNK_CHARS = _int("AI_MIN_CHUNK_CHARS", 250)
MAX_ATTEMPTS = _int("AI_GENERATION_ATTEMPTS", 3)
MIN_POINTS = _int("AI_MIN_POINTS", 2)

# Схема генерации: "checked" — ответ первым + слепая самопроверка (selfcheck.py),
# "legacy" — старый однопроходный вариант. Пользовательский промпт из админки
# всегда идёт по legacy: он заменяет системный промпт целиком.
SCHEME = os.getenv("AI_SCHEME", "checked").strip().lower()

# Слепая проверка: модель отвечает на вопрос, не видя заготовленного ответа.
SELFCHECK = {
    "max_tokens": _int("LLM_MAX_TOKENS_VERIFY", 3000),
    "temperature": _float("LLM_TEMPERATURE_VERIFY", 0.2),
    "extra": dict(THINKING),
}
SELFCHECK_MIN_COVERAGE = _float("AI_SELFCHECK_MIN_COVERAGE", 0.5)
SELFCHECK_ATTEMPTS = _int("AI_SELFCHECK_ATTEMPTS", 3)

# Сколько вопросов строится одновременно (как WORKERS в ветке).
WORKERS = _int("AI_WORKERS", 4)


def resolve_model(model: str | None = None) -> str:
    """Модель из запроса (админка) либо модель из окружения."""
    if isinstance(model, str) and model.strip():
        return model.strip()
    return MODEL


def is_configured() -> bool:
    """Задан ли ключ доступа к облачной модели (окружение или админка)."""
    return bool(current_api_key())


def provider_name() -> str:
    """Короткое имя провайдера для /health и логов (без ключа)."""
    host = API_URL.split("://", 1)[-1].split("/", 1)[0]
    return host or "cloud"
