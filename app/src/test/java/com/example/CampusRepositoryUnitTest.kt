package com.example

import androidx.lifecycle.SavedStateHandle
import com.example.data.local.RoomSnapshotDao
import com.example.data.local.RoomSnapshotEntity
import com.example.data.local.SessionStorage
import com.example.data.local.StoredSession
import com.example.data.model.ApiFailure
import com.example.data.model.AppResult
import com.example.data.model.BookingCreateDto
import com.example.data.model.BookingCreateResponseDto
import com.example.data.model.BookingDto
import com.example.data.model.LoginRequestDto
import com.example.data.model.LoginResponseDto
import com.example.data.model.LogoutResponseDto
import com.example.data.model.RoomCreateDto
import com.example.data.model.RoomDetailDto
import com.example.data.model.RoomListResponseDto
import com.example.data.model.RoomSummaryDto
import com.example.data.model.RoomUpdateDto
import com.example.data.model.UserDto
import com.example.data.model.UserProfile
import com.example.data.model.RoomDetailResult
import com.example.data.remote.ApiErrorParser
import com.example.data.remote.CampusApiService
import com.example.data.repository.AuthSessionState
import com.example.data.repository.DefaultCampusRepository
import com.example.ui.CampusViewModel
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Response
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class CampusRepositoryUnitTest {

    private val testDispatcher = StandardTestDispatcher()
    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun apiErrorParser_extractsFieldPathsFor422AndReasonFor409() {
        val raw422 = """
            {
              "detail": [
                {
                  "loc": ["body", "capacity"],
                  "msg": "Input should be greater than or equal to 1",
                  "type": "greater_than_equal"
                },
                {
                  "loc": ["body", "title"],
                  "msg": "Value error, Название занятия должно содержать минимум 3 символа",
                  "type": "value_error"
                }
              ]
            }
        """.trimIndent()

        val parsed422 = ApiErrorParser.parseHttpError(422, raw422)
        assertTrue(parsed422 is ApiFailure.Validation)
        val validation = parsed422 as ApiFailure.Validation
        assertTrue(validation.fieldErrors.containsKey("capacity"))
        assertEquals(
            "Название занятия должно содержать минимум 3 символа",
            validation.fieldErrors["title"]
        )

        val raw409 = """{"detail":"Аудитория уже занята в интервале 10:00 — 11:30"}"""
        val parsed409 = ApiErrorParser.parseHttpError(409, raw409)
        assertTrue(parsed409 is ApiFailure.Conflict)
        assertEquals("Аудитория уже занята в интервале 10:00 — 11:30", parsed409.userMessage)
    }

    @Test
    fun repository_returnsOfflineSnapshotForSameAccount_andIsolatesBetweenAccounts() = runTest {
        val fakeApi = FakeCampusApiService()
        val fakeDao = InMemorySnapshotDao()
        val fakeStorage = InMemorySessionStorage()
        var now = 1_760_000_000_000L

        val repo = DefaultCampusRepository(
            api = fakeApi,
            snapshotDao = fakeDao,
            sessionStorage = fakeStorage,
            moshi = moshi,
            clock = { now }
        )

        // 1. Вход под dispatcher_a и успешная загрузка карточки #101 -> сохраняется локальный снимок
        val loginA = repo.login("dispatcher_a", "Campus2026A!")
        assertTrue(loginA is AppResult.Success)

        val onlineDetail = repo.loadRoomDetail(101)
        assertTrue(onlineDetail is RoomDetailResult.Fresh)
        assertEquals("Ауд. 304", (onlineDetail as RoomDetailResult.Fresh).room.name)

        // 2. Потеря сети в подтверждённой сессии -> отдаётся локальный снимок с меткой времени
        fakeApi.failWithNetwork = true
        val offlineDetail = repo.loadRoomDetail(101)
        assertTrue(offlineDetail is RoomDetailResult.OfflineSnapshot)
        val snapshot = offlineDetail as RoomDetailResult.OfflineSnapshot
        assertEquals("Ауд. 304", snapshot.room.name)
        assertEquals(now, snapshot.syncedAtEpochMs)

        // 3. Выход и вход под dispatcher_b -> снимок dispatcher_a недоступен
        fakeApi.failWithNetwork = false
        repo.logout()
        assertEquals(AuthSessionState.Unauthenticated, repo.authState.value)

        val loginB = repo.login("dispatcher_b", "Campus2026B!")
        assertTrue(loginB is AppResult.Success)
        fakeApi.failWithNetwork = true
        val crossAccountOffline = repo.loadRoomDetail(101)
        assertTrue(crossAccountOffline is RoomDetailResult.Error)
        assertTrue((crossAccountOffline as RoomDetailResult.Error).failure is ApiFailure.Network)

        // 4. Ответ 401 немедленно переводит на экран входа
        fakeApi.failWithNetwork = false
        fakeApi.forceUnauthorized = true
        val unauthorizedResult = repo.loadRoomDetail(202)
        assertTrue(unauthorizedResult is RoomDetailResult.Error)
        assertTrue((unauthorizedResult as RoomDetailResult.Error).failure is ApiFailure.Unauthorized)
        assertEquals(AuthSessionState.Unauthenticated, repo.authState.value)
    }

    @Test
    fun viewModel_preservesFormDraftAcrossRotationViaSavedStateHandle() = runTest {
        val fakeApi = FakeCampusApiService()
        val repo = DefaultCampusRepository(
            api = fakeApi,
            snapshotDao = InMemorySnapshotDao(),
            sessionStorage = InMemorySessionStorage(),
            moshi = moshi
        )
        repo.login("dispatcher_a", "Campus2026A!")

        val savedState = SavedStateHandle()
        val vmBeforeRotation = CampusViewModel(repo, savedState)
        advanceUntilIdle()

        vmBeforeRotation.openCreateRoomForm()
        vmBeforeRotation.onRoomNameChanged("Ауд. 509 — Проектная")
        vmBeforeRotation.onRoomBuildingChanged("Корпус Б")
        vmBeforeRotation.onRoomCapacityChanged("48")
        vmBeforeRotation.onRoomEquipmentChanged("Проектор, маркерная доска")

        // Имитация пересоздания ViewModel с тем же SavedStateHandle после поворота устройства
        val vmAfterRotation = CampusViewModel(repo, savedState)
        advanceUntilIdle()

        assertEquals("Ауд. 509 — Проектная", vmAfterRotation.formState.value.name)
        assertEquals("Корпус Б", vmAfterRotation.formState.value.building)
        assertEquals("48", vmAfterRotation.formState.value.capacity)
        assertEquals("Проектор, маркерная доска", vmAfterRotation.formState.value.equipment)
    }
}

