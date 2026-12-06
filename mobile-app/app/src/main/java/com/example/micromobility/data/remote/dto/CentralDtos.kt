package com.example.micromobility.data.remote.dto

data class LoginRequestDto(
    val username: String,
    val password: String
)

data class RegisterRequestDto(
    val username: String,
    val password: String,
    val fullName: String
)

data class AuthResponseDto(
    val token: String,
    val type: String?,
    val username: String,
    val role: String?,
    val fullName: String?,
    val expiresIn: Long?
)

data class UserMeDto(
    val userId: String,
    val username: String,
    val role: String?,
    val fullName: String?
)

data class ScooterNearbyDto(
    val scooterId: String,
    val model: String,
    val batteryLevel: Int,
    val status: String,
    val lat: Double,
    val lon: Double,
    val stationId: String?,
    val stationName: String?,
    val stationUrl: String?,
    val stationPort: Int?,
    val distanceMeters: Int?
)

data class ReservationRequestDto(
    val userId: String,
    val scooterId: String
)

data class ScooterReservationDto(
    val scooterId: String,
    val rideId: String? = null,
    val userId: String?,
    val reservationStatus: String,
    val expiresInSeconds: Int,
    val stationId: String?,
    val stationName: String?,
    val stationUrl: String?,
    val publicStationUrl: String? = null,
    val stationPort: Int?,
    val message: String?
)

data class RideHistoryDto(
    val rideId: String,
    val scooterId: String,
    val userId: String,
    val startTime: String,
    val endTime: String?,
    val startLat: Double,
    val startLon: Double,
    val endLat: Double?,
    val endLon: Double?,
    val photoUrl: String?,
    val isCompliantParking: Boolean?,
    val parkingViolationReason: String?,
    val fareCents: Int?,
    val routeTrace: String?,
    val createdAt: String?
)