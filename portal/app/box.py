"""Storan Box FHSB (Nextcloud) melalui pautan kongsi awam + WebDAV.

Pautan seperti https://box.fhsbatwork.com.my/s/<token> dicapai melalui:
  * <base>/public.php/dav/files/<token>   (Nextcloud baharu)
  * <base>/public.php/webdav              (Basic auth: token, kata laluan)
"""
from __future__ import annotations

import base64
import threading
import time
import xml.etree.ElementTree as ET
from email.utils import parsedate_to_datetime
from typing import Any
from urllib.parse import quote, unquote, urlparse

import httpx

from . import files, store
from .config import settings

REPORT_FOLDER = "_laporan"
DAV = "{DAV:}"
OC = "{http://owncloud.org/ns}"
PROPFIND_BODY = (
    '<?xml version="1.0"?><d:propfind xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns"><d:prop>'
    "<d:resourcetype/><d:getcontentlength/><d:getlastmodified/><d:getetag/><oc:permissions/>"
    "</d:prop></d:propfind>"
)
MANIFEST_PREFIX = "box:"
_sync_lock = threading.Lock()
_root_cache: dict[str, tuple[str, str | None]] = {}


class BoxError(RuntimeError):
    pass


# ------------------------------------------------------------------ tetapan (boleh diubah dari portal / app Android)
def cfg() -> dict[str, str]:
    """Tetapan Box: nilai yang disimpan dari Tetapan portal mengatasi .env."""
    o = store.kv_get("box_cfg") or {}
    return {"url": (o.get("url") if o.get("url") is not None else settings.box_share_url).strip(),
            "password": o.get("password") if o.get("password") is not None else settings.box_password}


def cfg_url() -> str:
    return cfg()["url"]


def set_cfg(url: str | None = None, password: str | None = None) -> None:
    o = store.kv_get("box_cfg") or {}
    if url is not None:
        o["url"] = url.strip().rstrip("/")
    if password is not None:
        o["password"] = password
    store.kv_set("box_cfg", o)
    _root_cache.clear()
    store.kv_del("box_check")


# ------------------------------------------------------------------ sambungan
def share() -> tuple[str, str]:
    link = cfg_url().rstrip("/")
    if not link:
        raise BoxError("Pautan Box belum ditetapkan (Tetapan & Panduan › Box, atau app Android)")
    u = urlparse(link)
    parts = [p for p in u.path.split("/") if p]
    if "s" not in parts or parts.index("s") + 1 >= len(parts):
        raise BoxError("Pautan Box tidak sah. Format: https://box.../s/<token>")
    token = parts[parts.index("s") + 1]
    return f"{u.scheme}://{u.netloc}", token


def _basic(user: str, pw: str) -> str:
    return "Basic " + base64.b64encode(f"{user}:{pw}".encode()).decode()


def _client() -> httpx.Client:
    return httpx.Client(timeout=httpx.Timeout(120, connect=15), follow_redirects=True,
                        headers={"User-Agent": "AnuarJohari_TestLAB", "X-Requested-With": "XMLHttpRequest"})


def _candidates() -> list[tuple[str, str | None]]:
    base, token = share()
    pw = cfg()["password"]
    return [
        (f"{base}/public.php/dav/files/{token}", _basic("anonymous", pw) if pw else None),
        (f"{base}/public.php/webdav", _basic(token, pw)),
    ]


def _enc(path: str) -> str:
    return "/".join(quote(p, safe="") for p in path.split("/") if p)


def _url(root: str, path: str) -> str:
    e = _enc(path)
    return f"{root}/{e}" if e else f"{root}/"


def root(c: httpx.Client) -> tuple[str, str | None]:
    """Cari titik akhir WebDAV yang berfungsi untuk pautan ini (disimpan dalam cache)."""
    key = cfg_url()
    if key in _root_cache:
        return _root_cache[key]
    errors = []
    for r, auth in _candidates():
        try:
            res = c.request("PROPFIND", r + "/", headers=_h(auth, depth="0"), content=PROPFIND_BODY)
            if res.status_code == 207:
                _root_cache[key] = (r, auth)
                return r, auth
            errors.append(f"{urlparse(r).path}: HTTP {res.status_code}")
        except httpx.HTTPError as e:
            errors.append(f"{urlparse(r).path}: {e}")
    raise BoxError("Tidak dapat membuka pautan Box (" + "; ".join(errors) + ")")


