"""Запуск: python main.py  (настройки — в config.py)"""
import json
import time

import config
from llm import LLMError
from pipeline import generate_question, grade_answer, split_chunks


def main():
    with open(config.MATERIAL_PATH, encoding="utf-8") as f:
        chunks = split_chunks(f.read())

    with open(config.LOG_PATH, "a", encoding="utf-8") as log:
        for i in range(config.N_QUESTIONS):
            chunk = chunks[i * len(chunks) // config.N_QUESTIONS]  # равномерно по материалу

            t0 = time.perf_counter()
            question = generate_question(chunk)
            t_generation = time.perf_counter() - t0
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
                "chunk": chunk,
                "question": question,
                "answer": answer,
                "grade": grade,
                "seconds": {"generation": round(t_generation, 1), "grading": round(t_grading, 1)},
            }, ensure_ascii=False) + "\n")


if __name__ == "__main__":
    try:
        main()
    except LLMError as e:
        print(f"\nОшибка модели: {e}")
