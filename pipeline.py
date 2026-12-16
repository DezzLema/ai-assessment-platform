"""Ядро: фрагменты материала, генерация вопроса с проверкой цитат, оценивание по пунктам."""
import re

import config
from loader import CODE_TOKEN, suspect_chunk
from llm import chat, parse_json
from prompts import GRADE_SCHEMA, QUESTION_SCHEMA, generation_messages, grading_messages

WEIGHTS = {"full": 1.0, "partial": 0.5, "none": 0.0}

# Ответы-отказы оцениваются нулём без обращения к модели
NO_ANSWER = {"не знаю", "не помню", "затрудняюсь", "затрудняюсь ответить", "пропустить", "пас"}


def split_chunks(text):
    """Склеивает абзацы во фрагменты не длиннее CHUNK_MAX_CHARS (слишком длинный абзац остаётся целым)."""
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
    if len(chunks) > 1 and len(chunks[-1]) < config.MIN_CHUNK_CHARS:   # короткий хвост присоединяем к предыдущему
        chunks[-2] += "\n\n" + chunks.pop()
    return chunks


def skip_reason(chunk):
    """Почему по фрагменту нельзя задавать вопросы (None — можно): слишком короткий, нет нормальных предложений
    (оглавление, перечни, обрывки), это программный код, биографии авторов, выходные данные или указатель."""
    if len(chunk) < config.MIN_CHUNK_CHARS:
        return "слишком короткий"
    if len(re.findall(r"[.!?…](?:\s|$)", chunk)) < 2:
        return "нет нормальных предложений"
    tokens = chunk.split()
    if sum(bool(CODE_TOKEN.search(t)) for t in tokens) / len(tokens) > 0.3:
        return "похож на программный код"
    return suspect_chunk(chunk)


def is_meaningful(chunk):
    return skip_reason(chunk) is None


def _normalize(s):
    # мягкий перенос (U+00AD) в книге стоит вместо обычного дефиса («из-за», «веб-приложения»),
    # невидимые символы pdf-выгрузки — иначе верная цитата не находится в тексте фрагмента
    s = s.casefold().replace("ё", "е").replace("\u00ad", "-").replace("\u200b", "").replace("\ufeff", "")
    s = re.sub(r"[«»“”„]", '"', s)
    s = re.sub(r"[—–]", "-", s)
    return re.sub(r"\s+", " ", s).strip()


def quote_in(source, quote, min_len=12):
    """Цитата дословно есть в тексте (регистр, пробелы, кавычки и тире не важны)."""
    q = _normalize(quote).strip(" .,;:!?\"'")
    return len(q) >= min_len and q in _normalize(source)


def _stems(text):
    """Грубые основы слов: первые 3 буквы у коротких слов, первые 5 у длинных (разные падежи совпадают)."""
    words = re.findall(r"[a-zа-я0-9]+", text.casefold().replace("ё", "е"))
    return [w[:3] if len(w) <= 5 else w[:5] for w in words if len(w) > 2]


def evidence_in(answer, evidence, share=0.8):
    """Доказательство взято из ответа студента. Допускаются другие падежи и окончания:
    модель часто копирует фразу в другой форме («городские паводки» вместо «городским паводкам»)."""
    ev = _stems(evidence)
    if not ev:
        return False
    have = set(_stems(answer))
    return sum(s in have for s in ev) / len(ev) >= share


# Проверки качества вопроса (без модели)
QUESTION_START = re.compile(r"^(какие|какое|какой|какая|как|что|почему|зачем|где|когда|чем)\b", re.I)
TOPIC_START = re.compile(r"^(определение|список|перечень|описание|условие|характеристик|период|требования к|современные|"
                         r"факторы|последствия|сценарии|главная цель|основная цель|цель|обоснование|причины)\b", re.I)
VERB_HINT = re.compile(r"\b(включа|являет|должн|може|позвол|привод|означа|состо|использ|заключа|помога|нужн|выполня|"
                       r"проверя|обеспечива|предназнач)\w*|\s[—-]\s", re.I)
