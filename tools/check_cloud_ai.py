"""Дымовая проверка облачной модели: генерация вопроса и проверка ответов.

Запуск: LLM_API_KEY=... python tools/check_cloud_ai.py
Ключ берётся только из окружения и в вывод не попадает.
"""

import os
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "ai-agent" / "engine"))

import config  # noqa: E402
from llm import LLMError  # noqa: E402
from pipeline import grade_answer, generate_question  # noqa: E402

CHUNK = """Нормализация — это процесс устранения избыточности в базе данных.
Она включает разбиение таблиц на более мелкие и установление связей между ними.
Цель нормализации — уменьшить дублирование данных и предотвратить аномалии при
обновлении, вставке и удалении записей. Первая нормальная форма требует, чтобы
все атрибуты были атомарными."""


# Генерирует вопрос и проверяет хороший и плохой ответ.
def main() -> int:
    print(f"provider={config.provider_name()} model={config.MODEL} configured={config.is_configured()}")

    if not config.is_configured():
        print("FAIL: не задан LLM_API_KEY")
        return 1

    try:
        question = generate_question(CHUNK)
    except LLMError as error:
        print(f"FAIL: модель недоступна: {error}")
        return 1

    if not question:
        print("FAIL: модель не сгенерировала вопрос (см. причину выше)")
        return 1

    print("question:", question["question"])
    for point in question["points"]:
        print(f"  [{point['id']}] {point['text']}")

    good = (
        "Нормализация устраняет избыточность в базе данных: таблицы разбиваются "
        "на более мелкие и между ними устанавливаются связи. Это уменьшает "
        "дублирование данных и предотвращает аномалии при обновлении, вставке и удалении."
    )
    bad = "Не знаю, мы это не проходили."

    try:
        graded_good = grade_answer(question, good)
        graded_bad = grade_answer(question, bad)
    except LLMError as error:
        print(f"FAIL: проверка ответа недоступна: {error}")
        return 1

    print(f"good answer: score={graded_good['score']} needs_review={graded_good['needs_review']}")
    print(f"  comment: {graded_good['comment']}")
    print(f"bad answer: score={graded_bad['score']} needs_review={graded_bad['needs_review']}")

    ok = (
        graded_good["score"] is not None
        and graded_good["score"] > 0.5
        and graded_bad["score"] is not None
        and graded_bad["score"] < 0.2
    )

    print("RESULT:", "OK" if ok else "PROBLEM")
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
