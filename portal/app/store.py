"""Storan kecil (SQLite) untuk sejarah ujian, manifest Drive dan tetapan."""
from __future__ import annotations

import json
import sqlite3
import threading
import time
from typing import Any

from .config import settings

_DB = settings.data_dir / "testlab.db"
_lock = threading.Lock()


def _conn() -> sqlite3.Connection:
    c = sqlite3.connect(_DB, timeout=10)
    c.row_factory = sqlite3.Row
    return c


def init() -> None:
    with _lock, _conn() as c:
        c.executescript(
            """
            CREATE TABLE IF NOT EXISTS runs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts REAL NOT NULL,
                kind TEXT NOT NULL,
                mode TEXT NOT NULL,
                target TEXT NOT NULL,
                exit_code INTEGER,
                ms INTEGER,
                status TEXT,
                output TEXT
            );
            CREATE TABLE IF NOT EXISTS manifest (
                path TEXT PRIMARY KEY,
                file_id TEXT NOT NULL,
                md5 TEXT,
                modified TEXT,
                size INTEGER
            );
            CREATE TABLE IF NOT EXISTS kv (k TEXT PRIMARY KEY, v TEXT);
            """
        )
    try:
        _DB.chmod(0o600)
    except OSError:
        pass


# ---------- kv ----------
def kv_get(k: str, default: Any = None) -> Any:
    with _conn() as c:
        r = c.execute("SELECT v FROM kv WHERE k=?", (k,)).fetchone()
    return json.loads(r["v"]) if r else default


def kv_set(k: str, v: Any) -> None:
    with _lock, _conn() as c:
        c.execute("INSERT OR REPLACE INTO kv(k, v) VALUES(?, ?)", (k, json.dumps(v)))


def kv_del(k: str) -> None:
    with _lock, _conn() as c:
        c.execute("DELETE FROM kv WHERE k=?", (k,))


# ---------- runs ----------
def add_run(kind: str, mode: str, target: str, code: int | None, ms: int | None, output: str) -> int:
    status = "lulus" if code == 0 else ("tamat-masa" if code == 124 else "gagal")
    with _lock, _conn() as c:
        cur = c.execute(
            "INSERT INTO runs(ts, kind, mode, target, exit_code, ms, status, output) VALUES(?,?,?,?,?,?,?,?)",
            (time.time(), kind, mode, target, code, ms, status, output),
        )
        c.execute("DELETE FROM runs WHERE id NOT IN (SELECT id FROM runs ORDER BY id DESC LIMIT 500)")
        return int(cur.lastrowid)


def list_runs(limit: int = 100) -> list[dict]:
    with _conn() as c:
        rows = c.execute(
            "SELECT id, ts, kind, mode, target, exit_code, ms, status FROM runs ORDER BY id DESC LIMIT ?", (limit,)
        ).fetchall()
    return [dict(r) for r in rows]


def get_run(run_id: int) -> dict | None:
    with _conn() as c:
        r = c.execute("SELECT * FROM runs WHERE id=?", (run_id,)).fetchone()
    return dict(r) if r else None


def clear_runs() -> None:
    with _lock, _conn() as c:
        c.execute("DELETE FROM runs")


# ---------- manifest ----------
def manifest() -> dict[str, dict]:
    with _conn() as c:
        return {r["path"]: dict(r) for r in c.execute("SELECT * FROM manifest")}


def manifest_put(path: str, file_id: str, md5: str | None, modified: str | None, size: int | None) -> None:
    with _lock, _conn() as c:
        c.execute(
            "INSERT OR REPLACE INTO manifest(path, file_id, md5, modified, size) VALUES(?,?,?,?,?)",
            (path, file_id, md5, modified, size),
        )


def manifest_del(path: str) -> None:
    with _lock, _conn() as c:
        c.execute("DELETE FROM manifest WHERE path=?", (path,))