def _h(auth: str | None, depth: str | None = None, **extra) -> dict[str, str]:
    h = dict(extra)
    if auth:
        h["Authorization"] = auth
    if depth is not None:
        h["Depth"] = depth
        h["Content-Type"] = "application/xml; charset=utf-8"
    return h


# ------------------------------------------------------------------ senarai
def _parse(xml: bytes, r: str) -> list[dict[str, Any]]:
    root_path = unquote(urlparse(r).path).rstrip("/")
    out = []
    for resp in ET.fromstring(xml).iter(DAV + "response"):
        href = unquote(urlparse(resp.findtext(DAV + "href") or "").path)
        rel = href[len(root_path):] if href.startswith(root_path) else href
        rel = rel.strip("/")
        prop = None
        for ps in resp.iter(DAV + "propstat"):
            if "200" in (ps.findtext(DAV + "status") or ""):
                prop = ps.find(DAV + "prop")
        if prop is None:
            continue
        rt = prop.find(DAV + "resourcetype")
        is_dir = rt is not None and rt.find(DAV + "collection") is not None
        size = prop.findtext(DAV + "getcontentlength")
        lm = prop.findtext(DAV + "getlastmodified")
        try:
            mtime = parsedate_to_datetime(lm).timestamp() if lm else None
        except (TypeError, ValueError):
            mtime = None
        out.append({
            "path": rel, "dir": is_dir, "size": int(size) if size and size.isdigit() else 0,
            "mtime": mtime, "etag": (prop.findtext(DAV + "getetag") or "").strip('"'),
            "perm": prop.findtext(OC + "permissions") or "",
        })
    return out


def propfind(c: httpx.Client, path: str, depth: str = "1") -> list[dict[str, Any]]:
    r, auth = root(c)
    res = c.request("PROPFIND", _url(r, path), headers=_h(auth, depth=depth), content=PROPFIND_BODY)
    if res.status_code == 404:
        return []
    if res.status_code != 207:
        raise BoxError(f"PROPFIND {path or '/'}: HTTP {res.status_code}")
    return _parse(res.content, r)


def list_remote(c: httpx.Client, include_reports: bool = False) -> dict[str, dict[str, Any]]:
    """Senarai rata semua fail dalam pautan Box: {laluan_relatif: metadata}."""
    out: dict[str, dict] = {}
    queue, seen = [""], set()
    while queue:
        d = queue.pop(0)
        if d in seen:
            continue
        seen.add(d)
        for e in propfind(c, d):
            if e["path"] == d.strip("/"):
                continue
            if e["dir"]:
                if not include_reports and e["path"] == REPORT_FOLDER:
                    continue
                queue.append(e["path"])
            else:
                out[e["path"]] = e
    return out


# ------------------------------------------------------------------ baca / tulis
def download(c: httpx.Client, path: str) -> bytes:
    r, auth = root(c)
    res = c.get(_url(r, path), headers=_h(auth))
    if res.status_code != 200:
        raise BoxError(f"Muat turun {path}: HTTP {res.status_code}")
    return res.content


def _mkdirs(c: httpx.Client, folder: str, made: set[str]) -> None:
    r, auth = root(c)
    acc = ""
    for part in [p for p in folder.split("/") if p]:
        acc = f"{acc}/{part}" if acc else part
        if acc in made:
            continue
        res = c.request("MKCOL", _url(r, acc), headers=_h(auth))
        if res.status_code not in (201, 405):  # 405 = folder sudah wujud
            raise BoxError(f"Cipta folder {acc}: HTTP {res.status_code}")
        made.add(acc)


def upload(c: httpx.Client, path: str, data: bytes, mime: str = "application/octet-stream",
           made: set[str] | None = None) -> str:
    """Muat naik satu fail (folder induk dicipta jika perlu). Pulangkan etag baharu."""
    r, auth = root(c)
    made = made if made is not None else set()
    parent = path.rsplit("/", 1)[0] if "/" in path else ""
    if parent:
        _mkdirs(c, parent, made)
    res = c.put(_url(r, path), headers=_h(auth, **{"Content-Type": mime}), content=data)
    if res.status_code not in (200, 201, 204):
        raise BoxError(f"Muat naik {path}: HTTP {res.status_code}")
    etag = (res.headers.get("OC-ETag") or res.headers.get("ETag") or "").strip('"')
    if not etag:
        info = propfind(c, path, depth="0")
        etag = info[0]["etag"] if info else ""
    return etag


