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
    val message: String,
    val model: String = "Ninebot Max G2",
    val batteryLevel: Int = 90,
    val lat: Double? = null,
    val lon: Double? = null
)