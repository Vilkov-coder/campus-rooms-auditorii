-- Миграция v1 -> v2: добавление поля updated_at в rooms с заполнением существующих строк
-- и индексов для стабильной пагинации и проверки пересечения бронирований.

ALTER TABLE rooms ADD COLUMN updated_at TEXT;

UPDATE rooms
SET updated_at = created_at
WHERE updated_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_rooms_owner_name_id
    ON rooms (owner_id, name, id);

CREATE INDEX IF NOT EXISTS idx_bookings_room_time
    ON bookings (room_id, start_time, end_time);
