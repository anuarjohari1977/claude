"""Pelaksanaan SQL untuk MySQL & PostgreSQL, statement demi statement."""
from __future__ import annotations

import datetime as dt
import decimal
import re
import time
import uuid
from typing import Iterator

from .config import settings

ROW_LIMIT = 500
NAME_RE = re.compile(r"^[A-Za-z0-9_]{1,63}$")
SYSTEM_DBS = {
    "mysql": {"mysql", "information_schema", "performance_schema", "sys"},
    "postgres": {"postgres", "template0", "template1"},
}


class SqlError(RuntimeError):
    pass


# ------------------------------------------------------------------ splitter
def split_sql(text: str, engine: str) -> list[tuple[str, int]]:
    """Pecah skrip kepada statement. Faham petikan, komen, $$ (PG) dan DELIMITER (MySQL).
    Pulangkan [(statement, nombor_baris_mula)]."""
    out: list[tuple[str, int]] = []
    i, n, line = 0, len(text), 1
    buf: list[str] = []
    start_line = None
    delim = ";"
    mysql = engine == "mysql"

    def flush():
        nonlocal buf, start_line
        stmt = "".join(buf).strip()
        if stmt:
            out.append((stmt, start_line or line))
        buf, start_line = [], None

    while i < n:
        ch = text[i]
        # DELIMITER (MySQL) — hanya di awal baris
        if mysql and (i == 0 or text[i - 1] == "\n") and text[i:i + 10].upper() == "DELIMITER ":
            end = text.find("\n", i)
            end = n if end == -1 else end
            flush()
            delim = text[i + 10:end].strip() or ";"
            i = end
            continue
        if start_line is None and not ch.isspace():
            start_line = line
        # komen baris
        if (text.startswith("--", i) and (not mysql or i + 2 >= n or text[i + 2] in " \t\r\n")) or (mysql and ch == "#"):
            end = text.find("\n", i)
            end = n if end == -1 else end
            if not "".join(buf).strip():
                start_line = None
            i = end
            continue
        if text.startswith("/*", i):
            end = text.find("*/", i + 2)
            end = n if end == -1 else end + 2
            chunk = text[i:end]
            if mysql and chunk.startswith("/*!"):
                buf.append(chunk)  # komen versi MySQL dikekalkan
            elif not "".join(buf).strip():
                start_line = None
            line += chunk.count("\n")
            i = end
            continue
        # petikan
        if ch in ("'", '"', "`"):
            j = i + 1
            while j < n:
                if text[j] == "\\" and mysql and ch != "`":
                    j += 2
                    continue
                if text[j] == ch:
                    if j + 1 < n and text[j + 1] == ch:
                        j += 2
                        continue
                    break
                j += 1
            chunk = text[i:j + 1]
            buf.append(chunk)
            line += chunk.count("\n")
            i = j + 1
            continue
        # dollar quote (PostgreSQL)
        if not mysql and ch == "$":
            m = re.match(r"\$[A-Za-z_]*\$", text[i:])
            if m:
                tag = m.group(0)
                end = text.find(tag, i + len(tag))
                end = n if end == -1 else end + len(tag)
                chunk = text[i:end]
                buf.append(chunk)
                line += chunk.count("\n")
                i = end
                continue
        if text.startswith(delim, i):
            flush()
            i += len(delim)
            continue
        if ch == "\n":
            line += 1
        buf.append(ch)
        i += 1
    flush()
    return out


# ------------------------------------------------------------------ connections
def connect(engine: str, database: str | None = None):
    if engine == "mysql":
        import pymysql

        c = settings.mysql
        return pymysql.connect(
            host=c["host"], port=c["port"], user=c["user"], password=c["password"],
            database=database or None, charset="utf8mb4", autocommit=True,
            connect_timeout=5, client_flag=0,
        )
    if engine == "postgres":
        import psycopg

        c = settings.pg
        return psycopg.connect(
            host=c["host"], port=c["port"], user=c["user"], password=c["password"],
            dbname=database or c["database"], autocommit=True, connect_timeout=5,
        )
    raise SqlError(f"Enjin tidak dikenali: {engine}")


def _val(v):
    if v is None or isinstance(v, (int, float, str, bool)):
        return v
    if isinstance(v, (bytes, bytearray, memoryview)):
        b = bytes(v)
        return f"<binari {len(b)} bait>" if len(b) > 64 else "0x" + b.hex()
    if isinstance(v, (dt.date, dt.datetime, dt.time, dt.timedelta, decimal.Decimal, uuid.UUID)):
        return str(v)
    return str(v)


def _err(e: Exception) -> str:
    args = getattr(e, "args", None)
    if args and len(args) == 2 and isinstance(args[0], int):  # pymysql (kod, mesej)
        return f"[{args[0]}] {args[1]}"
    diag = getattr(e, "diag", None)
    msg = str(e).strip()
    if diag is not None and getattr(diag, "sqlstate", None):
        msg = f"[{diag.sqlstate}] {msg}"
    return msg


def _fetch(cur) -> dict | None:
    if not cur.description:
        return None
    cols = [d[0] for d in cur.description]
    rows = cur.fetchmany(ROW_LIMIT + 1)
    more = len(rows) > ROW_LIMIT
    rows = [[_val(v) for v in r] for r in rows[:ROW_LIMIT]]
    return {"cols": cols, "rows": rows, "more": more}


