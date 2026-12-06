#!/usr/bin/env python3
"""
Проверка миграции Room 9 -> 10 без запуска Android.

Что делает скрипт:
1. Создаёт в памяти SQLite базу версии 9 из app/schemas/.../9.json.
2. Переименовывает старые таблицы и выполняет DDL из SchemaV10.kt.
3. Сверяет получившуюся схему с ожиданиями Room из 10.json:
   таблицы, колонки (тип, NOT NULL, PK), индексы (уникальность, состав),
   внешние ключи (включая ON DELETE).
4. Проверяет, что все INSERT/SELECT из Migration9To10.kt компилируются
   SQLite на этой схеме (EXPLAIN с подстановкой NULL).

Запуск:
    python tools/verify_migration.py
"""

from __future__ import annotations

import json
import re
import sqlite3
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SCHEMAS = ROOT / "app" / "schemas" / "ru.ritg.assessmentvt.data.local.AppDatabase"
V10_SCHEMA = SCHEMAS / "10.json"
V9_SCHEMA = SCHEMAS / "9.json"
SCHEMA_KT = ROOT / "app" / "src" / "main" / "java" / "ru" / "ritg" / "assessmentvt" / "data" / "local" / "migration" / "SchemaV10.kt"
MIGRATION_KT = ROOT / "app" / "src" / "main" / "java" / "ru" / "ritg" / "assessmentvt" / "data" / "local" / "migration" / "Migration9To10.kt"

LEGACY_PREFIX = "_legacy_"
LEGACY_TABLES = ["users", "subjects", "questions", "attempts", "materials", "dialog_logs", "answer_reviews"]
CONSTANTS = {
    "LEGACY_PREFIX": LEGACY_PREFIX,
    **{f"LEGACY_{name.upper()}": f"{LEGACY_PREFIX}{name}" for name in LEGACY_TABLES},
}

errors: list[str] = []


def fail(message: str) -> None:
    errors.append(message)


def load_json(path: Path) -> dict:
    with path.open(encoding="utf-8") as handle:
        return json.load(handle)


def replace_table_name(sql: str, table: str) -> str:
    return sql.replace("${TABLE_NAME}", table)


def create_v9(conn: sqlite3.Connection, schema: dict) -> None:
    for entity in schema["database"]["entities"]:
        table = entity["tableName"]
        conn.execute(replace_table_name(entity["createSql"], table))
        for index in entity.get("indices", []):
            conn.execute(replace_table_name(index["createSql"], table))
    conn.execute("PRAGMA user_version = 9")


def extract_kotlin_list(path: Path, marker: str = "listOf(") -> list[str]:
    text = path.read_text(encoding="utf-8")
    start = text.index(marker) + len(marker)
    end = text.index("\n    )", start)
    body = text[start:end]
    return re.findall(r'"""(.*?)"""', body, flags=re.DOTALL)


def apply_v10(conn: sqlite3.Connection, statements: list[str], drop_legacy: bool) -> None:
    for table in LEGACY_TABLES:
        exists = conn.execute(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", (table,)
        ).fetchone()
        if exists:
            conn.execute(f"ALTER TABLE `{table}` RENAME TO `{LEGACY_PREFIX}{table}`")
    for statement in statements:
        conn.execute(statement)
    if drop_legacy:
        for table in LEGACY_TABLES:
            conn.execute(f"DROP TABLE IF EXISTS `{LEGACY_PREFIX}{table}`")


def check_table_exists(conn: sqlite3.Connection, table: str) -> bool:
    row = conn.execute(
        "SELECT 1 FROM sqlite_master WHERE type='table' AND name=?", (table,)
    ).fetchone()
    return row is not None


def check_columns(conn: sqlite3.Connection, entity: dict) -> None:
    table = entity["tableName"]
    actual = {
        row[1]: {"type": (row[2] or "").upper(), "notnull": bool(row[3]), "pk": row[5]}
        for row in conn.execute(f"PRAGMA table_info(`{table}`)")
    }
    expected = {field["columnName"]: field for field in entity["fields"]}
    primary_key = entity.get("primaryKey", {}).get("columnNames", [])

    missing = set(expected) - set(actual)
    extra = set(actual) - set(expected)
    if missing:
        fail(f"{table}: нет колонок {sorted(missing)}")
    if extra:
        fail(f"{table}: лишние колонки {sorted(extra)}")

    for name, field in expected.items():
        if name not in actual:
            continue
        info = actual[name]
        expected_type = field["affinity"].upper()
        if info["type"] != expected_type:
            fail(f"{table}.{name}: тип {info['type']} вместо {expected_type}")
        expected_not_null = bool(field.get("notNull", False))
        if info["notnull"] != expected_not_null:
            fail(f"{table}.{name}: NOT NULL {info['notnull']} вместо {expected_not_null}")
        expected_pk = name in primary_key
        if bool(info["pk"]) != expected_pk:
            fail(f"{table}.{name}: PK {info['pk']} вместо {expected_pk}")


def check_indices(conn: sqlite3.Connection, entity: dict) -> None:
    table = entity["tableName"]
    actual = {}
    for row in conn.execute(f"PRAGMA index_list(`{table}`)"):
        name, unique = row[1], bool(row[2])
        if name.startswith("sqlite_autoindex"):
            continue
        columns = [info[2] for info in conn.execute(f"PRAGMA index_info(`{name}`)")]
        actual[name] = (unique, columns)

    expected = {index["name"]: index for index in entity.get("indices", [])}
    missing = set(expected) - set(actual)
    extra = set(actual) - set(expected)
    if missing:
        fail(f"{table}: нет индексов {sorted(missing)}")
    if extra:
        fail(f"{table}: лишние индексы {sorted(extra)}")

    for name, index in expected.items():
        if name not in actual:
            continue
        unique, columns = actual[name]
        if unique != index["unique"]:
            fail(f"{name}: уникальность {unique} вместо {index['unique']}")
        if columns != list(index["columnNames"]):
            fail(f"{name}: колонки {columns} вместо {index['columnNames']}")