private class InMemorySnapshotDao : RoomSnapshotDao {
    private val store = MutableStateFlow<Map<Pair<Int, Int>, RoomSnapshotEntity>>(emptyMap())

    override fun observeSnapshot(accountId: Int, roomId: Int): Flow<RoomSnapshotEntity?> =
        store.map { it[accountId to roomId] }

    override suspend fun getSnapshot(accountId: Int, roomId: Int): RoomSnapshotEntity? =
        store.value[accountId to roomId]

    override suspend fun upsertSnapshot(snapshot: RoomSnapshotEntity) {
        store.value = store.value + ((snapshot.accountId to snapshot.roomId) to snapshot)
    }

    override suspend fun deleteSnapshot(accountId: Int, roomId: Int) {
        store.value = store.value - (accountId to roomId)
    }

    override suspend fun clearForAccount(accountId: Int) {
        store.value = store.value.filterKeys { it.first != accountId }
    }
}

private class InMemorySessionStorage : SessionStorage {
    private val state = MutableStateFlow(StoredSession())
    override val sessionFlow: Flow<StoredSession> = state
    override suspend fun readSession(): StoredSession = state.value
    override suspend fun saveBaseUrl(url: String) {
        state.value = state.value.copy(baseUrl = url)
    }
    override suspend fun saveAuth(token: String, user: UserProfile) {
        state.value = state.value.copy(accessToken = token, user = user)
    }
    override suspend fun clearAuth() {
        state.value = state.value.copy(accessToken = null, user = null)
    }
}

