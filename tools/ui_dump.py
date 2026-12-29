"""Разбор дампа UI Android (uiautomator) для поиска полей и кнопок."""

from __future__ import annotations

import re
import sys
from pathlib import Path

path = Path(sys.argv[1])
xml = path.read_text(encoding="utf-8")

nodes = re.findall(r"<node[^>]*>", xml)
print("nodes:", len(nodes))

# Печатаем только узлы, у которых есть текст или описание.
for node in nodes:
    text = re.search(r'text="([^"]*)"', node)
    desc = re.search(r'content-desc="([^"]*)"', node)
    cls = re.search(r'class="([^"]*)"', node)
    bounds = re.search(r'bounds="([^"]*)"', node)
    clickable = re.search(r'clickable="([^"]*)"', node)
    enabled = re.search(r'enabled="([^"]*)"', node)

    text_value = text.group(1) if text else ""
    desc_value = desc.group(1) if desc else ""

    if not text_value and not desc_value:
        continue

    print(
        f"text={text_value!r} desc={desc_value!r} "
        f"class={cls.group(1) if cls else ''} bounds={bounds.group(1) if bounds else ''} "
        f"clickable={clickable.group(1) if clickable else ''} enabled={enabled.group(1) if enabled else ''}"
    )
