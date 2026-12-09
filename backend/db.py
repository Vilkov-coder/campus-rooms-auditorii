from __future__ import annotations

import os
import sqlite3
from datetime import datetime, timezone
from pathlib import Path

DEFAULT_DATABASE_URL = "sqlite:///./campus_rooms.db"


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00", "Z")


def resolve_sqlite_path(database_url: str | None = None) -> Path:
    raw = (database_url or os.environ.get("DATABASE_URL") or DEFAULT_DATABASE_URL).strip()
    if raw.startswith("sqlite:///"):
        path_str = raw[len("sqlite:///") :]
    elif raw.startswith("sqlite://"):
        path_str = raw[len("sqlite://") :]
    else:
        path_str = raw
    path = Path(path_str)
    if not path.is_absolute():
        path = (Path.cwd() / path).resolve()
    path.parent.mkdir(parents=True, exist_ok=True)
    return path


def open_connection(database_url: str | None = None) -> sqlite3.Connection:
    db_path = resolve_sqlite_path(database_url)
    conn = sqlite3.connect(str(db_path), timeout=15.0, isolation_level=None, check_same_thread=False)
    conn.row_factory = sqlite3.Row
    # Обязательно включаем проверку внешних ключей при каждом подключении SQLite
    conn.execute("PRAGMA foreign_keys = ON;")
    conn.execute("PRAGMA journal_mode = WAL;")
    return conn
