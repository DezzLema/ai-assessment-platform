"""Самопроверка вопроса до записи в банк.

Вопрос попадает в банк, только если:
1) он прошёл «ворота» — набор проверок без модели (о чём вопрос, сколько в нём предметов, есть ли условие,
   расшифрованы ли аббревиатуры, подтверждены ли пункты ответа цитатами, не пересказывает ли пункт вопрос);
2) на него смог ответить слепой ответчик — та же модель, которая видит только фрагмент и вопрос, но не видит
   заготовленный ответ. Если слепой ответ расходится с заготовленным, вопрос отбрасывается как непроверяемый.

Схема «сначала ответ, потом вопрос»: модель находит один факт, формулирует его ответом, и только потом
пишет вопрос, на который этот ответ является полным ответом.
"""
import re

import config
import pipeline
from llm import LLMError, chat, parse_json
from prompts import (ANSWER_SCHEMA, CHECK_FEEDBACK, VERIFY_SCHEMA, answer_first_messages, verify_messages)

VERIFY = {"max_tokens": 3000, "temperature": 0.2, "extra": {}}   # ответ короткий, рассуждения не нужны
MIN_COVERAGE = 0.5      # доля пунктов, которые слепой ответчик воспроизвёл
SOFT = {"\u00ad": "-", "\u200b": "", "\ufeff": ""}   # мягкий перенос, нулевой пробел, BOM

PERSON_Q = re.compile(r"\b(?:кем (?:работал|работает|был|стал)|кто так(?:ой|ая)|как зовут|какую должность|"
                      r"что (?:сказал|думал|считал|написал)|сколько лет (?:работал|опыт))", re.I)
IMPORTANCE_Q = re.compile(r"\b(?:почему|зачем|для чего)\b[^?]{0,60}\b(?:необходимо|нужно|важно|стоит|следует|"
                          r"полезно|рекомендуется)\b", re.I)
CONDITIONAL = re.compile(r"\b(?:если|в случае|при условии)\b", re.I)
SLASH_ABBR = re.compile(r"\b[A-ZА-Я]{2,}(?:/[A-ZА-Я]{2,})+\b")
OPEN_LIST = re.compile(r"и т\.?\s?[дп]\.|и другие|и прочее|и пр\.|и так далее|и др\.", re.I)
TWO_NOUNS = re.compile(r"[а-яё]{5,}(?:ия|ие|ость|ция|ние|ка|ы|и|а|е)\s+и\s+[а-яё]{5,}", re.I)
CYR = re.compile(r"[а-яё]", re.I)
LAT = re.compile(r"[a-z]", re.I)


def lang_share(text):
    """Доля кириллических букв среди всех букв текста: язык вопроса должен совпадать с языком книги."""
    c, l = len(CYR.findall(text)), len(LAT.findall(text))
    return c / (c + l) if (c + l) else 1.0


def clean_text(text):
    """Убирает мягкие переносы и невидимые символы: иначе цитата «из-за» не находится в тексте «из­за»."""
    for bad, good in SOFT.items():
        text = text.replace(bad, good)
    return text


def overlap(point_text, answer):
    """Доля основ слов пункта, найденных в тексте (ответе или цитате)."""
    p = pipeline._stems(point_text)
    if not p:
        return 0.0
    have = set(pipeline._stems(answer))
    return sum(s in have for s in p) / len(p)


def coverage(points, answer):
    return sum(overlap(p["text"], answer) for p in points) / len(points) if points and answer else 0.0


def new_info(question, answer):
    """Сколько содержательных основ ответ добавляет к тому, что уже сказано в вопросе."""
    have = set(pipeline._stems(question))
    return len({s for s in pipeline._stems(answer) if s not in have})


