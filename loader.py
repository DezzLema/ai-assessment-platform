"""Загрузка материала из .txt / .md / .docx / .pdf с очисткой от оглавления, заголовков и служебного текста.

Читатель каждого формата возвращает список элементов (вид, текст), где вид:
  "heading" — заголовок, "toc" — строка оглавления или служебный текст (номер страницы, колонтитул),
  "para" — абзац.
Затем clean() оставляет только осмысленный текст: абзацы, разделённые пустой строкой.
Всё построено на эвристиках: результат нужно просматривать (см. README)."""
import os
import re
import shutil
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile
from collections import Counter
from pathlib import Path

W = "{http://schemas.openxmlformats.org/wordprocessingml/2006/main}"


class LoadError(Exception):
    pass


TOC_TITLES = {"оглавление", "содержание", "содержимое", "contents", "table of contents"}
BIB_TITLES = {"список литературы", "литература", "библиография", "список источников", "references", "bibliography"}

_CHAPTER = r"(?i:глава|раздел|часть|параграф|приложение|chapter|section|part|appendix)"
# «Введение ........ 5»
DOT_LEADER = re.compile(r"(?:\.\s*){4,}\d{1,4}\s*$|…+\s*\d{1,4}\s*$")
# «1.2 Испарение воды 7», «Глава 3 Осадки 12»
NUMBERED_PAGE = re.compile(rf"^(?:{_CHAPTER}\s+\S+|\d+(?:\.\d+)*\.?)\s(?=[A-ZА-ЯЁ]).{{2,90}}?\s\d{{1,3}}$")
# «Глава 3. Осадки», «Раздел II»
CHAPTER_LINE = re.compile(rf"^{_CHAPTER}\s+[\dIVXLC]+\b\.?[^.!?]{{0,80}}$")
# «1.1 Испарение», «2.3.4 Осадки в горах» (многоуровневая нумерация, короткая строка без точки)
NUMBERED_HEADING = re.compile(r"^\d+(?:\.\d+)+\.?\s+(?=[A-ZА-ЯЁ])[^.!?]{2,90}$")
# «12», «- 12 -», «стр. 12»
PAGE_NUMBER = re.compile(r"^[-–—\s]*(?i:стр\.?|страница|page)?\s*\d{1,4}\s*[-–—]*$")
PAGE_EDGE = re.compile(r"^\d{1,4}\s+\S|\S\s+\d{1,4}$")   # номер страницы в начале или конце строки
SENTENCE_END = re.compile(r"[.!?…][»\")]*$")
# Колонтитул с номером страницы: «30 Глава 1. Введение», «Глава 2. Тестирование 41»
RUNNING_HEADER = re.compile(rf"^\d{{1,4}}\s+{_CHAPTER}\s+[\dIVXLC]+\b.{{0,100}}$|^{_CHAPTER}\s+[\dIVXLC]+\b.{{0,100}}\s\d{{1,4}}$")
# Выходные данные и благодарности: такие абзацы не материал для вопросов
FRONT_MATTER = re.compile(r"\bISBN\b|\bУДК\b|\bББК\b|©|\bCopyright\b|Все права защищены|Права на издание|Library of Congress"
                          r"|[\w.+-]+@[\w-]+\.\w+|издательств|эт(?:у|ой|а) книг", re.I)
ACKNOWLEDGMENT = re.compile(r"благодарн|благодарю|благодарност|спасибо|признательн|рецензент", re.I)
FRONT_TITLES = {"благодарности", "предисловие", "предисловие автора", "от автора", "от издательства", "об авторе", "об авторах",
                "о рецензентах", "посвящение", "о книге", "для кого эта книга", "условные обозначения",
                "acknowledgments", "acknowledgements", "preface", "about the author", "about the authors", "dedication"}
# Признаки программного кода в слове: скобки, «;», «=», camelCase, вызовы методов, комментарии
CODE_TOKEN = re.compile(r"[{}\[\];=<>]|\w\(|\)\.|\w\.\w+\(|[a-z][A-Z]|->|=>|::|//")
CODE_SHARE = 0.35    # доля «кодовых» слов в абзаце, после которой он считается листингом
EARLY_SHARE = 0.06   # доля документа от начала, где ищутся выходные данные и благодарности
URL = re.compile(r"\s*\(?\s*(?:https?://|www\.)[^\s)]+\)?")

