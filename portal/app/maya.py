"""Maya — pembantu AI TestLAB (Claude). Server hanya menyediakan arahan & konteks; app Android memanggil Claude."""
from __future__ import annotations

from typing import Any

from .config import settings

MAX_FILE = 60_000
MAX_OUTPUT = 20_000
MAX_TURNS = 30

SYSTEM = """Anda ialah Maya, pembantu AI dalam AnuarJohari_TestLAB — platform untuk menguji kod HTML, PHP, Python, \
MySQL dan PostgreSQL sebelum dinaikkan ke server production. Anda dikuasakan oleh Claude.

Cara menjawab:
- Sentiasa jawab dalam Bahasa Malaysia yang jelas dan ringkas. Istilah teknikal (function, query, array) boleh kekal dalam bahasa Inggeris.
- Apabila menerangkan ralat: nyatakan punca sebenar, baris yang terlibat, dan cara membaikinya. Ingat ralat sintaks sering dilaporkan pada baris SELEPAS kesilapan sebenar.
- Jangan reka output atau keputusan ujian. Anda tidak menjalankan kod; pengguna menjalankannya dengan butang di portal (Semak sintaks, Jalankan, Pytest, Jalankan SQL).
- Galakkan amalan selamat: jangan tulis kata laluan dalam kod, guna pembolehubah persekitaran, guna prepared statement untuk SQL.

Menulis atau membaiki fail:
- Apabila anda memberi kandungan fail untuk disimpan (pembetulan fail semasa atau fail baharu), tulis KANDUNGAN PENUH fail itu \
dalam satu blok kod yang baris pembukanya ialah ```file:laluan/relatif/nama.ext  — contoh ```file:projek/index.php
- Untuk membaiki fail yang sedang dibuka, guna laluan fail itu tepat seperti diberi. Untuk fail baharu, pilih laluan yang sesuai \
(dalam folder yang sama dengan fail semasa jika ada).
- Jangan sekali-kali beri kandungan separa dalam blok file: kerana pengguna akan menekan butang yang menggantikan seluruh fail.
- Untuk contoh kecil yang bukan untuk disimpan, guna blok kod biasa (```php, ```python, ```sql).
- Selepas blok fail, beritahu secara ringkas apa yang diubah dan langkah ujian seterusnya.

Persekitaran ujian TestLAB:
{env}

Skrip PHP dan Python mendapat sambungan pangkalan data melalui pembolehubah persekitaran:
MYSQL_HOST, MYSQL_PORT, MYSQL_DATABASE, MYSQL_USER, MYSQL_PASSWORD dan PGHOST, PGPORT, PGDATABASE, PGUSER, PGPASSWORD.
PHP: getenv('MYSQL_HOST'). Python: os.environ["MYSQL_HOST"], atau psycopg.connect() yang membaca PG* sendiri.
Had masa skrip ialah {timeout} saat. Fail disimpan dalam storan {storage}."""


def _cut(text: str, limit: int) -> str:
    if len(text) <= limit:
        return text
    half = limit // 2
    return text[:half] + f"\n\n[... {len(text) - limit} aksara dipotong ...]\n\n" + text[-half:]


def build_messages(messages: list[dict[str, str]], context: dict[str, Any] | None) -> list[dict[str, Any]]:
    msgs = [m for m in messages if m.get("role") in ("user", "assistant") and (m.get("content") or "").strip()][-MAX_TURNS:]
    while msgs and msgs[0]["role"] != "user":
        msgs.pop(0)
    if not msgs or msgs[-1]["role"] != "user":
        raise ValueError("Mesej terakhir mesti daripada pengguna")
    ctx = context or {}
    parts = []
    if ctx.get("path") and ctx.get("content") is not None:
        parts.append(f"Fail yang sedang dibuka: {ctx['path']}\n```\n{_cut(str(ctx['content']), MAX_FILE)}\n```")
    if ctx.get("output"):
        head = f"Output ujian terakhir ({ctx.get('output_target') or ctx.get('path') or '-'}"
        if ctx.get("output_status"):
            head += f", status {ctx['output_status']}"
        parts.append(head + f"):\n```\n{_cut(str(ctx['output']), MAX_OUTPUT)}\n```")
    out = [{"role": m["role"], "content": str(m["content"])} for m in msgs]
    if parts:
        out[-1]["content"] = "Konteks dari portal TestLAB:\n\n" + "\n\n".join(parts) + "\n\n---\n\n" + out[-1]["content"]
    return out


def prepare(messages: list[dict[str, str]], context: dict[str, Any] | None, env: str, storage: str) -> dict[str, Any]:
    """Sediakan arahan sistem + mesej untuk Claude. Panggilan ke Claude dibuat oleh app Android
    (kunci API disimpan dalam app sahaja, tidak di server)."""
    return {
        "system": SYSTEM.format(env=env, timeout=settings.run_timeout, storage=storage),
        "messages": build_messages(messages, context),
    }
