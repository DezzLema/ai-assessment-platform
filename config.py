"""Все настройки в одном месте. Меняйте значения здесь."""

OLLAMA_URL = "http://localhost:11434"   # без /v1: используется родной API Ollama
MODEL = "qwen3.5:4b"
NUM_CTX = 8192   # контекст должен вмещать промпт + рассуждения + ответ

# Параметры вызовов модели.
# max_tokens считается вместе с рассуждениями, поэтому для генерации он большой.
GENERATION = {"think": True, "max_tokens": 6000, "temperature": 0.6}
GRADING = {"think": False, "max_tokens": 512, "temperature": 0.2}

DB_PATH = "exam.db"
PREVIEW_PATH = "preview.txt"   # куда preview.py пишет отчёт об очистке материала
MATERIAL_PATH = "book.pdf"   # материал для build_bank.py: .txt, .md, .docx, .doc, .rtf или .pdf
MATERIAL_ID = None        # для exam.py: None = последний загруженный материал
N_QUESTIONS = 3           # сколько вопросов получает студент
BANK_QUESTIONS = 100      # сколько вопросов набрать в банк всего (равномерно по материалу); максимум, не обязательство
QUESTIONS_PER_CHUNK = 3   # максимум вопросов на один фрагмент (на коротком фрагмент их будет меньше)
CHARS_PER_QUESTION = 600  # не больше одного вопроса на столько символов фрагмента

LANGUAGE = "the same language as the material"   # или, например, "Russian"

CHUNK_MAX_CHARS = 1800   # размер фрагмента материала
MIN_CHUNK_CHARS = 250    # фрагменты короче (или без нормальных предложений) пропускаются
MAX_ATTEMPTS = 3         # попыток сгенерировать вопрос с корректными цитатами
MIN_POINTS = 2           # минимум пунктов ответа с проверенной цитатой