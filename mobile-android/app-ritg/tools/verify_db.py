"""Выгрузка и проверка состояния БД приложения на устройстве."""

from __future__ import annotations

import sqlite3
import subprocess
import sys
from pathlib import Path

ADB = Path(r"C:\Users\DezzLem\AppData\Local\Android\Sdk\platform-tools\adb.exe")
PKG = "ru.ritg.assessmentritg"
REMOTE = f"/data/data/{PKG}/databases/assessment_database"
LOCAL = Path(__file__).resolve().parent.parent / "artifacts" / "verify_database"


def main() -> int:
    subprocess.run([str(ADB), "shell", "am", "force-stop", PKG], capture_output=True)
    for suffix in ("", "-wal", "-shm"):
        target = LOCAL.with_name(LOCAL.name + suffix)
        data = subprocess.run(
            [str(ADB), "exec-out", "run-as", PKG, "cat", REMOTE + suffix],
            capture_output=True,
        ).stdout
        if data:
            target.write_bytes(data)

    con = sqlite3.connect(LOCAL)
    print("users:")
    for row in con.execute("SELECT id, fullName, role, direction FROM users"):
        print("  ", row)
    print("attempts:")
    for row in con.execute(
        "SELECT userId, disciplineId, score, questionsTotal, questionsAnswered, "
        "finishedAt - startedAt FROM attempts"
    ):
        print("  userId=%s subject=%s score=%s total=%s answered=%s duration_ms=%s" % row)
    print("dialog_logs:", con.execute("SELECT COUNT(*) FROM dialog_logs").fetchone()[0])
    for row in con.execute(
        "SELECT userId, questionId, substr(questionText,1,40), substr(userAnswer,1,30) "
        "FROM dialog_logs"
    ):
        print("  ", row)
    con.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
