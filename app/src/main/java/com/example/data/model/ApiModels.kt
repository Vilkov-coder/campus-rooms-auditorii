package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class LoginRequestDto(
    val login: String,
    val password: String
)

@JsonClass(generateAdapter = true)
data class UserDto(
    val id: Int,
    val login: String,
    @Json(name = "display_name") val displayName: String
)

@JsonClass(generateAdapter = true)
data class LoginResponseDto(
    @Json(name = "access_token") val accessToken: String,
    @Json(name = "token_type") val tokenType: String,
    @Json(name = "expires_at") val expiresAt: String,
    val user: UserDto
)

@JsonClass(generateAdapter = true)
data class LogoutResponseDto(
    val detail: String
)

@JsonClass(generateAdapter = true)
data class RoomSummaryDto(
    val id: Int,
    @Json(name = "owner_id") val ownerId: Int,
    val name: String,
    val building: String,
    val capacity: Int,
    val equipment: String,
    @Json(name = "bookings_count") val bookingsCount: Int,
    @Json(name = "created_at") val createdAt: String,
    @Json(name = "updated_at") val updatedAt: String
)

@JsonClass(generateAdapter = true)
data class RoomListResponseDto(
    val items: List<RoomSummaryDto>,
    val total: Int,
    val limit: Int,
    val offset: Int,
    @Json(name = "has_more") val hasMore: Boolean
)

@JsonClass(generateAdapter = true)
data class BookingDto(
    val id: Int,
    @Json(name = "room_id") val roomId: Int,
    val title: String,
    @Json(name = "booked_by") val bookedBy: String,
    @Json(name = "start_time") val startTime: String,
    @Json(name = "end_time") val endTime: String,
    @Json(name = "attendees_count") val attendeesCount: Int,
    @Json(name = "created_at") val createdAt: String
)

@JsonClass(generateAdapter = true)
data class RoomDetailDto(
    val id: Int,
    @Json(name = "owner_id") val ownerId: Int,
    val name: String,
    val building: String,
    val capacity: Int,
    val equipment: String,
    @Json(name = "created_at") val createdAt: String,
    @Json(name = "updated_at") val updatedAt: String,
    val bookings: List<BookingDto>
)

@JsonClass(generateAdapter = true)
data class RoomCreateDto(
    val name: String,
    val building: String,
    val capacity: Int,
    val equipment: String
)

@JsonClass(generateAdapter = true)
data class RoomUpdateDto(
    val name: String? = null,
    val building: String? = null,
    val capacity: Int? = null,
    val equipment: String? = null
)

@JsonClass(generateAdapter = true)
data class BookingCreateDto(
    val title: String,
    @Json(name = "booked_by") val bookedBy: String,
    @Json(name = "start_time") val startTime: String,
    @Json(name = "end_time") val endTime: String,
    @Json(name = "attendees_count") val attendeesCount: Int
)

@JsonClass(generateAdapter = true)
data class BookingCreateResponseDto(
    val booking: BookingDto,
    val room: RoomDetailDto
)
