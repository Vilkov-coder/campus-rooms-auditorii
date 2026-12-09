package com.example.data.model

data class UserProfile(
    val id: Int,
    val login: String,
    val displayName: String
)

data class RoomSummary(
    val id: Int,
    val ownerId: Int,
    val name: String,
    val building: String,
    val capacity: Int,
    val equipment: String,
    val bookingsCount: Int,
    val createdAt: String,
    val updatedAt: String
)

data class Booking(
    val id: Int,
    val roomId: Int,
    val title: String,
    val bookedBy: String,
    val startTime: String,
    val endTime: String,
    val attendeesCount: Int,
    val createdAt: String
)

data class RoomDetail(
    val id: Int,
    val ownerId: Int,
    val name: String,
    val building: String,
    val capacity: Int,
    val equipment: String,
    val createdAt: String,
    val updatedAt: String,
    val bookings: List<Booking>
)

data class RoomPage(
    val items: List<RoomSummary>,
    val total: Int,
    val limit: Int,
    val offset: Int,
    val hasMore: Boolean
)

data class RoomFormPayload(
    val name: String,
    val building: String,
    val capacity: Int,
    val equipment: String
)

data class BookingFormPayload(
    val title: String,
    val bookedBy: String,
    val startTime: String,
    val endTime: String,
    val attendeesCount: Int
)

sealed interface ApiFailure {
    val userMessage: String

    data class Unauthorized(
        override val userMessage: String = "Сессия истекла или недействительна. Выполните вход повторно."
    ) : ApiFailure

    data class NotFound(
        override val userMessage: String = "Аудитория не найдена или недоступна в текущем аккаунте."
    ) : ApiFailure

    data class Conflict(
        override val userMessage: String
    ) : ApiFailure

    data class Validation(
        override val userMessage: String,
        val fieldErrors: Map<String, String>
    ) : ApiFailure

    data class Network(
        override val userMessage: String = "Нет соединения с сервером. Проверьте сеть и адрес API."
    ) : ApiFailure

    data class Unexpected(
        val code: Int?,
        override val userMessage: String
    ) : ApiFailure
}

sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Error(val failure: ApiFailure) : AppResult<Nothing>
}

sealed interface RoomDetailResult {
    data class Fresh(
        val room: RoomDetail,
        val syncedAtEpochMs: Long
    ) : RoomDetailResult

    data class OfflineSnapshot(
        val room: RoomDetail,
        val syncedAtEpochMs: Long,
        val networkMessage: String
    ) : RoomDetailResult

    data class Error(val failure: ApiFailure) : RoomDetailResult
}

fun UserDto.toDomain(): UserProfile = UserProfile(
    id = id,
    login = login,
    displayName = displayName
)

fun RoomSummaryDto.toDomain(): RoomSummary = RoomSummary(
    id = id,
    ownerId = ownerId,
    name = name,
    building = building,
    capacity = capacity,
    equipment = equipment,
    bookingsCount = bookingsCount,
    createdAt = createdAt,
    updatedAt = updatedAt
)

fun BookingDto.toDomain(): Booking = Booking(
    id = id,
    roomId = roomId,
    title = title,
    bookedBy = bookedBy,
    startTime = startTime,
    endTime = endTime,
    attendeesCount = attendeesCount,
    createdAt = createdAt
)

fun RoomDetailDto.toDomain(): RoomDetail = RoomDetail(
    id = id,
    ownerId = ownerId,
    name = name,
    building = building,
    capacity = capacity,
    equipment = equipment,
    createdAt = createdAt,
    updatedAt = updatedAt,
    bookings = bookings.map { it.toDomain() }
)

fun RoomListResponseDto.toDomain(): RoomPage = RoomPage(
    items = items.map { it.toDomain() },
    total = total,
    limit = limit,
    offset = offset,
    hasMore = hasMore
)
