"""Настройки ai-agent: облачная модель через OpenAI-совместимый API.

Секретов в коде нет: ключ приходит только из окружения (`LLM_API_KEY`).
По умолчанию используется шлюз BotHub (`https://openai.bothub.chat/v1`) и
модель `qwen3.7-plus`, которые проект использовал в ветке `feature/ai-agent`.
"""

import os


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
API_URL = os.getenv("LLM_API_URL", "https://openai.bothub.chat/v1")
MODEL = os.getenv("LLM_MODEL", "qwen3.7-plus")
API_KEY = os.getenv("LLM_API_KEY", "")
# "schema" — JSON по схеме (response_format=json_schema), "object" — только
# json_object (схема добавляется в системное сообщение). При отказе сервера
# от схемы клиент сам переходит на "object" и запоминает это.
API_JSON_MODE = os.getenv("LLM_JSON_MODE", "schema")
TIMEOUT = _int("LLM_TIMEOUT", 600)
REQUEST_ATTEMPTS = _int("LLM_REQUEST_ATTEMPTS", 4)

# Параметры вызовов. max_tokens считается вместе с рассуждениями модели,
# поэтому для генерации запас больше, чем для проверки.
GENERATION = {
    "max_tokens": _int("LLM_MAX_TOKENS_GENERATION", 8000),
    "temperature": _float("LLM_TEMPERATURE_GENERATION", 0.6),
    "extra": {},
}

GRADING = {
    "max_tokens": _int("LLM_MAX_TOKENS_GRADING", 4000),
    "temperature": _float("LLM_TEMPERATURE_GRADING", 0.2),
    "extra": {},
}

# --- Обработка материалов ---------------------------------------------------
DB_PATH = "exam.db"
PREVIEW_PATH = "preview.txt"
MATERIAL_PATH = "book.pdf"
MATERIAL_ID = None

N_QUESTIONS = 3
BANK_QUESTIONS = 100
QUESTIONS_PER_CHUNK = 3
CHARS_PER_QUESTION = 600

LANGUAGE = os.getenv("AI_LANGUAGE", "Russian")

CHUNK_MAX_CHARS = _int("AI_CHUNK_MAX_CHARS", 700)
MIN_CHUNK_CHARS = _int("AI_MIN_CHUNK_CHARS", 250)
MAX_ATTEMPTS = _int("AI_GENERATION_ATTEMPTS", 4)
MIN_POINTS = _int("AI_MIN_POINTS", 2)


def resolve_model(model: str | None = None) -> str:
    """Модель из запроса (админка) либо модель из окружения."""
    if isinstance(model, str) and model.strip():
        return model.strip()
    return MODEL


def is_configured() -> bool:
    """Задан ли ключ доступа к облачной модели."""
    return bool(API_KEY.strip())


def provider_name() -> str:
    """Короткое имя провайдера для /health и логов (без ключа)."""
    host = API_URL.split("://", 1)[-1].split("/", 1)[0]
    return host or "cloud"
