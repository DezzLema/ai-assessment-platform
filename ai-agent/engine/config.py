import os

OLLAMA_URL = os.getenv("OLLAMA_URL", "http://host.docker.internal:11434")
MODEL = os.getenv("OLLAMA_MODEL", "qwen3.5:4b")
NUM_CTX = int(os.getenv("OLLAMA_NUM_CTX", "8192"))

GENERATION = {
    "think": False,
    "max_tokens": 1500,
    "temperature": 0.2,
}

GRADING = {
    "think": False,
    "max_tokens": 512,
    "temperature": 0.2,
}

DB_PATH = "exam.db"
PREVIEW_PATH = "preview.txt"
MATERIAL_PATH = "book.pdf"
MATERIAL_ID = None
N_QUESTIONS = 3
BANK_QUESTIONS = 100
QUESTIONS_PER_CHUNK = 3
CHARS_PER_QUESTION = 600

LANGUAGE = os.getenv("AI_LANGUAGE", "Russian")

CHUNK_MAX_CHARS = 1800
MIN_CHUNK_CHARS = 250
MAX_ATTEMPTS = 3
MIN_POINTS = 2


def resolve_model(model=None):
    """Модель из запроса (админка) либо модель из окружения."""
    if isinstance(model, str) and model.strip():
        return model.strip()
    return MODEL