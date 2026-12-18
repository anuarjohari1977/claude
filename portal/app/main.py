"""AnuarJohari_TestLAB Portal — platform pengujian HTML / PHP / Python / MySQL / PostgreSQL."""
from __future__ import annotations

import asyncio
import hmac
import json
import logging
import platform
import time
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any, AsyncIterator, Iterator
from urllib.parse import quote

from fastapi import Depends, FastAPI, File, Form, HTTPException, Request, UploadFile
from fastapi.responses import FileResponse, HTMLResponse, JSONResponse, PlainTextResponse, RedirectResponse, StreamingResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel
from starlette.concurrency import iterate_in_threadpool, run_in_threadpool
from starlette.middleware.sessions import SessionMiddleware

from . import box, files, gdrive, maya, runner, sqlexec, storage, store, transfer
from .config import settings

log = logging.getLogger("testlab")
STATIC = Path(__file__).parent / "static"
KINDS = {".py": "python", ".php": "php", ".sql": "sql", ".html": "html", ".htm": "html"}


# ------------------------------------------------------------------ lifecycle
async def _auto_sync():
    while True:
        await asyncio.sleep(max(30, settings.auto_sync_seconds))
        try:
            st = await run_in_threadpool(storage.status)
            if st["configured"]:
                await run_in_threadpool(storage.sync)
        except Exception as e:  # jangan hentikan gelung
            log.warning("auto-sync gagal: %s", e)


@asynccontextmanager
async def lifespan(_: FastAPI):
    store.init()
    task = asyncio.create_task(_auto_sync()) if settings.auto_sync_seconds > 0 else None
    yield
    if task:
        task.cancel()


app = FastAPI(title="AnuarJohari_TestLAB", lifespan=lifespan, docs_url=None, redoc_url=None)
app.add_middleware(SessionMiddleware, secret_key=settings.secret_key, session_cookie="testlab_session",
                   max_age=12 * 3600, same_site="lax")
app.mount("/static", StaticFiles(directory=STATIC), name="static")


@app.exception_handler(files.PathError)
async def _path_error(_: Request, exc: files.PathError):
    return JSONResponse({"detail": str(exc)}, status_code=400)


# ------------------------------------------------------------------ auth
def _logged_in(request: Request) -> bool:
    return request.session.get("user") == settings.portal_user


def require_login(request: Request) -> None:
    if not _logged_in(request):
        raise HTTPException(401, "Sila log masuk")


@app.get("/login", response_class=HTMLResponse)
async def login_page():
    return FileResponse(STATIC / "login.html")


@app.post("/login")
async def login(request: Request, username: str = Form(...), password: str = Form(...)):
    ok = hmac.compare_digest(username, settings.portal_user) and hmac.compare_digest(password, settings.portal_password)
    if not ok:
        await asyncio.sleep(1.5)
        return RedirectResponse("/login?ralat=1", status_code=303)
    request.session["user"] = username
    return RedirectResponse("/", status_code=303)


@app.get("/logout")
async def logout(request: Request):
    request.session.clear()
    return RedirectResponse("/login", status_code=303)


@app.get("/", response_class=HTMLResponse)
async def index(request: Request):
    if not _logged_in(request):
        return RedirectResponse("/login", status_code=303)
    return FileResponse(STATIC / "index.html", headers={"Cache-Control": "no-store"})


@app.get("/healthz")
async def healthz():
    return {"ok": True}


api = Depends(require_login)


# ------------------------------------------------------------------ status
def _preview_base(request: Request) -> str:
    if settings.preview_public_url:
        return settings.preview_public_url.rstrip("/")
    host = request.url.hostname or "localhost"
    return f"{request.url.scheme}://{host}:{settings.preview_port}"


