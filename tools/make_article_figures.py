"""Рисунки для статьи: архитектура платформы и экзаменационный поток."""

from __future__ import annotations

from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

FONT_DIR = Path("C:/Windows/Fonts")
REG = FONT_DIR / "times.ttf"
BOLD = FONT_DIR / "timesbd.ttf"


def font(size: int, bold: bool = False) -> ImageFont.FreeTypeFont:
    return ImageFont.truetype(str(BOLD if bold else REG), size)


# Прямоугольник с текстом по центру.
def box(draw: ImageDraw.ImageDraw, x: int, y: int, w: int, h: int, text: str, size: int) -> None:
    draw.rectangle([x, y, x + w, y + h], outline="black", width=3, fill="white")
    f = font(size)
    lines = text.split("\n")
    heights = [draw.textbbox((0, 0), line, font=f)[3] for line in lines]
    total = sum(heights) + (len(lines) - 1) * 8
    cy = y + (h - total) / 2

    for line, line_h in zip(lines, heights):
        bbox = draw.textbbox((0, 0), line, font=f)
        tw = bbox[2] - bbox[0]
        draw.text((x + (w - tw) / 2, cy - bbox[1]), line, font=f, fill="black")
        cy += line_h + 8


# Линия со стрелкой на конце.
def arrow(draw: ImageDraw.ImageDraw, start: tuple[int, int], end: tuple[int, int], width: int = 3) -> None:
    draw.line([start, end], fill="black", width=width)
    (x1, y1), (x2, y2) = start, end
    dx, dy = x2 - x1, y2 - y1
    length = max((dx * dx + dy * dy) ** 0.5, 1)
    ux, uy = dx / length, dy / length
    size = 16
    left = (x2 - ux * size - uy * size * 0.55, y2 - uy * size + ux * size * 0.55)
    right = (x2 - ux * size + uy * size * 0.55, y2 - uy * size - ux * size * 0.55)
    draw.polygon([end, left, right], fill="black")


# Рисунок архитектуры платформы.
def architecture(path: Path) -> None:
    img = Image.new("RGB", (1800, 1000), "white")
    d = ImageDraw.Draw(img)

    clients = [
        ("Веб-кабинет\n(Nuxt 3)", 90),
        ("Android ВТ\n(Kotlin, Compose)", 250),
        ("Android РИТГ\n(Kotlin, Compose)", 410),
        ("iOS ВТ / РИТГ\n(SwiftUI)", 570),
    ]
    for text, y in clients:
        box(d, 50, y, 470, 110, text, 34)
        arrow(d, (520, y + 55), (690, 400))

    box(d, 690, 260, 520, 280,
        "Laravel 12\n/api — сессии и CSRF\n/api/mobile — токены Sanctum\nединые правила и расчёт баллов", 32)

    box(d, 1370, 90, 380, 150, "PostgreSQL 16\nединая база данных", 32)
    box(d, 1370, 340, 380, 160, "ai-agent\nнарезка, генерация,\nпроверка ответов", 32)
    box(d, 1370, 660, 380, 170, "Облачная LLM\nOpenAI-совместимый API\nключ только на сервере", 30)

    arrow(d, (1210, 340), (1370, 200))
    arrow(d, (1210, 430), (1370, 420))
    arrow(d, (1560, 500), (1560, 660))

    img.save(path)


# Рисунок последовательности попытки.
def flow(path: Path) -> None:
    img = Image.new("RGB", (1800, 430), "white")
    d = ImageDraw.Draw(img)

    steps = [
        "Старт\nпопытки",
        "Билет из\nN вопросов",
        "Ответ или\nпропуск",
        "Возврат к\nвопросу",
        "Завершение\nпопытки",
        "Проверка\nмоделью",
        "Итог\nи оценка",
    ]
    w, h, gap = 220, 150, 30
    x = 40
    centers = []
    for step in steps:
        box(d, x, 140, w, h, step, 28)
        centers.append((x, x + w))
        x += w + gap

    for i in range(len(centers) - 1):
        arrow(d, (centers[i][1] + 4, 215), (centers[i + 1][0] - 4, 215), width=3)

    img.save(path)


# Собирает рисунки в папку figures.
def main() -> None:
    out = Path(__file__).resolve().parent / "figures"
    out.mkdir(parents=True, exist_ok=True)
    architecture(out / "fig1.png")
    flow(out / "fig2.png")
    print("figures written to", out)


if __name__ == "__main__":
    main()
