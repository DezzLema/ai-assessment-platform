"""Подготовка тестовых данных в БД установленного приложения (debug-сборка).

Требуется отладка по USB и debuggable APK (run-as). Скрипт:
1. останавливает приложение;
2. забирает Room-базу с устройства;
3. добавляет администратора, сотрудника, аттестации и вопросы;
4. возвращает базу обратно и чистит WAL.

Запуск: python tools/seed.py
"""

from __future__ import annotations

import sqlite3
import subprocess
import sys
from pathlib import Path

ADB = Path(r"C:\Users\DezzLem\AppData\Local\Android\Sdk\platform-tools\adb.exe")
PKG = "ru.ritg.assessmentritg"
REMOTE = f"/data/data/{PKG}/databases/assessment_database"
LOCAL = Path(__file__).resolve().parent.parent / "artifacts" / "assessment_database"


def adb(*args: str, **kwargs) -> subprocess.CompletedProcess:
    return subprocess.run([str(ADB), *args], capture_output=True, **kwargs)


def main() -> int:
    LOCAL.parent.mkdir(parents=True, exist_ok=True)

    adb("shell", "am", "force-stop", PKG)
    listing = adb("shell", "run-as", PKG, "ls", "-l", "databases")
    print(listing.stdout.decode("utf-8", "replace"))

    pulled_bytes = 0
    for suffix in ("", "-wal", "-shm"):
        target = LOCAL.with_name(LOCAL.name + suffix)
        data = adb("exec-out", "run-as", PKG, "cat", REMOTE + suffix).stdout
        if data:
            target.write_bytes(data)
            pulled_bytes += len(data)
        elif target.exists():
            target.unlink()
    print(f"db pulled: {pulled_bytes} bytes (main + wal + shm)")

    con = sqlite3.connect(LOCAL)
    con.execute("PRAGMA journal_mode=DELETE")
    tables = [row[0] for row in con.execute(
        "SELECT name FROM sqlite_master WHERE type='table'"
    )]
    print("tables:", tables)

    # 1. Первый зарегистрированный пользователь становится администратором.
    con.execute("UPDATE users SET role='ADMIN', fullName='Иванов Иван Иванович' "
                "WHERE email='ivanov@ritg.ru'")

    # 2. Сотрудник для проверки пользовательского сценария.
    con.execute(
        "INSERT OR REPLACE INTO users (id, fullName, email, password, role, direction) "
        "VALUES (2, 'Петров Пётр Петрович', 'petrov@ritg.ru', '1234', 'STUDENT', "
        "'Информационные технологии')"
    )

    # 3. Аттестация с вопросами и вторая — с истёкшим сроком.
    con.execute(
        "INSERT OR REPLACE INTO subjects "
        "(id, title, description, deadline, timeLimitMinutes, questionsCount) "
        "VALUES (1, 'Аттестация по охране труда', "
        "'Проверка знаний требований охраны труда и порядка действий при ЧС.', "
        "'31.12.2026', 15, 3)"
    )
    con.execute(
        "INSERT OR REPLACE INTO subjects "
        "(id, title, description, deadline, timeLimitMinutes, questionsCount) "
        "VALUES (2, 'Регламент работы с обращениями', "
        "'Порядок приёма и сроки ответа на обращения граждан.', "
        "'01.01.2020', 10, 2)"
    )
    con.execute("DELETE FROM questions WHERE subjectId IN (1, 2)")
    questions = [
        (1, 1, "Какие действия предусмотрены при обнаружении возгорания в помещении?", 1, 0),
        (2, 1, "Кто отвечает за сохранность персональных данных в подразделении?", 1, 0),
        (3, 1, "Опишите порядок эвакуации сотрудников из здания.", 1, 0),
        (4, 2, "В какой срок необходимо ответить на обращение гражданина?", 1, 1),
        (5, 2, "Какие сведения указываются в регистрационной карточке обращения?", 1, 1),
    ]
    con.executemany(
        "INSERT OR REPLACE INTO questions (id, subjectId, text, maxScore, isGenerated) "
        "VALUES (?, ?, ?, ?, ?)",
        questions,
    )
    con.commit()
    con.execute("PRAGMA wal_checkpoint(TRUNCATE)")

    print("users:", list(con.execute("SELECT id, fullName, email, role FROM users")))
    print("subjects:", list(con.execute("SELECT id, title, deadline FROM subjects")))
    print("questions:", con.execute("SELECT COUNT(*) FROM questions").fetchone()[0])
    con.close()

    for suffix in ("-wal", "-shm"):
        sidecar = LOCAL.with_name(LOCAL.name + suffix)
        if sidecar.exists():
            sidecar.unlink()

    adb("shell", "run-as", PKG, "rm", "-f",
        f"{REMOTE}-wal", f"{REMOTE}-shm")

    # Запись в приватный каталог приложения: редирект должен выполняться
    # внутри run-as, иначе его делает оболочка устройства (uid shell).
    pushed = subprocess.run(
        [str(ADB), "shell", f"run-as {PKG} sh -c 'cat > {REMOTE}'"],
        input=LOCAL.read_bytes(),
        capture_output=True,
    )
    print("push rc:", pushed.returncode,
          pushed.stdout.decode("utf-8", "replace").strip(),
          pushed.stderr.decode("utf-8", "replace").strip())
    return 0


if __name__ == "__main__":
    sys.exit(main())
