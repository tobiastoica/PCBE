package com.example.micromobility.data.remote.dto

data class EdgeReserveRequestDto(
    val scooterId: String,
    val userId: String
)

data class EdgeReservationResponseDto(
    val rideId: String?,
    val scooterId: String,
    val reservationStatus: String,
    val reservedForUserId: String?,
    val stationId: String?,
    val stationUrl: String?,
    val expiresInSeconds: Int,
    val message: String?
)

data class EdgeRideActionRequestDto(
    val rideId: String
)

data class EdgeRideResponseDto(
    val rideId: String,
    val scooterId: String,
    val userId: String,
    val status: String,
    val reservedAt: String?,
    val startedAt: String?,
    val pausedAt: String?,
    val completedAt: String?,
    val totalPauseSeconds: Long?,
    val fareCents: Int?,
    val isCompliantParking: Boolean?,
    val violationReason: String?,
    val durationSeconds: Long?,
    val message: String?
)

data class EdgeTelemetryDto(
    val rideId: String,
    val scooterId: String,
    val lat: Double,
    val lon: Double,
    val speed: Double,
    val batteryLevel: Int,
    val timestamp: String
)

data class EdgeParkingComplianceDto(
    val compliant: Boolean,
    val violationType: String?,
    val confidence: Double,
    val reasoning: String?
)

data class EdgeRideStopResponseDto(
    val rideId: String,
    val status: String,
    val durationSeconds: Long,
    val distanceMeters: Long,
    val fareCents: Int,
    val parkingCompliance: EdgeParkingComplianceDto?
)