# ------------------------------------------------------------------ execute
def run_script(engine: str, database: str | None, text: str, stop_on_error: bool = True) -> Iterator[dict]:
    """Jana acara NDJSON: info / table / err / end."""
    t0 = time.time()
    stmts = split_sql(text, engine)
    if not stmts:
        yield {"t": "info", "d": "Tiada statement SQL ditemui.\n"}
        yield {"t": "end", "code": 0, "ms": 0}
        return
    label = "MySQL" if engine == "mysql" else "PostgreSQL"
    try:
        conn = connect(engine, database)
    except Exception as e:
        yield {"t": "err", "d": f"Gagal sambung ke {label} ({database or 'lalai'}): {_err(e)}\n"}
        yield {"t": "end", "code": 2, "ms": int((time.time() - t0) * 1000)}
        return
    ok = fail = 0
    try:
        yield {"t": "info", "d": f"Sambung ke {label} · pangkalan data: {database or '(lalai)'} · {len(stmts)} statement\n"}
        for idx, (stmt, line) in enumerate(stmts, 1):
            preview = re.sub(r"\s+", " ", stmt)[:90]
            s0 = time.time()
            try:
                with conn.cursor() as cur:
                    cur.execute(stmt)
                    while True:
                        tbl = _fetch(cur)
                        ms = int((time.time() - s0) * 1000)
                        if tbl is not None:
                            yield {"t": "table", "n": idx, "line": line, "sql": preview, "ms": ms, **tbl}
                        else:
                            rc = cur.rowcount if cur.rowcount is not None and cur.rowcount >= 0 else 0
                            yield {"t": "info", "d": f"✔ #{idx} (baris {line}) {preview} — OK, {rc} baris terjejas, {ms} ms\n"}
                        nxt = getattr(cur, "nextset", None)
                        if not nxt or not nxt():
                            break
                ok += 1
            except Exception as e:
                fail += 1
                yield {"t": "err", "d": f"✘ #{idx} (baris {line}) {preview}\n    {_err(e)}\n"}
                if stop_on_error:
                    yield {"t": "err", "d": f"Dihentikan pada ralat pertama. {len(stmts) - idx} statement tidak dijalankan.\n"}
                    break
    finally:
        try:
            conn.close()
        except Exception:
            pass
    yield {"t": "info", "d": f"\nRingkasan: {ok} berjaya, {fail} gagal, daripada {len(stmts)} statement.\n"}
    yield {"t": "end", "code": 0 if fail == 0 else 1, "ms": int((time.time() - t0) * 1000)}


# ------------------------------------------------------------------ admin
def server_info(engine: str) -> dict:
    try:
        conn = connect(engine)
        with conn.cursor() as cur:
            cur.execute("SELECT VERSION()" if engine == "mysql" else "SHOW server_version")
            ver = cur.fetchone()[0]
        conn.close()
        return {"ok": True, "version": str(ver)}
    except Exception as e:
        return {"ok": False, "error": _err(e)}


def list_databases(engine: str) -> list[str]:
    conn = connect(engine)
    try:
        with conn.cursor() as cur:
            if engine == "mysql":
                cur.execute("SHOW DATABASES")
            else:
                cur.execute("SELECT datname FROM pg_database WHERE NOT datistemplate ORDER BY datname")
            return [r[0] for r in cur.fetchall()]
    finally:
        conn.close()


def _check_name(name: str) -> str:
    if not NAME_RE.match(name or ""):
        raise SqlError("Nama hanya boleh huruf, nombor dan _ (maks 63)")
    return name


def create_database(engine: str, name: str) -> None:
    _check_name(name)
    conn = connect(engine)
    try:
        with conn.cursor() as cur:
            if engine == "mysql":
                cur.execute(f"CREATE DATABASE `{name}` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci")
            else:
                cur.execute(f'CREATE DATABASE "{name}"')
    finally:
        conn.close()


def drop_database(engine: str, name: str) -> None:
    _check_name(name)
    if name in SYSTEM_DBS[engine] or name == (settings.mysql if engine == "mysql" else settings.pg)["database"]:
        raise SqlError("Pangkalan data sistem/lalai tidak boleh dipadam")
    conn = connect(engine)
    try:
        with conn.cursor() as cur:
            if engine == "mysql":
                cur.execute(f"DROP DATABASE `{name}`")
            else:
                cur.execute(f'DROP DATABASE "{name}" WITH (FORCE)')
    finally:
        conn.close()


def list_tables(engine: str, database: str) -> list[dict]:
    conn = connect(engine, database)
    try:
        with conn.cursor() as cur:
            if engine == "mysql":
                cur.execute(
                    "SELECT TABLE_NAME, TABLE_TYPE, TABLE_ROWS FROM information_schema.TABLES "
                    "WHERE TABLE_SCHEMA = DATABASE() ORDER BY TABLE_NAME"
                )
                return [{"name": r[0], "type": r[1], "rows": r[2]} for r in cur.fetchall()]
            cur.execute(
                "SELECT table_schema || '.' || table_name, table_type, "
                "(SELECT reltuples::bigint FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace "
                " WHERE c.relname=t.table_name AND n.nspname=t.table_schema) "
                "FROM information_schema.tables t WHERE table_schema NOT IN ('pg_catalog','information_schema') "
                "ORDER BY 1"
            )
            return [{"name": r[0], "type": r[1], "rows": r[2] if r[2] is None or r[2] >= 0 else None} for r in cur.fetchall()]
    finally:
        conn.close()
