from __future__ import annotations

import sqlite3
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
from typing import Optional

from fastapi import Depends, FastAPI, Header, HTTPException, Query, Response, status

from backend.db import open_connection, utc_now_iso
from backend.migrate import run_migrations
from backend.schemas import (
    BookingCreate,
    BookingCreateResponse,
    BookingOut,
    LoginRequest,
    LoginResponse,
    LogoutResponse,
    RoomCreate,
    RoomDetailOut,
    RoomListResponse,
    RoomSummaryOut,
    RoomUpdate,
    UserOut,
)
from backend.security import (
    generate_access_token,
    get_session_ttl_hours,
    hash_token,
    verify_password,
)


@asynccontextmanager
async def lifespan(_: FastAPI):
    run_migrations()
    yield


app = FastAPI(
    title="Аудитории API",
    version="1.0.0",
    description=(
        "Серверное API курсового проекта «Бронирование аудиторий». "
        "Использует FastAPI, SQLite с внешними ключами и серверными сессиями Bearer."
    ),
    lifespan=lifespan,
)


def _extract_bearer_token(authorization: Optional[str]) -> str:
    if not authorization:
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Отсутствует заголовок авторизации",
        )
    parts = authorization.strip().split(" ", 1)
    if len(parts) != 2 or parts[0].lower() != "bearer" or not parts[1].strip():
        raise HTTPException(
            status_code=status.HTTP_401_UNAUTHORIZED,
            detail="Некорректный формат токена Authorization: Bearer <token>",
        )
    return parts[1].strip()


def _load_room_detail(conn: sqlite3.Connection, room_id: int, owner_id: int) -> RoomDetailOut:
    room_row = conn.execute(
        """
        SELECT id, owner_id, name, building, capacity, equipment, created_at, updated_at
        FROM rooms
        WHERE id = ? AND owner_id = ?
        """,
        (room_id, owner_id),
    ).fetchone()
    if room_row is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Аудитория не найдена или недоступна в текущем аккаунте",
        )

    booking_rows = conn.execute(
        """
        SELECT id, room_id, title, booked_by, start_time, end_time, attendees_count, created_at
        FROM bookings
        WHERE room_id = ?
        ORDER BY start_time ASC, id ASC
        """,
        (room_id,),
    ).fetchall()

    return RoomDetailOut(
        id=int(room_row["id"]),
        owner_id=int(room_row["owner_id"]),
        name=str(room_row["name"]),
        building=str(room_row["building"]),
        capacity=int(room_row["capacity"]),
        equipment=str(room_row["equipment"]),
        created_at=str(room_row["created_at"]),
        updated_at=str(room_row["updated_at"]),
        bookings=[
            BookingOut(
                id=int(b["id"]),
                room_id=int(b["room_id"]),
                title=str(b["title"]),
                booked_by=str(b["booked_by"]),
                start_time=str(b["start_time"]),
                end_time=str(b["end_time"]),
                attendees_count=int(b["attendees_count"]),
                created_at=str(b["created_at"]),
            )
            for b in booking_rows
        ],
    )


def get_current_session(
    authorization: Optional[str] = Header(default=None),
) -> tuple[UserOut, str]:
    token = _extract_bearer_token(authorization)
    token_digest = hash_token(token)
    now_iso = utc_now_iso()

    conn = open_connection()
    try:
        row = conn.execute(
            """
            SELECT u.id, u.login, u.display_name, s.expires_at, s.revoked_at
            FROM sessions s
            JOIN users u ON u.id = s.user_id
            WHERE s.token_hash = ?
            """,
            (token_digest,),
        ).fetchone()
        if row is None or row["revoked_at"] is not None or str(row["expires_at"]) <= now_iso:
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Сессия недействительна или завершена. Выполните вход повторно.",
            )
        return (
            UserOut(
                id=int(row["id"]),
                login=str(row["login"]),
                display_name=str(row["display_name"]),
            ),
            token_digest,
        )
    finally:
        conn.close()


@app.get("/health", tags=["service"])
def health() -> dict[str, str]:
    return {"status": "ok"}


