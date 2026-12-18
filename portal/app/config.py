"""Tetapan AnuarJohari_TestLAB — dibaca daripada pembolehubah persekitaran (.env)."""
from __future__ import annotations

import os
import sys
from pathlib import Path


def _env(name: str, default: str = "") -> str:
    return os.environ.get(name, default).strip()


def _bool(name: str, default: bool = False) -> bool:
    v = _env(name, "true" if default else "false").lower()
    return v in ("1", "true", "yes", "on", "ya")


def _int(name: str, default: int) -> int:
    try:
        return int(_env(name, str(default)))
    except ValueError:
        return default


class Settings:
    portal_user = _env("PORTAL_USER", "admin")
    portal_password = _env("PORTAL_PASSWORD", "admin")
    secret_key = _env("SECRET_KEY", "dev-secret-change-me")

    workspace = Path(_env("WORKSPACE_DIR", "./workspace")).resolve()
    data_dir = Path(_env("DATA_DIR", "./data")).resolve()
    secrets_dir = Path(_env("SECRETS_DIR", "./secrets")).resolve()

    # Google Drive
    gdrive_folder_id = _env("GDRIVE_FOLDER_ID")
    gdrive_auth = _env("GDRIVE_AUTH", "service_account").lower()
    gdrive_sa_file = _env("GDRIVE_SA_FILE", "service-account.json")
    oauth_client_id = _env("GDRIVE_OAUTH_CLIENT_ID")
    oauth_client_secret = _env("GDRIVE_OAUTH_CLIENT_SECRET")
    oauth_redirect = _env("GDRIVE_OAUTH_REDIRECT", "http://localhost:8080/oauth/callback")
    auto_sync_seconds = _int("AUTO_SYNC_SECONDS", 0)
    upload_reports = _bool("UPLOAD_REPORTS", False)

    # Storan: "box" (Box FHSB / Nextcloud) atau "gdrive" (Google Drive)
    box_share_url = _env("BOX_SHARE_URL")
    box_password = _env("BOX_PASSWORD")
    storage_env = _env("STORAGE").lower()   # kosong = automatik (Box jika pautan Box ditetapkan)

    # Pelaksanaan
    run_timeout = _int("RUN_TIMEOUT", 60)
    max_output = _int("MAX_OUTPUT_KB", 512) * 1024
    sandbox_python = _env("SANDBOX_PYTHON", "/opt/sandbox/bin/python")
    run_as_uid = _int("RUN_AS_UID", 33)  # www-data
    php_runner_url = _env("PHP_RUNNER_URL")
    runner_token = _env("RUNNER_TOKEN", "testlab-internal-runner")

    # Pratonton
    preview_public_url = _env("PREVIEW_PUBLIC_URL")
    preview_port = _env("PREVIEW_PORT", "8081")

    # Pangkalan data
    mysql = dict(
        host=_env("MYSQL_HOST", "127.0.0.1"),
        port=_int("MYSQL_PORT", 3306),
        user=_env("MYSQL_USER", "tester"),
        password=_env("MYSQL_PASSWORD"),
        database=_env("MYSQL_DATABASE", "testdb"),
    )
    pg = dict(
        host=_env("PGHOST", "127.0.0.1"),
        port=_int("PGPORT", 5432),
        user=_env("PGUSER", "tester"),
        password=_env("PGPASSWORD"),
        database=_env("PGDATABASE", "testdb"),
    )

    @property
    def sandbox_py(self) -> str:
        return self.sandbox_python if Path(self.sandbox_python).exists() else sys.executable

    @property
    def sandbox_pip(self) -> list[str]:
        return [self.sandbox_py, "-m", "pip"]

    def db_env(self) -> dict[str, str]:
        """Pembolehubah DB yang diberi kepada skrip ujian."""
        m, p = self.mysql, self.pg
        return {
            "MYSQL_HOST": m["host"], "MYSQL_PORT": str(m["port"]), "MYSQL_USER": m["user"],
            "MYSQL_PASSWORD": m["password"], "MYSQL_DATABASE": m["database"],
            "PGHOST": p["host"], "PGPORT": str(p["port"]), "PGUSER": p["user"],
            "PGPASSWORD": p["password"], "PGDATABASE": p["database"],
        }


settings = Settings()
for d in (settings.workspace, settings.data_dir):
    d.mkdir(parents=True, exist_ok=True)
