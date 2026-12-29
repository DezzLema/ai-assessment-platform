"""Настройки ai-agent: модель, параметры вызовов, размеры фрагментов, воркеры.

Секретов в коде нет: ключ модели задаётся только в окружении (LLM_API_KEY).
"""

import os


# Целое число из окружения или значение по умолчанию.
def _int(name: str, default: int) -> int:
    try:
        return int(os.getenv(name, str(default)))
    except ValueError:
        return default


# Дробное число из окружения или значение по умолчанию.
def _float(name: str, default: float) -> float:
    try:
        return float(os.getenv(name, str(default)))
    except ValueError:
        return default


# Провайдер модели: по умолчанию DeepSeek, свой шлюз подключается через
# LLM_API_URL и LLM_MODEL в .env.
API_URL = os.getenv("LLM_API_URL", "https://api.deepseek.com")
MODEL = os.getenv("LLM_MODEL", "deepseek-flash")
# Ключ задаётся только в окружении (LLM_API_KEY): в интерфейсе он не вводится.
API_KEY = (os.getenv("LLM_API_KEY") or "").strip()


def current_api_key() -> str:
    """Ключ модели из окружения."""
    return API_KEY
# Режим JSON: object работает у всех OpenAI-совместимых провайдеров,
# schema — только там, где поддерживается.
API_JSON_MODE = os.getenv("LLM_JSON_MODE", "object")
TIMEOUT = _int("LLM_TIMEOUT", 600)
REQUEST_ATTEMPTS = _int("LLM_REQUEST_ATTEMPTS", 4)


def _thinking_extra() -> dict:
    """Режим рассуждений для провайдеров, которые его понимают (DeepSeek)."""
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

# Обработка материалов. Пути от прототипа: в сервисе материалы и вопросы
# хранит backend.
DB_PATH = "exam.db"
PREVIEW_PATH = "preview.txt"
MATERIAL_PATH = "book.pdf"
MATERIAL_ID = None

N_QUESTIONS = _int("AI_N_QUESTIONS", 3)
BANK_QUESTIONS = _int("AI_BANK_QUESTIONS", 12)
QUESTIONS_PER_CHUNK = _int("AI_QUESTIONS_PER_CHUNK", 3)
CHARS_PER_QUESTION = _int("AI_CHARS_PER_QUESTION", 600)

# Язык вопросов: по умолчанию язык материала.
LANGUAGE = os.getenv("AI_LANGUAGE", "the same language as the material")

CHUNK_MAX_CHARS = _int("AI_CHUNK_MAX_CHARS", 1800)
MIN_CHUNK_CHARS = _int("AI_MIN_CHUNK_CHARS", 250)
MAX_ATTEMPTS = _int("AI_GENERATION_ATTEMPTS", 3)
MIN_POINTS = _int("AI_MIN_POINTS", 2)

# Схема генерации: checked — ответ первым плюс слепая самопроверка, legacy —
# старый однопроходный вариант. Свой промпт из админки всегда идёт по legacy.
SCHEME = os.getenv("AI_SCHEME", "checked").strip().lower()

# Слепая проверка: модель отвечает на вопрос, не видя заготовленного ответа.
SELFCHECK = {
    "max_tokens": _int("LLM_MAX_TOKENS_VERIFY", 3000),
    "temperature": _float("LLM_TEMPERATURE_VERIFY", 0.2),
    "extra": dict(THINKING),
}
SELFCHECK_MIN_COVERAGE = _float("AI_SELFCHECK_MIN_COVERAGE", 0.5)
SELFCHECK_ATTEMPTS = _int("AI_SELFCHECK_ATTEMPTS", 3)

# Сколько вопросов строится одновременно.
WORKERS = _int("AI_WORKERS", 4)


def resolve_model(model: str | None = None) -> str:
    """Модель из запроса или из окружения."""
    if isinstance(model, str) and model.strip():
        return model.strip()
    return MODEL


def is_configured() -> bool:
    """Задан ли ключ доступа к модели."""
    return bool(current_api_key())


def provider_name() -> str:
    """Имя провайдера для /health и логов."""
    host = API_URL.split("://", 1)[-1].split("/", 1)[0]
    return host or "cloud"
