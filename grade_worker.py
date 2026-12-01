"""Фоновая оценка сохранённых ответов. Работает постоянно, останавливается по Ctrl+C.
Запуск: python grade_worker.py"""
import json
import time

import db
from llm import LLMError
from pipeline import grade_answer


def grade_next(con):
    """Оценивает самый старый неоценённый ответ. Возвращает False, если очередь пуста."""
    row = con.execute("SELECT * FROM answers WHERE status='pending' ORDER BY id LIMIT 1").fetchone()
    if row is None:
        return False
    t0 = time.perf_counter()
    grade = grade_answer(json.loads(row["question"]), row["answer"])
    seconds = round(time.perf_counter() - t0, 1)
    con.execute(
        "UPDATE answers SET status='graded', score=?, grade=?, needs_review=?, seconds=?, "
        "graded_at=CURRENT_TIMESTAMP WHERE id=?",
        (grade["score"], json.dumps(grade, ensure_ascii=False), int(grade["needs_review"]), seconds, row["id"]),
    )
    con.commit()
    mark = " (на проверку)" if grade["needs_review"] else ""
    print(f"Ответ {row['id']}, студент {row['student_id']}: оценка {grade['score']}{mark}, {seconds} с")
    return True


def main():
    con = db.connect()
    print("Оценка запущена. Остановить: Ctrl+C.")
    while True:
        try:
            if not grade_next(con):
                time.sleep(5)
        except LLMError as e:
            print(f"Ошибка модели: {e}. Повтор через 30 с.")  # ответ остаётся в очереди
            time.sleep(30)


if __name__ == "__main__":
    main()
