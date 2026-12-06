package com.example.micromobility.domain.model

enum class ScooterStatus {
    AVAILABLE,
    RESERVED,
    MOVING,
    PAUSED,
    LOW_BATTERY,
    MAINTENANCE
}

sealed interface ActiveConnectionTarget {
    data class CentralServer(val port: Int = 8081) : ActiveConnectionTarget
    data class EdgeStationNode(
        val stationId: String,
        val stationName: String,
        val port: Int
    ) : ActiveConnectionTarget
}

data class Scooter(
    val scooterId: String,
    val model: String,
    val batteryLevel: Int,
    val status: ScooterStatus,
    val lat: Double,
    val lon: Double,
    val stationId: String,
    val stationName: String,
    val stationUrl: String,
    val stationPort: Int,
    val distanceFromUserMeters: Int = 0
)

data class ScooterReservation(
    val scooterId: String,
    val userId: String,
    val rideId: String? = null,
    val reservationStatus: String,
    val expiresInSeconds: Int,
    val expiresAtEpochMillis: Long,
    val stationId: String,
    val stationName: String,
    val stationUrl: String,
    val stationPort: Int,
    val message: String
)

data class RideHistoryItem(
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
    val fareCents: Int?
)