@app.post("/auth/login", response_model=LoginResponse, tags=["auth"])
def login(payload: LoginRequest) -> LoginResponse:
    conn = open_connection()
    try:
        user_row = conn.execute(
            "SELECT id, login, display_name, password_hash FROM users WHERE login = ?",
            (payload.login.strip(),),
        ).fetchone()
        if user_row is None or not verify_password(payload.password, str(user_row["password_hash"])):
            raise HTTPException(
                status_code=status.HTTP_401_UNAUTHORIZED,
                detail="Неверный логин или пароль",
            )

        access_token = generate_access_token()
        token_digest = hash_token(access_token)
        now_dt = datetime.now(timezone.utc).replace(microsecond=0)
        expires_dt = now_dt + timedelta(hours=get_session_ttl_hours())
        now_iso = now_dt.isoformat().replace("+00:00", "Z")
        expires_iso = expires_dt.isoformat().replace("+00:00", "Z")

        conn.execute("BEGIN IMMEDIATE;")
        conn.execute(
            """
            INSERT INTO sessions (token_hash, user_id, created_at, expires_at, revoked_at)
            VALUES (?, ?, ?, ?, NULL)
            """,
            (token_digest, int(user_row["id"]), now_iso, expires_iso),
        )
        conn.execute("COMMIT;")

        return LoginResponse(
            access_token=access_token,
            token_type="bearer",
            expires_at=expires_iso,
            user=UserOut(
                id=int(user_row["id"]),
                login=str(user_row["login"]),
                display_name=str(user_row["display_name"]),
            ),
        )
    except HTTPException:
        raise
    except Exception:
        conn.execute("ROLLBACK;")
        raise
    finally:
        conn.close()


@app.get("/auth/me", response_model=UserOut, tags=["auth"])
def auth_me(session: tuple[UserOut, str] = Depends(get_current_session)) -> UserOut:
    user, _ = session
    return user


@app.post("/auth/logout", response_model=LogoutResponse, tags=["auth"])
def auth_logout(session: tuple[UserOut, str] = Depends(get_current_session)) -> LogoutResponse:
    _, token_digest = session
    conn = open_connection()
    try:
        conn.execute("BEGIN IMMEDIATE;")
        conn.execute(
            "UPDATE sessions SET revoked_at = ? WHERE token_hash = ?",
            (utc_now_iso(), token_digest),
        )
        conn.execute("COMMIT;")
        return LogoutResponse(detail="Сессия завершена")
    except Exception:
        conn.execute("ROLLBACK;")
        raise
    finally:
        conn.close()


@app.get("/rooms", response_model=RoomListResponse, tags=["rooms"])
def list_rooms(
    search: Optional[str] = Query(default=None, max_length=100),
    building: Optional[str] = Query(default=None, max_length=80),
    min_capacity: Optional[int] = Query(default=None, ge=1, le=500),
    limit: int = Query(default=10, ge=1, le=50),
    offset: int = Query(default=0, ge=0),
    session: tuple[UserOut, str] = Depends(get_current_session),
) -> RoomListResponse:
    user, _ = session
    where_clauses = ["r.owner_id = ?"]
    params: list[object] = [user.id]

    if search and search.strip():
        pattern = f"%{search.strip()}%"
        where_clauses.append("(r.name LIKE ? OR r.equipment LIKE ? OR r.building LIKE ?)")
        params.extend([pattern, pattern, pattern])

    if building and building.strip():
        where_clauses.append("r.building = ?")
        params.append(building.strip())

    if min_capacity is not None:
        where_clauses.append("r.capacity >= ?")
        params.append(min_capacity)

    where_sql = " AND ".join(where_clauses)

    conn = open_connection()
    try:
        total_row = conn.execute(
            f"SELECT COUNT(*) AS cnt FROM rooms r WHERE {where_sql}",
            params,
        ).fetchone()
        total = int(total_row["cnt"]) if total_row else 0

        # Фильтрация выполняется ДО разбивки на страницы; стабильная сортировка по (name, id)
        rows = conn.execute(
            f"""
            SELECT
                r.id,
                r.owner_id,
                r.name,
                r.building,
                r.capacity,
                r.equipment,
                r.created_at,
                r.updated_at,
                COUNT(b.id) AS bookings_count
            FROM rooms r
            LEFT JOIN bookings b ON b.room_id = r.id
            WHERE {where_sql}
            GROUP BY r.id
            ORDER BY r.name ASC, r.id ASC
            LIMIT ? OFFSET ?
            """,
            [*params, limit, offset],
        ).fetchall()

        items = [
            RoomSummaryOut(
                id=int(r["id"]),
                owner_id=int(r["owner_id"]),
                name=str(r["name"]),
                building=str(r["building"]),
                capacity=int(r["capacity"]),
                equipment=str(r["equipment"]),
                bookings_count=int(r["bookings_count"]),
                created_at=str(r["created_at"]),
                updated_at=str(r["updated_at"]),
            )
            for r in rows
        ]

        return RoomListResponse(
            items=items,
            total=total,
            limit=limit,
            offset=offset,
            has_more=(offset + len(items)) < total,
        )
    finally:
        conn.close()