# ------------------------------------------------------------------ status
def status() -> dict[str, Any]:
    st: dict[str, Any] = {
        "backend": "box", "label": "Box", "url": cfg_url() or None, "has_password": bool(cfg()["password"]),
        "configured": bool(cfg_url()), "last_sync": store.kv_get("last_sync"),
        "writable": False, "reachable": None, "error": None, "perm": None,
    }
    if not cfg_url():
        return st
    cached = store.kv_get("box_check")
    if cached and time.time() - cached.get("ts", 0) < 60:
        st.update({k: cached[k] for k in ("reachable", "writable", "error", "perm")})
        return st
    try:
        with _client() as c:
            info = propfind(c, "", depth="0")
        perm = info[0]["perm"] if info else ""
        st["reachable"] = True
        st["perm"] = perm
        # Nextcloud: C/K = boleh cipta, W = boleh ubah. Tiada maklumat → anggap boleh, muat naik akan mengesahkan.
        st["writable"] = (not perm) or any(x in perm for x in "CKW")
    except Exception as e:  # noqa: BLE001
        _root_cache.pop(cfg_url(), None)
        st["reachable"] = False
        st["error"] = str(e)
    store.kv_set("box_check", {"ts": time.time(), **{k: st[k] for k in ("reachable", "writable", "error", "perm")}})
    return st


# ------------------------------------------------------------------ segerak Box → workspace
def sync(prune: bool = True) -> dict[str, Any]:
    """Muat turun fail baharu/berubah dari Box. Fail yang dipadam di Box dibuang dari workspace."""
    if not _sync_lock.acquire(blocking=False):
        raise BoxError("Segerak sedang berjalan")
    try:
        t0 = time.time()
        report: dict[str, Any] = {"baharu": [], "dikemas_kini": [], "sama": 0, "dibuang": [], "ralat": []}
        with _client() as c:
            remote = list_remote(c)
            man = {k: v for k, v in store.manifest().items() if str(v.get("file_id", "")).startswith(MANIFEST_PREFIX)}
            for rel, meta in remote.items():
                try:
                    local = files.safe_path(rel)
                    old = man.get(rel)
                    existed = local.exists()
                    if existed and old and old.get("md5") == meta["etag"]:
                        report["sama"] += 1
                        continue
                    data = download(c, rel)
                    if existed and files.md5_bytes(data) == files.md5_of(local):
                        report["sama"] += 1
                    else:
                        files.write_bytes(rel, data)
                        report["dikemas_kini" if existed else "baharu"].append(rel)
                    store.manifest_put(rel, MANIFEST_PREFIX + rel, meta["etag"], str(meta.get("mtime")), len(data))
                except Exception as e:  # noqa: BLE001
                    report["ralat"].append(f"{rel}: {e}")
        if prune:
            for rel in set(man) - set(remote):
                try:
                    files.delete(rel)
                except Exception:  # noqa: BLE001
                    pass
                store.manifest_del(rel)
                report["dibuang"].append(rel)
        report["jumlah_drive"] = len(remote)
        report["saat"] = round(time.time() - t0, 2)
        store.kv_set("last_sync", {"ts": time.time(), "summary": {k: (len(v) if isinstance(v, list) else v) for k, v in report.items()}})
        return report
    finally:
        _sync_lock.release()


def push(rel: str, data: bytes | None = None, mime: str = "application/octet-stream") -> dict[str, Any]:
    """Simpan satu fail ke Box (fail workspace, atau laporan dalam _laporan/)."""
    if data is None:
        data = files.safe_path(rel).read_bytes()
    with _client() as c:
        existed = bool(propfind(c, rel, depth="0"))
        etag = upload(c, rel, data, mime)
    if not rel.startswith(REPORT_FOLDER + "/"):
        store.manifest_put(rel, MANIFEST_PREFIX + rel, etag, str(time.time()), len(data))
    return {"action": "dikemas_kini" if existed else "dicipta", "etag": etag}
