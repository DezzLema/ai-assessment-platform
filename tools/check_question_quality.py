"""Проверка качества генерации: несколько прогонов по фрагменту из 3 тем."""

import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
sys.path.insert(0, str(ROOT / "ai-agent" / "engine"))

import config  # noqa: E402
from pipeline import generate_question, split_chunks  # noqa: E402

TEXT = """Нормализация — это процесс устранения избыточности в базе данных. Она включает разбиение таблиц на более мелкие и установление связей между ними. Цель нормализации — уменьшить дублирование данных и предотвратить аномалии при обновлении, вставке и удалении записей.

Первая нормальная форма требует, чтобы все атрибуты были атомарными, то есть неделимыми. Вторая нормальная форма устраняет частичные зависимости неключевых атрибутов от части составного ключа.

Индексирование ускоряет поиск записей, но замедляет вставку и обновление, потому что индекс нужно поддерживать в актуальном состоянии. Поэтому индексы создают по полям, которые часто используются в условиях поиска и соединениях."""


# Генерирует вопросы по фрагментам и проверяет их форму.
def main() -> int:
    chunks = split_chunks(TEXT)
    print(f"chunks: {len(chunks)}; sizes: {[len(c) for c in chunks]}")

    problems = 0

    for index, chunk in enumerate(chunks):
        question = generate_question(chunk)

        if not question:
            print(f"chunk {index}: НЕТ ВОПРОСА")
            problems += 1
            continue

        text = question["question"]
        marks = text.count("?")
        print(f"chunk {index}: {text}  [points={len(question['points'])}, '?'={marks}]")

        if marks != 1:
            problems += 1

    print("RESULT:", "OK" if problems == 0 else f"PROBLEMS={problems}")
    return 0 if problems == 0 else 1


if __name__ == "__main__":
    raise SystemExit(main())
