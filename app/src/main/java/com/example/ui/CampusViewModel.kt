package com.example.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.example.data.model.ApiFailure
import com.example.data.model.AppResult
import com.example.data.model.Booking
import com.example.data.model.BookingFormPayload
import com.example.data.model.RoomDetail
import com.example.data.model.RoomDetailResult
import com.example.data.model.RoomFormPayload
import com.example.data.model.RoomSummary
import com.example.data.repository.AuthSessionState
import com.example.data.repository.CampusRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface ScreenRoute {
    data object Catalog : ScreenRoute
    data class Detail(val roomId: Int) : ScreenRoute
    data class RoomForm(val editingRoomId: Int?) : ScreenRoute
}

data class LoginUiState(
    val login: String = "",
    val password: String = "",
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val serverUrlInput: String = "",
    val serverSavedNotice: String? = null
)

data class CatalogUiState(
    val searchQuery: String = "",
    val selectedBuilding: String? = null,
    val selectedMinCapacity: Int? = null,
    val availableBuildings: List<String> = listOf(
        "Главный корпус",
        "Лабораторный корпус",
        "Корпус Б",
        "IT-кластер",
        "Гуманитарный корпус",
        "Библиотечный корпус",
        "Корпус искусств"
    ),
    val items: List<RoomSummary> = emptyList(),
    val total: Int = 0,
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val errorMessage: String? = null
)

data class RoomDetailUiState(
    val roomId: Int = 0,
    val room: RoomDetail? = null,
    val isLoading: Boolean = false,
    val isOfflineSnapshot: Boolean = false,
    val syncedAtFormatted: String? = null,
    val errorMessage: String? = null,
    val isDeleting: Boolean = false,
    val showDeleteDialog: Boolean = false,
    val bookingToCancel: Booking? = null,
    val cancellingBookingId: Int? = null,
    // Состояние формы бронирования (сохраняется при ошибке 409/422 для исправления)
    val showBookingForm: Boolean = false,
    val bookingTitle: String = "",
    val bookingBookedBy: String = "",
    val bookingDate: String = "2026-12-17",
    val bookingStartTime: String = "10:10",
    val bookingEndTime: String = "11:40",
    val bookingAttendees: String = "20",
    val isSubmittingBooking: Boolean = false,
    val bookingErrorBanner: String? = null,
    val bookingFieldErrors: Map<String, String> = emptyMap(),
    val bookingSuccessNotice: String? = null
)

data class RoomFormUiState(
    val editingRoomId: Int? = null,
    val name: String = "",
    val building: String = "Главный корпус",
    val capacity: String = "30",
    val equipment: String = "",
    val isSubmitting: Boolean = false,
    val errorBanner: String? = null,
    val fieldErrors: Map<String, String> = emptyMap()
)

