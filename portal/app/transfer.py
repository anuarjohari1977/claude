"""Pindahan fail ke Box: dari Google Drive (testing-vm-storage) atau dari workspace TestLAB."""
from __future__ import annotations

import mimetypes
import time
from typing import Any, Iterator

from . import box, files, gdrive, store


def _mime(rel: str) -> str:
    return mimetypes.guess_type(rel)[0] or "application/octet-stream"


def drive_to_box(overwrite: bool = False) -> Iterator[dict[str, Any]]:
    """Salin setiap fail dalam folder Google Drive ke laluan yang sama dalam Box (NDJSON)."""
    t0 = time.time()
    yield {"t": "info", "d": "Membaca senarai fail Google Drive…\n"}
    try:
        svc = gdrive.service()
        src = gdrive.list_remote(svc)
    except Exception as e:  # noqa: BLE001
        yield {"t": "err", "d": f"Google Drive tidak dapat dibaca: {e}\n"}
        yield {"t": "end", "code": 2, "ms": int((time.time() - t0) * 1000)}
        return
    yield from _copy(src, lambda rel, meta: gdrive._download(svc, meta), "Google Drive", overwrite, t0)


def workspace_to_box(overwrite: bool = False) -> Iterator[dict[str, Any]]:
    """Muat naik semua fail workspace (salinan tempatan fail Drive) ke Box."""
    t0 = time.time()
    src = {f["path"]: {"size": f["size"]} for f in files.tree()}
    yield from _copy(src, lambda rel, meta: files.safe_path(rel).read_bytes(), "workspace", overwrite, t0)


def _copy(src: dict[str, dict], read, label: str, overwrite: bool, t0: float) -> Iterator[dict[str, Any]]:
    yield {"t": "info", "d": f"{len(src)} fail dalam {label}. Membaca senarai Box…\n"}
    ok = same = fail = 0
    try:
        with box._client() as c:
            dest = box.list_remote(c)
            made: set[str] = set()
            for i, (rel, meta) in enumerate(sorted(src.items()), 1):
                prefix = f"[{i}/{len(src)}] {rel}"
                want = int(meta.get("size") or 0)
                if not overwrite and rel in dest and (not want or dest[rel]["size"] == want):
                    same += 1
                    yield {"t": "out", "d": f"= {prefix} — sudah ada di Box, dilangkau\n"}
                    continue
                try:
                    data = read(rel, meta)
                    etag = box.upload(c, rel, data, _mime(rel), made)
                    store.manifest_put(rel, box.MANIFEST_PREFIX + rel, etag, str(time.time()), len(data))
                    ok += 1
                    yield {"t": "out", "d": f"✔ {prefix} — {len(data):,} bait\n"}
                except Exception as e:  # noqa: BLE001
                    fail += 1
                    yield {"t": "err", "d": f"✘ {prefix} — {e}\n"}
    except Exception as e:  # noqa: BLE001
        yield {"t": "err", "d": f"Box tidak dapat dicapai: {e}\n"}
        yield {"t": "end", "code": 2, "ms": int((time.time() - t0) * 1000)}
        return
    yield {"t": "info", "d": f"\nRingkasan: {ok} dipindah, {same} sudah ada, {fail} gagal.\n"}
    yield {"t": "end", "code": 0 if fail == 0 else 1, "ms": int((time.time() - t0) * 1000)}
