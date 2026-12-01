"""Генерация иконок РИТГ (legacy webp для лаунчера + ассеты для магазинов).

Иконка: графитовый фон, тонкая золотая диагональ, золотая рамка
и три восходящих уровня (A/B/C/D) — та же эмблема, что в adaptive-icon
(res/drawable/ic_launcher_foreground.xml).

Запуск:
    python tools/generate_launcher_icons.py
"""

from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

INK = (27, 30, 36, 255)
GOLD = (176, 138, 52, 255)
GOLD_DIAGONAL = (176, 138, 52, 40)

RES = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "res"
STORE = Path(__file__).resolve().parent.parent / "store"

DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}

# Геометрия в системе координат 108x108 (как в vector drawable)
FRAME = (32, 32, 76, 76)
BARS = [(40, 46, 56, 68), (51, 57, 48, 68), (62, 68, 40, 68)]


def emblem(side: int, shape: str) -> Image.Image:
    """Рисует иконку с суперсэмплингом и сглаживанием."""
    ss = 4
    size = side * ss
    unit = size / 108.0

    image = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    draw = ImageDraw.Draw(image)

    radius = 22 * unit
    if shape == "circle":
        draw.ellipse([0, 0, size - 1, size - 1], fill=INK)
        mask = Image.new("L", (size, size), 0)
        ImageDraw.Draw(mask).ellipse([0, 0, size - 1, size - 1], fill=255)
    else:
        draw.rounded_rectangle([0, 0, size - 1, size - 1], radius=radius, fill=INK)
        mask = Image.new("L", (size, size), 0)
        ImageDraw.Draw(mask).rounded_rectangle(
            [0, 0, size - 1, size - 1], radius=radius, fill=255
        )

    overlay = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    ImageDraw.Draw(overlay).line(
        [(0, size), (size, 0)],
        fill=GOLD_DIAGONAL,
        width=max(1, int(1.2 * unit)),
    )
    image = Image.composite(Image.alpha_composite(image, overlay), image, mask)

    draw = ImageDraw.Draw(image)
    draw.rectangle([c * unit for c in FRAME], outline=GOLD, width=max(1, int(2.4 * unit)))
    for x0, x1, y0, y1 in BARS:
        draw.rectangle([x0 * unit, y0 * unit, x1 * unit, y1 * unit], fill=GOLD)

    return image.resize((side, side), Image.LANCZOS)


def save_webp(image: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    image.save(path, "WEBP", lossless=True, quality=100, method=6)


def store_assets() -> None:
    STORE.mkdir(parents=True, exist_ok=True)
    emblem(512, "square").convert("RGB").save(STORE / "icon-512.png", "PNG")

    feature = Image.new("RGB", (1024, 500), INK[:3])
    draw = ImageDraw.Draw(feature)
    draw.line([(0, 500), (1024, 0)], fill=(38, 41, 48), width=3)

    mark = emblem(220, "square")
    feature.paste(mark, (96, 140), mark)
    draw.rectangle([96, 140, 96 + 220, 140 + 220], outline=GOLD, width=3)

    font_path = Path("C:/Windows/Fonts/segoeuib.ttf")
    fallback = Path("C:/Windows/Fonts/arialbd.ttf")
    title_font = ImageFont.truetype(
        str(font_path if font_path.exists() else fallback), 64
    )
    sub_font = ImageFont.truetype(
        str(font_path if font_path.exists() else fallback), 28
    )

    draw.text((372, 176), "РИТГ", font=title_font, fill=(246, 243, 236))
    draw.text(
        (374, 262), "АТТЕСТАЦИЯ СОТРУДНИКОВ", font=sub_font, fill=GOLD
    )
    draw.text(
        (374, 306), "Корпоративный портал оценки", font=sub_font, fill=(140, 137, 128)
    )
    feature.save(STORE / "feature-graphic-1024x500.png", "PNG")


def main() -> None:
    for density, size in DENSITIES.items():
        folder = RES / f"mipmap-{density}"
        save_webp(emblem(size, "square"), folder / "ic_launcher.webp")
        save_webp(emblem(size, "circle"), folder / "ic_launcher_round.webp")
        print(f"{density}: {size}x{size}")

    store_assets()
    print("store: icon-512.png, feature-graphic-1024x500.png")


if __name__ == "__main__":
    main()
