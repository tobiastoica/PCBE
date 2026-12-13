package com.example.micromobility.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.micromobility.domain.common.Clock
import com.example.micromobility.domain.common.SystemClock
import com.example.micromobility.domain.location.LocationDefaults
import com.example.micromobility.domain.location.LocationProvider
import com.example.micromobility.domain.location.UserLocationState
import com.example.micromobility.domain.model.Scooter
import com.example.micromobility.domain.model.ScooterReservation
import com.example.micromobility.domain.repository.EdgeRideRepository
import com.example.micromobility.domain.repository.ScooterDiscoveryRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private data class DiscoveryMapState(
    val userLocation: UserLocationState,
    val searchRadiusMeters: Int,
    val selectedScooterId: String?,
    val nearbyScooters: List<Scooter>
)

private data class ReservationBannerState(
    val activeReservation: ScooterReservation?,
    val remainingReservationSeconds: Int,
    val isLoading: Boolean,
    val snackbarMessage: String?
)

data class MapDiscoveryUiState(
    val userLocation: UserLocationState = LocationDefaults.defaultCityLocation(),
    val searchRadiusMeters: Int = 750,
    val nearbyScooters: List<Scooter> = emptyList(),
    val selectedScooterId: String? = null,
    val activeReservation: ScooterReservation? = null,
    val remainingReservationSeconds: Int = 0,
    val isLoading: Boolean = false,
    val snackbarMessage: String? = null
) {
    val selectedScooter: Scooter?
        get() = nearbyScooters.find { it.scooterId == selectedScooterId }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MapDiscoveryViewModel(
    private val userId: String,
    private val locationProvider: LocationProvider,
    private val scooterDiscoveryRepository: ScooterDiscoveryRepository,
    private val edgeRideRepository: EdgeRideRepository,
    private val clock: Clock = SystemClock
) : ViewModel() {

    private val _userLocation = MutableStateFlow(LocationDefaults.defaultCityLocation())
    private val _radiusMeters = MutableStateFlow(750)
    private val _selectedScooterId = MutableStateFlow<String?>(null)
    private val _remainingSeconds = MutableStateFlow(0)
    private val _isLoading = MutableStateFlow(false)
    private val _snackbarMessage = MutableStateFlow<String?>(null)

    private val discoveryMapFlow = combine(
        _userLocation,
        _radiusMeters,
        _selectedScooterId,
        scooterDiscoveryRepository.nearbyScooters
    ) { loc, radius, selectedId, scooters ->
        val effectiveSelectedId = if (selectedId != null && scooters.any { it.scooterId == selectedId }) {
            selectedId
        } else {
            scooters.firstOrNull()?.scooterId
        }
        DiscoveryMapState(loc, radius, effectiveSelectedId, scooters)
    }

    private val reservationFlow = combine(
        edgeRideRepository.activeReservation,
        _remainingSeconds,
        _isLoading,
        _snackbarMessage
    ) { reservation, remainingSec, loading, snackbar ->
        ReservationBannerState(reservation, remainingSec, loading, snackbar)
    }

    val uiState: StateFlow<MapDiscoveryUiState> = combine(
        discoveryMapFlow,
        reservationFlow
    ) { discovery, resState ->
        MapDiscoveryUiState(
            userLocation = discovery.userLocation,
            searchRadiusMeters = discovery.searchRadiusMeters,
            nearbyScooters = discovery.nearbyScooters,
            selectedScooterId = discovery.selectedScooterId,
            activeReservation = resState.activeReservation,
            remainingReservationSeconds = resState.remainingReservationSeconds,
            isLoading = resState.isLoading,
            snackbarMessage = resState.snackbarMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = MapDiscoveryUiState()
    )

    private val initialSyncJob: Job

    init {
        viewModelScope.launch {
            edgeRideRepository.activeRide.collect { ride ->
                if (ride != null) {
                    _remainingSeconds.value = 0
                    scooterDiscoveryRepository.removeScooterOptimistically(ride.scooterId)
                }
            }
        }

        viewModelScope.launch {
            combine(
                edgeRideRepository.activeReservation,
                edgeRideRepository.activeRide
            ) { reservation, ride ->
                if (ride == null) reservation else null
            }
                .distinctUntilChangedBy { res ->
                    res?.let { "${it.scooterId}_${it.expiresAtEpochMillis}" }
                }
                .collectLatest { reservation ->
                    if (reservation == null) {
                        _remainingSeconds.value = 0
                        return@collectLatest
                    }
                    while (true) {
                        val leftSec = ((reservation.expiresAtEpochMillis - clock.nowEpochMillis()) / 1000L)
                            .toInt()
                            .coerceAtLeast(0)
                        _remainingSeconds.value = leftSec
                        if (leftSec == 0) {
                            cancelActiveReservation()
                            break
                        }
                        delay(1000L)
                    }
                }
        }

        initialSyncJob = viewModelScope.launch {
            edgeRideRepository.syncActiveSession(userId)
            loadLocationAndFleetIfIdle()
        }
    }

    fun refreshUserLocation() {
        viewModelScope.launch {
            initialSyncJob.join()
            loadLocationAndFleetIfIdle()
        }
    }

    private suspend fun loadLocationAndFleetIfIdle() {
        val loc = locationProvider.fetchCurrentLocation()
        _userLocation.value = loc
        if (edgeRideRepository.activeRide.value == null &&
            edgeRideRepository.activeReservation.value == null
        ) {
            fetchFleetFromServer(loc.lat, loc.lon, _radiusMeters.value)
        }
    }

    fun setSearchRadius(radiusMeters: Int) {
        _radiusMeters.value = radiusMeters
        if (edgeRideRepository.activeRide.value != null ||
            edgeRideRepository.activeReservation.value != null
        ) {
            return
        }
        val loc = _userLocation.value
        viewModelScope.launch {
            fetchFleetFromServer(loc.lat, loc.lon, radiusMeters)
        }
    }

    fun selectScooter(scooterId: String?) {
        _selectedScooterId.value = scooterId
    }

    fun reserveSelectedScooter() {
        val scooter = uiState.value.selectedScooter ?: return
        if (_isLoading.value) return

        viewModelScope.launch {
            _isLoading.value = true
            val result = edgeRideRepository.reserveScooter(scooter, userId)
            _isLoading.value = false

            result.onSuccess { reservation ->
                scooterDiscoveryRepository.removeScooterOptimistically(scooter.scooterId)
                _snackbarMessage.value =
                    "Reserved ${reservation.scooterId} on ${reservation.stationName} (:${reservation.stationPort})."
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Reservation failed."
                val loc = _userLocation.value
                fetchFleetFromServer(loc.lat, loc.lon, _radiusMeters.value)
            }
        }
    }

    fun cancelActiveReservation() {
        val reservation = uiState.value.activeReservation
            ?: edgeRideRepository.activeReservation.value
            ?: return
        if (_isLoading.value) return

        viewModelScope.launch {
            _isLoading.value = true
            val result = edgeRideRepository.cancelReservation(reservation, userId)
            if (result.isSuccess) {
                _snackbarMessage.value = "Reservation cancelled. Back on Central Server :8081."
                scooterDiscoveryRepository.waitForScooterAvailable(reservation.scooterId)
                val loc = _userLocation.value
                scooterDiscoveryRepository.refreshNearbyScooters(loc.lat, loc.lon, _radiusMeters.value)
                    .exceptionOrNull()?.let { _snackbarMessage.value = it.message }
            } else {
                _snackbarMessage.value = result.exceptionOrNull()?.message ?: "Failed to cancel reservation."
            }
            _isLoading.value = false
        }
    }

    fun refreshAfterRide(scooterId: String?) {
        val loc = _userLocation.value
        viewModelScope.launch {
            _isLoading.value = true
            if (!scooterId.isNullOrBlank()) {
                scooterDiscoveryRepository.waitForScooterAvailable(scooterId)
            }
            val result = scooterDiscoveryRepository.refreshNearbyScooters(loc.lat, loc.lon, _radiusMeters.value)
            _isLoading.value = false
            result.exceptionOrNull()?.let { _snackbarMessage.value = it.message }
        }
    }

    private suspend fun fetchFleetFromServer(lat: Double, lon: Double, radiusMeters: Int) {
        _isLoading.value = true
        val nearbyResult = scooterDiscoveryRepository.refreshNearbyScooters(lat, lon, radiusMeters)
        _isLoading.value = false

        nearbyResult.exceptionOrNull()?.let { error ->
            _snackbarMessage.value = error.message
        }
    }

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    companion object {
        fun provideFactory(
            userId: String,
            locationProvider: LocationProvider,
            scooterDiscoveryRepository: ScooterDiscoveryRepository,
            edgeRideRepository: EdgeRideRepository,
            clock: Clock = SystemClock
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return MapDiscoveryViewModel(
                    userId = userId,
                    locationProvider = locationProvider,
                    scooterDiscoveryRepository = scooterDiscoveryRepository,
                    edgeRideRepository = edgeRideRepository,
                    clock = clock
                ) as T
            }
        }
    }
}