# Фрагменты, из которых получаются вопросы «не по теме»: биографии авторов, выходные данные, указатель.
# Их отбрасывает suspect_chunk (ниже); проверка дешёвая и работает без модели.
BIO_MARK = re.compile(r"(?:работал[аи]?|трудил[ася]|опыт работы|стаж|более \d+ лет|\d+ лет опыта|в компании)", re.I)
NAME_LINE = re.compile(r"[А-ЯЁ][а-яё]+\s+[А-ЯЁ][а-яё]+(?:\s+[А-ЯЁ][а-яё]+)?\s*[—–-]\s*\S")
COLOPHON_MARKS = [re.compile(p) for p in (
    r"ISBN", r"is published and sold by permission", r"O’Reilly Media", r"Подписано в печать",
    r"Изготовитель", r"Тираж", r"УДК", r"ББК", r"перевод с английск",
)]
INDEX_LINE = re.compile(r"\b\d{1,4}(?:,\s*\d{1,4}){2,}\b")


def suspect_chunk(text):
    """Причина отбросить фрагмент как «служебный» (None — обычный текст):
    биографии авторов, выходные данные (колофон), список имён или предметный указатель."""
    marks = sum(1 for p in COLOPHON_MARKS if p.search(text))
    if marks >= 2:
        return "выходные данные"
    names = NAME_LINE.findall(text)
    if len(names) >= 2 and BIO_MARK.search(text):
        return "биографии авторов"
    if len(names) >= 3:
        return "список имён"
    lines = [l.strip() for l in text.split("\n") if l.strip()]
    if lines and sum(1 for l in lines if INDEX_LINE.search(l)) / len(lines) > 0.5:
        return "предметный указатель"
    return None


def _title_key(text):
    t = re.sub(r"^[\d.\s]+", "", text.lower())
    return re.sub(r"[^\w\s]", "", t).strip()


def _is_service_line(line):
    return bool(
        PAGE_NUMBER.match(line) or DOT_LEADER.search(line) or NUMBERED_PAGE.match(line)
        or CHAPTER_LINE.match(line) or NUMBERED_HEADING.match(line) or RUNNING_HEADER.match(line)
    )


def _is_prose(text):
    return len(text) >= 200 and len(re.findall(r"[.!?…](?:\s|$)", text)) >= 2


# ---------- общая очистка ----------

def clean(items, log=None):
    """Оставляет только осмысленные абзацы. Режимы пропуска:
    toc       — после заголовка «Оглавление» до следующего заголовка или первого абзаца с обычным текстом;
    toc_lines — после абзаца «Оглавление» (формат без заголовков): короткие строки без точки в конце;
    bib       — после заголовка «Список литературы», «Благодарности», «Предисловие» и т. п. до следующего заголовка.
    Также в начале документа (первые EARLY_SHARE) пропускаются абзацы с выходными данными (ISBN, УДК, ©) и благодарностями, из текста убираются ссылки.
    log — список, куда записывается всё удалённое: (причина, текст)."""
    paras, skip = [], None
    total, pos = sum(len(t) for _, t in items) or 1, 0

    def drop(reason, text):
        if log is not None:
            log.append((reason, text))

    for kind, text in items:
        early = pos <= EARLY_SHARE * total     # выходные данные и благодарности бывают только в начале документа
        pos += len(text)
        text = re.sub(r"[ \t]+", " ", text).strip()
        if not text:
            continue
        if kind == "toc":
            drop("служебная строка (колонтитул, номер страницы, подпись, оглавление)", text)
            continue
        key = _title_key(text)
        if kind == "heading":
            skip = "toc" if key in TOC_TITLES else "bib" if key in BIB_TITLES | FRONT_TITLES else None
            drop("заголовок" if skip is None else "заголовок раздела, который пропускается целиком", text)
            continue
        if key in TOC_TITLES and len(text) < 40:
            skip = "toc_lines"
            drop("заголовок оглавления", text)
            continue
        if skip == "bib":
            drop("раздел литературы, предисловия или благодарностей", text)
            continue
        if early and (FRONT_MATTER.search(text) or len(ACKNOWLEDGMENT.findall(text)) >= 2):
            drop("выходные данные, благодарности или упоминание издательства", text)
            continue
        text = URL.sub("", text)
        if skip == "toc":
            if not _is_prose(text):
                drop("оглавление", text)
                continue
            skip = None
        tokens = text.split()
        if tokens and sum(bool(CODE_TOKEN.search(t)) for t in tokens) / len(tokens) > CODE_SHARE:
            drop("программный код", text)
            continue
        kept = []
        for line in text.split("\n"):
            line = line.strip()
            if not line:
                continue
            if _is_service_line(line):
                drop("строка вида «Глава N», «1.2 Название», номер страницы", line)
                continue
            if skip == "toc_lines":
                if len(line) < 100 and not SENTENCE_END.search(line):
                    drop("оглавление", line)
                    continue
                skip = None
            kept.append(line)
        if kept:
            paras.append("\n".join(kept))
    return "\n\n".join(paras)


