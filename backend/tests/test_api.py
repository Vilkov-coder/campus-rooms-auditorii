from __future__ import annotations

import os
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from backend.db import open_connection
from backend.main import app
from backend.migrate import get_current_version, run_migrations
from backend.security import hash_password
from backend.seed import seed_database


@pytest.fixture()
def api_client(tmp_path: Path, monkeypatch: pytest.MonkeyPatch):
    db_file = tmp_path / "test_campus.db"
    db_url = f"sqlite:///{db_file}"
    monkeypatch.setenv("DATABASE_URL", db_url)
    monkeypatch.setenv("SESSION_SECRET", "pytest-session-secret")
    seed_database(database_url=db_url)
    with TestClient(app) as client:
        yield client, db_url


def _login(client: TestClient, login: str, password: str) -> str:
    resp = client.post("/auth/login", json={"login": login, "password": password})
    assert resp.status_code == 200, resp.text
    return resp.json()["access_token"]


def test_booking_domain_rule_accept_and_reject_409_and_422(api_client):
    client, _ = api_client
    token_a = _login(client, "dispatcher_a", "Campus2026A!")
    headers = {"Authorization": f"Bearer {token_a}"}

    rooms_resp = client.get("/rooms", headers=headers)
    assert rooms_resp.status_code == 200
    rooms = rooms_resp.json()["items"]
    small_room = next(r for r in rooms if "108" in r["name"])
    room_id = small_room["id"]

    # 1. Принятие валидного бронирования (201)
    valid_payload = {
        "title": "Консультация перед защитой",
        "booked_by": "доц. Иванов И.И.",
        "start_time": "2026-12-20T10:00",
        "end_time": "2026-12-20T11:30",
        "attendees_count": 15,
    }
    ok_resp = client.post(f"/rooms/{room_id}/bookings", json=valid_payload, headers=headers)
    assert ok_resp.status_code == 201, ok_resp.text
    assert any(b["title"] == "Консультация перед защитой" for b in ok_resp.json()["room"]["bookings"])

    # 2. Повтор того же запроса или пересечение интервала -> 409 Conflict с читаемой причиной
    repeat_resp = client.post(f"/rooms/{room_id}/bookings", json=valid_payload, headers=headers)
    assert repeat_resp.status_code == 409
    assert "уже занята" in repeat_resp.json()["detail"].lower()

    overlap_payload = {
        **valid_payload,
        "title": "Пересекающийся семинар",
        "start_time": "2026-12-20T11:00",
        "end_time": "2026-12-20T12:30",
    }
    overlap_resp = client.post(f"/rooms/{room_id}/bookings", json=overlap_payload, headers=headers)
    assert overlap_resp.status_code == 409

    # 3. Превышение вместимости аудитории (20 мест) -> 409 Conflict
    over_cap_payload = {
        **valid_payload,
        "start_time": "2026-12-20T15:00",
        "end_time": "2026-12-20T16:30",
        "attendees_count": 45,
    }
    cap_resp = client.post(f"/rooms/{room_id}/bookings", json=over_cap_payload, headers=headers)
    assert cap_resp.status_code == 409
    assert "вместимость" in cap_resp.json()["detail"].lower()

    # 4. Некорректные поля (окончание раньше начала) -> 422 с путём к полю
    invalid_payload = {
        **valid_payload,
        "start_time": "2026-12-20T16:00",
        "end_time": "2026-12-20T15:00",
    }
    bad_resp = client.post(f"/rooms/{room_id}/bookings", json=invalid_payload, headers=headers)
    assert bad_resp.status_code == 422


