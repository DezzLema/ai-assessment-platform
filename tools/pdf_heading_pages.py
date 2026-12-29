"""Определение страниц заголовков в PDF для оглавления."""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

from pypdf import PdfReader

HEADINGS = [
    "Введение",
    "Основная часть",
    "1 Постановка задачи и выбор подхода",
    "1.1 Требования к платформе",
    "1.2 Единый сервер и клиентские приложения",
    "2 Серверная часть и модель данных",
    "2.1 Роли и разграничение доступа",
    "2.2 Экзаменационный поток",
    "2.3 Облачная модель: генерация и проверка",
    "3 Клиентские приложения",
    "3.1 Веб-кабинет",
    "3.2 Мобильные приложения",
    "3.3 Синхронизация и офлайн-режим",
    "4 Развёртывание и проверка",
    "4.1 Docker-контур",
    "4.2 Методика проверки",
    "4.3 Результаты проверки",
    "Заключение",
    "Список литературы",
]


# Убирает мягкие переносы и лишние пробелы.
def normalize(text: str) -> str:
    text = text.replace("\u00ad", "")
    text = re.sub(r"[\s\u00a0]+", " ", text)
    return text.strip()


# Находит страницы заголовков и пишет их в JSON.
def main() -> None:
    pdf_path = Path(sys.argv[1])
    out_path = Path(sys.argv[2]) if len(sys.argv) > 2 else None

    reader = PdfReader(str(pdf_path))
    pages = [
        [normalize(line) for line in (page.extract_text() or "").splitlines()]
        for page in reader.pages
    ]

    mapping: dict[str, int] = {}
    cursor = 0
    misses: list[str] = []

    for heading in HEADINGS:
        found = None
        for index in range(cursor, len(pages)):
            if heading in pages[index]:
                found = index + 1
                cursor = index
                break

        if found is None:
            misses.append(heading)
            mapping[heading] = 0
        else:
            mapping[heading] = found

    print(f"pages: {len(pages)}")
    for heading in HEADINGS:
        print(f"  {mapping[heading]:>3}  {heading}")

    if misses:
        print("NOT FOUND:", misses)

    if out_path is not None:
        out_path.write_text(json.dumps(mapping, ensure_ascii=False, indent=2), encoding="utf-8")


if __name__ == "__main__":
    main()
