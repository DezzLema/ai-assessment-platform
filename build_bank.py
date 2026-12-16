"""Загрузка материала и построение банка вопросов.
Медленный шаг (с рассуждениями): запускается один раз на материал, можно прерывать и запускать снова.
Запуск: python build_bank.py  (настройки — в config.py)
Схема генерации: по умолчанию «ответ первым + самопроверка» (selfcheck.py); SCHEME=legacy — старый способ."""
import hashlib
import json
import os
import time
from concurrent.futures import ThreadPoolExecutor, as_completed

import config
import db
import selfcheck
from llm import LLMError
from loader import LoadError, load_text
from pipeline import generate_question, is_meaningful, split_chunks

SCHEME = os.environ.get("SCHEME", "checked").strip().lower()   # checked | legacy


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


def make_questions(text, existing, limit, context=""):
    """Вопросы по одному фрагменту: только обращения к модели, базы здесь нет (выполняется в потоке).
    Вопросы внутри фрагмента идут по очереди: каждый следующий знает о предыдущих.
    context: соседние фрагменты — только чтобы модель поняла вопрос, отвечать по ним нельзя.
    Возвращает (вопросы, True если во фрагменте нечего спрашивать, секунды)."""
    t0 = time.perf_counter()
    existing, made = list(existing), []
    for _ in range(limit):
        if SCHEME == "legacy":
            q = generate_question(text, existing)
        else:
            q = selfcheck.generate(text, existing, context)
        if q is False:          # во фрагменте нечего спрашивать
            return made, True, time.perf_counter() - t0
        if q is None:
            continue
        existing.append(q["question"])
        made.append(q)
    return made, False, time.perf_counter() - t0


def context_for(chunks, i):
    """Тексты соседних фрагментов (по одному с каждой стороны) для проверки вопроса."""
    return "\n\n".join(chunks[j]["text"] for j in (i - 1, i + 1) if 0 <= j < len(chunks))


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
    print(f"Схема генерации: {'старая (одна попытка)' if SCHEME == 'legacy' else 'ответ первым + самопроверка'}")

    todo = []   # (фрагмент, сколько вопросов уже есть, их тексты, сколько нужно ещё)
    for c in chunks:
        existing = [r["text"] for r in con.execute("SELECT text FROM questions WHERE chunk_id=?", (c["id"],))]
        need = quotas[c["id"]] - len(existing)
        if need <= 0:
            continue
        if not existing and reuse_questions(con, c, need):   # такой же фрагмент уже обработан: берём его вопросы
            con.execute("UPDATE chunks SET status='done' WHERE id=?", (c["id"],))
            con.commit()
            continue
        todo.append((c, len(existing), existing, need))

    positions = {chunk["id"]: i for i, chunk in enumerate(chunks)}
    pool = ThreadPoolExecutor(max_workers=config.WORKERS)
    futures = {pool.submit(make_questions, c["text"], existing, need, context_for(chunks, positions[c["id"]])):
               (c, have) for c, have, existing, need in todo}
    for done, future in enumerate(as_completed(futures), 1):
        c, have = futures[future]
        try:
            made, empty, seconds = future.result()
        except LLMError:
            pool.shutdown(wait=False, cancel_futures=True)
            raise
        for q in made:   # запись в базу только из главного потока
            con.execute(
                "INSERT INTO questions (material_id, chunk_id, text, points, model) VALUES (?, ?, ?, ?, ?)",
                (c["material_id"], c["id"], q["question"], json.dumps(q["points"], ensure_ascii=False), config.MODEL),
            )
        status = "done" if have + len(made) else "skipped" if empty else "failed"
        con.execute("UPDATE chunks SET status=? WHERE id=?", (status, c["id"]))
        con.commit()  # вопросы фрагмента сохраняются только целиком
        print(f"[{done}/{len(todo)}] Фрагмент {c['idx'] + 1}: вопросов {len(made)} ({seconds:.0f} с)")
    pool.shutdown()


if __name__ == "__main__":
    try:
        main()
    except LoadError as e:
        print(f"\nОшибка чтения материала: {e}")
    except LLMError as e:
        print(f"\nОшибка модели: {e}")
    except KeyboardInterrupt:
        print("\nПрервано. Готовые вопросы сохранены, запустите скрипт снова, чтобы продолжить.", flush=True)
        os._exit(1)   # не ждём запросы, которые уже ушли в модель