@app.get("/api/status", dependencies=[api])
async def status(request: Request):
    mysql, pg = await asyncio.gather(
        run_in_threadpool(sqlexec.server_info, "mysql"), run_in_threadpool(sqlexec.server_info, "postgres")
    )
    try:
        php = await asyncio.wait_for(runner.php_version(), 8)
    except Exception:
        php = None
    py = await asyncio.create_subprocess_exec(settings.sandbox_py, "--version", stdout=asyncio.subprocess.PIPE)
    pyv, _ = await py.communicate()
    st = await run_in_threadpool(storage.status)
    return {
        "user": settings.portal_user,
        "drive": st,
        "storage": st,
        "mysql": mysql,
        "postgres": pg,
        "php": {"ok": bool(php), "version": (php or "").split("\n")[0], "extensions": (php or "").split("\n")[1] if php and "\n" in php else ""},
        "python": {"ok": True, "version": pyv.decode().strip() or platform.python_version()},
        "preview_base": _preview_base(request),
        "timeout": settings.run_timeout,
        "defaults": {"mysql": settings.mysql["database"], "postgres": settings.pg["database"]},
    }


# ------------------------------------------------------------------ files
@app.get("/api/files", dependencies=[api])
async def list_files():
    man = store.manifest()
    items = files.tree()
    for it in items:
        m = man.get(it["path"])
        it["drive"] = bool(m)
        it["kind"] = KINDS.get(Path(it["path"]).suffix.lower(), "other")
    return {"files": items}


@app.get("/api/file", dependencies=[api])
async def get_file(path: str):
    try:
        return files.read_text(path)
    except FileNotFoundError:
        raise HTTPException(404, "Fail tidak dijumpai")
    except files.PathError as e:
        raise HTTPException(400, str(e))


class SaveBody(BaseModel):
    path: str
    content: str = ""
    push: bool = False


@app.put("/api/file", dependencies=[api])
async def save_file(body: SaveBody):
    try:
        files.write_bytes(body.path, body.content.encode("utf-8"))
    except files.PathError as e:
        raise HTTPException(400, str(e))
    res: dict[str, Any] = {"ok": True}
    if body.push:
        res["drive"] = await _push(body.path)
    return res


@app.delete("/api/file", dependencies=[api])
async def delete_file(path: str):
    try:
        files.delete(path)
    except files.PathError as e:
        raise HTTPException(400, str(e))
    store.manifest_del(path)
    return {"ok": True}


@app.post("/api/upload", dependencies=[api])
async def upload(items: list[UploadFile] = File(...), folder: str = Form(""), push: bool = Form(False)):
    saved = []
    for f in items:
        rel = "/".join(x for x in [folder.strip("/"), (f.filename or "fail").replace("\\", "/").lstrip("/")] if x)
        try:
            files.write_bytes(rel, await f.read())
            saved.append(rel)
        except files.PathError as e:
            raise HTTPException(400, f"{rel}: {e}")
    pushed = [await _push(r) for r in saved] if push else []
    return {"saved": saved, "pushed": pushed}


@app.get("/api/download", dependencies=[api])
async def download(path: str):
    p = files.safe_path(path)
    if not p.is_file():
        raise HTTPException(404, "Fail tidak dijumpai")
    return FileResponse(p, filename=p.name)


# ------------------------------------------------------------------ storan (Box / Google Drive)
@app.post("/api/sync", dependencies=[api])
async def sync():
    try:
        return await run_in_threadpool(storage.sync)
    except storage.ERRORS as e:
        raise HTTPException(400, str(e))
    except Exception as e:
        raise HTTPException(502, f"Ralat storan: {e}")


async def _push(rel: str) -> dict:
    st = await run_in_threadpool(storage.status)
    if not st["writable"]:
        why = "Box tidak dapat dicapai atau pautan baca sahaja" if storage.is_box() else \
            "Mod Drive semasa baca sahaja (guna GDRIVE_AUTH=oauth untuk simpan ke Drive)"
        return {"ok": False, "error": why}
    try:
        res = await run_in_threadpool(storage.upload, rel)
        return {"ok": True, **res}
    except Exception as e:
        return {"ok": False, "error": str(e)}


class PathBody(BaseModel):
    path: str


@app.post("/api/push", dependencies=[api])
async def push(body: PathBody):
    return await _push(body.path)


# ------------------------------------------------------------------ Box: senarai & pindahan
@app.get("/api/box/files", dependencies=[api])
async def box_files():
    if not box.cfg_url():
        raise HTTPException(400, "Pautan Box belum ditetapkan")

    def _list():
        with box._client() as c:
            return box.list_remote(c, include_reports=True)
    try:
        items = await run_in_threadpool(_list)
    except Exception as e:
        raise HTTPException(502, f"Box: {e}")
    return {"files": [{"path": k, "size": v["size"], "mtime": v["mtime"]} for k, v in sorted(items.items())]}


