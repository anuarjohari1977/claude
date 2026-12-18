"""Segerak Google Drive <-> workspace.

Dua mod pengesahan:
  * service_account  — kongsi folder Drive dengan e-mel akaun servis (baca sahaja untuk My Drive).
  * oauth            — log masuk dengan akaun Google anda (baca + tulis, boleh simpan balik ke Drive).
"""
from __future__ import annotations

import io
import json
import os
import re
import threading
import time
from pathlib import Path
from typing import Any

from . import files, store
from .config import settings

SCOPES = ["https://www.googleapis.com/auth/drive"]
FOLDER = "application/vnd.google-apps.folder"
GOOGLE_NATIVE = "application/vnd.google-apps."
REPORT_FOLDER = "_laporan"
_sync_lock = threading.Lock()

# Fail Google Docs/Sheets dieksport sebagai teks supaya boleh diuji
EXPORTS = {
    "application/vnd.google-apps.document": ("text/plain", ".txt"),
    "application/vnd.google-apps.spreadsheet": ("text/csv", ".csv"),
    "application/vnd.google-apps.script": ("application/vnd.google-apps.script+json", ".json"),
}


class DriveError(RuntimeError):
    pass


# ------------------------------------------------------------------ auth
def sa_path() -> Path:
    return settings.secrets_dir / settings.gdrive_sa_file


def sa_email() -> str | None:
    try:
        return json.loads(sa_path().read_text())["client_email"]
    except Exception:
        return None


def _credentials():
    if settings.gdrive_auth == "oauth":
        from google.auth.transport.requests import Request
        from google.oauth2.credentials import Credentials

        info = store.kv_get("oauth_token")
        if not info:
            raise DriveError("Google Drive belum disambung. Buka Tetapan → Sambung Google Drive.")
        creds = Credentials.from_authorized_user_info(info, SCOPES)
        if not creds.valid and creds.refresh_token:
            creds.refresh(Request())
            store.kv_set("oauth_token", json.loads(creds.to_json()))
        return creds
    from google.oauth2 import service_account

    if not sa_path().exists():
        raise DriveError(f"Fail kunci akaun servis tiada: secrets/{settings.gdrive_sa_file}")
    return service_account.Credentials.from_service_account_file(str(sa_path()), scopes=SCOPES)


def service():
    from googleapiclient.discovery import build

    return build("drive", "v3", credentials=_credentials(), cache_discovery=False)


def oauth_flow(state: str | None = None, code_verifier: str | None = None):
    from google_auth_oauthlib.flow import Flow

    if not settings.oauth_client_id or not settings.oauth_client_secret:
        raise DriveError("GDRIVE_OAUTH_CLIENT_ID / GDRIVE_OAUTH_CLIENT_SECRET belum diisi dalam .env")
    if settings.oauth_redirect.startswith("http://"):
        os.environ["OAUTHLIB_INSECURE_TRANSPORT"] = "1"  # dibenarkan untuk localhost
    os.environ["OAUTHLIB_RELAX_TOKEN_SCOPE"] = "1"
    cfg = {
        "web": {
            "client_id": settings.oauth_client_id,
            "client_secret": settings.oauth_client_secret,
            "auth_uri": "https://accounts.google.com/o/oauth2/auth",
            "token_uri": "https://oauth2.googleapis.com/token",
            "redirect_uris": [settings.oauth_redirect],
        }
    }
    flow = Flow.from_client_config(cfg, scopes=SCOPES, state=state, redirect_uri=settings.oauth_redirect)
    if code_verifier:
        flow.code_verifier = code_verifier
    return flow


def save_oauth_token(creds) -> None:
    store.kv_set("oauth_token", json.loads(creds.to_json()))


def status() -> dict[str, Any]:
    st: dict[str, Any] = {
        "backend": "gdrive", "label": "Google Drive",
        "mode": settings.gdrive_auth,
        "folder_id": settings.gdrive_folder_id,
        "folder_url": f"https://drive.google.com/drive/folders/{settings.gdrive_folder_id}" if settings.gdrive_folder_id else None,
        "last_sync": store.kv_get("last_sync"),
        "writable": settings.gdrive_auth == "oauth",
    }
    if settings.gdrive_auth == "oauth":
        st["configured"] = bool(store.kv_get("oauth_token"))
        st["oauth_ready"] = bool(settings.oauth_client_id and settings.oauth_client_secret)
    else:
        st["configured"] = sa_path().exists()
        st["sa_email"] = sa_email()
    st["configured"] = st["configured"] and bool(settings.gdrive_folder_id)
    return st


# ------------------------------------------------------------------ listing
_BAD = re.compile(r'[\\/:*?"<>|\x00-\x1f]')


def _clean(name: str) -> str:
    name = _BAD.sub("_", name).strip()
    return "_" if name in ("", ".", "..") else name


def _list_children(svc, folder_id: str) -> list[dict]:
    items, token = [], None
    while True:
        resp = svc.files().list(
            q=f"'{folder_id}' in parents and trashed=false",
            fields="nextPageToken, files(id,name,mimeType,md5Checksum,modifiedTime,size)",
            pageSize=1000,
            pageToken=token,
            supportsAllDrives=True,
            includeItemsFromAllDrives=True,
        ).execute()
        items += resp.get("files", [])
        token = resp.get("nextPageToken")
        if not token:
            return items


