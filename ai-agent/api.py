import hmac
import os
import sys
import tempfile
from pathlib import Path
from typing import Any

from fastapi import Depends, FastAPI, File, Header, HTTPException, UploadFile
from pydantic import BaseModel, Field

ENGINE_PATH = str(Path(__file__).parent / "engine")
if ENGINE_PATH not in sys.path:
    sys.path.insert(0, ENGINE_PATH)

import config
from llm import LLMError
from loader import LoadError, load_text
from pipeline import generate_batch, generate_question, grade_answer, skip_reason, split_chunks

app = FastAPI(title="AI Assessment Agent", version="1.0.0")

MAX_MATERIAL_BYTES = 50 * 1024 * 1024
ALLOWED_EXTENSIONS = {".txt", ".md", ".doc", ".docx", ".rtf", ".pdf"}


# Запрос генерации одного вопроса.
class GenerateQuestionRequest(BaseModel):
    chunk: str = Field(min_length=1, max_length=100000)
    existing: list[str] = Field(default_factory=list, max_length=100)
    # Необязательные настройки из админки: модель и активный промпт.
    model: str | None = Field(default=None, max_length=150)
    prompt: str | None = Field(default=None, max_length=20000)
    prompt_version: int | None = Field(default=None, ge=1)


# Фрагмент для пакетной генерации.
class BatchChunkRequest(BaseModel):
    chunk: str = Field(min_length=1, max_length=100000)
    existing: list[str] = Field(default_factory=list, max_length=100)
    count: int = Field(default=1, ge=1, le=10)


# Запрос генерации по нескольким фрагментам.
class BatchGenerateRequest(BaseModel):
    items: list[BatchChunkRequest] = Field(min_length=1, max_length=50)
    model: str | None = Field(default=None, max_length=150)
    prompt: str | None = Field(default=None, max_length=20000)
    prompt_version: int | None = Field(default=None, ge=1)


# Запрос проверки ответа студента.
class GradeAnswerRequest(BaseModel):
    question: dict[str, Any]
    answer: str = Field(max_length=20000)
    model: str | None = Field(default=None, max_length=150)
    prompt: str | None = Field(default=None, max_length=20000)
    prompt_version: int | None = Field(default=None, ge=1)


# Проверяет общий токен сервиса из заголовка X-Internal-Token.
def require_internal_token(
    x_internal_token: str | None = Header(default=None),
) -> None:
    expected = os.getenv("AI_AGENT_TOKEN", "local_dev_ai_agent_token")

    if not x_internal_token or not hmac.compare_digest(x_internal_token, expected):
        raise HTTPException(status_code=401, detail="Недействительный токен сервиса.")


# Проверка живости сервиса.
@app.get("/health")
def health() -> dict[str, Any]:
    return {
        "status": "ok",
        "service": "ai-assessment-agent",
        "provider": config.provider_name(),
        "model": config.MODEL,
        "configured": config.is_configured(),
    }


# Загружает материал, чистит текст и режет его на фрагменты.
@app.post("/materials/prepare", dependencies=[Depends(require_internal_token)])
async def prepare_material(
    material: UploadFile = File(...),
) -> dict[str, Any]:
    filename = material.filename or "material"
    extension = Path(filename).suffix.lower()

    if extension not in ALLOWED_EXTENSIONS:
        raise HTTPException(
            status_code=422,
            detail="Поддерживаются файлы TXT, MD, DOC, DOCX, RTF и PDF.",
        )

    content = await material.read(MAX_MATERIAL_BYTES + 1)

    if len(content) > MAX_MATERIAL_BYTES:
        raise HTTPException(
            status_code=413,
            detail="Размер файла превышает 50 МБ.",
        )

    temporary_path = None

    try:
        with tempfile.NamedTemporaryFile(
            mode="wb",
            suffix=extension,
            delete=False,
        ) as temporary_file:
            temporary_file.write(content)
            temporary_path = temporary_file.name

        text, summary = load_text(temporary_path)
        chunks = split_chunks(text)

        return {
            "data": {
                "summary": {
                    "raw_characters": summary["raw"],
                    "kept_characters": summary["kept"],
                    "dropped_items": summary["dropped"],
                    "chunks_count": len(chunks),
                    "model": config.MODEL,
                },
                "chunks": [
                    {
                        "index": index,
                        "text": chunk,
                        "eligible": skip_reason(chunk) is None,
                        "skip_reason": skip_reason(chunk),
                    }
                    for index, chunk in enumerate(chunks)
                ],
            }
        }
    except LoadError as error:
        raise HTTPException(status_code=422, detail=str(error)) from error
    finally:
        if temporary_path and os.path.exists(temporary_path):
            os.unlink(temporary_path)


@app.post(
    "/questions/generate",
    dependencies=[Depends(require_internal_token)],
)
# Генерирует один вопрос по фрагменту.
def generate_question_endpoint(
    request: GenerateQuestionRequest,
) -> dict[str, Any]:
    used_model = config.resolve_model(request.model)
    reason = skip_reason(request.chunk)

    if reason:
        return {
            "data": {
                "status": "skipped",
                "reason": reason,
                "question": None,
                "model": used_model,
            }
        }

    try:
        question = generate_question(
            request.chunk,
            request.existing,
            model=request.model,
            prompt=request.prompt,
        )
    except LLMError as error:
        raise HTTPException(
            status_code=503,
            detail=f"Ошибка модели: {error}",
        ) from error

    if question is False:
        return {
            "data": {
                "status": "skipped",
                "reason": "В этом фрагменте не найден материал для вопроса.",
                "question": None,
                "model": used_model,
            }
        }

    if question is None:
        return {
            "data": {
                "status": "failed",
                "reason": "Не удалось получить корректный вопрос от модели.",
                "question": None,
                "model": used_model,
            }
        }

    return {
        "data": {
            "status": "generated",
            "question": question,
            "model": used_model,
        }
    }


@app.post(
    "/questions/batch_generate",
    dependencies=[Depends(require_internal_token)],
)
# Генерирует вопросы для нескольких фрагментов.
def batch_generate_endpoint(
    request: BatchGenerateRequest,
) -> dict[str, Any]:
    """Несколько фрагментов параллельно, воркеры внутри ai-agent."""
    items = [
        {
            "chunk": item.chunk,
            "existing": item.existing,
            "count": item.count,
        }
        for item in request.items
    ]

    results = generate_batch(items, request.model, request.prompt)

    return {
        "data": {
            "results": results,
            "model": config.resolve_model(request.model),
            "workers": config.WORKERS,
        }
    }


@app.post(
    "/answers/grade",
    dependencies=[Depends(require_internal_token)],
)
# Проверяет ответ студента по пунктам вопроса.
def grade_answer_endpoint(
    request: GradeAnswerRequest,
) -> dict[str, Any]:
    try:
        grade = grade_answer(
            request.question,
            request.answer,
            model=request.model,
            prompt=request.prompt,
        )
    except LLMError as error:
        raise HTTPException(
            status_code=503,
            detail=f"Ошибка модели: {error}",
        ) from error
    except (KeyError, TypeError, ValueError) as error:
        raise HTTPException(
            status_code=422,
            detail="Некорректная структура вопроса.",
        ) from error

    grade["model"] = config.resolve_model(request.model)

    if request.prompt_version is not None:
        grade["prompt_version"] = request.prompt_version

    return {"data": grade}