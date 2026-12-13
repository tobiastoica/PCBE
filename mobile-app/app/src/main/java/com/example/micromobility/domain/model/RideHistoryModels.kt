package com.example.micromobility.domain.model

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