META_QUESTION = re.compile(r"в данной главе|в этой главе|в этом разделе|в книге|в тексте|в материале|в примере|на рисунке|"
                           r"на схеме|в таблице|согласно (тексту|материалу)|рецензент|издательств|благодар", re.I)
MULTI_PART = re.compile(r"(,| и) (как|какие|какой|какова|каков|почему|в чем|в каких|чем|что|для чего|зачем|когда|каким)\b", re.I)
MAX_QUESTION_CHARS = 160


def is_statement(text):
    """Пункт ответа — утверждение, а не название темы или вопрос."""
    t = text.strip()
    if len(t) < 15 or t.endswith("?") or QUESTION_START.match(t):
        return False
    return not (TOPIC_START.match(t) and not VERB_HINT.search(t))


def generate_question(chunk, existing=()):
    """Вопрос + пункты ответа с цитатами. Пункты с непроверяемой цитатой отбрасываются.
    existing: уже сделанные вопросы по этому фрагменту (чтобы не повторяться).
    Возвращает None, если не удалось за MAX_ATTEMPTS попыток, и False, если во фрагменте нечего спрашивать
    (благодарности, выходные данные и т. п.). Составной или слишком длинный вопрос берётся, только если
    лучшего за все попытки не получилось."""
    fallback = None
    for _ in range(config.MAX_ATTEMPTS):
        try:
            raw = chat(generation_messages(chunk, existing), QUESTION_SCHEMA, config.GENERATION)
            data = parse_json(raw)
            question = data["question"].strip()
            if not question and not data["points"]:
                return False
            points = [p for p in data["points"] if quote_in(chunk, p["quote"]) and is_statement(p["text"])]
            points = [{"id": i, "text": p["text"], "quote": p["quote"]} for i, p in enumerate(points, 1)]
        except (ValueError, KeyError, TypeError, AttributeError):
            continue
        if not question or len(points) < config.MIN_POINTS or META_QUESTION.search(question):
            continue
        result = {"question": question, "points": points}
        if len(question) <= MAX_QUESTION_CHARS and not MULTI_PART.search(question):
            return result
        fallback = fallback or result
    return fallback


def grade_answer(question, answer):
    """Оценка по пунктам. Итоговый балл считает код.
    needs_review = нужна проверка преподавателем, причины в reasons."""
    answer = answer.strip()
    if not answer or _normalize(answer).strip(" .,!?-") in NO_ANSWER:
        return {
            "score": 0.0,
            "points": [{"id": p["id"], "status": "none", "evidence": ""} for p in question["points"]],
            "comment": "",
            "needs_review": False,
            "reasons": [],
        }

    raw = chat(grading_messages(question, answer), GRADE_SCHEMA, config.GRADING)
    try:
        data = parse_json(raw)
        by_id = {int(p["id"]): p for p in data["points"]}
    except (ValueError, KeyError, TypeError, AttributeError):
        return {"score": None, "points": [], "comment": "", "needs_review": True,
                "reasons": ["bad_json"], "raw": raw[:1000]}

    reasons = []
    results, total = [], 0.0
    for pt in question["points"]:
        p = by_id.get(pt["id"])
        if p is None or p.get("status") not in WEIGHTS:
            status, evidence = "none", ""
            reasons.append(f"point_{pt['id']}_missing")
        else:
            status, evidence = p["status"], str(p.get("evidence", ""))
            # Доказательство должно быть цитатой из ответа студента
            if status != "none" and not evidence_in(answer, evidence):
                reasons.append(f"point_{pt['id']}_evidence_not_in_answer")
        results.append({"id": pt["id"], "status": status, "evidence": evidence})
        total += WEIGHTS[status]
    return {
        "score": round(total / len(results), 2),
        "points": results,
        "comment": str(data.get("comment", "")).strip(),
        "outside_material": data.get("outside_material") is True,   # справочно, на проверку не отправляет
        "needs_review": bool(reasons),
        "reasons": reasons,
    }