class TransferBody(BaseModel):
    source: str = "drive"      # drive | workspace
    overwrite: bool = False


@app.post("/api/transfer", dependencies=[api])
async def transfer_files(body: TransferBody):
    if not box.cfg_url():
        raise HTTPException(400, "Pautan Box belum ditetapkan (Tetapan & Panduan › Box)")
    if body.source == "drive":
        gen, target = transfer.drive_to_box(body.overwrite), "Google Drive → Box"
    elif body.source == "workspace":
        gen, target = transfer.workspace_to_box(body.overwrite), "Workspace → Box"
    else:
        raise HTTPException(400, "Sumber mesti drive atau workspace")
    store.kv_del("box_check")
    return _stream(_recorded("box", "pindah", target, _from_sync(gen)))


# ------------------------------------------------------------------ AI Maya (Claude)
class MayaBody(BaseModel):
    messages: list[dict[str, str]]
    context: dict[str, Any] | None = None


async def _env_summary() -> str:
    mysql, pg = await asyncio.gather(
        run_in_threadpool(sqlexec.server_info, "mysql"), run_in_threadpool(sqlexec.server_info, "postgres"))
    try:
        php = (await asyncio.wait_for(runner.php_version(), 8) or "").split("\n")[0]
    except Exception:
        php = "?"
    return (f"- PHP {php or '?'} (Apache + CLI)\n- {platform.python_implementation()} {platform.python_version()} (pytest tersedia)\n"
            f"- MySQL {mysql.get('version', 'tidak tersedia')} (pangkalan data lalai {settings.mysql['database']})\n"
            f"- PostgreSQL {pg.get('version', 'tidak tersedia')} (pangkalan data lalai {settings.pg['database']})")


@app.post("/api/maya/prepare", dependencies=[api])
async def maya_prepare(body: MayaBody):
    """Arahan & konteks untuk Maya. Kunci Claude disimpan dalam app Android, bukan di server."""
    label = "Box" if storage.is_box() else "Google Drive"
    try:
        return maya.prepare(body.messages, body.context, await _env_summary(), label)
    except ValueError as e:
        raise HTTPException(400, str(e))


# ------------------------------------------------------------------ tetapan storan (portal & app Android)
@app.get("/api/settings/storage", dependencies=[api])
async def storage_settings():
    c = box.cfg()
    return {"mode": storage.mode(), "box_url": c["url"], "box_has_password": bool(c["password"])}


class StorageSettings(BaseModel):
    mode: str | None = None            # box | gdrive
    box_url: str | None = None
    box_password: str | None = None    # None = kekal; "" = buang kata laluan


@app.post("/api/settings/storage", dependencies=[api])
async def storage_settings_save(body: StorageSettings):
    if body.box_url is not None:
        u = body.box_url.strip()
        if u and "/s/" not in u:
            raise HTTPException(400, "Pautan Box mesti pautan kongsi, contoh https://box.fhsbatwork.com.my/s/xxxx")
        if u and not u.startswith(("https://", "http://")):
            u = "https://" + u
        body.box_url = u
    if body.mode is not None and body.mode not in ("box", "gdrive"):
        raise HTTPException(400, "Mod storan mesti box atau gdrive")
    box.set_cfg(body.box_url, body.box_password)
    if body.mode:
        storage.set_mode(body.mode)
    st = await run_in_threadpool(storage.status)
    return {"ok": True, "storage": st}


@app.get("/oauth/start", dependencies=[api])
async def oauth_start(request: Request):
    try:
        flow = gdrive.oauth_flow()
    except gdrive.DriveError as e:
        return PlainTextResponse(str(e), status_code=400)
    url, state = flow.authorization_url(access_type="offline", prompt="consent", include_granted_scopes="true")
    request.session["oauth_state"] = state
    request.session["oauth_verifier"] = getattr(flow, "code_verifier", None)
    return RedirectResponse(url)


