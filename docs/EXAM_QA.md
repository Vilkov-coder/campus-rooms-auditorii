# Шпаргалка для показа проекта и ответов на вопросы на экзамене

## 1. Быстрый чек-лист демонстрации (10–15 минут)

1. **Показ Android-приложения (4 мин):**
   - Экран входа → раскрыть «Адрес сервера API» (показать настраиваемый `https://...` адрес).
   - Войти как `dispatcher_a` → поиск по «проектор» + фильтр «Главный корпус» → открыть «Ауд. 304» → нажать «Назад» (фильтры сохранились!).
   - Нажать «+ Новая аудитория» → заполнить поля → повернуть экран (черновик сохранился благодаря `SavedStateHandle`) → сохранить → нажать «Поделиться» (`Intent.ACTION_SEND`, только публичные поля без токена).
   - В карточке нажать «Забронировать слот» → создать валидную бронь → сразу появилась в списке.
2. **Пограничные сценарии (4 мин):**
   - Попробовать забронировать **уже занятый** или **тот же самый** слот → `409 Conflict` с читаемой причиной, поля формы не стёрлись → исправить время → успех (`201 Created`).
   - Включить **авиарежим** → открыть ранее просмотренную карточку → виден **офлайн-снимок Room** с временем синхронизации, кнопки «Изменить / Удалить / Забронировать» заблокированы, есть «Повторить запрос» и доступно «Поделиться».
   - Убить приложение без сети и запустить снова → приватный кэш **не показывается** до подтверждения `GET /auth/me`.
3. **Серверная БД, перезапуск и изоляция (3 мин):**
   - Перезапустить `uvicorn` с тем же `campus_rooms.db` → открыть `/docs` или сделать `GET /rooms` → созданная с телефона аудитория сохранилась на диске.
   - Нажать «Выйти» → старый токен даёт `401` (`revoked_at` заполнен в `sessions`).
   - Войти как `dispatcher_b` → видны только 3 аудитории гуманитарного/библиотечного корпусов; попытка открыть чужой ID возвращает `404`.
4. **Автотесты и миграция `v1 → v2` (2 мин):**
   - `pytest backend/tests/test_api.py -v` — 3 зелёных теста (правило 201/409/422, изоляция + logout + каскад, миграция `v1 → v2` + идемпотентный `seed`).
   - `./gradlew :app:testDebugUnitTest` — модульные тесты `CampusRepositoryUnitTest` и Compose UI-тест `CampusUiFlowTest`.

---

## 2. Частые вопросы преподавателя и точные ответы

### В1. Проследи путь одного действия от экрана до базы данных
**Пример: «Подтвердить бронь» (`RoomDetailScreen.kt` → SQLite → Room):**
1. **`RoomDetailScreen.kt`** — пользователь нажимает «Подтвердить бронь» → вызывается `viewModel.submitBooking()`.
2. **`CampusViewModel.kt`** — проверяет `!isOfflineSnapshot` и `!isSubmittingBooking`, блокирует кнопку (`isSubmittingBooking = true`), валидирует формат полей, вызывает `repository.createBooking(roomId, payload)` в `viewModelScope`.
3. **`DefaultCampusRepository.kt`** — запоминает `sessionGeneration` (защита от гонок при выходе/смене аккаунта) и вызывает `api.createBooking(roomId, dto)`.
4. **`DynamicBaseUrlInterceptor.kt` + OkHttp/Retrofit** — подставляет актуальный `https://...` (проверка TLS-сертификатов через системный CA не отключается!) и заголовок `Authorization: Bearer <token>`.
5. **`backend/main.py` (`create_booking`)**:
   - `get_current_session` хеширует токен (HMAC-SHA256 с `SESSION_SECRET`), проверяет в таблице `sessions`, что токен не отозван (`revoked_at IS NULL`) и не просрочен (`expires_at > now`) → иначе `401`.
   - Pydantic `BookingCreate` валидирует длины, даты и `end_time > start_time` → иначе `422` с путём `loc`.
   - Открывается транзакция `BEGIN IMMEDIATE;` в SQLite (`PRAGMA foreign_keys = ON`): проверяются `owner_id` (`404`), `attendees_count <= capacity` (`409`) и пересечение `start_time < new_end AND end_time > new_start` (`409`).
   - Выполняется `INSERT INTO bookings`, `UPDATE rooms SET updated_at = ?`, `COMMIT`, ответ `201 Created`.
