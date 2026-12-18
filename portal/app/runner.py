"""Pelaksana skrip: Python (subprocess), PHP (bekas php-web), HTML (semakan statik)."""
from __future__ import annotations

import asyncio
import json
import os
import re
import resource
import shutil
import signal
import time
from html.parser import HTMLParser
from pathlib import Path
from typing import AsyncIterator
from urllib.parse import urlparse

from . import files
from .config import settings


# ------------------------------------------------------------------ helpers
def _child_env(cwd: Path) -> dict[str, str]:
    env = {
        "PATH": f"{Path(settings.sandbox_py).parent}:/usr/local/bin:/usr/bin:/bin",
        "HOME": "/tmp",
        "LANG": "C.UTF-8",
        "LC_ALL": "C.UTF-8",
        "PYTHONUNBUFFERED": "1",
        "PYTHONDONTWRITEBYTECODE": "1",
        "PYTHONPATH": str(cwd),
        "TZ": os.environ.get("TZ", "Asia/Kuala_Lumpur"),
        "TESTLAB": "1",
        "WORKSPACE": str(settings.workspace),
    }
    env.update(settings.db_env())
    return env


def _preexec(drop: bool, timeout: int):
    def fn():
        os.setsid()
        try:
            resource.setrlimit(resource.RLIMIT_CPU, (timeout + 5, timeout + 10))
            resource.setrlimit(resource.RLIMIT_FSIZE, (200 << 20, 200 << 20))
        except (ValueError, OSError):
            pass
        if drop and os.geteuid() == 0:
            uid = settings.run_as_uid
            os.setgroups([])
            os.setgid(uid)
            os.setuid(uid)
    return fn