# ---------- TXT / MD ----------

def _read_text(path):
    raw = None
    for enc in ("utf-8-sig", "cp1251"):
        try:
            with open(path, encoding=enc) as f:
                raw = f.read()
            break
        except UnicodeDecodeError:
            continue
    if raw is None:
        raise LoadError("не удалось определить кодировку файла (нужна UTF-8 или Windows-1251)")

    items, buf = [], []

    def flush():
        if not buf:
            return
        # Одиночная короткая строка без точки в конце, отдельная от текста, — заголовок
        if len(buf) == 1 and len(buf[0]) <= 100 and not SENTENCE_END.search(buf[0]):
            items.append(("heading", buf[0]))
        else:
            items.append(("para", "\n".join(buf)))
        buf.clear()

    for line in raw.splitlines():
        line = line.strip()
        if line.startswith("#"):                 # заголовок Markdown
            flush()
            items.append(("heading", line.lstrip("# ").strip()))
        elif not line:
            flush()
        else:
            buf.append(line)
    flush()
    return items


# ---------- DOCX (только стандартная библиотека) ----------

_TOC_STYLES = ("toc", "оглавление", "содержание", "contents", "table of contents")
_HEADING_STYLES = ("heading", "заголовок", "title", "subtitle", "подзаголовок", "caption", "подпись", "название объекта")


def _docx_text(p):
    parts = []
    for el in p.iter():
        if el.tag == W + "t":
            parts.append(el.text or "")
        elif el.tag in (W + "tab", W + "br"):
            parts.append(" ")
    return "".join(parts)


def _all_bold(p):
    runs = [r for r in p.iter(W + "r") if "".join(t.text or "" for t in r.iter(W + "t")).strip()]
    if not runs:
        return False
    for r in runs:
        rpr = r.find(W + "rPr")
        b = rpr.find(W + "b") if rpr is not None else None
        if b is None or b.get(W + "val") in ("0", "false"):
            return False
    return True


def _read_docx(path):
    try:
        with zipfile.ZipFile(path) as z:
            doc = ET.fromstring(z.read("word/document.xml"))
            styles = ET.fromstring(z.read("word/styles.xml")) if "word/styles.xml" in z.namelist() else None
    except (zipfile.BadZipFile, KeyError, ET.ParseError) as e:
        raise LoadError(f"не удалось прочитать DOCX: {e}")

    names = {}   # styleId -> имя стиля (в нижнем регистре; у встроенных стилей имена английские)
    if styles is not None:
        for st in styles.iter(W + "style"):
            name = st.find(W + "name")
            if st.get(W + "styleId") and name is not None:
                names[st.get(W + "styleId")] = (name.get(W + "val") or "").lower()

    items = []
    for p in doc.iter(W + "p"):     # колонтитулы и сноски лежат в других частях файла и сюда не попадают
        text = _docx_text(p)
        if not text.strip():
            continue
        style = ""
        ppr = p.find(W + "pPr")
        ps = ppr.find(W + "pStyle") if ppr is not None else None
        if ps is not None:
            sid = ps.get(W + "val") or ""
            style = names.get(sid, sid.lower())
        if style.startswith(_TOC_STYLES):
            kind = "toc"
        elif style.startswith(_HEADING_STYLES):
            kind = "heading"
        elif len(text.strip()) <= 100 and not SENTENCE_END.search(text.strip()) and _all_bold(p):
            kind = "heading"        # заголовок без стиля, набранный жирным
        else:
            kind = "para"
        items.append((kind, text))
    return items


# ---------- DOC и RTF: конвертация в DOCX ----------

def _find_soffice():
    for name in ("soffice", "soffice.exe", "libreoffice"):
        path = shutil.which(name)
        if path:
            return path
    for path in (r"C:\Program Files\LibreOffice\program\soffice.exe",
                 r"C:\Program Files (x86)\LibreOffice\program\soffice.exe"):
        if os.path.exists(path):
            return path
    return None


