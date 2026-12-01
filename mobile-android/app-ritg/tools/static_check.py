"""Статическая проверка модуля app-ritg.

Проверяет:
1. что внутренние импорты ru.ritg.assessmentritg.* ссылаются на существующие объявления;
2. баланс скобок в каждом Kotlin-файле;
3. отсутствие остатков темы кафедры ВТ (термины, старая палитра, старый пакет).

Запуск: python tools/static_check.py
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "app" / "src"
PKG_ROOT = "ru.ritg.assessmentritg"

MODIFIERS = (
    "public|internal|private|protected|abstract|open|final|data|sealed|enum|"
    "annotation|inline|value|const|lateinit|override|suspend|operator|infix"
)
DECL = re.compile(
    rf"^[ \t]*(?:@\w+(?:\([^)]*\))?[ \t]*)*"
    rf"(?:(?:{MODIFIERS})[ \t]+)*"
    rf"(?:class|interface|object|fun|val|var|typealias)[ \t]+([A-Za-z_]\w*)",
    re.MULTILINE,
)
PKG = re.compile(r"^package[ \t]+([\w.]+)", re.MULTILINE)
IMPORT = re.compile(r"^import[ \t]+(\S+)", re.MULTILINE)

VT_TERMS = [
    "assessmentvt",
    "Кафедра ВТ",
    "Ульяновский",
    "студент",
    "Студент",
    "препод",
    "Препод",
    "дисциплин",
    "Дисциплин",
    "предмет",
    "Предмет",
    "Дедлайн",
    "экзамен",
    "Экзамен",
    "зачёт",
    "PrimaryBlue",
    "SecondaryLight",
    "BackgroundGray",
    "SurfaceWhite",
    "GreenSuccess",
    "BorderGray",
    "AssessmentAppVtTheme",
]

GENERATED_WHITELIST = {"R", "BuildConfig"}


def main() -> int:
    files = sorted(SRC.rglob("*.kt"))
    problems: list[str] = []

    symbols: dict[str, set[str]] = {}
    packages: dict[Path, str] = {}

    for path in files:
        text = path.read_text(encoding="utf-8")
        pkg_match = PKG.search(text)
        pkg = pkg_match.group(1) if pkg_match else ""
        packages[path] = pkg
        symbols.setdefault(pkg, set()).update(DECL.findall(text))

    for path in files:
        text = path.read_text(encoding="utf-8")
        for imported in IMPORT.findall(text):
            if not imported.startswith(PKG_ROOT + "."):
                continue
            if imported.endswith(".*"):
                if imported[:-2] not in symbols:
                    problems.append(f"{path.name}: star-import в неизвестный пакет {imported}")
                continue
            owner, _, name = imported.rpartition(".")
            if name in GENERATED_WHITELIST:
                continue
            if name not in symbols.get(owner, set()):
                problems.append(f"{path.name}: импорт {imported} не найден")

        for open_ch, close_ch in (("{", "}"), ("(", ")"), ("[", "]")):
            if text.count(open_ch) != text.count(close_ch):
                problems.append(
                    f"{path.name}: скобки {open_ch}{close_ch} "
                    f"{text.count(open_ch)}/{text.count(close_ch)}"
                )

    for path in SRC.rglob("*"):
        if path.suffix not in {".kt", ".xml"}:
            continue
        text = path.read_text(encoding="utf-8")
        for term in VT_TERMS:
            if term not in text:
                continue
            for line_no, line in enumerate(text.splitlines(), 1):
                if term in line:
                    problems.append(
                        f"{path.relative_to(ROOT)}:{line_no}: остаток '{term}': {line.strip()[:80]}"
                    )

    if problems:
        print(f"ПРОБЛЕМЫ: {len(problems)}")
        for problem in dict.fromkeys(problems):
            print(" -", problem)
        return 1

    print(f"OK: {len(files)} файлов; импорты, скобки и терминология в порядке")
    return 0


if __name__ == "__main__":
    sys.exit(main())