def check_foreign_keys(conn: sqlite3.Connection, entity: dict) -> None:
    table = entity["tableName"]
    expected = []
    for fk in entity.get("foreignKeys", []):
        expected.append(
            (
                fk["table"],
                tuple(fk["columns"]),
                tuple(fk["referencedColumns"]),
                (fk.get("onDelete") or "NO ACTION").upper(),
            )
        )

    actual = []
    for row in conn.execute(f"PRAGMA foreign_key_list(`{table}`)"):
        # id, seq, table, from, to, on_update, on_delete, match
        actual.append((row[2], (row[3],), (row[4],), (row[6] or "NO ACTION").upper()))

    if sorted(expected) != sorted(actual):
        fail(f"{table}: внешние ключи {sorted(actual)} вместо {sorted(expected)}")


def kotlin_sql_statements() -> list[tuple[str, int]]:
    """Достаёт SQL из db.insert(...) / db.queryRows(...) / db.scalar(...) в миграции."""
    text = MIGRATION_KT.read_text(encoding="utf-8")
    statements: list[tuple[str, int]] = []

    # db.insert("..." + "..." + ..., listOf(...))
    for match in re.finditer(r"db\.insert\(", text):
        start = match.end()
        list_start = text.find("listOf(", start)
        if list_start == -1:
            continue
        chunk = text[start:list_start]
        parts = re.findall(r'"((?:[^"\\]|\\.)*)"', chunk)
        if not parts:
            continue
        sql = "".join(parts)
        for key, value in CONSTANTS.items():
            sql = sql.replace(f"${key}", value)
        sql = sql.replace("$LEGACY_PREFIX", LEGACY_PREFIX)
        sql = sql.replace("\\$", "$")
        statements.append((sql, sql.count("?")))

    # db.queryRows("...") / db.scalar("...")
    for name in ("queryRows", "scalar"):
        for match in re.finditer(rf"db\.{name}\(", text):
            start = match.end()
            depth = 1
            index = start
            while index < len(text) and depth > 0:
                if text[index] == "(":
                    depth += 1
                elif text[index] == ")":
                    depth -= 1
                index += 1
            chunk = text[start:index]
            sql_start = chunk.find('"')
            if sql_start == -1:
                continue
            # Склеиваем строковые литералы до первого аргумента или конца вызова.
            parts = re.findall(r'"((?:[^"\\]|\\.)*)"', chunk)
            if not parts:
                continue
            sql = "".join(parts).strip()
            if not sql.upper().startswith("SELECT"):
                continue
            for key, value in CONSTANTS.items():
                sql = sql.replace(f"${key}", value)
            sql = sql.replace("\\$", "$")
            statements.append((sql, sql.count("?")))

    return statements


def check_sql_compiles(conn: sqlite3.Connection) -> None:
    for sql, binds in kotlin_sql_statements():
        try:
            conn.execute("EXPLAIN " + sql, [None] * binds).fetchall()
        except sqlite3.Error as error:
            fail(f"SQL не компилируется: {error}\n    {sql[:220]}")


def main() -> int:
    v10 = load_json(V10_SCHEMA)
    v9 = load_json(V9_SCHEMA)
    statements = extract_kotlin_list(SCHEMA_KT)

    expected_statements = 0
    for entity in v10["database"]["entities"]:
        expected_statements += 1 + len(entity.get("indices", []))
    if len(statements) != expected_statements:
        fail(f"SchemaV10: {len(statements)} выражений вместо {expected_statements}")

    conn = sqlite3.connect(":memory:")
    conn.execute("PRAGMA foreign_keys = OFF")
    create_v9(conn, v9)
    apply_v10(conn, statements, drop_legacy=False)

    # SQL из миграции проверяем, пока старые таблицы ещё на месте.
    check_sql_compiles(conn)

    for table in LEGACY_TABLES:
        conn.execute(f"DROP TABLE IF EXISTS `{LEGACY_PREFIX}{table}`")

    for entity in v10["database"]["entities"]:
        table = entity["tableName"]
        if not check_table_exists(conn, table):
            fail(f"нет таблицы {table}")
            continue
        check_columns(conn, entity)
        check_indices(conn, entity)
        check_foreign_keys(conn, entity)

    # Старых таблиц быть не должно.
    leftovers = [
        row[0]
        for row in conn.execute(
            "SELECT name FROM sqlite_master WHERE type='table' AND name LIKE '_legacy_%'"
        )
    ]
    if leftovers:
        fail(f"остались старые таблицы: {leftovers}")

    # Room хранит идентичность схемы в room_master_table; миграция должна
    # оставить базу в состоянии, пригодном для создания этой таблицы.

    tables = conn.execute(
        "SELECT COUNT(*) FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%'"
    ).fetchone()[0]
    indices = conn.execute(
        "SELECT COUNT(*) FROM sqlite_master WHERE type='index' AND name NOT LIKE 'sqlite_%'"
    ).fetchone()[0]

    print(f"Таблиц в v10: {tables}, индексов: {indices}, DDL-выражений: {len(statements)}")

    if errors:
        print(f"\nОШИБОК: {len(errors)}")
        for error in errors:
            print(f"- {error}")
        return 1

    print("Миграция согласована со схемой Room v10: таблицы, колонки, индексы, FK и SQL.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