def test_account_isolation_and_logout_revocation_and_cascade_delete(api_client):
    client, db_url = api_client
    token_a = _login(client, "dispatcher_a", "Campus2026A!")
    token_b = _login(client, "dispatcher_b", "Campus2026B!")
    headers_a = {"Authorization": f"Bearer {token_a}"}
    headers_b = {"Authorization": f"Bearer {token_b}"}

    # dispatcher_a создаёт новую аудиторию (201) и бронирует в ней слот
    create_resp = client.post(
        "/rooms",
        json={
            "name": "Ауд. 505 — Новая проектная",
            "building": "Главный корпус",
            "capacity": 30,
            "equipment": "Проектор",
        },
        headers=headers_a,
    )
    assert create_resp.status_code == 201
    created_room_id = create_resp.json()["id"]

    book_resp = client.post(
        f"/rooms/{created_room_id}/bookings",
        json={
            "title": "Проверочное занятие",
            "booked_by": "преп. Петров",
            "start_time": "2026-12-22T09:00",
            "end_time": "2026-12-22T10:30",
            "attendees_count": 10,
        },
        headers=headers_a,
    )
    assert book_resp.status_code == 201

    # Изоляция: dispatcher_b НЕ видит чужую аудиторию и получает 404 на все операции
    list_b = client.get("/rooms", headers=headers_b)
    assert list_b.status_code == 200
    assert all(item["id"] != created_room_id for item in list_b.json()["items"])

    assert client.get(f"/rooms/{created_room_id}", headers=headers_b).status_code == 404
    assert client.patch(f"/rooms/{created_room_id}", json={"capacity": 25}, headers=headers_b).status_code == 404
    assert client.delete(f"/rooms/{created_room_id}", headers=headers_b).status_code == 404
    assert (
        client.post(
            f"/rooms/{created_room_id}/bookings",
            json={
                "title": "Чужое бронирование",
                "booked_by": "чужой",
                "start_time": "2026-12-22T12:00",
                "end_time": "2026-12-22T13:00",
                "attendees_count": 5,
            },
            headers=headers_b,
        ).status_code
        == 404
    )

    # Частичный PATCH сохраняет пропущенные поля
    patch_resp = client.patch(
        f"/rooms/{created_room_id}",
        json={"capacity": 35},
        headers=headers_a,
    )
    assert patch_resp.status_code == 200
    assert patch_resp.json()["capacity"] == 35
    assert patch_resp.json()["name"] == "Ауд. 505 — Новая проектная"

    # Каскадное удаление (204) удаляет дочерние строки bookings через ON DELETE CASCADE
    del_resp = client.delete(f"/rooms/{created_room_id}", headers=headers_a)
    assert del_resp.status_code == 204
    assert del_resp.text == ""
    conn = open_connection(db_url)
    try:
        remaining = conn.execute(
            "SELECT COUNT(*) AS cnt FROM bookings WHERE room_id = ?", (created_room_id,)
        ).fetchone()["cnt"]
        assert remaining == 0
    finally:
        conn.close()

    # Выход отзывает токен: повторный запрос тем же токеном возвращает 401
    logout_resp = client.post("/auth/logout", headers=headers_a)
    assert logout_resp.status_code == 200
    assert client.get("/auth/me", headers=headers_a).status_code == 401
    assert client.get("/rooms", headers=headers_a).status_code == 401


