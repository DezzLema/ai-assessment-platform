"""Запуск: python main.py  (настройки — в config.py)

Демонстрационный прогон без базы: N_QUESTIONS вопросов по материалу, ответ вводится вручную,
оценка пишется в лог. Схема генерации та же, что в build_bank.py: по умолчанию «ответ первым +
самопроверка» (selfcheck.py), SCHEME=legacy — прежняя генерация одной попыткой.
"""
import json
import time

import config
import selfcheck
from build_bank import SCHEME, context_for
from llm import LLMError
from loader import LoadError, load_text
from pipeline import generate_question, grade_answer, skip_reason, split_chunks

LOG_PATH = "session_log.jsonl"     # сюда дописывается каждый вопрос, ответ и оценка


def pick_chunks():
    """Материал так же, как в build_bank.py: очистка, нарезка, отбрасывание служебных фрагментов.
    N_QUESTIONS фрагментов берутся равными промежутками по годной части материала."""
    text, _ = load_text(config.MATERIAL_PATH)
    chunks = [{"id": i, "text": t} for i, t in enumerate(split_chunks(text))]
    chunks = [c for c in chunks if skip_reason(c["text"]) is None]      # выходные данные, биографии
    if not chunks:
        return []
    return [chunks[i * len(chunks) // config.N_QUESTIONS] for i in range(config.N_QUESTIONS)]


def make_question(chunks, i):
    """Вопрос по фрагменту: новая схема — с соседними фрагментами как подсказкой о контексте.
    False — во фрагменте нечего спрашивать (выходные данные, биография), None — не получилось."""
    chunk = chunks[i]["text"]
    if SCHEME == "legacy":
        return generate_question(chunk)
    return selfcheck.generate(chunk, (), context_for(chunks, i))


def main():
    chunks = pick_chunks()
    if not chunks:
        print("В материале не осталось фрагментов, по которым можно спрашивать.")
        return
    print(f"Схема генерации: {'старая (одна попытка)' if SCHEME == 'legacy' else 'ответ первым + самопроверка'}")

    with open(LOG_PATH, "a", encoding="utf-8") as log:
        for i, chunk in enumerate(chunks):
            t0 = time.perf_counter()
            question = make_question(chunks, i)
            t_generation = time.perf_counter() - t0
            if question is False:
                print("\nПо этому фрагменту нечего спрашивать: в нём нет проверяемого факта.")
                continue
            if question is None:
                print("\nНе удалось составить вопрос по этому фрагменту.")
                continue

            print(f"\nВопрос {i + 1}: {question['question']}")
            answer = input("Ваш ответ: ")

            t0 = time.perf_counter()
            grade = grade_answer(question, answer)
            t_grading = time.perf_counter() - t0

            score = "не удалось получить" if grade["score"] is None else f"{grade['score']:.2f}"
            print(f"Оценка: {score}" + (" (на проверку преподавателю)" if grade["needs_review"] else ""))
            if grade["comment"]:
                print(grade["comment"])

            log.write(json.dumps({
                "chunk": chunk["text"],
                "question": question,
                "answer": answer,
                "grade": grade,
                "scheme": SCHEME,
                "seconds": {"generation": round(t_generation, 1), "grading": round(t_grading, 1)},
            }, ensure_ascii=False) + "\n")


if __name__ == "__main__":
    try:
        main()
    except (LLMError, LoadError) as e:
        print(f"\nОшибка: {e}")