def list_remote(svc) -> dict[str, dict]:
    """Senarai rata semua fail di bawah folder root: {laluan_relatif: metadata}."""
    out: dict[str, dict] = {}
    queue = [(settings.gdrive_folder_id, "")]
    while queue:
        fid, prefix = queue.pop(0)
        for it in _list_children(svc, fid):
            name = _clean(it["name"])
            if it["mimeType"] == FOLDER:
                if prefix == "" and name == REPORT_FOLDER:
                    continue
                queue.append((it["id"], f"{prefix}{name}/"))
                continue
            if it["mimeType"].startswith(GOOGLE_NATIVE):
                exp = EXPORTS.get(it["mimeType"])
                if not exp:
                    continue
                it["_export"] = exp[0]
                if not name.lower().endswith(exp[1]):
                    name += exp[1]
            rel = prefix + name
            if rel in out:  # nama berganda dalam Drive
                stem, dot, ext = name.rpartition(".")
                rel = prefix + (f"{stem} ({it['id'][:6]}).{ext}" if dot else f"{name} ({it['id'][:6]})")
            out[rel] = it
    return out


# ------------------------------------------------------------------ sync
def _download(svc, meta: dict) -> bytes:
    from googleapiclient.http import MediaIoBaseDownload

    if meta.get("_export"):
        req = svc.files().export_media(fileId=meta["id"], mimeType=meta["_export"])
    else:
        req = svc.files().get_media(fileId=meta["id"], supportsAllDrives=True)
    buf = io.BytesIO()
    dl = MediaIoBaseDownload(buf, req, chunksize=8 * 1024 * 1024)
    done = False
    while not done:
        _, done = dl.next_chunk()
    return buf.getvalue()


def sync(prune: bool = True) -> dict[str, Any]:
    """Muat turun fail baharu/berubah dari Drive. Fail yang dipadam di Drive dibuang dari workspace."""
    if not settings.gdrive_folder_id:
        raise DriveError("GDRIVE_FOLDER_ID belum ditetapkan")
    if not _sync_lock.acquire(blocking=False):
        raise DriveError("Segerak sedang berjalan")
    try:
        t0 = time.time()
        svc = service()
        remote = list_remote(svc)
        man = {k: v for k, v in store.manifest().items() if not str(v.get("file_id", "")).startswith("box:")}
        report = {"baharu": [], "dikemas_kini": [], "sama": 0, "dibuang": [], "ralat": []}
        for rel, meta in remote.items():
            try:
                local = files.safe_path(rel)
                old = man.get(rel)
                remote_sig = meta.get("md5Checksum") or meta.get("modifiedTime")
                existed = local.exists()
                if existed:
                    local_sig = files.md5_of(local) if meta.get("md5Checksum") else (old or {}).get("md5")
                    if local_sig == remote_sig:
                        report["sama"] += 1
                        store.manifest_put(rel, meta["id"], remote_sig, meta.get("modifiedTime"), int(meta.get("size") or 0))
                        continue
                data = _download(svc, meta)
                files.write_bytes(rel, data)
                store.manifest_put(rel, meta["id"], remote_sig, meta.get("modifiedTime"), len(data))
                report["dikemas_kini" if existed else "baharu"].append(rel)
            except Exception as e:  # teruskan fail lain
                report["ralat"].append(f"{rel}: {e}")
        if prune:
            for rel in set(man) - set(remote):
                try:
                    files.delete(rel)
                except Exception:
                    pass
                store.manifest_del(rel)
                report["dibuang"].append(rel)
        report["jumlah_drive"] = len(remote)
        report["saat"] = round(time.time() - t0, 2)
        store.kv_set("last_sync", {"ts": time.time(), "summary": {k: (len(v) if isinstance(v, list) else v) for k, v in report.items()}})
        return report
    finally:
        _sync_lock.release()


# ------------------------------------------------------------------ upload (simpan balik)
def _ensure_folder(svc, parent: str, name: str) -> str:
    q = f"'{parent}' in parents and name='{name.replace(chr(39), chr(92) + chr(39))}' and mimeType='{FOLDER}' and trashed=false"
    found = svc.files().list(q=q, fields="files(id)", supportsAllDrives=True, includeItemsFromAllDrives=True).execute().get("files", [])
    if found:
        return found[0]["id"]
    return svc.files().create(body={"name": name, "mimeType": FOLDER, "parents": [parent]}, fields="id", supportsAllDrives=True).execute()["id"]


def upload(rel: str, data: bytes | None = None, mime: str = "application/octet-stream") -> dict:
    from googleapiclient.http import MediaIoBaseUpload

    svc = service()
    if data is None:
        data = files.safe_path(rel).read_bytes()
    media = MediaIoBaseUpload(io.BytesIO(data), mimetype=mime, resumable=False)
    man = store.manifest().get(rel)
    if man and not rel.startswith(REPORT_FOLDER + "/"):
        try:
            res = svc.files().update(fileId=man["file_id"], media_body=media, fields="id,md5Checksum,modifiedTime", supportsAllDrives=True).execute()
            store.manifest_put(rel, res["id"], res.get("md5Checksum"), res.get("modifiedTime"), len(data))
            return {"action": "dikemas_kini", **res}
        except Exception:
            pass  # fail mungkin telah dipadam di Drive → cipta semula
    parent = settings.gdrive_folder_id
    parts = rel.split("/")
    for folder in parts[:-1]:
        parent = _ensure_folder(svc, parent, folder)
    res = svc.files().create(body={"name": parts[-1], "parents": [parent]}, media_body=media, fields="id,md5Checksum,modifiedTime", supportsAllDrives=True).execute()
    if not rel.startswith(REPORT_FOLDER + "/"):
        store.manifest_put(rel, res["id"], res.get("md5Checksum"), res.get("modifiedTime"), len(data))
    return {"action": "dicipta", **res}