def _convert_to_docx(path, tmp):
    """Конвертирует .doc / .rtf в .docx внутри папки tmp: сначала LibreOffice, затем Microsoft Word (Windows)."""
    src = os.path.join(tmp, "source" + os.path.splitext(path)[1].lower())
    out = os.path.join(tmp, "source.docx")
    shutil.copy(path, src)
    reasons = []

    soffice = _find_soffice()
    if soffice:
        try:
            subprocess.run(
                [soffice, f"-env:UserInstallation={Path(tmp, 'profile').as_uri()}", "--headless",
                 "--convert-to", "docx", "--outdir", tmp, src],
                capture_output=True, timeout=180,
            )
        except (OSError, subprocess.TimeoutExpired) as e:
            reasons.append(f"LibreOffice: {e}")
        if os.path.exists(out):
            return out
        reasons.append("LibreOffice не смог конвертировать файл")
    else:
        reasons.append("LibreOffice не найден")

    if sys.platform == "win32":
        try:
            import win32com.client
            word = win32com.client.DispatchEx("Word.Application")
            try:
                word.Visible = False
                doc = word.Documents.Open(os.path.abspath(src), ReadOnly=True)
                doc.SaveAs2(os.path.abspath(out), FileFormat=16)    # 16 = DOCX
                doc.Close(False)
            finally:
                word.Quit()
            if os.path.exists(out):
                return out
        except ImportError:
            reasons.append("для Microsoft Word нужен пакет pywin32 (pip install pywin32)")
        except Exception as e:      # ошибки COM бывают самыми разными
            reasons.append(f"Microsoft Word: {e}")

    raise LoadError("для .doc и .rtf нужна конвертация в .docx: установите LibreOffice (libreoffice.org, бесплатно) "
                    "или сохраните файл в Word как .docx. Причины: " + "; ".join(reasons))


def _read_doc_rtf(path):
    with open(path, "rb") as f:
        head = f.read(8)
    # .doc — контейнер OLE; Word часто сохраняет RTF или DOCX под расширением .doc
    if not (head.startswith(b"\xd0\xcf\x11\xe0\xa1\xb1\x1a\xe1") or head.startswith((b"PK", b"{\\rtf"))):
        raise LoadError("файл не похож на документ Word или RTF (повреждён или другого формата)")
    with tempfile.TemporaryDirectory() as tmp:
        return _read_docx(_convert_to_docx(path, tmp))


# ---------- PDF (pdfplumber) ----------

PDF_CAPTION = re.compile(r"^(рис\.?|рисунок|табл\.?|таблица|схема|фото|fig\.?|figure|table)\s*\d+", re.I)


def _in_margin(line, height):
    return line["top"] < 0.12 * height or line["bottom"] > 0.88 * height


def _hf_key(text):
    return re.sub(r"\d+", "#", text.lower())


def _pdf_kind(line, height, body, repeated, repeated_any):
    t = line["text"]
    if PAGE_NUMBER.match(t):
        return "toc"
    if _in_margin(line, height) and _hf_key(t) in repeated:       # колонтитул
        return "toc"
    if _in_margin(line, height) and len(t) <= 100 and PAGE_EDGE.search(t) and not SENTENCE_END.search(t):
        return "toc"                                              # колонтитул: короткая строка у края с номером страницы
    if _hf_key(t) in repeated_any and len(t) <= 100 and not SENTENCE_END.search(t):
        return "toc"
    if DOT_LEADER.search(t) or NUMBERED_PAGE.match(t):             # строка оглавления
        return "toc"
    if RUNNING_HEADER.match(t):                                    # колонтитул с номером страницы
        return "toc"
    if PDF_CAPTION.match(t):                                       # подпись к рисунку или таблице
        return "toc"
    if len(t) <= 150 and line["size"] >= body * 1.15:              # крупный шрифт
        return "heading"
    if line["bold"] and len(t) <= 90 and not SENTENCE_END.search(t):
        return "heading"
    if CHAPTER_LINE.match(t) or NUMBERED_HEADING.match(t):
        return "heading"
    return "para"


def _new_paragraph(prev, cur, right):
    if prev["page"] == cur["page"] and cur["top"] - prev["bottom"] > 0.6 * (prev["bottom"] - prev["top"]):
        return True      # увеличенный отступ между строками
    return bool(SENTENCE_END.search(prev["text"])) and prev["x1"] < 0.85 * right   # конец абзаца: короткая последняя строка


def _join_lines(lines):
    out = lines[0]
    for nxt in lines[1:]:
        if out.endswith(("-", "­")) and nxt[:1].islower():     # перенос слова
            out = out[:-1] + nxt
        else:
            out += " " + nxt
    return out


