package com.example.micromobility.data.repository

import com.example.micromobility.data.mapper.toDomain
import com.example.micromobility.data.remote.config.EndpointConfig
import com.example.micromobility.data.remote.datasource.CentralDiscoveryDataSource
import com.example.micromobility.domain.model.Scooter
import com.example.micromobility.domain.repository.ScooterDiscoveryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class RemoteScooterDiscoveryRepository(
    private val dataSource: CentralDiscoveryDataSource,
    private val endpointConfig: EndpointConfig
) : ScooterDiscoveryRepository {

    private val _nearbyScooters = MutableStateFlow<List<Scooter>>(emptyList())
    override val nearbyScooters: StateFlow<List<Scooter>> = _nearbyScooters.asStateFlow()

    override suspend fun refreshNearbyScooters(
        userLat: Double,
        userLon: Double,
        radiusMeters: Int
    ): Result<List<Scooter>> {
        return dataSource.fetchNearbyScooters(userLat, userLon, radiusMeters)
            .map { dtos -> dtos.map { it.toDomain(endpointConfig::resolveEdgeBaseUrl) } }
            .onSuccess { mapped -> _nearbyScooters.value = mapped }
    }

    override suspend fun waitForScooterAvailable(scooterId: String) {
        dataSource.waitForScooterStatus(scooterId, "AVAILABLE")
    }

    override fun removeScooterOptimistically(scooterId: String) {
        _nearbyScooters.update { list -> list.filterNot { it.scooterId == scooterId } }
    }

    override fun clear() {
        _nearbyScooters.value = emptyList()
    }
}