async def run_process(cmd: list[str], cwd: Path, timeout: int, drop: bool = True, env: dict | None = None) -> AsyncIterator[dict]:
    t0 = time.time()
    yield {"t": "info", "d": "$ " + " ".join(_short(c) for c in cmd) + "\n"}
    try:
        proc = await asyncio.create_subprocess_exec(
            *cmd, cwd=str(cwd), env=env or _child_env(cwd),
            stdin=asyncio.subprocess.DEVNULL, stdout=asyncio.subprocess.PIPE, stderr=asyncio.subprocess.PIPE,
            preexec_fn=_preexec(drop, timeout),
        )
    except FileNotFoundError as e:
        yield {"t": "err", "d": f"Program tidak dijumpai: {e}\n"}
        yield {"t": "end", "code": 127, "ms": 0}
        return

    q: asyncio.Queue = asyncio.Queue()

    async def pump(stream, kind):
        while True:
            chunk = await stream.read(4096)
            if not chunk:
                break
            await q.put({"t": kind, "d": chunk.decode("utf-8", "replace")})
        await q.put(None)

    tasks = [asyncio.create_task(pump(proc.stdout, "out")), asyncio.create_task(pump(proc.stderr, "err"))]
    done_streams, timed_out = 0, False
    deadline = t0 + timeout
    try:
        while done_streams < 2:
            remaining = deadline - time.time()
            if remaining <= 0:
                timed_out = True
                break
            try:
                item = await asyncio.wait_for(q.get(), timeout=remaining)
            except asyncio.TimeoutError:
                timed_out = True
                break
            if item is None:
                done_streams += 1
            else:
                yield item
    finally:
        if timed_out or proc.returncode is None and done_streams < 2:
            try:
                os.killpg(proc.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
        for t in tasks:
            t.cancel()
    code = await proc.wait()
    if timed_out:
        yield {"t": "err", "d": f"\n[TAMAT MASA] Skrip dihentikan selepas {timeout}s\n"}
        code = 124
    yield {"t": "end", "code": code, "ms": int((time.time() - t0) * 1000)}


def _short(c: str) -> str:
    ws = str(settings.workspace) + "/"
    return c.replace(ws, "")


# ------------------------------------------------------------------ Python
async def run_python(rel: str, mode: str, args: list[str], timeout: int) -> AsyncIterator[dict]:
    p = files.safe_path(rel)
    cwd = p if p.is_dir() else p.parent
    py = settings.sandbox_py
    if mode == "lint":
        async for ev in run_process([py, "-m", "py_compile", str(p)], cwd, timeout):
            if ev["t"] == "end" and ev["code"] != 0:
                yield ev
                return
            if ev["t"] != "end":
                yield ev
        import sys
        async for ev in run_process([sys.executable, "-m", "pyflakes", str(p)], cwd, timeout, env={**_child_env(cwd), "PATH": os.environ.get("PATH", "")}):
            if ev["t"] == "end" and ev["code"] == 0:
                yield {"t": "info", "d": "✔ Tiada ralat sintaks / amaran pyflakes.\n"}
            yield ev
        return
    if mode == "test":
        cmd = [py, "-m", "pytest", "-v", "--color=no", "-p", "no:cacheprovider", str(p)]
    elif mode == "deps":
        req = cwd / "requirements.txt"
        if not req.exists():
            yield {"t": "err", "d": f"requirements.txt tidak dijumpai dalam {files.rel_of(cwd) or '/'}\n"}
            yield {"t": "end", "code": 1, "ms": 0}
            return
        # pemasangan pakej dijalankan sebagai root ke dalam venv sandbox
        async for ev in run_process(settings.sandbox_pip + ["install", "-r", str(req)], cwd, max(timeout, 600), drop=False,
                                    env={**_child_env(cwd), "HOME": "/root"}):
            yield ev
        return
    else:
        cmd = [py, "-u", str(p), *args]
    async for ev in run_process(cmd, cwd, timeout):
        yield ev


# ------------------------------------------------------------------ PHP
async def run_php(rel: str, mode: str, args: list[str], timeout: int) -> AsyncIterator[dict]:
    files.safe_path(rel)  # semak laluan
    if settings.php_runner_url:
        import httpx

        t0 = time.time()
        label = {"lint": "php -l", "composer": "composer install", "phpunit": "phpunit"}.get(mode, "php")
        yield {"t": "info", "d": f"$ {label} {rel} {' '.join(args)}\n"}
        try:
            async with httpx.AsyncClient(timeout=httpx.Timeout(timeout + 30, connect=5)) as client:
                async with client.stream(
                    "POST", settings.php_runner_url,
                    json={"path": rel, "mode": mode, "args": args, "timeout": timeout if mode != "composer" else max(timeout, 600)},
                    headers={"X-Runner-Token": settings.runner_token},
                ) as resp:
                    if resp.status_code != 200:
                        yield {"t": "err", "d": f"PHP runner HTTP {resp.status_code}\n"}
                        yield {"t": "end", "code": -1, "ms": int((time.time() - t0) * 1000)}
                        return
                    async for line in resp.aiter_lines():
                        if line.strip():
                            yield json.loads(line)
        except Exception as e:
            yield {"t": "err", "d": f"Tidak dapat menghubungi bekas PHP: {e}\n"}
            yield {"t": "end", "code": -1, "ms": int((time.time() - t0) * 1000)}
        return
    # Mod pembangunan tempatan: guna php pada mesin ini
    php = shutil.which("php")
    if not php:
        yield {"t": "err", "d": "PHP tidak tersedia (PHP_RUNNER_URL kosong & tiada php CLI).\n"}
        yield {"t": "end", "code": 127, "ms": 0}
        return
    p = files.safe_path(rel)
    cwd = p.parent
    cmd = [php, "-l", str(p)] if mode == "lint" else [php, "-d", "display_errors=stderr", str(p), *args]
    async for ev in run_process(cmd, cwd, timeout):
        yield ev


async def php_version() -> str | None:
    out = []
    async for ev in run_php("", "version", [], 10) if settings.php_runner_url else _local_php_version():
        if ev["t"] == "out":
            out.append(ev["d"])
    return "".join(out).strip() or None


async def _local_php_version():
    php = shutil.which("php")
    if php:
        proc = await asyncio.create_subprocess_exec(php, "-r", "echo PHP_VERSION.\"\\n\".implode(', ', get_loaded_extensions());",
                                                    stdout=asyncio.subprocess.PIPE)
        out, _ = await proc.communicate()
        yield {"t": "out", "d": out.decode()}


# ------------------------------------------------------------------ HTML check
class _Collector(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.refs: list[tuple[str, str, int]] = []
        self.imgs_no_alt: list[int] = []
        self.ids: dict[str, int] = {}
        self.dup_ids: list[tuple[str, int]] = []
        self.has_title = self.has_lang = self.has_viewport = self.has_charset = False

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        ln = self.getpos()[0]
        for key in ("src", "href"):
            if a.get(key) and tag in ("img", "script", "link", "a", "iframe", "source", "video", "audio"):
                self.refs.append((tag, a[key], ln))
        if tag == "img" and "alt" not in a:
            self.imgs_no_alt.append(ln)
        if "id" in a and a["id"]:
            if a["id"] in self.ids:
                self.dup_ids.append((a["id"], ln))
            self.ids[a["id"]] = ln
        if tag == "title":
            self.has_title = True
        if tag == "html" and a.get("lang"):
            self.has_lang = True
        if tag == "meta" and a.get("name", "").lower() == "viewport":
            self.has_viewport = True
        if tag == "meta" and ("charset" in a or a.get("http-equiv", "").lower() == "content-type"):
            self.has_charset = True


def check_html(rel: str) -> list[dict]:
    """Semakan statik HTML: ralat struktur (html5lib), pautan/aset rosak, aksesibiliti asas."""
    t0 = time.time()
    p = files.safe_path(rel)
    text = p.read_text("utf-8", errors="replace")
    ev: list[dict] = [{"t": "info", "d": f"Semakan HTML: {rel}\n"}]
    errors = warnings = 0

    import html5lib

    parser = html5lib.HTMLParser(strict=False)
    parser.parse(text)
    seen = set()
    for (line, col), code, data in parser.errors:
        if code in ("expected-doctype-but-got-start-tag", "expected-doctype-but-got-chars"):
            continue
        key = (line, code)
        if key in seen:
            continue
        seen.add(key)
        msg = code.replace("-", " ")
        if data:
            msg += " " + json.dumps(data, ensure_ascii=False)
        ev.append({"t": "err", "d": f"✘ baris {line}:{col} — {msg}\n"})
        errors += 1

    if not re.match(r"\s*<!doctype html", text, re.I):
        ev.append({"t": "err", "d": "✘ Tiada <!DOCTYPE html> di awal fail\n"})
        errors += 1

    c = _Collector()
    try:
        c.feed(text)
    except Exception:
        pass
    for flag, msg in ((c.has_title, "Tiada <title>"), (c.has_lang, "Tiada atribut lang pada <html>"),
                      (c.has_charset, "Tiada <meta charset>"), (c.has_viewport, "Tiada <meta name=viewport> (paparan mudah alih)")):
        if not flag:
            ev.append({"t": "out", "d": f"⚠ {msg}\n"})
            warnings += 1
    for ln in c.imgs_no_alt:
        ev.append({"t": "out", "d": f"⚠ baris {ln}: <img> tanpa atribut alt\n"})
        warnings += 1
    for id_, ln in c.dup_ids:
        ev.append({"t": "err", "d": f"✘ baris {ln}: id berganda \"{id_}\"\n"})
        errors += 1
    broken = 0
    for tag, ref, ln in c.refs:
        u = urlparse(ref)
        if u.scheme or ref.startswith(("#", "//", "mailto:", "tel:", "javascript:", "data:")) or "<?" in ref or "{{" in ref:
            continue
        path = u.path
        if not path:
            continue
        target = (settings.workspace / path.lstrip("/")) if path.startswith("/") else (p.parent / path)
        try:
            target = target.resolve()
        except OSError:
            continue
        if not target.exists():
            ev.append({"t": "err", "d": f"✘ baris {ln}: <{tag}> merujuk fail yang tiada → {ref}\n"})
            errors += 1
            broken += 1
    ev.append({"t": "info", "d": f"\nRingkasan: {errors} ralat, {warnings} amaran, {len(c.refs)} pautan/aset disemak ({broken} rosak).\n"})
    ev.append({"t": "end", "code": 0 if errors == 0 else 1, "ms": int((time.time() - t0) * 1000)})
    return ev
