"""Загрузка материала и построение банка вопросов.
Медленный шаг (с рассуждениями): запускается один раз на материал, можно прерывать и запускать снова.
Запуск: python build_bank.py  (настройки — в config.py)"""
import hashlib
import json
import os
import time

import config
import db
from llm import LLMError
from loader import LoadError, load_text
from pipeline import generate_question, is_meaningful, split_chunks


def sha(s):
    return hashlib.sha256(s.encode("utf-8")).hexdigest()


def add_material(con, text):
    """Регистрирует материал и его фрагменты. Тот же текст повторно не добавляется."""
    h = sha(text)
    row = con.execute("SELECT id FROM materials WHERE content_hash=?", (h,)).fetchone()
    if row:
        return row["id"]
    material_id = con.execute(
        "INSERT INTO materials (title, content_hash) VALUES (?, ?)", (os.path.basename(config.MATERIAL_PATH), h)
    ).lastrowid
    for idx, chunk in enumerate(split_chunks(text)):
        status = "pending" if is_meaningful(chunk) else "skipped"   # оглавление и обрывки вопросов не получают
        con.execute(
            "INSERT INTO chunks (material_id, idx, text, text_hash, status) VALUES (?, ?, ?, ?, ?)",
            (material_id, idx, chunk, sha(chunk), status),
        )
    con.commit()
    return material_id


def plan_quotas(chunks):
    """Сколько вопросов нужно на каждый фрагмент: BANK_QUESTIONS раздаются по кругу (по одному на фрагмент),
    пока не кончатся или пока фрагменты не упрутся в свой максимум (QUESTIONS_PER_CHUNK и длину фрагмента).
    Если вопросов на все фрагменты не хватает, они берутся с равными промежутками по материалу."""
    cap = [max(1, min(config.QUESTIONS_PER_CHUNK, len(c["text"]) // config.CHARS_PER_QUESTION)) for c in chunks]
    quota, left = [0] * len(chunks), config.BANK_QUESTIONS
    while left > 0:
        free = [i for i in range(len(chunks)) if quota[i] < cap[i]]
        if not free:
            break
        pick = free if left >= len(free) else [free[k * len(free) // left] for k in range(left)]
        for i in pick:
            quota[i] += 1
        left -= len(pick)
    return {c["id"]: q for c, q in zip(chunks, quota)}


def reuse_questions(con, chunk, limit):
    """Если точно такой фрагмент уже обработан в другом материале, копируем его вопросы
    (вместе с решениями преподавателя об исключении), не больше limit."""
    old = con.execute(
        "SELECT id FROM chunks WHERE text_hash=? AND status='done' AND id!=? LIMIT 1",
        (chunk["text_hash"], chunk["id"]),
    ).fetchone()
    if old is None:
        return 0
    return con.execute(
        "INSERT INTO questions (material_id, chunk_id, text, points, status, model) "
        "SELECT ?, ?, text, points, status, model FROM questions WHERE chunk_id=? ORDER BY id LIMIT ?",
        (chunk["material_id"], chunk["id"], old["id"], limit),
    ).rowcount


def generate_questions(con, chunk, limit):
    existing = [r["text"] for r in con.execute("SELECT text FROM questions WHERE chunk_id=?", (chunk["id"],))]
    count = 0
    for _ in range(limit):
        q = generate_question(chunk["text"], existing)
        if q is False:          # во фрагменте нечего спрашивать
            return count, True
        if q is None:
            continue
        existing.append(q["question"])
        con.execute(
            "INSERT INTO questions (material_id, chunk_id, text, points, model) VALUES (?, ?, ?, ?, ?)",
            (chunk["material_id"], chunk["id"], q["question"], json.dumps(q["points"], ensure_ascii=False), config.MODEL),
        )
        count += 1
    return count, False


def main():
    con = db.connect()
    text, info = load_text(config.MATERIAL_PATH)
    share = 100 * info["kept"] // info["raw"]
    print(f"Текст очищен от оглавления, заголовков и колонтитулов: оставлено {info['kept']} из {info['raw']} символов ({share}%)")
    if share < 50:
        print("Внимание: отброшено больше половины текста. Проверьте файл: возможно, оглавление "
              "или список литературы «съели» основной текст.")
    material_id = add_material(con, text)
    chunks = con.execute(
        "SELECT * FROM chunks WHERE material_id=? AND status!='skipped' ORDER BY idx", (material_id,)
    ).fetchall()
    skipped = con.execute(
        "SELECT COUNT(*) FROM chunks WHERE material_id=? AND status='skipped'", (material_id,)
    ).fetchone()[0]
    quotas = plan_quotas(chunks)
    print(f"Материал {material_id}. Фрагментов: {len(chunks)}, пропущено без осмысленного текста: {skipped}. "
          f"Вопросов в плане: {sum(quotas.values())} (максимум по материалу и настройкам)")

    for c in chunks:
        have = con.execute("SELECT COUNT(*) FROM questions WHERE chunk_id=?", (c["id"],)).fetchone()[0]
        need = quotas[c["id"]] - have
        if need <= 0:
            continue
        t0 = time.perf_counter()
        count, empty = (reuse_questions(con, c, need) if have == 0 else 0), False
        if not count:
            count, empty = generate_questions(con, c, need)
        status = "done" if have + count else "skipped" if empty else "failed"
        con.execute("UPDATE chunks SET status=? WHERE id=?", (status, c["id"]))
        con.commit()  # вопросы фрагмента сохраняются только целиком
        print(f"Фрагмент {c['idx'] + 1}: вопросов {count} ({time.perf_counter() - t0:.0f} с)")


if __name__ == "__main__":
    try:
        main()
    except LoadError as e:
        print(f"\nОшибка чтения материала: {e}")
    except LLMError as e:
        print(f"\nОшибка модели: {e}")