def check(chunk, data):
    """Проверки без модели. (готовый вопрос, None) или (None, (ключ, причина по-английски)).
    Причина уходит в промпт следующей попытки, поэтому она по-английски."""
    question = (data.get("question") or "").strip()
    given = data.get("points") or []
    if not question and not given:
        return None, ("empty", "the fragment has nothing to ask about")
    if not question:
        return None, ("no", "there is no question")
    if lang_share(chunk) >= 0.5 and lang_share(question) < 0.3:
        return None, ("vague", "the question is not written in the language of the material")

    points = []
    for p in given:
        text, quote = p.get("text", ""), p.get("quote", "")
        if not pipeline.quote_in(chunk, quote):            # цитаты нет во фрагменте дословно
            continue
        if not pipeline.is_statement(text):
            continue
        if overlap(text, quote) < 0.5:                     # пункт не выводится из своей цитаты
            continue
        points.append({"text": text, "quote": quote})

    if pipeline.META_QUESTION.search(question) or PERSON_Q.search(question):
        return None, ("vague", "it asks about the document or about a person instead of the technique")
    if pipeline.MULTI_PART.search(question) or TWO_NOUNS.search(question):
        return None, ("compound", "it asks about two subjects at once ('и' joins two nouns)")
    if CONDITIONAL.search(question):
        return None, ("compound", "it contains a condition ('если'); a fact must not depend on a scenario")
    if len(question) > pipeline.MAX_QUESTION_CHARS:
        return None, ("vague", "the question is longer than 160 characters")
    abbr = SLASH_ABBR.search(question)
    if abbr and "(" not in question:
        return None, ("vague", f"the abbreviation {abbr.group(0)} is not expanded in the question")
    if IMPORTANCE_Q.search(question):
        return None, ("weak", "it asks why something is needed/important instead of how it works")
    if len(points) < config.MIN_POINTS:
        return None, ("weak", "the answer points are not word-for-word supported by the fragment")
    if max(overlap(p["text"], question) for p in points) >= 0.6:
        return None, ("repeat", "an answer point only repeats the question")
    answer = data.get("answer", "")
    if OPEN_LIST.search(answer) or any(OPEN_LIST.search(p["text"]) for p in points):
        return None, ("vague", "the answer ends with an open list ('и т. д.')")
    if new_info(question, answer) < 2:
        return None, ("repeat", "the answer adds nothing that the question does not already say")

    points = [{"id": i, "text": p["text"], "quote": p["quote"]} for i, p in enumerate(points, 1)]
    return {"question": question, "answer": answer.strip()[:400], "points": points}, None


def generate(chunk, existing=(), context="", attempts=None):
    """Вопрос по фрагменту, прошедший ворота и слепого ответчика.
    None — не получилось за отведённые попытки, False — во фрагменте нечего спрашивать."""
    feedback = ""
    for _ in range(attempts or config.MAX_ATTEMPTS):
        try:
            data = parse_json(chat(answer_first_messages(chunk, existing, feedback), ANSWER_SCHEMA, config.GENERATION))
        except (ValueError, KeyError, TypeError, AttributeError):
            continue
        question, bad = check(chunk, data)
        if bad and bad[0] == "empty":
            return False
        if bad:
            feedback = CHECK_FEEDBACK.get(bad[0], "{m}").format(m=bad[1])
            continue
        try:                                                   # слепой ответчик: только фрагмент и вопрос
            blind = parse_json(chat(verify_messages(chunk, question["question"], context), VERIFY_SCHEMA, VERIFY))
        except (ValueError, KeyError, TypeError, AttributeError):
            continue
        quote_ok = pipeline.quote_in(chunk, blind.get("quote", ""))
        share = coverage(question["points"], blind.get("answer", ""))
        if blind.get("answerable") == "yes" and quote_ok and share >= MIN_COVERAGE:
            question["verified"] = {"answer": blind["answer"][:300], "coverage": round(share, 2)}
            return question
        key = "vague" if blind.get("answerable") == "vague" else "no"
        feedback = CHECK_FEEDBACK[key].format(m=blind.get("missing") or "the fragment lacks this information")
    return None
