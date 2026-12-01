"""Утилита для UI-тестов на устройстве через adb + uiautomator.

Примеры:
    python tools/ui.py dump                # тексты и границы элементов
    python tools/ui.py tap "Войти"         # тап по элементу с текстом
    python tools/ui.py type "test@ritg.ru" # ввод текста в фокус
    python tools/ui.py key 4               # системная кнопка (4 = BACK)
"""

from __future__ import annotations

import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

ADB = Path(r"C:\Users\DezzLem\AppData\Local\Android\Sdk\platform-tools\adb.exe")
PKG = "ru.ritg.assessmentritg"
BOUNDS = re.compile(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]")


def adb(*args: str) -> subprocess.CompletedProcess:
    return subprocess.run(
        [str(ADB), *args],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
    )


def dump_xml() -> str:
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    return adb("exec-out", "cat", "/sdcard/ui.xml").stdout


def nodes() -> list[tuple[str, str, tuple[int, int, int, int], bool]]:
    xml = dump_xml()
    start = xml.find("<?xml")
    if start < 0:
        raise SystemExit("Не удалось получить UI dump:\n" + xml[:500])
    root = ET.fromstring(xml[start:])
    result = []
    for node in root.iter("node"):
        label = node.get("text") or node.get("content-desc") or ""
        bounds = node.get("bounds") or ""
        match = BOUNDS.match(bounds)
        if not label.strip() or not match:
            continue
        x1, y1, x2, y2 = map(int, match.groups())
        clickable = node.get("clickable") == "true"
        result.append((label.strip(), node.get("class", ""), (x1, y1, x2, y2), clickable))
    return result


def find(text: str):
    """Ищет элемент: сначала точное совпадение, затем начало строки, затем подстроку."""
    all_nodes = nodes()
    lowered = text.lower()
    exact = [n for n in all_nodes if n[0].lower() == lowered]
    if exact:
        return exact
    prefix = [n for n in all_nodes if n[0].lower().startswith(lowered)]
    if prefix:
        return prefix
    return [n for n in all_nodes if lowered in n[0].lower()]


def main() -> int:
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    command = sys.argv[1]

    if command == "dump":
        for label, cls, (x1, y1, x2, y2), clickable in nodes():
            mark = "*" if clickable else " "
            print(f"{mark} {label[:70]:70} [{x1},{y1}][{x2},{y2}] {cls.split('.')[-1]}")
        return 0

    if command == "tap":
        target = sys.argv[2]
        matches = find(target)
        if not matches:
            print(f"НЕ НАЙДЕНО: {target}")
            return 1
        label, _, (x1, y1, x2, y2), _ = matches[0]
        adb("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
        print(f"tap: {label} @ {(x1 + x2) // 2},{(y1 + y2) // 2}")
        return 0

    if command == "type":
        value = sys.argv[2].replace(" ", "%s")
        adb("shell", "input", "text", value)
        print(f"type: {sys.argv[2]}")
        return 0

    if command == "key":
        adb("shell", "input", "keyevent", sys.argv[2])
        print(f"key: {sys.argv[2]}")
        return 0

    if command == "shot":
        name = sys.argv[2]
        out = Path(__file__).resolve().parent.parent / "artifacts" / name
        out.parent.mkdir(parents=True, exist_ok=True)
        proc = subprocess.run(
            [str(ADB), "exec-out", "screencap", "-p"],
            capture_output=True,
        )
        out.write_bytes(proc.stdout)
        print(f"shot: {out} ({len(proc.stdout)} bytes)")
        return 0

    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main())
