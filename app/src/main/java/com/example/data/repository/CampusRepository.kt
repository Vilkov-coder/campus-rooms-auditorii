package com.example.data.repository

import com.example.data.local.RoomSnapshotDao
import com.example.data.local.RoomSnapshotEntity
import com.example.data.local.SessionStorage
import com.example.data.local.StoredSession
import com.example.data.local.normalizeBaseUrl
import com.example.data.model.ApiFailure
import com.example.data.model.AppResult
import com.example.data.model.BookingCreateDto
import com.example.data.model.BookingFormPayload
import com.example.data.model.LoginRequestDto
import com.example.data.model.RoomCreateDto
import com.example.data.model.RoomDetail
import com.example.data.model.RoomDetailDto
import com.example.data.model.RoomDetailResult
import com.example.data.model.RoomFormPayload
import com.example.data.model.RoomPage
import com.example.data.model.RoomUpdateDto
import com.example.data.model.UserProfile
import com.example.data.model.toDomain
import com.example.data.remote.ApiErrorParser
import com.example.data.remote.CampusApiService
import com.squareup.moshi.Moshi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

sealed interface AuthSessionState {
    data object Checking : AuthSessionState
    data object Unauthenticated : AuthSessionState
    data class Authenticated(val user: UserProfile) : AuthSessionState
}

interface CampusRepository {
    val authState: StateFlow<AuthSessionState>
    val baseUrl: StateFlow<String>

    suspend fun initializeSession()
    suspend fun updateBaseUrl(rawUrl: String): String
    suspend fun login(login: String, password: String): AppResult<UserProfile>
    suspend fun logout()
    suspend fun loadRooms(
        search: String,
        building: String?,
        minCapacity: Int? = null,
        limit: Int = 10,
        offset: Int = 0
    ): AppResult<RoomPage>

    suspend fun loadRoomDetail(roomId: Int): RoomDetailResult
    suspend fun createRoom(payload: RoomFormPayload): AppResult<RoomDetail>
    suspend fun updateRoom(roomId: Int, payload: RoomFormPayload): AppResult<RoomDetail>
    suspend fun deleteRoom(roomId: Int): AppResult<Unit>
    suspend fun createBooking(roomId: Int, payload: BookingFormPayload): AppResult<RoomDetail>
    suspend fun deleteBooking(roomId: Int, bookingId: Int): AppResult<RoomDetail>
}

