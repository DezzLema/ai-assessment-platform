"""Генерация иконок приложений (iOS и store-ассеты).

Требования App Store: 1024x1024 PNG без альфа-канала и скруглений.
"""

from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

ROOT = Path(__file__).resolve().parent.parent
IOS = ROOT / "ios" / "AssessmentApp" / "App" / "Assets.xcassets"
FONT_BOLD = Path("C:/Windows/Fonts/arialbd.ttf")
FONT_REGULAR = Path("C:/Windows/Fonts/arial.ttf")

SIZE = 1024
SS = 4  # суперсэмплинг


# Вертикальный градиент.
def gradient(size: int, top: tuple[int, int, int], bottom: tuple[int, int, int]) -> Image.Image:
    img = Image.new("RGB", (size, size), top)
    draw = ImageDraw.Draw(img)
    for y in range(size):
        t = y / max(size - 1, 1)
        color = tuple(round(a + (b - a) * t) for a, b in zip(top, bottom))
        draw.line([(0, y), (size, y)], fill=color)
    return img


def diagonal_glow(img: Image.Image, color: tuple[int, int, int], alpha: int = 40) -> Image.Image:
    """Мягкий световой блик по диагонали, чтобы фон не был плоским."""
    overlay = Image.new("RGBA", img.size, (0, 0, 0, 0))
    draw = ImageDraw.Draw(overlay)
    w, h = img.size
    draw.polygon(
        [(0, int(h * 0.55)), (w, int(h * 0.08)), (w, int(h * 0.42)), (0, int(h * 0.92))],
        fill=(*color, alpha),
    )
    overlay = overlay.filter(ImageFilter.GaussianBlur(radius=w // 12))
    return Image.alpha_composite(img.convert("RGBA"), overlay).convert("RGB")


# Полупрозрачная скруглённая панель.
def rounded_panel(img: Image.Image, box: tuple[int, int, int, int], radius: int, color, alpha: int = 26):
    overlay = Image.new("RGBA", img.size, (0, 0, 0, 0))
    ImageDraw.Draw(overlay).rounded_rectangle(box, radius=radius, fill=(*color, alpha))
    return Image.alpha_composite(img.convert("RGBA"), overlay).convert("RGB")


# Подбирает размер шрифта под нужную ширину.
def fit_font(path: Path, text: str, target_width: int, max_size: int = 600) -> ImageFont.FreeTypeFont:
    size = max_size
    while size > 10:
        font = ImageFont.truetype(str(path), size)
        left, _, right, _ = font.getbbox(text)
        if (right - left) <= target_width:
            return font
        size -= 8
    return ImageFont.truetype(str(path), 10)


def draw_centered(draw: ImageDraw.ImageDraw, box, text, font, fill, spacing=0):
    """Рисует текст по центру прямоугольника с трекингом."""
    x0, y0, x1, y1 = box
    widths = []
    for ch in text:
        left, _, right, _ = draw.textbbox((0, 0), ch, font=font)
        widths.append(right - left)
    total = sum(widths) + spacing * max(len(text) - 1, 0)
    ascent, descent = font.getmetrics()
    height = ascent + descent
    x = x0 + ((x1 - x0) - total) / 2
    y = y0 + ((y1 - y0) - height) / 2
    for ch, w in zip(text, widths):
        draw.text((x, y), ch, font=font, fill=fill)
        x += w + spacing


# Иконка РИТГ: синий градиент, шкала аттестации, подпись.
def ritg_icon() -> Image.Image:
    size = SIZE * SS
    base = gradient(size, (24, 41, 54), (11, 111, 168))  # navy -> ритг-синий
    base = diagonal_glow(base, (20, 149, 224), alpha=52)

    # Тонкая «шкала аттестации» — три полосы справа сверху.
    draw = ImageDraw.Draw(base)
    bar_color = (230, 244, 252)
    for i, width in enumerate((0.10, 0.075, 0.05)):
        y = int(size * (0.13 + i * 0.062))
        x0 = int(size * 0.70)
        draw.rounded_rectangle(
            [x0, y, x0 + int(size * width), y + int(size * 0.016)],
            radius=int(size * 0.008),
            fill=bar_color,
        )

    text = "РИТГ"
    font = fit_font(FONT_BOLD, text, int(size * 0.52))
    draw_centered(draw, (0, int(size * 0.34), size, int(size * 0.66)), text, font, (255, 255, 255), spacing=int(size * 0.012))

    # Подчёркивание-акцент.
    draw.rounded_rectangle(
        [int(size * 0.30), int(size * 0.685), int(size * 0.70), int(size * 0.704)],
        radius=int(size * 0.01),
        fill=(20, 149, 224),
    )

    caption_font = ImageFont.truetype(str(FONT_REGULAR), int(size * 0.045))
    draw_centered(
        draw,
        (0, int(size * 0.72), size, int(size * 0.79)),
        "АТТЕСТАЦИЯ СОТРУДНИКОВ",
        caption_font,
        (198, 226, 240),
        spacing=int(size * 0.008),
    )
    return base.resize((SIZE, SIZE), Image.LANCZOS)


# Иконка кафедры ВТ: синий градиент и сетка.
def vt_icon() -> Image.Image:
    size = SIZE * SS
    base = gradient(size, (13, 71, 161), (21, 101, 192))  # тёмно-синий -> синий
    base = diagonal_glow(base, (144, 202, 249), alpha=46)

    draw = ImageDraw.Draw(base)
    # Едва заметная сетка — «инженерная» тема кафедры.
    grid = (255, 255, 255, 12)
    overlay = Image.new("RGBA", base.size, (0, 0, 0, 0))
    gdraw = ImageDraw.Draw(overlay)
    step = size // 14
    for x in range(step, size, step):
        gdraw.line([(x, 0), (x, size)], fill=grid, width=max(1, size // 900))
    for y in range(step, size, step):
        gdraw.line([(0, y), (size, y)], fill=grid, width=max(1, size // 900))
    base = Image.alpha_composite(base.convert("RGBA"), overlay).convert("RGB")
    draw = ImageDraw.Draw(base)

    text = "ВТ"
    font = fit_font(FONT_BOLD, text, int(size * 0.40))
    draw_centered(draw, (0, int(size * 0.28), size, int(size * 0.62)), text, font, (255, 255, 255), spacing=int(size * 0.02))

    draw.rounded_rectangle(
        [int(size * 0.32), int(size * 0.635), int(size * 0.68), int(size * 0.652)],
        radius=int(size * 0.009),
        fill=(144, 202, 249),
    )

    caption_font = ImageFont.truetype(str(FONT_BOLD), int(size * 0.055))
    draw_centered(
        draw,
        (0, int(size * 0.675), size, int(size * 0.735)),
        "УлГТУ",
        caption_font,
        (227, 242, 253),
        spacing=int(size * 0.012),
    )
    caption_font2 = ImageFont.truetype(str(FONT_REGULAR), int(size * 0.038))
    draw_centered(
        draw,
        (0, int(size * 0.735), size, int(size * 0.785)),
        "КАФЕДРА ВТ",
        caption_font2,
        (187, 222, 251),
        spacing=int(size * 0.010),
    )
    return base.resize((SIZE, SIZE), Image.LANCZOS)


# Сохраняет PNG без альфа-канала.
def save_flat(img: Image.Image, path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    img.convert("RGB").save(path, format="PNG", optimize=True)
    print(f"  {path.relative_to(ROOT)} — {path.stat().st_size // 1024} KiB")


# Пишет Contents.json для иконки.
def update_contents(iconset: Path, filename: str) -> None:
    contents = iconset / "Contents.json"
    contents.write_text(
        """{
  "images" : [
    {
      "filename" : "%s",
      "idiom" : "universal",
      "platform" : "ios",
      "size" : "1024x1024"
    }
  ],
  "info" : {
    "author" : "xcode",
    "version" : 1
  }
}
""" % filename,
        encoding="utf-8",
    )
    print(f"  {contents.relative_to(ROOT)}")


# Собирает иконки iOS и store-ассеты Android.
def main() -> None:
    print("iOS:")
    for iconset, name, maker in (
        ("AppIcon.appiconset", "AppIcon-1024.png", vt_icon),
        ("AppIcon_RITG.appiconset", "AppIcon_RITG-1024.png", ritg_icon),
    ):
        target = IOS / iconset
        save_flat(maker(), target / name)
        update_contents(target, name)

    print("Android store-ассеты:")
    store = ROOT / "mobile-android" / "app-vt" / "store"
    save_flat(vt_icon(), store / "icon-512.png")
    vt_store_512 = Image.open(store / "icon-512.png").resize((512, 512), Image.LANCZOS)
    vt_store_512.save(store / "icon-512.png", format="PNG", optimize=True)
    feature = Image.new("RGB", (1024, 500), (13, 71, 161))
    bg = gradient(500, (13, 71, 161), (21, 101, 192)).resize((1024, 500), Image.LANCZOS)
    feature.paste(bg, (0, 0))
    draw = ImageDraw.Draw(feature)
    icon = vt_icon().resize((330, 330), Image.LANCZOS)
    feature.paste(icon, (90, 85))
    font = ImageFont.truetype(str(FONT_BOLD), 84)
    draw.text((470, 165), "Кафедра ВТ", font=font, fill=(255, 255, 255))
    font2 = ImageFont.truetype(str(FONT_REGULAR), 40)
    draw.text((474, 275), "Аттестация и зачёт онлайн", font=font2, fill=(187, 222, 251))
    save_flat(feature, store / "feature-graphic-1024x500.png")


if __name__ == "__main__":
    main()