@app.get("/oauth/callback", dependencies=[api])
async def oauth_callback(request: Request):
    state = request.session.pop("oauth_state", None)
    verifier = request.session.pop("oauth_verifier", None)
    if not state or request.query_params.get("state") != state:
        return PlainTextResponse("State OAuth tidak sah. Cuba sambung semula.", status_code=400)
    if request.query_params.get("error"):
        return RedirectResponse("/?oauth=" + quote(request.query_params["error"]))
    try:
        flow = gdrive.oauth_flow(state=state, code_verifier=verifier)
        url = settings.oauth_redirect + "?" + request.url.query
        await run_in_threadpool(flow.fetch_token, authorization_response=url)
        gdrive.save_oauth_token(flow.credentials)
    except Exception as e:
        return PlainTextResponse(f"Gagal mendapatkan token: {e}", status_code=400)
    return RedirectResponse("/?oauth=ok")


@app.post("/api/oauth/disconnect", dependencies=[api])
async def oauth_disconnect():
    store.kv_del("oauth_token")
    return {"ok": True}


# ------------------------------------------------------------------ run / stream
def _fmt_table(ev: dict) -> str:
    cols, rows = ev["cols"], ev["rows"][:50]
    widths = [min(40, max(len(str(c)), *(len(str(r[i])) for r in rows) if rows else [0])) for i, c in enumerate(cols)]
    line = "+" + "+".join("-" * (w + 2) for w in widths) + "+"
    fmt = lambda vals: "| " + " | ".join(str("NULL" if v is None else v)[:w].ljust(w) for v, w in zip(vals, widths)) + " |"
    out = [f"▶ #{ev['n']} (baris {ev['line']}) {ev['sql']} — {len(ev['rows'])}{'+' if ev['more'] else ''} baris, {ev['ms']} ms", line, fmt(cols), line]
    out += [fmt(r) for r in rows] + [line]
    if len(ev["rows"]) > 50:
        out.append(f"... ({len(ev['rows']) - 50} baris lagi dalam paparan web)")
    return "\n".join(out) + "\n"


async def _recorded(kind: str, mode: str, target: str, gen: AsyncIterator[dict]) -> AsyncIterator[bytes]:
    buf: list[str] = []
    size = 0
    truncated = False
    header = f"AnuarJohari_TestLAB · {kind.upper()} · {mode} · {target} · {time.strftime('%Y-%m-%d %H:%M:%S')}\n" + "=" * 70 + "\n"
    async for ev in gen:
        if ev["t"] in ("out", "err", "info"):
            text = ev["d"]
            if size + len(text) > settings.max_output:
                if not truncated:
                    truncated = True
                    note = f"\n[OUTPUT DIPOTONG — melebihi {settings.max_output // 1024} KB]\n"
                    buf.append(note)
                    yield (json.dumps({"t": "err", "d": note}) + "\n").encode()
                continue
            size += len(text)
            buf.append(text)
        elif ev["t"] == "table":
            buf.append(_fmt_table(ev))
        if ev["t"] == "end":
            code, ms = ev.get("code"), ev.get("ms")
            footer = f"\n{'=' * 70}\nKod keluar: {code} · Masa: {ms} ms · Status: {'LULUS' if code == 0 else 'GAGAL'}\n"
            report = header + "".join(buf) + footer
            run_id = store.add_run(kind, mode, target, code, ms, report)
            ev["id"] = run_id
            if settings.upload_reports and (await run_in_threadpool(storage.status))["writable"]:
                name = f"{storage.REPORT_FOLDER}/{time.strftime('%Y%m%d-%H%M%S')}_{target.replace('/', '__')}_{mode}_{'lulus' if code == 0 else 'gagal'}.txt"
                asyncio.get_running_loop().run_in_executor(None, _safe_upload, name, report.encode())
        yield (json.dumps(ev, ensure_ascii=False) + "\n").encode()


def _safe_upload(name: str, data: bytes) -> None:
    try:
        storage.upload(name, data, "text/plain")
    except Exception as e:
        log.warning("muat naik laporan gagal: %s", e)


async def _from_sync(it: Iterator[dict]) -> AsyncIterator[dict]:
    async for ev in iterate_in_threadpool(it):
        yield ev


async def _from_list(evs: list[dict]) -> AsyncIterator[dict]:
    for ev in evs:
        yield ev


def _stream(gen: AsyncIterator[bytes]) -> StreamingResponse:
    return StreamingResponse(gen, media_type="application/x-ndjson",
                             headers={"Cache-Control": "no-store", "X-Accel-Buffering": "no"})


