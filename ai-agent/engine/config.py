import os

API_URL = os.getenv(
    "AI_AGENT_API_URL",
    "https://openai.bothub.chat/v1",
).rstrip("/")
MODEL = os.getenv("AI_AGENT_MODEL", "qwen3.7-plus")
API_KEY = os.getenv("LLM_API_KEY", "").strip()
API_JSON_MODE = os.getenv("AI_AGENT_JSON_MODE", "schema")

GENERATION = {
    "max_tokens": 8000,
    "temperature": 0.6,
    "extra": {},
}

GRADING = {
    "max_tokens": 4000,
    "temperature": 0.2,
    "extra": {},
}

LANGUAGE = os.getenv("AI_LANGUAGE", "Russian")

CHUNK_MAX_CHARS = 1800
MIN_CHUNK_CHARS = 250
MAX_ATTEMPTS = 3
MIN_POINTS = 2
