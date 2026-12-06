package com.example.micromobility.domain.repository

import com.example.micromobility.domain.model.ActiveConnectionTarget
import com.example.micromobility.domain.model.RideHistoryItem
import com.example.micromobility.domain.model.Scooter
import com.example.micromobility.domain.model.ScooterReservation
import kotlinx.coroutines.flow.StateFlow

interface FleetRepository {
    val allScooters: StateFlow<List<Scooter>>
    val activeConnection: StateFlow<ActiveConnectionTarget>
    val activeReservation: StateFlow<ScooterReservation?>

    suspend fun refreshNearbyScooters(userLat: Double, userLon: Double, radiusMeters: Int): Result<List<Scooter>>
    suspend fun syncActiveReservation(userId: String)
    suspend fun reserveScooter(scooterId: String, userId: String): Result<ScooterReservation>
    suspend fun cancelReservation(scooterId: String, userId: String): Result<Unit>
    suspend fun getUserRideHistory(userId: String): Result<List<RideHistoryItem>>
    suspend fun clearSessionState()
}