def _read_pdf(path):
    try:
        import pdfplumber
    except ImportError:
        raise LoadError("для PDF нужна библиотека pdfplumber: pip install pdfplumber")

    pages = []
    try:
        with pdfplumber.open(path) as pdf:
            for i, page in enumerate(pdf.pages):
                lines = []
                boxes = [(im["x0"], im["top"], im["x1"], im["bottom"]) for im in page.images]
                if boxes:     # текст, лежащий поверх картинки (надписи на схемах), в материал не берём
                    page = page.filter(lambda o: o.get("object_type") != "char" or not any(
                        x0 <= (o["x0"] + o["x1"]) / 2 <= x1 and t <= (o["top"] + o["bottom"]) / 2 <= b
                        for x0, t, x1, b in boxes))
                for ln in page.extract_text_lines(return_chars=True, strip=True):
                    chars = [c for c in ln["chars"] if c["text"].strip()]
                    if not chars:
                        continue
                    lines.append({
                        "text": ln["text"].strip(), "page": i,
                        "size": sum(c["size"] for c in chars) / len(chars),
                        "bold": all(re.search(r"bold|black|heavy", c["fontname"], re.I) for c in chars),
                        "x1": ln["x1"], "top": ln["top"], "bottom": ln["bottom"],
                    })
                pages.append((page.height, lines))
    except Exception as e:      # pdfplumber/pdfminer бросают разные исключения
        raise LoadError(f"не удалось прочитать PDF: {e}")

    total = sum(len(l["text"]) for _, ls in pages for l in ls)
    if total < 100:
        raise LoadError("в PDF нет текстового слоя (похоже, это скан): нужно предварительное распознавание (OCR)")

    # Размер основного текста — самый частый размер шрифта (по числу символов)
    sizes = Counter()
    for _, ls in pages:
        for l in ls:
            sizes[round(l["size"] * 2) / 2] += len(l["text"])
    body = sizes.most_common(1)[0][0]

    # Колонтитулы: короткие строки у краёв страницы, повторяющиеся на многих страницах (цифры не учитываются)
    seen = Counter()
    for height, ls in pages:
        seen.update({_hf_key(l["text"]) for l in ls if _in_margin(l, height)})
    repeated = {k for k, n in seen.items() if n >= max(3, 0.3 * len(pages))}
    # Короткие строки без точки, повторяющиеся на многих страницах в любом месте (колонтитулы не у самого края)
    anywhere = Counter()
    for _, ls in pages:
        anywhere.update({_hf_key(l["text"]) for l in ls if len(l["text"]) <= 100 and not SENTENCE_END.search(l["text"])})
    repeated_any = {k for k, n in anywhere.items() if n >= max(5, 0.1 * len(pages))}

    items, para, prev = [], [], None

    def flush():
        if para:
            text = _join_lines(para)
            lone = len(para) == 1 and len(text) <= 60 and not SENTENCE_END.search(text)
            items.append(("heading" if lone else "para", text))   # одиночная короткая строка без точки: заголовок или подпись
            para.clear()

    for height, ls in pages:
        for l in ls:
            l["kind"] = _pdf_kind(l, height, body, repeated, repeated_any)
        xs = sorted(l["x1"] for l in ls if l["kind"] == "para")
        right = xs[int(0.9 * (len(xs) - 1))] if xs else 0
        for l in ls:
            if l["kind"] == "toc":     # колонтитул, номер страницы, подпись: абзац через них продолжается
                items.append((l["kind"], l["text"]))
                continue
            if l["kind"] != "para":
                flush()
                prev = None
                items.append((l["kind"], l["text"]))
                continue
            if prev is not None and _new_paragraph(prev, l, right):
                flush()
            para.append(l["text"].replace("­", "-") if l["text"].endswith("­") else l["text"])
            prev = l
    flush()
    return items


# ---------- точка входа ----------

def load_text(path):
    """Возвращает (очищенный текст, сводка)."""
    readers = {".txt": _read_text, ".md": _read_text, ".docx": _read_docx, ".doc": _read_doc_rtf,
               ".rtf": _read_doc_rtf, ".pdf": _read_pdf}
    ext = os.path.splitext(path)[1].lower()
    if ext not in readers:
        raise LoadError(f"формат {ext or '(без расширения)'} не поддерживается: нужен .txt, .md, .docx, .doc, .rtf или .pdf")
    items = readers[ext](path)
    log = []
    text = clean(items, log)
    # мягкий перенос в книге стоит вместо обычного дефиса («из-за», «веб-приложения», «Wi-Fi»),
    # а нулевой пробел и BOM ломают поиск цитаты: убираем их до нарезки на фрагменты
    text = text.replace("\u00ad", "-").replace("\u200b", "").replace("\ufeff", "")
    if len(text) < 200:
        raise LoadError(f"после очистки в материале почти нет текста ({len(text)} символов)")
    raw = sum(len(t) for _, t in items) or 1
    dropped = sum(1 for k, _ in items if k in ("heading", "toc"))
    return text, {"raw": raw, "kept": len(text), "dropped": dropped, "log": log}