class RunBody(BaseModel):
    path: str
    mode: str = "run"          # run | lint | test | deps | composer | phpunit
    args: list[str] = []
    engine: str = "mysql"      # untuk .sql
    database: str | None = None
    stop_on_error: bool = True
    timeout: int | None = None


@app.post("/api/run", dependencies=[api])
async def run(body: RunBody):
    p = files.safe_path(body.path)
    if not p.is_file():
        raise HTTPException(404, "Fail tidak dijumpai")
    kind = KINDS.get(p.suffix.lower())
    timeout = max(1, min(body.timeout or settings.run_timeout, 600))
    if kind == "python":
        gen = runner.run_python(body.path, body.mode, body.args, timeout)
    elif kind == "php":
        gen = runner.run_php(body.path, body.mode, body.args, timeout)
    elif kind == "sql":
        if body.engine not in ("mysql", "postgres"):
            raise HTTPException(400, "Enjin mesti mysql atau postgres")
        text = p.read_text("utf-8", errors="replace")
        gen = _from_sync(sqlexec.run_script(body.engine, body.database, text, body.stop_on_error))
        kind = body.engine
    elif kind == "html":
        gen = _from_list(await run_in_threadpool(runner.check_html, body.path))
    else:
        raise HTTPException(400, f"Jenis fail {p.suffix or '(tiada)'} tidak disokong untuk dijalankan")
    return _stream(_recorded(kind, body.mode, body.path, gen))


class SqlBody(BaseModel):
    engine: str
    database: str | None = None
    sql: str
    stop_on_error: bool = True


@app.post("/api/sql", dependencies=[api])
async def run_sql(body: SqlBody):
    if body.engine not in ("mysql", "postgres"):
        raise HTTPException(400, "Enjin mesti mysql atau postgres")
    gen = _from_sync(sqlexec.run_script(body.engine, body.database, body.sql, body.stop_on_error))
    return _stream(_recorded(body.engine, "konsol", f"[konsol] {body.database or ''}".strip(), gen))


# ------------------------------------------------------------------ db admin
def _engine(e: str) -> str:
    if e not in ("mysql", "postgres"):
        raise HTTPException(400, "Enjin mesti mysql atau postgres")
    return e


@app.get("/api/db/{engine}/databases", dependencies=[api])
async def dbs(engine: str):
    try:
        return {"databases": await run_in_threadpool(sqlexec.list_databases, _engine(engine)),
                "system": sorted(sqlexec.SYSTEM_DBS[engine])}
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(502, sqlexec._err(e))


class DbName(BaseModel):
    name: str


@app.post("/api/db/{engine}/databases", dependencies=[api])
async def db_create(engine: str, body: DbName):
    try:
        await run_in_threadpool(sqlexec.create_database, _engine(engine), body.name)
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(400, sqlexec._err(e))
    return {"ok": True}


@app.delete("/api/db/{engine}/databases/{name}", dependencies=[api])
async def db_drop(engine: str, name: str):
    try:
        await run_in_threadpool(sqlexec.drop_database, _engine(engine), name)
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(400, sqlexec._err(e))
    return {"ok": True}


@app.get("/api/db/{engine}/{database}/tables", dependencies=[api])
async def db_tables(engine: str, database: str):
    try:
        return {"tables": await run_in_threadpool(sqlexec.list_tables, _engine(engine), database)}
    except HTTPException:
        raise
    except Exception as e:
        raise HTTPException(502, sqlexec._err(e))


# ------------------------------------------------------------------ history
@app.get("/api/history", dependencies=[api])
async def history():
    return {"runs": store.list_runs()}


@app.get("/api/history/{run_id}", dependencies=[api])
async def history_item(run_id: int):
    r = store.get_run(run_id)
    if not r:
        raise HTTPException(404, "Tiada")
    return r


@app.get("/api/history/{run_id}/report", dependencies=[api])
async def history_report(run_id: int):
    r = store.get_run(run_id)
    if not r:
        raise HTTPException(404, "Tiada")
    name = f"laporan-{run_id}-{r['status']}.txt"
    return PlainTextResponse(r["output"], headers={"Content-Disposition": f'attachment; filename="{name}"'})


@app.delete("/api/history", dependencies=[api])
async def history_clear():
    store.clear_runs()
    return {"ok": True}
