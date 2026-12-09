package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.SavedStateHandle
import com.example.data.model.ApiFailure
import com.example.data.model.AppResult
import com.example.data.model.Booking
import com.example.data.model.BookingFormPayload
import com.example.data.model.RoomDetail
import com.example.data.model.RoomDetailResult
import com.example.data.model.RoomFormPayload
import com.example.data.model.RoomPage
import com.example.data.model.RoomSummary
import com.example.data.model.UserProfile
import com.example.data.repository.AuthSessionState
import com.example.data.repository.CampusRepository
import com.example.ui.CampusApp
import com.example.ui.CampusViewModel
import com.example.ui.theme.CampusRoomsTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class CampusUiFlowTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun bookingDomainActionFlow_showsConflictPreservesInput_thenSucceedsAndUpdatesUi() {
        val fakeRepo = FakeUiCampusRepository()
        val viewModel = CampusViewModel(fakeRepo, SavedStateHandle())
        var capturedShareText: String? = null

        composeTestRule.setContent {
            CampusRoomsTheme {
                CampusApp(
                    viewModel = viewModel,
                    onShareRoom = { _, text -> capturedShareText = text }
                )
            }
        }
        composeTestRule.waitForIdle()

        // 1. Вход в учебный аккаунт
        composeTestRule.onNodeWithTag("login_input").performScrollTo().performTextInput("dispatcher_a")
        composeTestRule.onNodeWithTag("password_input").performScrollTo().performTextInput("Campus2026A!")
        composeTestRule.onNodeWithTag("login_submit_button").performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithTag("room_card_1").fetchSemanticsNodes().isNotEmpty()
        }

        // 2. Открытие карточки аудитории из каталога
        composeTestRule.onNodeWithTag("room_card_1").assertIsDisplayed().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithTag("detail_share_button").fetchSemanticsNodes().isNotEmpty()
        }

        // 3. Проверка системного действия «Поделиться» (только публичные поля, без токенов)
        composeTestRule.onNodeWithTag("detail_share_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(capturedShareText?.contains("Ауд. 304") == true)
        assertFalse(capturedShareText?.contains("Bearer") == true)

        // 4. Открытие формы бронирования и попытка забронировать занятый слот (409 Conflict)
        composeTestRule.onNodeWithTag("detail_book_toggle_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("booking_title_input").performScrollTo().performTextInput("Защита курсача")
        composeTestRule.onNodeWithTag("booking_booked_by_input").performScrollTo().performTextInput("доц. Смирнов")
        composeTestRule.onNodeWithTag("booking_date_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("booking_date_input").performTextInput("2026-12-15")
        composeTestRule.onNodeWithTag("booking_start_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("booking_start_input").performTextInput("10:30")
        composeTestRule.onNodeWithTag("booking_end_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("booking_end_input").performTextInput("12:00")

        composeTestRule.onNodeWithTag("booking_submit_button").performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithTag("booking_error_banner").fetchSemanticsNodes().isNotEmpty()
        }

        // Конфликт отображён, введённое название сохранено для исправления
        composeTestRule.onNodeWithTag("booking_error_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("booking_title_input").assertTextContains("Защита курсача")

        // 5. Исправляем интервал на свободный 14:00-15:30 и отправляем повторно
        composeTestRule.onNodeWithTag("booking_start_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("booking_start_input").performTextInput("14:00")
        composeTestRule.onNodeWithTag("booking_end_input").performScrollTo().performTextClearance()
        composeTestRule.onNodeWithTag("booking_end_input").performTextInput("15:30")
        composeTestRule.onNodeWithTag("booking_submit_button").performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithText("Слот успешно забронирован").fetchSemanticsNodes().isNotEmpty()
        }

        // Видимый результат предметного действия в UI: новое бронирование появилось в карточке
        composeTestRule.onNodeWithText("Защита курсача").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Слот успешно забронирован").performScrollTo().assertIsDisplayed()
    }
}

private class FakeUiCampusRepository : CampusRepository {
    private val _authState = MutableStateFlow<AuthSessionState>(AuthSessionState.Unauthenticated)
    override val authState: StateFlow<AuthSessionState> = _authState.asStateFlow()

    private val _baseUrl = MutableStateFlow("http://10.0.2.2:8000")
    override val baseUrl: StateFlow<String> = _baseUrl.asStateFlow()

    private var roomDetail = RoomDetail(
        id = 1,
        ownerId = 1,
        name = "Ауд. 304 — Поточная лекционная",
        building = "Главный корпус",
        capacity = 120,
        equipment = "Проектор, 2 микрофона",
        createdAt = "2026-12-01T09:00:00Z",
        updatedAt = "2026-12-01T09:00:00Z",
        bookings = listOf(
            Booking(
                id = 10,
                roomId = 1,
                title = "Лекция: Мобильные технологии",
                bookedBy = "доц. Смирнов",
                startTime = "2026-12-15T10:00",
                endTime = "2026-12-15T11:30",
                attendeesCount = 80,
                createdAt = "2026-12-01T09:05:00Z"
            )
        )
    )

    override suspend fun initializeSession() {
        _authState.value = AuthSessionState.Unauthenticated
    }

    override suspend fun updateBaseUrl(rawUrl: String): String {
        _baseUrl.value = rawUrl
        return rawUrl
    }

    override suspend fun login(login: String, password: String): AppResult<UserProfile> {
        val user = UserProfile(1, login, "Диспетчер физмат корпуса")
        _authState.value = AuthSessionState.Authenticated(user)
        return AppResult.Success(user)
    }

    override suspend fun logout() {
        _authState.value = AuthSessionState.Unauthenticated
    }

    override suspend fun loadRooms(
        search: String,
        building: String?,
        limit: Int,
        offset: Int
    ): AppResult<RoomPage> {
        val summary = RoomSummary(
            id = roomDetail.id,
            ownerId = roomDetail.ownerId,
            name = roomDetail.name,
            building = roomDetail.building,
            capacity = roomDetail.capacity,
            equipment = roomDetail.equipment,
            bookingsCount = roomDetail.bookings.size,
            createdAt = roomDetail.createdAt,
            updatedAt = roomDetail.updatedAt
        )
        return AppResult.Success(RoomPage(listOf(summary), 1, limit, offset, hasMore = false))
    }

    override suspend fun loadRoomDetail(roomId: Int): RoomDetailResult =
        RoomDetailResult.Fresh(roomDetail, 1_760_000_000_000L)

    override suspend fun createRoom(payload: RoomFormPayload): AppResult<RoomDetail> =
        AppResult.Success(roomDetail)

    override suspend fun updateRoom(roomId: Int, payload: RoomFormPayload): AppResult<RoomDetail> =
        AppResult.Success(roomDetail)

    override suspend fun deleteRoom(roomId: Int): AppResult<Unit> = AppResult.Success(Unit)

    override suspend fun createBooking(roomId: Int, payload: BookingFormPayload): AppResult<RoomDetail> {
        val conflict = roomDetail.bookings.firstOrNull { existing ->
            existing.startTime < payload.endTime && existing.endTime > payload.startTime
        }
        if (conflict != null) {
            return AppResult.Error(
                ApiFailure.Conflict("Аудитория уже занята в интервале ${conflict.startTime} — ${conflict.endTime}")
            )
        }
        val created = Booking(
            id = roomDetail.bookings.size + 11,
            roomId = roomId,
            title = payload.title,
            bookedBy = payload.bookedBy,
            startTime = payload.startTime,
            endTime = payload.endTime,
            attendeesCount = payload.attendeesCount,
            createdAt = "2026-12-08T12:00:00Z"
        )
        roomDetail = roomDetail.copy(bookings = roomDetail.bookings + created)
        return AppResult.Success(roomDetail)
    }
}