class DefaultCampusRepository(
    private val api: CampusApiService,
    private val snapshotDao: RoomSnapshotDao,
    private val sessionStorage: SessionStorage,
    moshi: Moshi,
    private val clock: () -> Long = { System.currentTimeMillis() }
) : CampusRepository {

    private val roomDetailAdapter = moshi.adapter(RoomDetailDto::class.java)

    private val _authState = MutableStateFlow<AuthSessionState>(AuthSessionState.Checking)
    override val authState: StateFlow<AuthSessionState> = _authState.asStateFlow()

    private val _baseUrl = MutableStateFlow(StoredSession.DEFAULT_BASE_URL)
    override val baseUrl: StateFlow<String> = _baseUrl.asStateFlow()

    @Volatile
    private var currentToken: String? = null

    @Volatile
    private var confirmedUser: UserProfile? = null

    private val sessionGeneration = AtomicLong(0L)

    fun currentBaseUrl(): String = _baseUrl.value
    fun currentAccessToken(): String? = currentToken

    override suspend fun initializeSession() {
        val stored = sessionStorage.readSession()
        _baseUrl.value = normalizeBaseUrl(stored.baseUrl)
        currentToken = stored.accessToken

        if (stored.accessToken.isNullOrBlank()) {
            confirmedUser = null
            _authState.value = AuthSessionState.Unauthenticated
            return
        }

        val gen = sessionGeneration.incrementAndGet()
        _authState.value = AuthSessionState.Checking
        try {
            val response = api.me()
            if (gen != sessionGeneration.get()) return
            if (response.isSuccessful) {
                val user = response.body()?.toDomain()
                if (user != null) {
                    confirmedUser = user
                    sessionStorage.saveAuth(stored.accessToken, user)
                    _authState.value = AuthSessionState.Authenticated(user)
                    return
                }
            }
            // При холодном запуске без подтверждения сессии приватные данные и снимки не показываем
            if (response.code() == 401) {
                invalidateSessionLocally()
            } else {
                confirmedUser = null
                _authState.value = AuthSessionState.Unauthenticated
            }
        } catch (_: Throwable) {
            if (gen != sessionGeneration.get()) return
            // Холодный запуск без сети: сессия не подтверждена -> перевод на вход без показа приватного снимка
            confirmedUser = null
            _authState.value = AuthSessionState.Unauthenticated
        }
    }

    override suspend fun updateBaseUrl(rawUrl: String): String {
        val normalized = normalizeBaseUrl(rawUrl)
        _baseUrl.value = normalized
        sessionStorage.saveBaseUrl(normalized)
        return normalized
    }

    override suspend fun login(login: String, password: String): AppResult<UserProfile> {
        val gen = sessionGeneration.incrementAndGet()
        return try {
            val response = api.login(LoginRequestDto(login = login.trim(), password = password))
            if (gen != sessionGeneration.get()) {
                return AppResult.Error(ApiFailure.Unauthorized("Запрос отменён из-за смены сессии."))
            }
            if (response.isSuccessful) {
                val body = response.body()
                    ?: return AppResult.Error(ApiFailure.Unexpected(response.code(), "Пустой ответ сервера."))
                val user = body.user.toDomain()
                currentToken = body.accessToken
                confirmedUser = user
                sessionStorage.saveAuth(body.accessToken, user)
                _authState.value = AuthSessionState.Authenticated(user)
                AppResult.Success(user)
            } else {
                AppResult.Error(ApiErrorParser.fromHttpResponse(response))
            }
        } catch (t: Throwable) {
            AppResult.Error(ApiErrorParser.fromThrowable(t))
        }
    }

    override suspend fun logout() {
        val tokenToRevoke = currentToken
        invalidateSessionLocally()
        if (!tokenToRevoke.isNullOrBlank()) {
            // Завершаем сессию на сервере, передавая токен явно; локально приватные данные уже скрыты мгновенно
            runCatching { api.logout("Bearer $tokenToRevoke") }
        }
    }

    override suspend fun loadRooms(
        search: String,
        building: String?,
        minCapacity: Int?,
        limit: Int,
        offset: Int
    ): AppResult<RoomPage> {
        val gen = sessionGeneration.get()
        return try {
            val response = api.listRooms(
                search = search.trim().ifBlank { null },
                building = building?.trim()?.ifBlank { null },
                minCapacity = minCapacity,
                limit = limit,
                offset = offset
            )
            if (gen != sessionGeneration.get()) {
                return AppResult.Error(ApiFailure.Unauthorized())
            }
            if (response.isSuccessful) {
                val body = response.body()
                    ?: return AppResult.Error(ApiFailure.Unexpected(response.code(), "Пустой ответ каталога."))
                AppResult.Success(body.toDomain())
            } else {
                handleErrorResponse(response)
            }
        } catch (t: Throwable) {
            AppResult.Error(ApiErrorParser.fromThrowable(t))
        }
    }

    override suspend fun loadRoomDetail(roomId: Int): RoomDetailResult {
        val activeUser = confirmedUser ?: return RoomDetailResult.Error(ApiFailure.Unauthorized())
        val gen = sessionGeneration.get()

        return try {
            val response = api.getRoom(roomId)
            if (gen != sessionGeneration.get()) {
                return RoomDetailResult.Error(ApiFailure.Unauthorized())
            }
            if (response.isSuccessful) {
                val dto = response.body()
                    ?: return RoomDetailResult.Error(ApiFailure.Unexpected(response.code(), "Пустой ответ карточки."))
                val syncedAt = clock()
                saveSnapshot(accountId = activeUser.id, dto = dto, syncedAt = syncedAt)
                RoomDetailResult.Fresh(room = dto.toDomain(), syncedAtEpochMs = syncedAt)
            } else {
                val failure = ApiErrorParser.fromHttpResponse(response)
                if (failure is ApiFailure.Unauthorized) {
                    invalidateSessionLocally()
                }
                RoomDetailResult.Error(failure)
            }
        } catch (io: IOException) {
            if (gen != sessionGeneration.get()) {
                return RoomDetailResult.Error(ApiFailure.Unauthorized())
            }
            val networkFailure = ApiErrorParser.fromThrowable(io)
            val snapshot = snapshotDao.getSnapshot(accountId = activeUser.id, roomId = roomId)
            val cachedDto = snapshot?.let { runCatching { roomDetailAdapter.fromJson(it.payloadJson) }.getOrNull() }
            if (snapshot != null && cachedDto != null && cachedDto.ownerId == activeUser.id) {
                RoomDetailResult.OfflineSnapshot(
                    room = cachedDto.toDomain(),
                    syncedAtEpochMs = snapshot.syncedAtEpochMs,
                    networkMessage = networkFailure.userMessage
                )
            } else {
                RoomDetailResult.Error(networkFailure)
            }
        } catch (t: Throwable) {
            RoomDetailResult.Error(ApiErrorParser.fromThrowable(t))
        }
    }

    override suspend fun createRoom(payload: RoomFormPayload): AppResult<RoomDetail> {
        val activeUser = confirmedUser ?: return AppResult.Error(ApiFailure.Unauthorized())
        val gen = sessionGeneration.get()
        return try {
            val response = api.createRoom(
                RoomCreateDto(
                    name = payload.name.trim(),
                    building = payload.building.trim(),
                    capacity = payload.capacity,
                    equipment = payload.equipment.trim()
                )
            )
            if (gen != sessionGeneration.get()) return AppResult.Error(ApiFailure.Unauthorized())
            if (response.isSuccessful) {
                val dto = response.body()
                    ?: return AppResult.Error(ApiFailure.Unexpected(response.code(), "Пустой ответ создания."))
                saveSnapshot(activeUser.id, dto, clock())
                AppResult.Success(dto.toDomain())
            } else {
                handleErrorResponse(response)
            }
        } catch (t: Throwable) {
            AppResult.Error(ApiErrorParser.fromThrowable(t))
        }
    }

    override suspend fun updateRoom(roomId: Int, payload: RoomFormPayload): AppResult<RoomDetail> {
        val activeUser = confirmedUser ?: return AppResult.Error(ApiFailure.Unauthorized())
        val gen = sessionGeneration.get()
        return try {
            val response = api.updateRoom(
                roomId = roomId,
                body = RoomUpdateDto(
                    name = payload.name.trim(),
                    building = payload.building.trim(),
                    capacity = payload.capacity,
                    equipment = payload.equipment.trim()
                )
            )
            if (gen != sessionGeneration.get()) return AppResult.Error(ApiFailure.Unauthorized())
            if (response.isSuccessful) {
                val dto = response.body()
                    ?: return AppResult.Error(ApiFailure.Unexpected(response.code(), "Пустой ответ обновления."))
                saveSnapshot(activeUser.id, dto, clock())
                AppResult.Success(dto.toDomain())
            } else {
                handleErrorResponse(response)
            }
        } catch (t: Throwable) {
            AppResult.Error(ApiErrorParser.fromThrowable(t))
        }
    }

    override suspend fun deleteRoom(roomId: Int): AppResult<Unit> {
        val activeUser = confirmedUser ?: return AppResult.Error(ApiFailure.Unauthorized())
        val gen = sessionGeneration.get()
        return try {
            val response = api.deleteRoom(roomId)
            if (gen != sessionGeneration.get()) return AppResult.Error(ApiFailure.Unauthorized())
            if (response.isSuccessful) {
                snapshotDao.deleteSnapshot(accountId = activeUser.id, roomId = roomId)
                AppResult.Success(Unit)
            } else {
                handleErrorResponse(response)
            }
        } catch (t: Throwable) {
            AppResult.Error(ApiErrorParser.fromThrowable(t))
        }
    }

    override suspend fun createBooking(
        roomId: Int,
        payload: BookingFormPayload
    ): AppResult<RoomDetail> {
        val activeUser = confirmedUser ?: return AppResult.Error(ApiFailure.Unauthorized())
        val gen = sessionGeneration.get()
        return try {
            val response = api.createBooking(
                roomId = roomId,
                body = BookingCreateDto(
                    title = payload.title.trim(),
                    bookedBy = payload.bookedBy.trim(),
                    startTime = payload.startTime.trim(),
                    endTime = payload.endTime.trim(),
                    attendeesCount = payload.attendeesCount
                )
            )
            if (gen != sessionGeneration.get()) return AppResult.Error(ApiFailure.Unauthorized())
            if (response.isSuccessful) {
                val body = response.body()
                    ?: return AppResult.Error(ApiFailure.Unexpected(response.code(), "Пустой ответ бронирования."))
                saveSnapshot(activeUser.id, body.room, clock())
                AppResult.Success(body.room.toDomain())
            } else {
                handleErrorResponse(response)
            }
        } catch (t: Throwable) {
            AppResult.Error(ApiErrorParser.fromThrowable(t))
        }
    }

    override suspend fun deleteBooking(roomId: Int, bookingId: Int): AppResult<RoomDetail> {
        val activeUser = confirmedUser ?: return AppResult.Error(ApiFailure.Unauthorized())
        val gen = sessionGeneration.get()
        return try {
            val response = api.deleteBooking(roomId = roomId, bookingId = bookingId)
            if (gen != sessionGeneration.get()) return AppResult.Error(ApiFailure.Unauthorized())
            if (response.isSuccessful) {
                val dto = response.body()
                    ?: return AppResult.Error(ApiFailure.Unexpected(response.code(), "Пустой ответ отмены брони."))
                saveSnapshot(activeUser.id, dto, clock())
                AppResult.Success(dto.toDomain())
            } else {
                handleErrorResponse(response)
            }
        } catch (t: Throwable) {
            AppResult.Error(ApiErrorParser.fromThrowable(t))
        }
    }

    private suspend fun saveSnapshot(accountId: Int, dto: RoomDetailDto, syncedAt: Long) {
        val json = roomDetailAdapter.toJson(dto)
        snapshotDao.upsertSnapshot(
            RoomSnapshotEntity(
                accountId = accountId,
                roomId = dto.id,
                payloadJson = json,
                syncedAtEpochMs = syncedAt
            )
        )
    }

    private suspend fun <T> handleErrorResponse(response: retrofit2.Response<*>): AppResult<T> {
        val failure = ApiErrorParser.fromHttpResponse(response)
        if (failure is ApiFailure.Unauthorized) {
            invalidateSessionLocally()
        }
        return AppResult.Error(failure)
    }

    private suspend fun invalidateSessionLocally() {
        sessionGeneration.incrementAndGet()
        currentToken = null
        confirmedUser = null
        sessionStorage.clearAuth()
        _authState.value = AuthSessionState.Unauthenticated
    }
}
