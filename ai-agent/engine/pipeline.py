import re

import config
from loader import CODE_TOKEN, suspect_chunk
from llm import chat, parse_json
from prompts import GRADE_SCHEMA, QUESTION_SCHEMA, generation_messages, grading_messages

WEIGHTS = {"full": 1.0, "partial": 0.5, "none": 0.0}

NO_ANSWER = {
    "не знаю",
    "не помню",
    "затрудняюсь",
    "затрудняюсь ответить",
    "пропустить",
    "пас",
}


def split_chunks(text):
    chunks, cur = [], ""

    for para in re.split(r"\n\s*\n", text):
        para = para.strip()

        if not para:
            continue

        if cur and len(cur) + len(para) > config.CHUNK_MAX_CHARS:
            chunks.append(cur)
            cur = ""

        cur = (cur + "\n\n" + para).strip()

    if cur:
        chunks.append(cur)

    if len(chunks) > 1 and len(chunks[-1]) < config.MIN_CHUNK_CHARS:
        chunks[-2] += "\n\n" + chunks.pop()

    return chunks


def skip_reason(chunk):
    if len(chunk) < config.MIN_CHUNK_CHARS:
        return "слишком короткий"

    if len(re.findall(r"[.!?…](?:\s|\$)", chunk)) < 2:
        return "нет нормальных предложений"

    tokens = chunk.split()

    if sum(bool(CODE_TOKEN.search(token)) for token in tokens) / len(tokens) > 0.3:
        return "похож на программный код"

    return suspect_chunk(chunk)


def is_meaningful(chunk):
    return skip_reason(chunk) is None


def _normalize(text):
    # мягкий перенос (U+00AD) в книге стоит вместо обычного дефиса («из-за», «веб-приложения»),
    # невидимые символы pdf-выгрузки — иначе верная цитата не находится в тексте фрагмента
    text = text.casefold().replace("ё", "е").replace("\u00ad", "-").replace("\u200b", "").replace("\ufeff", "")
    text = re.sub(r"[«»“”„]", '"', text)
    text = re.sub(r"[—–]", "-", text)
    return re.sub(r"\s+", " ", text).strip()


def quote_in(source, quote, min_len=12):
    normalized_quote = _normalize(quote).strip(" .,;:!?\"'")
    return len(normalized_quote) >= min_len and normalized_quote in _normalize(source)


def _stems(text):
    words = re.findall(r"[a-zа-я0-9]+", text.casefold().replace("ё", "е"))
    return [
        word[:3] if len(word) <= 5 else word[:5]
        for word in words
        if len(word) > 2
    ]


def evidence_in(answer, evidence, share=0.8):
    evidence_stems = _stems(evidence)

    if not evidence_stems:
        return False

    answer_stems = set(_stems(answer))
    return (
        sum(stem in answer_stems for stem in evidence_stems)
        / len(evidence_stems)
        >= share
    )


QUESTION_START = re.compile(
    r"^(какие|какое|какой|какая|как|что|почему|зачем|где|когда|чем)\b",
    re.I,
)

TOPIC_START = re.compile(
    r"^(определение|список|перечень|описание|условие|характеристик|период|"
    r"требования к|современные|факторы|последствия|сценарии|главная цель|"
    r"основная цель|цель|обоснование|причины)\b",
    re.I,
)

VERB_HINT = re.compile(
    r"\b(включа|являет|должн|може|позвол|привод|означа|состо|использ|"
    r"заключа|помога|нужн|выполня|проверя|обеспечива|предназнач)\w*|\s[—-]\s",
    re.I,
)

META_QUESTION = re.compile(
    r"в данной главе|в этой главе|в этом разделе|в книге|в тексте|в материале|"
    r"в примере|на рисунке|на схеме|в таблице|согласно (тексту|материалу)|"
    r"фрагмент|отрыв|представленн|приведенн|данном материале|этом документе|"
    r"рецензент|издательств|благодар",
    re.I,
)

MULTI_PART = re.compile(
    r"(,| и| а также| а кроме того) (как|какие|какой|какова|каков|каковы|почему|"
    r"в чем|в каких|чем|что|для чего|зачем|когда|каким|какими|"
    r"требования|особенности|преимущества|недостатки|цели|задачи|принципы|"
    r"этапы|виды|примеры|отличия|функции|свойства)\b",
    re.I,
)

MAX_QUESTION_CHARS = 160


def is_statement(text):
    stripped = text.strip()

    if len(stripped) < 15 or stripped.endswith("?") or QUESTION_START.match(stripped):
        return False

    return not (TOPIC_START.match(stripped) and not VERB_HINT.search(stripped))


def _focus_window(text, limit):
    """Смысловое окно для одного вопроса: целые предложения, не больше limit.

    Фрагменты в 1800 символов часто содержат несколько тем, и модель начинает
    объединять их в один вопрос. Окно оставляет одну тему, а цитаты всё равно
    проверяются по всему фрагменту.
    """
    text = text.strip()

    if len(text) <= limit or limit <= 0:
        return text

    sentences = re.split(r"(?<=[.!?])\s+", text)
    window = ""

    for sentence in sentences:
        candidate = (window + " " + sentence).strip()

        if window and len(candidate) > limit:
            break

        window = candidate

    return window or text[:limit]


