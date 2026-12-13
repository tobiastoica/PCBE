package com.example.micromobility.data.remote.datasource

import com.example.micromobility.data.remote.api.CentralDiscoveryApi
import com.example.micromobility.data.remote.dto.ScooterNearbyDto
import kotlinx.coroutines.delay

class CentralDiscoveryDataSource(
    private val api: CentralDiscoveryApi
) {
    suspend fun fetchNearbyScooters(
        userLat: Double,
        userLon: Double,
        radiusMeters: Int
    ): Result<List<ScooterNearbyDto>> = safeApiCall(
        networkErrorMessage = "Cannot reach Central Server for nearby scooters.",
        httpErrorFallback = { code -> "Nearby query failed (HTTP $code)." },
        call = { api.getNearbyScooters(userLat, userLon, radiusMeters.toDouble()) }
    )

    suspend fun waitForScooterStatus(scooterId: String, expectedStatus: String) {
        repeat(5) {
            delay(250L)
            val res = runCatching { api.getScooterDetails(scooterId) }.getOrNull()
            if (res?.isSuccessful == true &&
                res.body()?.status.equals(expectedStatus, ignoreCase = true)
            ) {
                return
            }
        }
    }
}