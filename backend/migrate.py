from __future__ import annotations

import argparse
import re
from pathlib import Path

from backend.db import open_connection, utc_now_iso

MIGRATIONS_DIR = Path(__file__).resolve().parent / "migrations"
FILENAME_RE = re.compile(r"^(\d+)_([a-zA-Z0-9_]+)\.sql$")


def discover_migrations() -> list[tuple[int, str, Path]]:
    found: list[tuple[int, str, Path]] = []
    for file_path in sorted(MIGRATIONS_DIR.glob("*.sql")):
        match = FILENAME_RE.match(file_path.name)
        if not match:
            continue
        version = int(match.group(1))
        found.append((version, file_path.name, file_path))
    return sorted(found, key=lambda item: item[0])


def get_current_version(database_url: str | None = None) -> int:
    conn = open_connection(database_url)
    try:
        exists = conn.execute(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name='schema_migrations'"
        ).fetchone()
        if not exists:
            return 0
        row = conn.execute("SELECT COALESCE(MAX(version), 0) AS v FROM schema_migrations").fetchone()
        return int(row["v"]) if row else 0
    finally:
        conn.close()


def run_migrations(database_url: str | None = None, to_version: int | None = None) -> list[int]:
    migrations = discover_migrations()
    conn = open_connection(database_url)
    applied_now: list[int] = []
    try:
        conn.execute(
            """
            CREATE TABLE IF NOT EXISTS schema_migrations (
                version INTEGER PRIMARY KEY,
                name TEXT NOT NULL,
                applied_at TEXT NOT NULL
            );
            """
        )
        applied_rows = conn.execute("SELECT version FROM schema_migrations").fetchall()
        already_applied = {int(r["version"]) for r in applied_rows}

        for version, name, path in migrations:
            if to_version is not None and version > to_version:
                continue
            if version in already_applied:
                continue
            sql_script = path.read_text(encoding="utf-8")
            conn.execute("BEGIN IMMEDIATE;")
            try:
                for statement in _split_sql_statements(sql_script):
                    conn.execute(statement)
                conn.execute(
                    "INSERT INTO schema_migrations (version, name, applied_at) VALUES (?, ?, ?)",
                    (version, name, utc_now_iso()),
                )
                conn.execute("COMMIT;")
                applied_now.append(version)
            except Exception:
                conn.execute("ROLLBACK;")
                raise
    finally:
        conn.close()
    return applied_now


def _split_sql_statements(sql_script: str) -> list[str]:
    statements: list[str] = []
    buffer: list[str] = []
    for line in sql_script.splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("--"):
            continue
        buffer.append(line)
        if stripped.endswith(";"):
            stmt = "\n".join(buffer).strip()
            if stmt:
                statements.append(stmt)
            buffer = []
    tail = "\n".join(buffer).strip()
    if tail:
        statements.append(tail)
    return statements


def main() -> None:
    parser = argparse.ArgumentParser(description="Применение SQL-миграций базы данных Аудитории")
    parser.add_argument("--database-url", default=None, help="Переопределить DATABASE_URL")
    parser.add_argument(
        "--to-version",
        type=int,
        default=None,
        help="Применить миграции только до указанной версии (например, 1 для демонстрации v1 -> v2)",
    )
    args = parser.parse_args()
    applied = run_migrations(database_url=args.database_url, to_version=args.to_version)
    current = get_current_version(database_url=args.database_url)
    print(f"Применены миграции: {applied or 'нет новых'}. Текущая версия схемы: v{current}")


if __name__ == "__main__":
    main()