def generate_question(chunk, existing=(), model=None, prompt=None, context=""):
    # Пользовательский промпт из админки заменяет системный целиком, поэтому для него
    # остаётся старая схема; «ответ первым + самопроверка» работает с нашим промптом.
    if config.SCHEME != "legacy" and not (isinstance(prompt, str) and prompt.strip()):
        from selfcheck import generate as generate_checked

        return generate_checked(chunk, existing, context, model=model)

    source = _focus_window(chunk, config.CHARS_PER_QUESTION)

    for _ in range(config.MAX_ATTEMPTS):
        try:
            raw = chat(
                generation_messages(source, existing, prompt),
                QUESTION_SCHEMA,
                config.GENERATION,
                model,
            )
            data = parse_json(raw)
            question_text = data["question"].strip()

            if not question_text and not data["points"]:
                return False

            points = [
                point
                for point in data["points"]
                if quote_in(chunk, point["quote"]) and is_statement(point["text"])
            ]

            points = [
                {
                    "id": index,
                    "text": point["text"],
                    "quote": point["quote"],
                }
                for index, point in enumerate(points, 1)
            ]
        except (ValueError, KeyError, TypeError, AttributeError):
            continue

        if (
            not question_text
            or len(points) < config.MIN_POINTS
            or META_QUESTION.search(question_text)
            or len(question_text) > MAX_QUESTION_CHARS
            or MULTI_PART.search(question_text)
            or question_text.count("?") != 1
        ):
            continue

        return {
            "question": question_text,
            "points": points,
        }

    return None


def generate_questions_for_chunk(chunk, existing=(), limit=1, model=None, prompt=None, context=""):
    """Несколько вопросов по одному фрагменту: каждый следующий знает о предыдущих.

    Возвращает (вопросы, True если во фрагменте нечего спрашивать).
    """
    existing = list(existing)
    made = []

    for _ in range(max(0, int(limit))):
        question = generate_question(chunk, existing, model, prompt, context)

        if question is False:  # модель решила, что в фрагменте нет учебного содержания
            return made, True

        if question is None:
            continue

        made.append(question)
        existing.append(question["question"])

    return made, False


def generate_batch(items, model=None, prompt=None):
    """Сгенерировать вопросы для набора фрагментов параллельно (config.WORKERS).

    items: [{"chunk": str, "existing": [...], "count": int}, ...]
    Возвращает список результатов в том же порядке.
    """
    from concurrent.futures import ThreadPoolExecutor

    # ContextVar с ключом из админки не наследуется потоками ThreadPoolExecutor.
    # Запоминаем ключ в контексте HTTP-запроса и явно ставим его в каждом воркере.
    request_api_key = config.current_api_key()

    def work(item):
        token = config.set_request_api_key(request_api_key)
        try:
            made, skipped = generate_questions_for_chunk(
                item["chunk"],
                item.get("existing", []),
                item.get("count", 1),
                model,
                prompt,
                item.get("context", ""),
            )
            return {"questions": made, "skipped": skipped, "error": None}
        finally:
            config.reset_request_api_key(token)

    if not items:
        return []

    workers = max(1, min(int(config.WORKERS), len(items)))

    with ThreadPoolExecutor(max_workers=workers) as pool:
        futures = [pool.submit(work, item) for item in items]
        results = []

        for future in futures:
            try:
                results.append(future.result())
            except Exception as exc:  # noqa: BLE001 — ошибку одного фрагмента не роняем весь батч
                results.append({"questions": [], "skipped": False, "error": str(exc)})

    return results


def grade_answer(question, answer, model=None, prompt=None):
    answer = answer.strip()

    if not answer or _normalize(answer).strip(" .,!?-") in NO_ANSWER:
        return {
            "score": 0.0,
            "points": [
                {
                    "id": point["id"],
                    "status": "none",
                    "evidence": "",
                }
                for point in question["points"]
            ],
            "comment": "",
            "needs_review": False,
            "reasons": [],
        }

    raw = chat(
        grading_messages(question, answer, prompt),
        GRADE_SCHEMA,
        config.GRADING,
        model,
    )

    try:
        data = parse_json(raw)
        by_id = {
            int(point["id"]): point
            for point in data["points"]
        }
    except (ValueError, KeyError, TypeError, AttributeError):
        return {
            "score": None,
            "points": [],
            "comment": "",
            "needs_review": True,
            "reasons": ["bad_json"],
            "raw": raw[:1000],
        }

    reasons = []
    results = []
    total = 0.0

    for point in question["points"]:
        graded_point = by_id.get(point["id"])

        if graded_point is None or graded_point.get("status") not in WEIGHTS:
            status = "none"
            evidence = ""
            reasons.append(f"point_{point['id']}_missing")
        else:
            status = graded_point["status"]
            evidence = str(graded_point.get("evidence", ""))

            if status != "none" and not evidence_in(answer, evidence):
                reasons.append(f"point_{point['id']}_evidence_not_in_answer")

        results.append({
            "id": point["id"],
            "status": status,
            "evidence": evidence,
        })
        total += WEIGHTS[status]

    return {
        "score": round(total / len(results), 2),
        "points": results,
        "comment": str(data.get("comment", "")).strip(),
        "outside_material": data.get("outside_material") is True,
        "needs_review": bool(reasons),
        "reasons": reasons,
    }
