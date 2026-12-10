"""SQLite: схема и подключение."""
import sqlite3

import config

SCHEMA = """
CREATE TABLE IF NOT EXISTS materials (
    id INTEGER PRIMARY KEY,
    title TEXT,
    content_hash TEXT UNIQUE,
    created_at TEXT DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS chunks (
    id INTEGER PRIMARY KEY,
    material_id INTEGER REFERENCES materials(id),
    idx INTEGER,
    text TEXT,
    text_hash TEXT,
    status TEXT DEFAULT 'pending'          -- pending / done / failed / skipped (нет осмысленного текста)
);

CREATE TABLE IF NOT EXISTS questions (
    id INTEGER PRIMARY KEY,
    material_id INTEGER REFERENCES materials(id),
    chunk_id INTEGER REFERENCES chunks(id),
    text TEXT,
    points TEXT,                           -- JSON: [{"id", "text", "quote"}]
    status TEXT DEFAULT 'active',          -- active / excluded (исключён преподавателем)
    model TEXT,
    created_at TEXT DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS answers (
    id INTEGER PRIMARY KEY,
    student_id TEXT,
    material_id INTEGER REFERENCES materials(id),
    position INTEGER,
    question_id INTEGER,
    question TEXT,                         -- JSON-снимок вопроса и пунктов на момент выдачи
    answer TEXT,
    status TEXT DEFAULT 'pending',         -- pending (ждёт оценки) / graded
    score REAL,
    grade TEXT,                            -- JSON: разбор по пунктам, комментарий, причины
    needs_review INTEGER,
    seconds REAL,
    created_at TEXT DEFAULT CURRENT_TIMESTAMP,
    graded_at TEXT
);

CREATE INDEX IF NOT EXISTS idx_answers_status ON answers(status);
"""


def connect():
    con = sqlite3.connect(config.DB_PATH)
    con.row_factory = sqlite3.Row
    con.executescript(SCHEMA)
    return con
