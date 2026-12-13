package com.example.micromobility.domain.model

enum class ActiveRideStatus {
    MOVING,
    PAUSED
}

data class RouteGeoPoint(
    val lat: Double,
    val lon: Double,
    val speedKmh: Double = 0.0,
    val batteryLevel: Int = 100,
    val timestampEpochMs: Long = 0L
)

data class ActiveRideSession(
    val rideId: String,
    val scooterId: String,
    val model: String,
    val userId: String,
    val stationId: String,
    val stationName: String,
    val stationPort: Int,
    val stationUrl: String,
    val status: ActiveRideStatus,
    val startedAtEpochMs: Long,
    val pausedAtEpochMs: Long? = null,
    val totalPauseSeconds: Long = 0L,
    val batteryLevel: Int = 90,
    val speedKmh: Double = 0.0,
    val currentLat: Double,
    val currentLon: Double,
    val routePoints: List<RouteGeoPoint> = emptyList()
)

data class ParkingComplianceVerdict(
    val compliant: Boolean,
    val violationType: String,
    val confidence: Double,
    val reasoning: String
)

data class RideCompletionReceipt(
    val rideId: String,
    val scooterId: String,
    val durationSeconds: Long,
    val distanceMeters: Long,
    val fareCents: Int,
    val parkingCompliance: ParkingComplianceVerdict
)