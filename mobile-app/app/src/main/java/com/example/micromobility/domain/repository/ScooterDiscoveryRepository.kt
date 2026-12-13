package com.example.micromobility.domain.repository

import com.example.micromobility.domain.model.Scooter
import kotlinx.coroutines.flow.StateFlow

interface ScooterDiscoveryRepository {
    val nearbyScooters: StateFlow<List<Scooter>>
    suspend fun refreshNearbyScooters(userLat: Double, userLon: Double, radiusMeters: Int): Result<List<Scooter>>
    suspend fun waitForScooterAvailable(scooterId: String)
    fun removeScooterOptimistically(scooterId: String)
    fun clear()
}