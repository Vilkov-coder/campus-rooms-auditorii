from __future__ import annotations

import argparse

from backend.db import open_connection, utc_now_iso
from backend.migrate import run_migrations
from backend.security import hash_password

DEMO_USERS = [
    ("dispatcher_a", "Диспетчер физмат корпуса", "Campus2026A!"),
    ("dispatcher_b", "Диспетчер гуманитарного корпуса", "Campus2026B!"),
]

# Натуральный ключ для идемпотентности сидов: (owner_login, name)
DEMO_ROOMS = [
    # Аккаунт 1: dispatcher_a (4 аудитории, одна с 0 броней, одна с конфликтным слотом, одна малая)
    (
        "dispatcher_a",
        "Ауд. 304 — Поточная лекционная",
        "Главный корпус",
        120,
        "4K-проектор, 2 микрофона, маркерная доска, запись лекций",
    ),
    (
        "dispatcher_a",
        "Ауд. 215 — Лаборатория мобильной разработки",
        "Лабораторный корпус",
        24,
        "24 рабочих станции, стенд Android-устройств, интерактивная панель",
    ),
    (
        "dispatcher_a",
        "Ауд. 108 — Семинарская малая",
        "Корпус Б",
        20,
        "Экран 75 дюймов, флипчарт, HDMI/USB-C",
    ),
    (
        "dispatcher_a",
        "Ауд. 412 — Резервный коворкинг",
        "Главный корпус",
        35,
        "Мобильные столы, Wi-Fi 6, розетки у каждого места",
    ),
    # Аккаунт 2: dispatcher_b (3 свои аудитории, полностью изолированные от dispatcher_a)
    (
        "dispatcher_b",
        "Ауд. Г-101 — Конференц-зал",
        "Гуманитарный корпус",
        80,
        "Синхронный перевод, трибуна, проектор",
    ),
    (
        "dispatcher_b",
        "Ауд. Г-204 — Лингафонный кабинет",
        "Гуманитарный корпус",
        18,
        "18 аудиогарнитур, пульт преподавателя, экран",
    ),
    (
        "dispatcher_b",
        "Ауд. Г-310 — Читальный зал",
        "Библиотечный корпус",
        40,
        "Тихая зона, столы для групповой работы",
    ),
]

# Натуральный ключ для идемпотентности броней: (owner_login, room_name, start_time, end_time)
# Обратите внимание: «Ауд. 412 — Резервный коворкинг» намеренно оставлена БЕЗ броней (пустой список связей).
DEMO_BOOKINGS = [
    (
        "dispatcher_a",
        "Ауд. 304 — Поточная лекционная",
        "Лекция: Мобильные технологии",
        "доц. Смирнов А.В.",
        "2026-12-15T10:00",
        "2026-12-15T11:30",
        85,
    ),
    (
        "dispatcher_a",
        "Ауд. 304 — Поточная лекционная",
        "Практикум: Архитектура Android",
        "ст. преп. Орлова Е.Н.",
        "2026-12-15T13:00",
        "2026-12-15T14:30",
        60,
    ),
    (
        "dispatcher_a",
        "Ауд. 215 — Лаборатория мобильной разработки",
        "Лабораторная работа №11 (Compose + Room)",
        "асс. Волков Д.И.",
        "2026-12-16T09:00",
        "2026-12-16T10:30",
        22,
    ),
    (
        "dispatcher_a",
        "Ауд. 108 — Семинарская малая",
        "Защита индивидуальных проектов",
        "проф. Кузнецова М.П.",
        "2026-12-16T14:00",
        "2026-12-16T15:30",
        18,
    ),
    (
        "dispatcher_b",
        "Ауд. Г-101 — Конференц-зал",
        "Студенческая конференция по дизайну",
        "доц. Белова О.С.",
        "2026-12-15T11:00",
        "2026-12-15T13:00",
        65,
    ),
    (
        "dispatcher_b",
        "Ауд. Г-204 — Лингафонный кабинет",
        "Семинар по академическому английскому",
        "ст. преп. Морозова Т.А.",
        "2026-12-16T10:00",
        "2026-12-16T11:30",
        15,
    ),
]


def seed_database(database_url: str | None = None) -> dict[str, int]:
    run_migrations(database_url=database_url)
    conn = open_connection(database_url)
    now = utc_now_iso()
    stats = {"users_created": 0, "rooms_created": 0, "bookings_created": 0}
    try:
        conn.execute("BEGIN IMMEDIATE;")
        user_ids: dict[str, int] = {}
        for login, display_name, plain_password in DEMO_USERS:
            row = conn.execute("SELECT id FROM users WHERE login = ?", (login,)).fetchone()
            if row:
                user_ids[login] = int(row["id"])
            else:
                cur = conn.execute(
                    "INSERT INTO users (login, display_name, password_hash, created_at) VALUES (?, ?, ?, ?)",
                    (login, display_name, hash_password(plain_password), now),
                )
                user_ids[login] = int(cur.lastrowid)
                stats["users_created"] += 1

        room_ids: dict[tuple[str, str], int] = {}
        for owner_login, name, building, capacity, equipment in DEMO_ROOMS:
            owner_id = user_ids[owner_login]
            row = conn.execute(
                "SELECT id FROM rooms WHERE owner_id = ? AND name = ?",
                (owner_id, name),
            ).fetchone()
            if row:
                room_ids[(owner_login, name)] = int(row["id"])
            else:
                cur = conn.execute(
                    """
                    INSERT INTO rooms (owner_id, name, building, capacity, equipment, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    (owner_id, name, building, capacity, equipment, now, now),
                )
                room_ids[(owner_login, name)] = int(cur.lastrowid)
                stats["rooms_created"] += 1

        for owner_login, room_name, title, booked_by, start_time, end_time, attendees in DEMO_BOOKINGS:
            room_id = room_ids[(owner_login, room_name)]
            exists = conn.execute(
                """
                SELECT id FROM bookings
                WHERE room_id = ? AND start_time = ? AND end_time = ?
                """,
                (room_id, start_time, end_time),
            ).fetchone()
            if not exists:
                conn.execute(
                    """
                    INSERT INTO bookings (room_id, title, booked_by, start_time, end_time, attendees_count, created_at)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """,
                    (room_id, title, booked_by, start_time, end_time, attendees, now),
                )
                stats["bookings_created"] += 1

        conn.execute("COMMIT;")
        return stats
    except Exception:
        conn.execute("ROLLBACK;")
        raise
    finally:
        conn.close()


def main() -> None:
    parser = argparse.ArgumentParser(description="Идемпотентная загрузка демонстрационных данных")
    parser.add_argument("--database-url", default=None, help="Переопределить DATABASE_URL")
    args = parser.parse_args()
    result = seed_database(database_url=args.database_url)
    print(f"Сидирование завершено: {result}")


if __name__ == "__main__":
    main()
