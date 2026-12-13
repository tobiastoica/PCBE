package com.example.micromobility.domain.location

data class UserLocationState(
    val lat: Double,
    val lon: Double,
    val isRealGpsFix: Boolean,
    val label: String
)

interface LocationProvider {
    fun hasLocationPermission(): Boolean
    suspend fun fetchCurrentLocation(): UserLocationState
}

object LocationDefaults {
    const val DEFAULT_LAT = 45.7537
    const val DEFAULT_LON = 21.2257

    fun defaultCityLocation(label: String = "Timișoara Center (Demo)"): UserLocationState {
        return UserLocationState(
            lat = DEFAULT_LAT,
            lon = DEFAULT_LON,
            isRealGpsFix = false,
            label = label
        )
    }
}