private class FakeCampusApiService : CampusApiService {
    var failWithNetwork = false
    var forceUnauthorized = false
    private var currentUser: UserDto = UserDto(1, "dispatcher_a", "Диспетчер А")

    override suspend fun login(body: LoginRequestDto): Response<LoginResponseDto> {
        if (failWithNetwork) throw IOException("No internet")
        currentUser = if (body.login == "dispatcher_b") {
            UserDto(2, "dispatcher_b", "Диспетчер Б")
        } else {
            UserDto(1, "dispatcher_a", "Диспетчер А")
        }
        return Response.success(
            LoginResponseDto(
                accessToken = "token_${currentUser.id}",
                tokenType = "bearer",
                expiresAt = "2026-12-31T23:59:59Z",
                user = currentUser
            )
        )
    }

    override suspend fun me(): Response<UserDto> {
        if (failWithNetwork) throw IOException("No internet")
        if (forceUnauthorized) return unauthorized()
        return Response.success(currentUser)
    }

    override suspend fun logout(authorization: String?): Response<LogoutResponseDto> =
        Response.success(LogoutResponseDto("Выход выполнен"))

    override suspend fun listRooms(
        search: String?,
        building: String?,
        minCapacity: Int?,
        limit: Int,
        offset: Int
    ): Response<RoomListResponseDto> {
        if (failWithNetwork) throw IOException("No internet")
        if (forceUnauthorized) return unauthorized()
        return Response.success(
            RoomListResponseDto(
                items = listOf(
                    RoomSummaryDto(
                        id = 101,
                        ownerId = currentUser.id,
                        name = "Ауд. 304",
                        building = "Главный корпус",
                        capacity = 80,
                        equipment = "Проектор",
                        bookingsCount = 0,
                        createdAt = "2026-12-01T10:00:00Z",
                        updatedAt = "2026-12-01T10:00:00Z"
                    )
                ),
                total = 1,
                limit = limit,
                offset = offset,
                hasMore = false
            )
        )
    }

    override suspend fun getRoom(roomId: Int): Response<RoomDetailDto> {
        if (failWithNetwork) throw IOException("No internet")
        if (forceUnauthorized) return unauthorized()
        return Response.success(
            RoomDetailDto(
                id = roomId,
                ownerId = currentUser.id,
                name = "Ауд. 304",
                building = "Главный корпус",
                capacity = 80,
                equipment = "Проектор",
                createdAt = "2026-12-01T10:00:00Z",
                updatedAt = "2026-12-01T10:00:00Z",
                bookings = emptyList()
            )
        )
    }

    override suspend fun createRoom(body: RoomCreateDto): Response<RoomDetailDto> = getRoom(105)
    override suspend fun updateRoom(roomId: Int, body: RoomUpdateDto): Response<RoomDetailDto> = getRoom(roomId)
    override suspend fun deleteRoom(roomId: Int): Response<Unit> = Response.success(204, Unit)
    override suspend fun createBooking(roomId: Int, body: BookingCreateDto): Response<BookingCreateResponseDto> {
        val booking = BookingDto(1, roomId, body.title, body.bookedBy, body.startTime, body.endTime, body.attendeesCount, "2026-12-08T10:00:00Z")
        return Response.success(
            BookingCreateResponseDto(
                booking = booking,
                room = RoomDetailDto(
                    id = roomId,
                    ownerId = currentUser.id,
                    name = "Ауд. 304",
                    building = "Главный корпус",
                    capacity = 80,
                    equipment = "Проектор",
                    createdAt = "2026-12-01T10:00:00Z",
                    updatedAt = "2026-12-08T10:00:00Z",
                    bookings = listOf(booking)
                )
            )
        )
    }

    override suspend fun deleteBooking(roomId: Int, bookingId: Int): Response<RoomDetailDto> = getRoom(roomId)

    private fun <T> unauthorized(): Response<T> =
        Response.error(401, """{"detail":"Сессия недействительна"}""".toResponseBody("application/json".toMediaType()))
}
