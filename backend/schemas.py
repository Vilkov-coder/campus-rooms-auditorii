from __future__ import annotations

from datetime import datetime
from typing import Optional

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator


def _parse_slot_datetime(value: str) -> datetime:
    cleaned = value.strip()
    try:
        return datetime.strptime(cleaned, "%Y-%m-%dT%H:%M")
    except ValueError as exc:
        raise ValueError("Используйте формат ГГГГ-ММ-ДДTЧЧ:ММ, например 2026-12-15T10:00") from exc


# --- Аутентификация ---


class LoginRequest(BaseModel):
    model_config = ConfigDict(extra="forbid")

    login: str = Field(..., min_length=3, max_length=64)
    password: str = Field(..., min_length=4, max_length=128)


class UserOut(BaseModel):
    id: int
    login: str
    display_name: str


class LoginResponse(BaseModel):
    access_token: str
    token_type: str = "bearer"
    expires_at: str
    user: UserOut


class LogoutResponse(BaseModel):
    detail: str


# --- Основная сущность: Аудитория (Room) ---


class RoomCreate(BaseModel):
    model_config = ConfigDict(extra="forbid")

    name: str = Field(..., min_length=2, max_length=100)
    building: str = Field(..., min_length=2, max_length=80)
    capacity: int = Field(..., ge=1, le=500)
    equipment: str = Field(default="", max_length=240)

    @field_validator("name", "building", "equipment")
    @classmethod
    def strip_text(cls, v: str) -> str:
        return v.strip()

    @field_validator("name", "building")
    @classmethod
    def non_empty_after_strip(cls, v: str) -> str:
        if len(v) < 2:
            raise ValueError("Минимум 2 символа")
        return v


class RoomUpdate(BaseModel):
    model_config = ConfigDict(extra="forbid")

    name: Optional[str] = Field(default=None, min_length=2, max_length=100)
    building: Optional[str] = Field(default=None, min_length=2, max_length=80)
    capacity: Optional[int] = Field(default=None, ge=1, le=500)
    equipment: Optional[str] = Field(default=None, max_length=240)

    @field_validator("name", "building", "equipment")
    @classmethod
    def strip_optional_text(cls, v: Optional[str]) -> Optional[str]:
        return v.strip() if v is not None else None

    @field_validator("name", "building")
    @classmethod
    def non_empty_optional(cls, v: Optional[str]) -> Optional[str]:
        if v is not None and len(v) < 2:
            raise ValueError("Минимум 2 символа")
        return v


# --- Связанная сущность: Бронирование (Booking) ---


class BookingCreate(BaseModel):
    model_config = ConfigDict(extra="forbid")

    title: str = Field(..., min_length=3, max_length=120)
    booked_by: str = Field(..., min_length=2, max_length=80)
    start_time: str = Field(..., description="Начало слота в формате YYYY-MM-DDTHH:MM")
    end_time: str = Field(..., description="Окончание слота в формате YYYY-MM-DDTHH:MM")
    attendees_count: int = Field(..., ge=1, le=500)

    @field_validator("title", "booked_by", "start_time", "end_time")
    @classmethod
    def strip_fields(cls, v: str) -> str:
        return v.strip()

    @field_validator("title")
    @classmethod
    def title_min_len(cls, v: str) -> str:
        if len(v) < 3:
            raise ValueError("Название занятия должно содержать минимум 3 символа")
        return v

    @field_validator("booked_by")
    @classmethod
    def booked_by_min_len(cls, v: str) -> str:
        if len(v) < 2:
            raise ValueError("Укажите фамилию или имя ответственного")
        return v

    @field_validator("start_time", "end_time")
    @classmethod
    def validate_datetime_format(cls, v: str) -> str:
        parsed = _parse_slot_datetime(v)
        return parsed.strftime("%Y-%m-%dT%H:%M")

    @model_validator(mode="after")
    def validate_interval(self) -> "BookingCreate":
        start_dt = _parse_slot_datetime(self.start_time)
        end_dt = _parse_slot_datetime(self.end_time)
        if end_dt <= start_dt:
            raise ValueError("Время окончания должно быть позже времени начала")
        return self


class BookingOut(BaseModel):
    id: int
    room_id: int
    title: str
    booked_by: str
    start_time: str
    end_time: str
    attendees_count: int
    created_at: str


class RoomSummaryOut(BaseModel):
    id: int
    owner_id: int
    name: str
    building: str
    capacity: int
    equipment: str
    bookings_count: int
    created_at: str
    updated_at: str


class RoomListResponse(BaseModel):
    items: list[RoomSummaryOut]
    total: int
    limit: int
    offset: int
    has_more: bool


class RoomDetailOut(BaseModel):
    id: int
    owner_id: int
    name: str
    building: str
    capacity: int
    equipment: str
    created_at: str
    updated_at: str
    bookings: list[BookingOut]


class BookingCreateResponse(BaseModel):
    booking: BookingOut
    room: RoomDetailOut