@app.get("/rooms/{room_id}", response_model=RoomDetailOut, tags=["rooms"])
def get_room(
    room_id: int,
    session: tuple[UserOut, str] = Depends(get_current_session),
) -> RoomDetailOut:
    user, _ = session
    conn = open_connection()
    try:
        return _load_room_detail(conn, room_id, user.id)
    finally:
        conn.close()


@app.post(
    "/rooms",
    response_model=RoomDetailOut,
    status_code=status.HTTP_201_CREATED,
    tags=["rooms"],
)
def create_room(
    payload: RoomCreate,
    session: tuple[UserOut, str] = Depends(get_current_session),
) -> RoomDetailOut:
    user, _ = session
    now_iso = utc_now_iso()
    conn = open_connection()
    try:
        conn.execute("BEGIN IMMEDIATE;")
        cur = conn.execute(
            """
            INSERT INTO rooms (owner_id, name, building, capacity, equipment, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """,
            (user.id, payload.name, payload.building, payload.capacity, payload.equipment, now_iso, now_iso),
        )
        new_id = int(cur.lastrowid)
        conn.execute("COMMIT;")
        return _load_room_detail(conn, new_id, user.id)
    except Exception:
        conn.execute("ROLLBACK;")
        raise
    finally:
        conn.close()


@app.patch("/rooms/{room_id}", response_model=RoomDetailOut, tags=["rooms"])
def update_room(
    room_id: int,
    payload: RoomUpdate,
    session: tuple[UserOut, str] = Depends(get_current_session),
) -> RoomDetailOut:
    user, _ = session
    updates = payload.model_dump(exclude_unset=True)
    conn = open_connection()
    try:
        conn.execute("BEGIN IMMEDIATE;")
        existing = conn.execute(
            """
            SELECT id, owner_id, name, building, capacity, equipment
            FROM rooms
            WHERE id = ? AND owner_id = ?
            """,
            (room_id, user.id),
        ).fetchone()
        if existing is None:
            conn.execute("ROLLBACK;")
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Аудитория не найдена или недоступна в текущем аккаунте",
            )

        new_capacity = int(updates.get("capacity", existing["capacity"]))
        max_attendees_row = conn.execute(
            "SELECT COALESCE(MAX(attendees_count), 0) AS max_att FROM bookings WHERE room_id = ?",
            (room_id,),
        ).fetchone()
        max_att = int(max_attendees_row["max_att"]) if max_attendees_row else 0
        if new_capacity < max_att:
            conn.execute("ROLLBACK;")
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail=(
                    f"Нельзя уменьшить вместимость до {new_capacity}: "
                    f"в существующем бронировании указано {max_att} участников"
                ),
            )

        new_name = str(updates.get("name", existing["name"]))
        new_building = str(updates.get("building", existing["building"]))
        new_equipment = str(updates.get("equipment", existing["equipment"]))
        now_iso = utc_now_iso()

        conn.execute(
            """
            UPDATE rooms
            SET name = ?, building = ?, capacity = ?, equipment = ?, updated_at = ?
            WHERE id = ? AND owner_id = ?
            """,
            (new_name, new_building, new_capacity, new_equipment, now_iso, room_id, user.id),
        )
        conn.execute("COMMIT;")
        return _load_room_detail(conn, room_id, user.id)
    except HTTPException:
        raise
    except Exception:
        conn.execute("ROLLBACK;")
        raise
    finally:
        conn.close()


@app.delete("/rooms/{room_id}", status_code=status.HTTP_204_NO_CONTENT, tags=["rooms"])
def delete_room(
    room_id: int,
    session: tuple[UserOut, str] = Depends(get_current_session),
) -> Response:
    user, _ = session
    conn = open_connection()
    try:
        conn.execute("BEGIN IMMEDIATE;")
        cur = conn.execute(
            "DELETE FROM rooms WHERE id = ? AND owner_id = ?",
            (room_id, user.id),
        )
        if cur.rowcount == 0:
            conn.execute("ROLLBACK;")
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Аудитория не найдена или недоступна в текущем аккаунте",
            )
        conn.execute("COMMIT;")
        return Response(status_code=status.HTTP_204_NO_CONTENT)
    except HTTPException:
        raise
    except Exception:
        conn.execute("ROLLBACK;")
        raise
    finally:
        conn.close()


