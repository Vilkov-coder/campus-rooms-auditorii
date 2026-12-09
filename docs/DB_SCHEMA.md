# Схема базы данных проекта «Аудитории»

В проекте используются два чётко разделённых хранилища:
1. **Серверная реляционная БД SQLite** (`DATABASE_URL`, файл на постоянном диске) — источник истины для аккаунтов, сессий, аудиторий и бронирований. При каждом подключении выполняется `PRAGMA foreign_keys = ON;`.
2. **Локальный снимок на устройстве (Android Room)** — кэш только для чтения, привязанный к `(accountId, roomId)` с отметкой времени последнего успешного получения.

---

## 1. ER-диаграмма серверной базы данных (версия схемы v2)

```mermaid
erDiagram
    users ||--o{ sessions : "имеет сессии (ON DELETE CASCADE)"
    users ||--o{ rooms : "владеет аудиториями (ON DELETE CASCADE)"
    rooms ||--o{ bookings : "содержит брони (ON DELETE CASCADE)"

    users {
        INTEGER id PK "AUTOINCREMENT"
        TEXT login UK "NOT NULL, UNIQUE"
        TEXT display_name "NOT NULL"
        TEXT password_hash "NOT NULL (PBKDF2-HMAC-SHA256)"
        TEXT created_at "NOT NULL (ISO-8601 UTC)"
    }

    sessions {
        TEXT token_hash PK "HMAC-SHA256 от Bearer-токена"
        INTEGER user_id FK "NOT NULL -> users.id"
        TEXT created_at "NOT NULL"
        TEXT expires_at "NOT NULL"
        TEXT revoked_at "NULL пока активна"
    }

    rooms {
        INTEGER id PK "AUTOINCREMENT"
        INTEGER owner_id FK "NOT NULL -> users.id"
        TEXT name "NOT NULL (2..100 симв.)"
        TEXT building "NOT NULL (2..80 симв.)"
        INTEGER capacity "NOT NULL, CHECK(1..500)"
        TEXT equipment "NOT NULL DEFAULT ''"
        TEXT created_at "NOT NULL"
        TEXT updated_at "Добавлено в миграции v2"
    }

    bookings {
        INTEGER id PK "AUTOINCREMENT"
        INTEGER room_id FK "NOT NULL -> rooms.id ON DELETE CASCADE"
        TEXT title "NOT NULL (3..120 симв.)"
        TEXT booked_by "NOT NULL (2..80 симв.)"
        TEXT start_time "NOT NULL (YYYY-MM-DDTHH:MM)"
        TEXT end_time "NOT NULL, CHECK(end_time > start_time)"
        INTEGER attendees_count "NOT NULL, CHECK(>= 1)"
        TEXT created_at "NOT NULL"
    }
```

### ASCII-схема связей

```text
┌───────────────────┐         ┌──────────────────────┐
│      users        │ 1     N │       sessions       │
│───────────────────├────────▶│──────────────────────│
│ PK id             │ CASCADE │ PK token_hash        │
│ UK login          │         │ FK user_id           │
│    display_name   │         │    expires_at        │
│    password_hash  │         │    revoked_at        │
└─────────┬─────────┘         └──────────────────────┘
          │ 1
          │ CASCADE
          ▼ N
┌───────────────────┐         ┌──────────────────────┐
│      rooms        │ 1     N │       bookings       │
│───────────────────├────────▶│──────────────────────│
│ PK id             │ CASCADE │ PK id                │
│ FK owner_id       │         │ FK room_id           │
│    name           │         │    title             │
│    building       │         │    booked_by         │
│    capacity (1..500)        │    start_time        │
│    equipment      │         │    end_time (>start) │
│    created_at     │         │    attendees_count   │
│    updated_at (v2)│         │    created_at        │
└───────────────────┘         └──────────────────────┘
```

---

## 2. Таблица ограничений и правил удаления

| Таблица | Обязательные поля | Ограничения целостности и уникальности | Поведение при удалении |
|---|---|---|---|
| `users` | `id`, `login`, `display_name`, `password_hash`, `created_at` | `PRIMARY KEY (id)`, `UNIQUE (login)` | Удаление пользователя каскадно удаляет его `sessions` и `rooms` |
| `sessions` | `token_hash`, `user_id`, `created_at`, `expires_at` | `PRIMARY KEY (token_hash)`, `FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE` | При `POST /auth/logout` заполняется `revoked_at` |
| `rooms` | `id`, `owner_id`, `name`, `building`, `capacity`, `equipment`, `created_at`, `updated_at` | `CHECK (capacity >= 1 AND capacity <= 500)`, индекс `(owner_id, name, id)` для стабильной пагинации | `DELETE /rooms/{id}` каскадно удаляет все дочерние строки `bookings` |
| `bookings` | `id`, `room_id`, `title`, `booked_by`, `start_time`, `end_time`, `attendees_count`, `created_at` | `CHECK (attendees_count >= 1)`, `CHECK (end_time > start_time)`, `FOREIGN KEY (room_id) REFERENCES rooms(id) ON DELETE CASCADE`, индекс `(room_id, start_time, end_time)` | Удаляется автоматически при удалении родительской `rooms` |
| `schema_migrations` | `version`, `name`, `applied_at` | `PRIMARY KEY (version)` | Хранит журнал применённых SQL-миграций |

---

## 3. Локальный снимок на Android (Room)

Таблица `room_snapshots` в `CampusDatabase`:

| Поле | Тип | Описание |
|---|---|---|
| `accountId` | `INTEGER` (часть PK) | ID авторизованного пользователя — гарантирует, что чужой аккаунт не увидит снимок |
| `roomId` | `INTEGER` (часть PK) | ID аудитории |
| `payloadJson` | `TEXT` | JSON карточки `RoomDetailDto` вместе со списком её `bookings` |
| `syncedAtEpochMs` | `INTEGER` | Время последнего успешного ответа сервера (отображается в офлайн-баннере) |

---

## 4. Миграция схемы `v1 → v2`

- **`backend/migrations/001_initial_v1.sql`**: создаёт `schema_migrations`, `users`, `sessions`, `rooms` (**без** `updated_at`), `bookings`.
- **`backend/migrations/002_add_updated_at_v2.sql`**:
  1. Выполняет `ALTER TABLE rooms ADD COLUMN updated_at TEXT;`.
  2. Заполняет все уже существующие строки: `UPDATE rooms SET updated_at = created_at WHERE updated_at IS NULL;`.
  3. Создаёт составные индексы `idx_rooms_owner_name_id` и `idx_bookings_room_time`.
- Из чистой базы `python3 -m backend.migrate` последовательно применяет `001` и `002`, разворачивая актуальную схему `v2`.
- Автотест `test_migration_v1_to_v2_preserves_existing_rows_and_idempotent_seed` в `backend/tests/test_api.py` проверяет сохранность `id` и полей записи при переходе `v1 → v2`.
