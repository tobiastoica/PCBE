package com.example.micromobility.data.remote

import com.example.micromobility.data.remote.dto.*
import retrofit2.Response
import retrofit2.http.*

interface CentralApiService {

    @POST("api/v1/auth/login")
    suspend fun login(@Body request: LoginRequestDto): Response<AuthResponseDto>

    @POST("api/v1/auth/register")
    suspend fun register(@Body request: RegisterRequestDto): Response<AuthResponseDto>

    @GET("api/v1/auth/me")
    suspend fun getCurrentUser(
        @Header("Authorization") bearerToken: String
    ): Response<UserMeDto>

    @GET("api/v1/scooters/nearby")
    suspend fun getNearbyScooters(
        @Query("lat") lat: Double,
        @Query("lon") lon: Double,
        @Query("radiusMeters") radiusMeters: Double
    ): Response<List<ScooterNearbyDto>>

    @GET("api/v1/scooters/{id}")
    suspend fun getScooterDetails(@Path("id") scooterId: String): Response<ScooterNearbyDto>

    @POST("api/v1/rides/reserve")
    suspend fun reserveScooter(@Body request: ReservationRequestDto): Response<ScooterReservationDto>

    @POST("api/v1/rides/reserve/cancel")
    suspend fun cancelReservation(@Body request: ReservationRequestDto): Response<ScooterReservationDto>

    @GET("api/v1/users/{id}/rides")
    suspend fun getUserRides(@Path("id") userId: String): Response<List<RideHistoryDto>>
}