def test_migration_v1_to_v2_preserves_existing_rows_and_idempotent_seed(tmp_path: Path):
    db_file = tmp_path / "migration_test.db"
    db_url = f"sqlite:///{db_file}"

    # 1. Разворачиваем схему v1 (без столбца rooms.updated_at)
    applied_v1 = run_migrations(database_url=db_url, to_version=1)
    assert applied_v1 == [1]
    assert get_current_version(database_url=db_url) == 1

    # 2. Создаём запись на схеме v1 и запоминаем ID и значения
    conn = open_connection(db_url)
    try:
        cols_v1 = {row["name"] for row in conn.execute("PRAGMA table_info(rooms)").fetchall()}
        assert "updated_at" not in cols_v1

        cur_u = conn.execute(
            "INSERT INTO users (login, display_name, password_hash, created_at) VALUES (?, ?, ?, ?)",
            ("legacy_user", "Архивный диспетчер", hash_password("Legacy2026!"), "2026-11-01T08:00:00Z"),
        )
        user_id = int(cur_u.lastrowid)
        cur_r = conn.execute(
            """
            INSERT INTO rooms (owner_id, name, building, capacity, equipment, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """,
            (user_id, "Ауд. 101 — Старая запись", "Главный корпус", 40, "Меловая доска", "2026-11-01T08:15:00Z"),
        )
        saved_room_id = int(cur_r.lastrowid)
    finally:
        conn.close()

    # 3. Применяем миграцию v1 -> v2
    applied_v2 = run_migrations(database_url=db_url)
    assert applied_v2 == [2]
    assert get_current_version(database_url=db_url) == 2

    # 4. Проверяем сохранность старой записи, заполнение updated_at и возможность создания новой записи
    conn = open_connection(db_url)
    try:
        old_row = conn.execute("SELECT * FROM rooms WHERE id = ?", (saved_room_id,)).fetchone()
        assert old_row is not None
        assert old_row["id"] == saved_room_id
        assert old_row["name"] == "Ауд. 101 — Старая запись"
        assert old_row["capacity"] == 40
        assert old_row["updated_at"] == "2026-11-01T08:15:00Z"

        conn.execute(
            """
            INSERT INTO rooms (owner_id, name, building, capacity, equipment, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """,
            (
                user_id,
                "Ауд. 102 — После миграции",
                "Корпус Б",
                50,
                "Проектор",
                "2026-12-08T10:00:00Z",
                "2026-12-08T10:00:00Z",
            ),
        )
    finally:
        conn.close()

    # 5. Повторный запуск сидов не удваивает начальные записи
    first_seed = seed_database(database_url=db_url)
    second_seed = seed_database(database_url=db_url)
    assert first_seed["users_created"] == 2
    assert first_seed["rooms_created"] == 18
    assert first_seed["bookings_created"] == 16
    assert second_seed == {"users_created": 0, "rooms_created": 0, "bookings_created": 0}


def test_min_capacity_filter_before_pagination_and_cancel_booking(api_client):
    client, _ = api_client
    token_a = _login(client, "dispatcher_a", "Campus2026A!")
    token_b = _login(client, "dispatcher_b", "Campus2026B!")
    headers_a = {"Authorization": f"Bearer {token_a}"}
    headers_b = {"Authorization": f"Bearer {token_b}"}

    # 1. Пагинация на 12 аудиториях dispatcher_a (limit=10 -> has_more=True)
    page1 = client.get("/rooms", params={"limit": 10, "offset": 0}, headers=headers_a).json()
    assert page1["total"] == 12
    assert len(page1["items"]) == 10
    assert page1["has_more"] is True

    # 2. Фильтр min_capacity применяется ДО пагинации
    large = client.get("/rooms", params={"min_capacity": 80, "limit": 10, "offset": 0}, headers=headers_a).json()
    assert large["total"] >= 3
    assert all(r["capacity"] >= 80 for r in large["items"])

    # 3. Создание и отмена отдельного бронирования + защита чужого аккаунта (404)
    target_room_id = large["items"][0]["id"]
    created = client.post(
        f"/rooms/{target_room_id}/bookings",
        json={
            "title": "Временная репетиция",
            "booked_by": "ст. преп. Новиков",
            "start_time": "2026-12-28T10:10",
            "end_time": "2026-12-28T11:40",
            "attendees_count": 30,
        },
        headers=headers_a,
    )
    assert created.status_code == 201
    booking_id = created.json()["booking"]["id"]

    # Чужой аккаунт не может отменить бронь -> 404
    assert client.delete(f"/rooms/{target_room_id}/bookings/{booking_id}", headers=headers_b).status_code == 404

    # Владелец успешно отменяет бронь -> 200 с обновлённой карточкой без этой брони
    cancelled = client.delete(f"/rooms/{target_room_id}/bookings/{booking_id}", headers=headers_a)
    assert cancelled.status_code == 200
    assert all(b["id"] != booking_id for b in cancelled.json()["bookings"])
