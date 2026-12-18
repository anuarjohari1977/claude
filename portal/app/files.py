"""Pengurusan fail dalam workspace (folder segerak Drive)."""
from __future__ import annotations

import hashlib
import os
import shutil
from pathlib import Path

from .config import settings

HIDDEN = {".git", "__pycache__", "node_modules", ".pytest_cache", ".venv", "vendor"}
TEXT_EXT = {
    ".php", ".py", ".html", ".htm", ".css", ".js", ".json", ".sql", ".txt", ".md", ".xml", ".yml",
    ".yaml", ".ini", ".env", ".htaccess", ".csv", ".ts", ".sh", ".cfg", ".toml", ".twig", ".tpl", ".svg",
}


class PathError(ValueError):
    pass


def safe_path(rel: str) -> Path:
    rel = (rel or "").replace("\\", "/").lstrip("/")
    p = (settings.workspace / rel).resolve()
    if p != settings.workspace and settings.workspace not in p.parents:
        raise PathError("Laluan di luar workspace")
    return p


def rel_of(p: Path) -> str:
    return p.resolve().relative_to(settings.workspace).as_posix()


def give_to_runner(p: Path) -> None:
    """Fail dimiliki www-data supaya skrip PHP/Python boleh baca & tulis."""
    if os.geteuid() != 0:
        return
    uid = settings.run_as_uid
    try:
        cur = p
        while cur != settings.workspace and settings.workspace in cur.parents:
            os.chown(cur, uid, uid)
            cur = cur.parent
        os.chown(settings.workspace, uid, uid)
    except OSError:
        pass


def md5_bytes(data: bytes) -> str:
    return hashlib.md5(data).hexdigest()


def md5_of(p: Path) -> str:
    h = hashlib.md5()
    with p.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 16), b""):
            h.update(chunk)
    return h.hexdigest()


def tree() -> list[dict]:
    out = []
    root = settings.workspace
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if d not in HIDDEN and not d.startswith("."))
        for fn in sorted(filenames):
            if fn == ".gitkeep":
                continue
            p = Path(dirpath) / fn
            try:
                st = p.stat()
            except OSError:
                continue
            out.append({"path": rel_of(p), "size": st.st_size, "mtime": st.st_mtime})
    return out


def read_text(rel: str) -> dict:
    p = safe_path(rel)
    if not p.is_file():
        raise FileNotFoundError(rel)
    if p.stat().st_size > 2 * 1024 * 1024:
        return {"path": rel, "binary": True, "content": "", "note": "Fail terlalu besar untuk editor (>2MB)"}
    data = p.read_bytes()
    try:
        return {"path": rel, "binary": False, "content": data.decode("utf-8")}
    except UnicodeDecodeError:
        try:
            return {"path": rel, "binary": False, "content": data.decode("latin-1"), "note": "Dikodkan sebagai latin-1"}
        except Exception:
            return {"path": rel, "binary": True, "content": ""}


def write_bytes(rel: str, data: bytes) -> Path:
    p = safe_path(rel)
    if p == settings.workspace:
        raise PathError("Nama fail diperlukan")
    p.parent.mkdir(parents=True, exist_ok=True)
    tmp = p.with_name(p.name + ".tmp-testlab")
    tmp.write_bytes(data)
    os.replace(tmp, p)
    os.chmod(p, 0o664)
    give_to_runner(p)
    return p


def delete(rel: str) -> None:
    p = safe_path(rel)
    if p == settings.workspace:
        raise PathError("Tidak boleh padam root")
    if p.is_dir():
        shutil.rmtree(p)
    elif p.exists():
        p.unlink()
    # buang folder kosong
    parent = p.parent
    while parent != settings.workspace and parent.exists() and not any(parent.iterdir()):
        parent.rmdir()
        parent = parent.parent
