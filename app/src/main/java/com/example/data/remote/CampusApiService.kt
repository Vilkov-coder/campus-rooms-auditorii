package com.example.data.remote

import com.example.data.model.BookingCreateDto
import com.example.data.model.BookingCreateResponseDto
import com.example.data.model.LoginRequestDto
import com.example.data.model.LoginResponseDto
import com.example.data.model.LogoutResponseDto
import com.example.data.model.RoomCreateDto
import com.example.data.model.RoomDetailDto
import com.example.data.model.RoomListResponseDto
import com.example.data.model.RoomUpdateDto
import com.example.data.model.UserDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface CampusApiService {

    @POST("auth/login")
    suspend fun login(@Body body: LoginRequestDto): Response<LoginResponseDto>

    @GET("auth/me")
    suspend fun me(): Response<UserDto>

    @POST("auth/logout")
    suspend fun logout(
        @retrofit2.http.Header("Authorization") authorization: String? = null
    ): Response<LogoutResponseDto>

    @GET("rooms")
    suspend fun listRooms(
        @Query("search") search: String? = null,
        @Query("building") building: String? = null,
        @Query("min_capacity") minCapacity: Int? = null,
        @Query("limit") limit: Int = 10,
        @Query("offset") offset: Int = 0
    ): Response<RoomListResponseDto>

    @GET("rooms/{id}")
    suspend fun getRoom(@Path("id") roomId: Int): Response<RoomDetailDto>

    @POST("rooms")
    suspend fun createRoom(@Body body: RoomCreateDto): Response<RoomDetailDto>

    @PATCH("rooms/{id}")
    suspend fun updateRoom(
        @Path("id") roomId: Int,
        @Body body: RoomUpdateDto
    ): Response<RoomDetailDto>

    @DELETE("rooms/{id}")
    suspend fun deleteRoom(@Path("id") roomId: Int): Response<Unit>

    @POST("rooms/{id}/bookings")
    suspend fun createBooking(
        @Path("id") roomId: Int,
        @Body body: BookingCreateDto
    ): Response<BookingCreateResponseDto>

    @DELETE("rooms/{id}/bookings/{bookingId}")
    suspend fun deleteBooking(
        @Path("id") roomId: Int,
        @Path("bookingId") bookingId: Int
    ): Response<RoomDetailDto>
}
