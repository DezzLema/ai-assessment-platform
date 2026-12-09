"""Все настройки в одном месте. Меняйте значения здесь."""

import os

# Облачная модель через OpenAI-совместимый API BotHub
API_URL = "https://openai.bothub.chat/v1"
MODEL = "qwen3.7-plus"
API_KEY = os.environ.get("LLM_API_KEY", "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpZCI6ImRmNjA1NzAyLTE2NTctNGUzOC04M2QzLTk3MGU1YmE0ZmE4NiIsImlzRGV2ZWxvcGVyIjp0cnVlLCJpYXQiOjE3OTY4MDIwNDgsImV4cCI6MjExMjM3ODA0OCwianRpIjoidjd1M1oyaGlGa3lLakQ3QyJ9.VX4yd8_lstw0d4ZOlkOk56mDt1t-kZVrY5XFpRtoWvA")   # ключ лучше держать в переменной окружения, а не в файле
API_JSON_MODE = "schema"   # "schema" — JSON по схеме; если сервер её не принимает, сам перейдёт на "object"

# Параметры вызовов модели. max_tokens считается вместе с рассуждениями (в BotHub они пока всегда включены).
# extra — дополнительные параметры запроса (например, отключение рассуждений, когда найдётся нужный параметр).
GENERATION = {"max_tokens": 8000, "temperature": 0.6, "extra": {}}
GRADING = {"max_tokens": 4000, "temperature": 0.2, "extra": {}}

DB_PATH = "exam.db"
PREVIEW_PATH = "preview.txt"   # куда preview.py пишет отчёт об очистке материала
MATERIAL_PATH = "book.pdf"   # материал для build_bank.py: .txt, .md, .docx, .doc, .rtf или .pdf
MATERIAL_ID = None        # для exam.py: None = последний загруженный материал
N_QUESTIONS = 3           # сколько вопросов получает студент
BANK_QUESTIONS = 12       # сколько вопросов набрать в банк всего (равномерно по материалу); максимум, не обязательство
QUESTIONS_PER_CHUNK = 3   # максимум вопросов на один фрагмент (на коротком фрагмент их будет меньше)
CHARS_PER_QUESTION = 600  # не больше одного вопроса на столько символов фрагмента

WORKERS = 4              # сколько вопросов строится одновременно (build_bank.py); при частых ошибках 429 уменьшите
LANGUAGE = "the same language as the material"   # или, например, "Russian"

CHUNK_MAX_CHARS = 1800   # размер фрагмента материала
MIN_CHUNK_CHARS = 250    # фрагменты короче (или без нормальных предложений) пропускаются
MAX_ATTEMPTS = 3         # попыток сгенерировать вопрос с корректными цитатами
MIN_POINTS = 2           # минимум пунктов ответа с проверенной цитатой