@app.post(
    "/rooms/{room_id}/bookings",
    response_model=BookingCreateResponse,
    status_code=status.HTTP_201_CREATED,
    tags=["bookings"],
)
def create_booking(
    room_id: int,
    payload: BookingCreate,
    session: tuple[UserOut, str] = Depends(get_current_session),
) -> BookingCreateResponse:
    user, _ = session
    now_iso = utc_now_iso()
    conn = open_connection()
    try:
        # Атомарная транзакция BEGIN IMMEDIATE исключает гонку при одновременном бронировании
        conn.execute("BEGIN IMMEDIATE;")
        room_row = conn.execute(
            "SELECT id, capacity FROM rooms WHERE id = ? AND owner_id = ?",
            (room_id, user.id),
        ).fetchone()
        if room_row is None:
            conn.execute("ROLLBACK;")
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Аудитория не найдена или недоступна в текущем аккаунте",
            )

        room_capacity = int(room_row["capacity"])
        if payload.attendees_count > room_capacity:
            conn.execute("ROLLBACK;")
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail=(
                    f"Количество участников ({payload.attendees_count}) "
                    f"превышает вместимость аудитории ({room_capacity} мест)"
                ),
            )

        # Предметное правило: запрет пересечения временных слотов одной аудитории
        conflict = conn.execute(
            """
            SELECT title, start_time, end_time
            FROM bookings
            WHERE room_id = ? AND start_time < ? AND end_time > ?
            ORDER BY start_time ASC
            LIMIT 1
            """,
            (room_id, payload.end_time, payload.start_time),
        ).fetchone()
        if conflict is not None:
            conn.execute("ROLLBACK;")
            raise HTTPException(
                status_code=status.HTTP_409_CONFLICT,
                detail=(
                    f"Аудитория уже занята в интервале "
                    f"{conflict['start_time']} — {conflict['end_time']} ({conflict['title']})"
                ),
            )

        cur = conn.execute(
            """
            INSERT INTO bookings (room_id, title, booked_by, start_time, end_time, attendees_count, created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """,
            (
                room_id,
                payload.title,
                payload.booked_by,
                payload.start_time,
                payload.end_time,
                payload.attendees_count,
                now_iso,
            ),
        )
        booking_id = int(cur.lastrowid)
        conn.execute("UPDATE rooms SET updated_at = ? WHERE id = ?", (now_iso, room_id))
        conn.execute("COMMIT;")

        room_detail = _load_room_detail(conn, room_id, user.id)
        created_booking = next(b for b in room_detail.bookings if b.id == booking_id)
        return BookingCreateResponse(booking=created_booking, room=room_detail)
    except HTTPException:
        raise
    except Exception:
        conn.execute("ROLLBACK;")
        raise
    finally:
        conn.close()


@app.delete(
    "/rooms/{room_id}/bookings/{booking_id}",
    response_model=RoomDetailOut,
    status_code=status.HTTP_200_OK,
    tags=["bookings"],
)
def delete_booking(
    room_id: int,
    booking_id: int,
    session: tuple[UserOut, str] = Depends(get_current_session),
) -> RoomDetailOut:
    user, _ = session
    now_iso = utc_now_iso()
    conn = open_connection()
    try:
        conn.execute("BEGIN IMMEDIATE;")
        room_row = conn.execute(
            "SELECT id FROM rooms WHERE id = ? AND owner_id = ?",
            (room_id, user.id),
        ).fetchone()
        if room_row is None:
            conn.execute("ROLLBACK;")
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Аудитория не найдена или недоступна в текущем аккаунте",
            )

        cur = conn.execute(
            "DELETE FROM bookings WHERE id = ? AND room_id = ?",
            (booking_id, room_id),
        )
        if cur.rowcount == 0:
            conn.execute("ROLLBACK;")
            raise HTTPException(
                status_code=status.HTTP_404_NOT_FOUND,
                detail="Бронирование не найдено",
            )

        conn.execute("UPDATE rooms SET updated_at = ? WHERE id = ?", (now_iso, room_id))
        conn.execute("COMMIT;")
        return _load_room_detail(conn, room_id, user.id)
    except HTTPException:
        raise
    except Exception:
        conn.execute("ROLLBACK;")
        raise
    finally:
        conn.close()
