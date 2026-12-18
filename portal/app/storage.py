"""Pilih storan utama TestLAB: Box FHSB (lalai jika BOX_SHARE_URL diisi) atau Google Drive."""
from __future__ import annotations

from typing import Any

from . import box, gdrive, store
from .config import settings

REPORT_FOLDER = "_laporan"


def mode() -> str:
    """box | gdrive — pilihan dari Tetapan portal, kemudian STORAGE dalam .env, kemudian automatik."""
    m = (store.kv_get("storage_mode") or settings.storage_env or "").lower()
    if m in ("box", "gdrive"):
        return m
    return "box" if box.cfg_url() else "gdrive"


def set_mode(m: str) -> None:
    store.kv_set("storage_mode", m)


def is_box() -> bool:
    return mode() == "box"


def status() -> dict[str, Any]:
    st = box.status() if is_box() else gdrive.status()
    st["drive"] = gdrive.status() if is_box() else None  # untuk pindahan Drive → Box
    st["mode"] = mode()
    st["box"] = {"url": box.cfg_url() or None, "has_password": bool(box.cfg()["password"])}
    return st


def sync() -> dict[str, Any]:
    return box.sync() if is_box() else gdrive.sync()


def upload(rel: str, data: bytes | None = None, mime: str = "application/octet-stream") -> dict[str, Any]:
    return box.push(rel, data, mime) if is_box() else gdrive.upload(rel, data, mime)


ERRORS = (box.BoxError, gdrive.DriveError)