class CampusViewModel(
    private val repository: CampusRepository,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {

    val authState: StateFlow<AuthSessionState> = repository.authState
    val baseUrl: StateFlow<String> = repository.baseUrl

    private val _route = MutableStateFlow<ScreenRoute>(restoreRoute(savedStateHandle))
    val route: StateFlow<ScreenRoute> = _route.asStateFlow()

    private val _loginState = MutableStateFlow(LoginUiState())
    val loginState: StateFlow<LoginUiState> = _loginState.asStateFlow()

    private val _catalogState = MutableStateFlow(
        CatalogUiState(
            searchQuery = savedStateHandle[KEY_SEARCH] ?: "",
            selectedBuilding = savedStateHandle[KEY_BUILDING],
            selectedMinCapacity = (savedStateHandle[KEY_MIN_CAPACITY] as? Int)?.takeIf { it > 0 }
        )
    )
    val catalogState: StateFlow<CatalogUiState> = _catalogState.asStateFlow()

    private val _detailState = MutableStateFlow(RoomDetailUiState())
    val detailState: StateFlow<RoomDetailUiState> = _detailState.asStateFlow()

    private val _formState = MutableStateFlow(restoreFormState(savedStateHandle))
    val formState: StateFlow<RoomFormUiState> = _formState.asStateFlow()

    private var catalogJob: Job? = null
    private var detailJob: Job? = null
    private var activeUserId: Int? = null

    init {
        viewModelScope.launch {
            repository.baseUrl.collect { url ->
                _loginState.update { state ->
                    if (state.serverUrlInput.isBlank()) state.copy(serverUrlInput = url) else state
                }
            }
        }
        viewModelScope.launch {
            repository.authState.collect { auth ->
                when (auth) {
                    is AuthSessionState.Authenticated -> {
                        val userChanged = activeUserId != null && activeUserId != auth.user.id
                        activeUserId = auth.user.id
                        if (userChanged) {
                            resetPrivateState()
                        }
                        if (_catalogState.value.items.isEmpty() && !_catalogState.value.isLoading) {
                            refreshCatalog()
                        }
                        val currentRoute = _route.value
                        if (currentRoute is ScreenRoute.Detail && _detailState.value.room == null) {
                            loadRoomDetail(currentRoute.roomId)
                        }
                    }
                    AuthSessionState.Unauthenticated -> {
                        activeUserId = null
                        resetPrivateState()
                    }
                    AuthSessionState.Checking -> Unit
                }
            }
        }
        viewModelScope.launch {
            repository.initializeSession()
        }
    }

    // --- Авторизация и сервер ---

    fun onLoginChanged(value: String) {
        _loginState.update { it.copy(login = value, errorMessage = null) }
    }

    fun onPasswordChanged(value: String) {
        _loginState.update { it.copy(password = value, errorMessage = null) }
    }

    fun onServerUrlChanged(value: String) {
        _loginState.update { it.copy(serverUrlInput = value, serverSavedNotice = null) }
    }

    fun saveServerUrl(rawUrl: String = _loginState.value.serverUrlInput) {
        viewModelScope.launch {
            val normalized = repository.updateBaseUrl(rawUrl)
            _loginState.update {
                it.copy(
                    serverUrlInput = normalized,
                    serverSavedNotice = "Адрес сохранён: $normalized"
                )
            }
        }
    }

    fun submitLogin() {
        val current = _loginState.value
        if (current.isLoading) return
        if (current.login.trim().length < 3) {
            _loginState.update { it.copy(errorMessage = "Введите логин (минимум 3 символа).") }
            return
        }
        if (current.password.length < 4) {
            _loginState.update { it.copy(errorMessage = "Введите пароль (минимум 4 символа).") }
            return
        }

        viewModelScope.launch {
            if (current.serverUrlInput.isNotBlank()) {
                repository.updateBaseUrl(current.serverUrlInput)
            }
            _loginState.update { it.copy(isLoading = true, errorMessage = null, serverSavedNotice = null) }
            when (val result = repository.login(current.login, current.password)) {
                is AppResult.Success -> {
                    _loginState.update { it.copy(isLoading = false, password = "", errorMessage = null) }
                    setRoute(ScreenRoute.Catalog)
                    refreshCatalog()
                }
                is AppResult.Error -> {
                    _loginState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = result.failure.userMessage
                        )
                    }
                }
            }
        }
    }

    fun logout() {
        catalogJob?.cancel()
        detailJob?.cancel()
        resetPrivateState()
        viewModelScope.launch {
            repository.logout()
        }
    }

    // --- Каталог аудиторий ---

    fun onSearchQueryChanged(query: String) {
        savedStateHandle[KEY_SEARCH] = query
        _catalogState.update { it.copy(searchQuery = query) }
        refreshCatalog()
    }

    fun onBuildingFilterSelected(building: String?) {
        val next = if (_catalogState.value.selectedBuilding == building) null else building
        savedStateHandle[KEY_BUILDING] = next
        _catalogState.update { it.copy(selectedBuilding = next) }
        refreshCatalog()
    }

    fun onMinCapacitySelected(minCapacity: Int?) {
        val next = if (_catalogState.value.selectedMinCapacity == minCapacity) null else minCapacity
        savedStateHandle[KEY_MIN_CAPACITY] = next ?: 0
        _catalogState.update { it.copy(selectedMinCapacity = next) }
        refreshCatalog()
    }

    fun refreshCatalog() {
        catalogJob?.cancel()
        catalogJob = viewModelScope.launch {
            val state = _catalogState.value
            _catalogState.update {
                it.copy(
                    isLoading = true,
                    isLoadingMore = false,
                    errorMessage = null
                )
            }
            when (
                val result = repository.loadRooms(
                    search = state.searchQuery,
                    building = state.selectedBuilding,
                    minCapacity = state.selectedMinCapacity,
                    limit = PAGE_SIZE,
                    offset = 0
                )
            ) {
                is AppResult.Success -> {
                    val page = result.data
                    _catalogState.update { current ->
                        val mergedBuildings = (current.availableBuildings + page.items.map { it.building })
                            .distinct()
                        current.copy(
                            items = page.items,
                            total = page.total,
                            hasMore = page.hasMore,
                            availableBuildings = mergedBuildings,
                            isLoading = false,
                            errorMessage = null
                        )
                    }
                }
                is AppResult.Error -> {
                    _catalogState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = result.failure.userMessage
                        )
                    }
                }
            }
        }
    }

    fun loadNextPage() {
        val state = _catalogState.value
        if (state.isLoading || state.isLoadingMore || !state.hasMore) return

        catalogJob = viewModelScope.launch {
            _catalogState.update { it.copy(isLoadingMore = true, errorMessage = null) }
            when (
                val result = repository.loadRooms(
                    search = state.searchQuery,
                    building = state.selectedBuilding,
                    minCapacity = state.selectedMinCapacity,
                    limit = PAGE_SIZE,
                    offset = state.items.size
                )
            ) {
                is AppResult.Success -> {
                    val page = result.data
                    _catalogState.update { current ->
                        val combined = (current.items + page.items).distinctBy { it.id }
                        current.copy(
                            items = combined,
                            total = page.total,
                            hasMore = page.hasMore,
                            isLoadingMore = false
                        )
                    }
                }
                is AppResult.Error -> {
                    _catalogState.update {
                        it.copy(
                            isLoadingMore = false,
                            errorMessage = result.failure.userMessage
                        )
                    }
                }
            }
        }
    }

    // --- Карточка аудитории и бронирование ---

    fun openRoomDetail(roomId: Int) {
        setRoute(ScreenRoute.Detail(roomId))
        _detailState.value = RoomDetailUiState(roomId = roomId, isLoading = true)
        loadRoomDetail(roomId)
    }

    fun loadRoomDetail(roomId: Int = _detailState.value.roomId) {
        if (roomId <= 0) return
        detailJob?.cancel()
        detailJob = viewModelScope.launch {
            _detailState.update { it.copy(roomId = roomId, isLoading = true, errorMessage = null) }
            when (val result = repository.loadRoomDetail(roomId)) {
                is RoomDetailResult.Fresh -> {
                    _detailState.update {
                        it.copy(
                            room = result.room,
                            isLoading = false,
                            isOfflineSnapshot = false,
                            syncedAtFormatted = formatTimestamp(result.syncedAtEpochMs),
                            errorMessage = null
                        )
                    }
                }
                is RoomDetailResult.OfflineSnapshot -> {
                    _detailState.update {
                        it.copy(
                            room = result.room,
                            isLoading = false,
                            isOfflineSnapshot = true,
                            syncedAtFormatted = formatTimestamp(result.syncedAtEpochMs),
                            errorMessage = null,
                            showBookingForm = false,
                            showDeleteDialog = false
                        )
                    }
                }
                is RoomDetailResult.Error -> {
                    _detailState.update {
                        it.copy(
                            isLoading = false,
                            isOfflineSnapshot = false,
                            errorMessage = result.failure.userMessage
                        )
                    }
                }
            }
        }
    }

    fun requestDeleteRoom() {
        if (_detailState.value.isOfflineSnapshot) return
        _detailState.update { it.copy(showDeleteDialog = true) }
    }

    fun dismissDeleteDialog() {
        _detailState.update { it.copy(showDeleteDialog = false) }
    }

    fun confirmDeleteRoom() {
        val roomId = _detailState.value.room?.id ?: return
        if (_detailState.value.isDeleting || _detailState.value.isOfflineSnapshot) return
        viewModelScope.launch {
            _detailState.update { it.copy(isDeleting = true, showDeleteDialog = false) }
            when (val result = repository.deleteRoom(roomId)) {
                is AppResult.Success -> {
                    _detailState.update { it.copy(isDeleting = false, room = null) }
                    setRoute(ScreenRoute.Catalog)
                    refreshCatalog()
                }
                is AppResult.Error -> {
                    _detailState.update {
                        it.copy(
                            isDeleting = false,
                            errorMessage = result.failure.userMessage
                        )
                    }
                }
            }
        }
    }

    fun toggleBookingForm(open: Boolean) {
        if (_detailState.value.isOfflineSnapshot && open) return
        _detailState.update {
            it.copy(
                showBookingForm = open,
                bookingErrorBanner = null,
                bookingFieldErrors = emptyMap(),
                bookingSuccessNotice = null
            )
        }
    }

    fun onBookingTitleChanged(value: String) {
        _detailState.update {
            it.copy(
                bookingTitle = value,
                bookingFieldErrors = it.bookingFieldErrors - "title",
                bookingErrorBanner = null
            )
        }
    }

    fun onBookingBookedByChanged(value: String) {
        _detailState.update {
            it.copy(
                bookingBookedBy = value,
                bookingFieldErrors = it.bookingFieldErrors - "booked_by",
                bookingErrorBanner = null
            )
        }
    }

    fun onBookingDateChanged(value: String) {
        _detailState.update {
            it.copy(
                bookingDate = value,
                bookingFieldErrors = it.bookingFieldErrors - "start_time" - "end_time",
                bookingErrorBanner = null
            )
        }
    }

    fun onBookingStartTimeChanged(value: String) {
        _detailState.update {
            it.copy(
                bookingStartTime = value,
                bookingFieldErrors = it.bookingFieldErrors - "start_time",
                bookingErrorBanner = null
            )
        }
    }

    fun onBookingEndTimeChanged(value: String) {
        _detailState.update {
            it.copy(
                bookingEndTime = value,
                bookingFieldErrors = it.bookingFieldErrors - "end_time",
                bookingErrorBanner = null
            )
        }
    }

    fun onSelectTimeSlot(startTime: String, endTime: String) {
        _detailState.update {
            it.copy(
                bookingStartTime = startTime,
                bookingEndTime = endTime,
                bookingFieldErrors = it.bookingFieldErrors - "start_time" - "end_time",
                bookingErrorBanner = null
            )
        }
    }

    fun requestCancelBooking(booking: Booking) {
        if (_detailState.value.isOfflineSnapshot || _detailState.value.cancellingBookingId != null) return
        _detailState.update { it.copy(bookingToCancel = booking) }
    }

    fun dismissCancelBookingDialog() {
        _detailState.update { it.copy(bookingToCancel = null) }
    }

    fun confirmCancelBooking() {
        val state = _detailState.value
        val room = state.room ?: return
        val booking = state.bookingToCancel ?: return
        if (state.isOfflineSnapshot || state.cancellingBookingId != null) return

        viewModelScope.launch {
            _detailState.update {
                it.copy(
                    bookingToCancel = null,
                    cancellingBookingId = booking.id,
                    bookingSuccessNotice = null,
                    errorMessage = null
                )
            }
            when (val result = repository.deleteBooking(roomId = room.id, bookingId = booking.id)) {
                is AppResult.Success -> {
                    _detailState.update {
                        it.copy(
                            room = result.data,
                            cancellingBookingId = null,
                            bookingSuccessNotice = "Бронирование отменено",
                            syncedAtFormatted = formatTimestamp(System.currentTimeMillis())
                        )
                    }
                    refreshCatalog()
                }
                is AppResult.Error -> {
                    _detailState.update {
                        it.copy(
                            cancellingBookingId = null,
                            bookingErrorBanner = result.failure.userMessage
                        )
                    }
                }
            }
        }
    }

    fun onBookingAttendeesChanged(value: String) {
        _detailState.update {
            it.copy(
                bookingAttendees = value.filter { ch -> ch.isDigit() },
                bookingFieldErrors = it.bookingFieldErrors - "attendees_count",
                bookingErrorBanner = null
            )
        }
    }

    fun submitBooking() {
        val state = _detailState.value
        val room = state.room ?: return
        if (state.isSubmittingBooking || state.isOfflineSnapshot) return

        val localErrors = linkedMapOf<String, String>()
        if (state.bookingTitle.trim().length < 3) {
            localErrors["title"] = "Минимум 3 символа"
        }
        if (state.bookingBookedBy.trim().length < 2) {
            localErrors["booked_by"] = "Укажите ответственного"
        }
        val attendees = state.bookingAttendees.toIntOrNull()
        if (attendees == null || attendees < 1) {
            localErrors["attendees_count"] = "Укажите число участников (>= 1)"
        }
        if (!DATE_REGEX.matches(state.bookingDate.trim())) {
            localErrors["start_time"] = "Формат даты: ГГГГ-ММ-ДД"
        }
        if (!TIME_REGEX.matches(state.bookingStartTime.trim())) {
            localErrors["start_time"] = "Формат начала: ЧЧ:ММ"
        }
        if (!TIME_REGEX.matches(state.bookingEndTime.trim())) {
            localErrors["end_time"] = "Формат окончания: ЧЧ:ММ"
        }
        if (localErrors.isNotEmpty()) {
            _detailState.update {
                it.copy(
                    bookingFieldErrors = localErrors,
                    bookingErrorBanner = "Исправьте отмеченные поля бронирования."
                )
            }
            return
        }

        val startIso = "${state.bookingDate.trim()}T${state.bookingStartTime.trim()}"
        val endIso = "${state.bookingDate.trim()}T${state.bookingEndTime.trim()}"

        viewModelScope.launch {
            _detailState.update {
                it.copy(
                    isSubmittingBooking = true,
                    bookingErrorBanner = null,
                    bookingFieldErrors = emptyMap(),
                    bookingSuccessNotice = null
                )
            }
            when (
                val result = repository.createBooking(
                    roomId = room.id,
                    payload = BookingFormPayload(
                        title = state.bookingTitle.trim(),
                        bookedBy = state.bookingBookedBy.trim(),
                        startTime = startIso,
                        endTime = endIso,
                        attendeesCount = attendees!!
                    )
                )
            ) {
                is AppResult.Success -> {
                    _detailState.update {
                        it.copy(
                            room = result.data,
                            isSubmittingBooking = false,
                            showBookingForm = false,
                            bookingTitle = "",
                            bookingBookedBy = "",
                            bookingErrorBanner = null,
                            bookingFieldErrors = emptyMap(),
                            bookingSuccessNotice = "Слот успешно забронирован",
                            syncedAtFormatted = formatTimestamp(System.currentTimeMillis())
                        )
                    }
                    refreshCatalog()
                }
                is AppResult.Error -> {
                    val failure = result.failure
                    val fields = if (failure is ApiFailure.Validation) failure.fieldErrors else emptyMap()
                    _detailState.update {
                        it.copy(
                            isSubmittingBooking = false,
                            bookingErrorBanner = failure.userMessage,
                            bookingFieldErrors = fields
                        )
                    }
                }
            }
        }
    }

    // --- Форма аудитории (с сохранением черновика при повороте экрана) ---

    fun openCreateRoomForm() {
        val draft = RoomFormUiState(
            editingRoomId = null,
            name = "",
            building = _catalogState.value.selectedBuilding ?: "Главный корпус",
            capacity = "30",
            equipment = ""
        )
        persistFormState(draft)
        _formState.value = draft
        setRoute(ScreenRoute.RoomForm(editingRoomId = null))
    }

    fun openEditRoomForm(room: RoomDetail) {
        if (_detailState.value.isOfflineSnapshot) return
        val draft = RoomFormUiState(
            editingRoomId = room.id,
            name = room.name,
            building = room.building,
            capacity = room.capacity.toString(),
            equipment = room.equipment
        )
        persistFormState(draft)
        _formState.value = draft
        setRoute(ScreenRoute.RoomForm(editingRoomId = room.id))
    }

    fun onRoomNameChanged(value: String) {
        updateFormDraft { it.copy(name = value, fieldErrors = it.fieldErrors - "name", errorBanner = null) }
    }

    fun onRoomBuildingChanged(value: String) {
        updateFormDraft { it.copy(building = value, fieldErrors = it.fieldErrors - "building", errorBanner = null) }
    }

    fun onRoomCapacityChanged(value: String) {
        val filtered = value.filter { it.isDigit() }
        updateFormDraft { it.copy(capacity = filtered, fieldErrors = it.fieldErrors - "capacity", errorBanner = null) }
    }

    fun onRoomEquipmentChanged(value: String) {
        updateFormDraft { it.copy(equipment = value, fieldErrors = it.fieldErrors - "equipment", errorBanner = null) }
    }

    fun submitRoomForm() {
        val state = _formState.value
        if (state.isSubmitting) return

        val localErrors = linkedMapOf<String, String>()
        if (state.name.trim().length < 2) {
            localErrors["name"] = "Минимум 2 символа"
        }
        if (state.building.trim().length < 2) {
            localErrors["building"] = "Укажите корпус (минимум 2 символа)"
        }
        val capacityInt = state.capacity.toIntOrNull()
        if (capacityInt == null || capacityInt !in 1..500) {
            localErrors["capacity"] = "Вместимость должна быть от 1 до 500"
        }
        if (localErrors.isNotEmpty()) {
            _formState.update {
                it.copy(
                    fieldErrors = localErrors,
                    errorBanner = "Исправьте отмеченные поля формы."
                )
            }
            return
        }

        val payload = RoomFormPayload(
            name = state.name.trim(),
            building = state.building.trim(),
            capacity = capacityInt!!,
            equipment = state.equipment.trim()
        )

        viewModelScope.launch {
            _formState.update { it.copy(isSubmitting = true, errorBanner = null, fieldErrors = emptyMap()) }
            val result = if (state.editingRoomId == null) {
                repository.createRoom(payload)
            } else {
                repository.updateRoom(state.editingRoomId, payload)
            }
            when (result) {
                is AppResult.Success -> {
                    val savedRoom = result.data
                    clearFormDraft()
                    _formState.update { it.copy(isSubmitting = false) }
                    _detailState.value = RoomDetailUiState(
                        roomId = savedRoom.id,
                        room = savedRoom,
                        isLoading = false,
                        isOfflineSnapshot = false,
                        syncedAtFormatted = formatTimestamp(System.currentTimeMillis())
                    )
                    setRoute(ScreenRoute.Detail(savedRoom.id))
                    refreshCatalog()
                }
                is AppResult.Error -> {
                    val failure = result.failure
                    val fields = if (failure is ApiFailure.Validation) failure.fieldErrors else emptyMap()
                    _formState.update {
                        it.copy(
                            isSubmitting = false,
                            errorBanner = failure.userMessage,
                            fieldErrors = fields
                        )
                    }
                }
            }
        }
    }

    // --- Навигация назад ---

    fun navigateBack() {
        when (val current = _route.value) {
            is ScreenRoute.RoomForm -> {
                clearFormDraft()
                if (current.editingRoomId != null) {
                    setRoute(ScreenRoute.Detail(current.editingRoomId))
                } else {
                    setRoute(ScreenRoute.Catalog)
                }
            }
            is ScreenRoute.Detail -> {
                detailJob?.cancel()
                setRoute(ScreenRoute.Catalog)
            }
            ScreenRoute.Catalog -> Unit
        }
    }

    fun buildShareText(room: RoomDetail): String {
        val slots = if (room.bookings.isEmpty()) {
            "Активных бронирований пока нет."
        } else {
            room.bookings.joinToString("\n") { b ->
                "• ${formatSlotDisplay(b.startTime, b.endTime)} — ${b.title} (${b.attendeesCount} чел.)"
            }
        }
        val equip = room.equipment.ifBlank { "Базовое оснащение" }
        return buildString {
            appendLine(room.name)
            appendLine("Корпус: ${room.building}")
            appendLine("Вместимость: ${room.capacity} мест")
            appendLine("Оборудование: $equip")
            appendLine()
            appendLine("Расписание бронирований:")
            append(slots)
        }
    }

    private fun setRoute(route: ScreenRoute) {
        _route.value = route
        when (route) {
            ScreenRoute.Catalog -> {
                savedStateHandle[KEY_ROUTE_TYPE] = "catalog"
                savedStateHandle[KEY_ROUTE_ROOM_ID] = -1
            }
            is ScreenRoute.Detail -> {
                savedStateHandle[KEY_ROUTE_TYPE] = "detail"
                savedStateHandle[KEY_ROUTE_ROOM_ID] = route.roomId
            }
            is ScreenRoute.RoomForm -> {
                savedStateHandle[KEY_ROUTE_TYPE] = "form"
                savedStateHandle[KEY_ROUTE_ROOM_ID] = route.editingRoomId ?: -1
            }
        }
    }

    private fun updateFormDraft(transform: (RoomFormUiState) -> RoomFormUiState) {
        _formState.update { old ->
            val updated = transform(old)
            persistFormState(updated)
            updated
        }
    }

    private fun persistFormState(state: RoomFormUiState) {
        savedStateHandle[KEY_FORM_EDIT_ID] = state.editingRoomId ?: -1
        savedStateHandle[KEY_FORM_NAME] = state.name
        savedStateHandle[KEY_FORM_BUILDING] = state.building
        savedStateHandle[KEY_FORM_CAPACITY] = state.capacity
        savedStateHandle[KEY_FORM_EQUIPMENT] = state.equipment
    }

    private fun clearFormDraft() {
        savedStateHandle[KEY_FORM_EDIT_ID] = -1
        savedStateHandle[KEY_FORM_NAME] = ""
        savedStateHandle[KEY_FORM_BUILDING] = "Главный корпус"
        savedStateHandle[KEY_FORM_CAPACITY] = "30"
        savedStateHandle[KEY_FORM_EQUIPMENT] = ""
    }

    private fun resetPrivateState() {
        catalogJob?.cancel()
        detailJob?.cancel()
        savedStateHandle[KEY_SEARCH] = ""
        savedStateHandle[KEY_BUILDING] = null
        savedStateHandle[KEY_MIN_CAPACITY] = 0
        clearFormDraft()
        setRoute(ScreenRoute.Catalog)
        _catalogState.value = CatalogUiState()
        _detailState.value = RoomDetailUiState()
        _formState.value = RoomFormUiState()
    }

    companion object {
        private const val PAGE_SIZE = 10
        private const val KEY_ROUTE_TYPE = "route_type"
        private const val KEY_ROUTE_ROOM_ID = "route_room_id"
        private const val KEY_SEARCH = "catalog_search"
        private const val KEY_BUILDING = "catalog_building"
        private const val KEY_MIN_CAPACITY = "catalog_min_capacity"
        private const val KEY_FORM_EDIT_ID = "form_edit_id"
        private const val KEY_FORM_NAME = "form_name"
        private const val KEY_FORM_BUILDING = "form_building"
        private const val KEY_FORM_CAPACITY = "form_capacity"
        private const val KEY_FORM_EQUIPMENT = "form_equipment"

        private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")
        private val TIME_REGEX = Regex("^([01]\\d|2[0-3]):[0-5]\\d$")

        private fun restoreRoute(handle: SavedStateHandle): ScreenRoute {
            val type: String = handle[KEY_ROUTE_TYPE] ?: return ScreenRoute.Catalog
            val id: Int = handle[KEY_ROUTE_ROOM_ID] ?: -1
            return when (type) {
                "detail" -> if (id > 0) ScreenRoute.Detail(id) else ScreenRoute.Catalog
                "form" -> ScreenRoute.RoomForm(editingRoomId = id.takeIf { it > 0 })
                else -> ScreenRoute.Catalog
            }
        }

        private fun restoreFormState(handle: SavedStateHandle): RoomFormUiState {
            val editId: Int = handle[KEY_FORM_EDIT_ID] ?: -1
            return RoomFormUiState(
                editingRoomId = editId.takeIf { it > 0 },
                name = handle[KEY_FORM_NAME] ?: "",
                building = handle[KEY_FORM_BUILDING] ?: "Главный корпус",
                capacity = handle[KEY_FORM_CAPACITY] ?: "30",
                equipment = handle[KEY_FORM_EQUIPMENT] ?: ""
            )
        }

        fun formatTimestamp(epochMs: Long): String {
            val fmt = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault())
            return fmt.format(Date(epochMs))
        }

        fun formatSlotDisplay(startIso: String, endIso: String): String {
            val datePart = startIso.substringBefore("T")
            val startHm = startIso.substringAfter("T", startIso)
            val endHm = endIso.substringAfter("T", endIso)
            return "$datePart, $startHm–$endHm"
        }

        fun factory(repository: CampusRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
                    val savedStateHandle = extras.createSavedStateHandle()
                    return CampusViewModel(repository, savedStateHandle) as T
                }
            }
    }
}