6. **Клиент (`Room` + `StateFlow`)** — репозиторий сохраняет обновлённую карточку в `room_snapshots` под ключом `(accountId, roomId)` с `syncedAtEpochMs`, а `ViewModel` обновляет `_detailState` и каталог.

### В2. Что вернёт повтор точно такого же запроса бронирования?
**`409 Conflict`** («Аудитория уже занята в интервале ...»). Потому что первый запрос уже занял слот `[start_time, end_time)`, а повторное бронирование того же времени нарушает предметное правило отсутствия пересечений. Зафиксировано в `test_booking_domain_rule_accept_and_reject_409_and_422`.

### В3. Почему транзакция именно `BEGIN IMMEDIATE`, а не обычный `SELECT` + `INSERT`?
В SQLite `BEGIN IMMEDIATE` сразу захватывает блокировку на запись (`RESERVED lock`), поэтому два параллельных запроса на один и тот же слот не смогут оба пройти `SELECT` и вставить пересекающиеся брони (исключается race condition).

### В4. Как гарантируется изоляция двух аккаунтов на сервере и в телефоне?
- **На сервере:** владелец определяется только по проверенной сессии (`Authorization: Bearer`), все SQL-запросы фильтруются по `owner_id = user.id`; на чужой `id` отдаётся `404` (не раскрывая факт существования записи).
- **На телефоне:** таблица Room `room_snapshots` имеет составной первичный ключ `(accountId, roomId)`; при выходе или `401` токен и UI-состояние очищаются мгновенно; счётчик `sessionGeneration` отбрасывает запоздавшие ответы предыдущего аккаунта; при холодном запуске приватный снимок скрыт до подтверждения `GET /auth/me`.

### В5. Как реализована миграция `v1 → v2` и что происходит со старыми записями?
- `001_initial_v1.sql` создаёт таблицы без `rooms.updated_at`.
- `002_add_updated_at_v2.sql` выполняет `ALTER TABLE rooms ADD COLUMN updated_at TEXT;`, заполняет старые строки (`UPDATE rooms SET updated_at = created_at WHERE updated_at IS NULL;`) и добавляет индексы `idx_rooms_owner_name_id` и `idx_bookings_room_time`.
- Все старые ID и значения сохраняются, журнал версий ведётся в `schema_migrations`.

### В6. Что происходит с бронированиями при удалении аудитории?
При каждом подключении в `backend/db.py` выполняется `PRAGMA foreign_keys = ON;`, а у таблицы `bookings` задано `FOREIGN KEY (room_id) REFERENCES rooms(id) ON DELETE CASCADE`. При `DELETE /rooms/{id}` (`204 No Content`) дочерние бронирования удаляются каскадно на уровне БД.

### В7. Как настроена сетевая безопасность HTTPS на Android?
В `app/src/main/res/xml/network_security_config.xml` задано `<base-config cleartextTrafficPermitted="false">` с `<certificates src="system" />` (никакого отключения проверки сертификатов!). Обычный HTTP разрешён точечно только для `10.0.2.2`, `127.0.0.1` и `localhost`.

### В8. Где в коде быстро сделать типовую правку на защите?
- Изменить размер страницы пагинации (`limit`): `CampusViewModel.kt` (`PAGE_SIZE`) и `backend/main.py` (`GET /rooms`).
- Изменить лимит вместимости аудитории (`1..500`): `backend/schemas.py` (`capacity`), `001_initial_v1.sql` (`CHECK`) и `CampusViewModel.kt`.
- Изменить текст кнопки / уведомления: `app/src/main/java/com/example/ui/screens/*.kt`.
- Добавить поле в системное «Поделиться»: `CampusViewModel.kt` (`buildSharePayload`).
