package com.example.micromobility.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.micromobility.core.location.LocationTracker
import com.example.micromobility.core.location.UserLocationState
import com.example.micromobility.domain.model.ActiveConnectionTarget
import com.example.micromobility.domain.model.Scooter
import com.example.micromobility.domain.model.ScooterReservation
import com.example.micromobility.domain.repository.FleetRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class MapDiscoveryUiState(
    val userLocation: UserLocationState = LocationTracker.defaultCityLocation(),
    val searchRadiusMeters: Int = 750,
    val nearbyScooters: List<Scooter> = emptyList(),
    val allScooters: List<Scooter> = emptyList(),
    val selectedScooterId: String? = null,
    val activeConnection: ActiveConnectionTarget = ActiveConnectionTarget.CentralServer(8081),
    val activeReservation: ScooterReservation? = null,
    val remainingReservationSeconds: Int = 0,
    val isLoading: Boolean = false,
    val snackbarMessage: String? = null
) {
    val selectedScooter: Scooter?
        get() = nearbyScooters.find { it.scooterId == selectedScooterId }
            ?: allScooters.find { it.scooterId == selectedScooterId }
}

class MapDiscoveryViewModel(
    private val userId: String,
    private val locationTracker: LocationTracker,
    private val fleetRepository: FleetRepository
) : ViewModel() {

    private val _userLocation = MutableStateFlow(LocationTracker.defaultCityLocation())
    private val _radiusMeters = MutableStateFlow(750)
    private val _selectedScooterId = MutableStateFlow<String?>(null)
    private val _remainingSeconds = MutableStateFlow(0)
    private val _isLoading = MutableStateFlow(false)
    private val _snackbarMessage = MutableStateFlow<String?>(null)

    private var timerJob: Job? = null

    val uiState: StateFlow<MapDiscoveryUiState> = combine(
        _userLocation,
        _radiusMeters,
        _selectedScooterId,
        fleetRepository.allScooters,
        fleetRepository.activeConnection,
        fleetRepository.activeReservation,
        _remainingSeconds,
        _isLoading,
        _snackbarMessage
    ) { values ->
        val loc = values[0] as UserLocationState
        val radius = values[1] as Int
        val selectedId = values[2] as String?
        @Suppress("UNCHECKED_CAST")
        val scooters = values[3] as List<Scooter>
        val conn = values[4] as ActiveConnectionTarget
        val reservation = values[5] as ScooterReservation?
        val remaining = values[6] as Int
        val loading = values[7] as Boolean
        val snackbar = values[8] as String?

        val effectiveSelectedId = if (selectedId != null && scooters.any { it.scooterId == selectedId }) {
            selectedId
        } else {
            scooters.firstOrNull()?.scooterId
        }

        MapDiscoveryUiState(
            userLocation = loc,
            searchRadiusMeters = radius,
            nearbyScooters = scooters,
            allScooters = scooters,
            selectedScooterId = effectiveSelectedId,
            activeConnection = conn,
            activeReservation = reservation,
            remainingReservationSeconds = remaining,
            isLoading = loading,
            snackbarMessage = snackbar
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = MapDiscoveryUiState()
    )

    init {
        viewModelScope.launch {
            fleetRepository.syncActiveReservation(userId)
            val active = fleetRepository.activeReservation.value
            if (active != null) {
                if (timerJob?.isActive != true) {
                    startCountdown(active.expiresAtEpochMillis)
                }
            } else {
                timerJob?.cancel()
                _remainingSeconds.value = 0
            }
        }
        refreshUserLocation()
    }

    fun refreshUserLocation() {
        viewModelScope.launch {
            val loc = locationTracker.fetchCurrentLocation()
            _userLocation.value = loc
            fetchFleetFromServer(loc.lat, loc.lon, _radiusMeters.value)
        }
    }

    fun setSearchRadius(radiusMeters: Int) {
        _radiusMeters.value = radiusMeters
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
            val result = fleetRepository.reserveScooter(scooter.scooterId, userId)
            _isLoading.value = false

            result.onSuccess { reservation ->
                startCountdown(reservation.expiresAtEpochMillis)
                _snackbarMessage.value = "Reserved ${reservation.scooterId} (${reservation.stationName})."
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Reservation failed."
                val loc = _userLocation.value
                fetchFleetFromServer(loc.lat, loc.lon, _radiusMeters.value)
            }
        }
    }

    fun cancelActiveReservation() {
        val reservation = uiState.value.activeReservation ?: return
        if (_isLoading.value) return

        viewModelScope.launch {
            _isLoading.value = true
            val result = fleetRepository.cancelReservation(reservation.scooterId, userId)
            _isLoading.value = false

            result.onSuccess {
                timerJob?.cancel()
                _remainingSeconds.value = 0
                _snackbarMessage.value = "Reservation cancelled. Back on Central Server :8081."
                val loc = _userLocation.value
                fetchFleetFromServer(loc.lat, loc.lon, _radiusMeters.value)
            }.onFailure { err ->
                _snackbarMessage.value = err.message ?: "Failed to cancel reservation."
            }
        }
    }

    fun onStartRideRequested() {
        val reservation = uiState.value.activeReservation
        val selected = uiState.value.selectedScooter
        val targetUrl = reservation?.stationUrl ?: selected?.stationUrl
        _snackbarMessage.value = if (targetUrl != null) {
            "Edge Station ride start (${targetUrl}api/v1/rides/start) is not connected yet."
        } else {
            "Select or reserve a scooter first."
        }
    }

    private fun startCountdown(expiresAtMillis: Long) {
        timerJob?.cancel()
        timerJob = viewModelScope.launch {
            while (true) {
                val leftSec = ((expiresAtMillis - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
                _remainingSeconds.value = leftSec
                if (leftSec == 0) {
                    cancelActiveReservation()
                    break
                }
                delay(1000L)
            }
        }
    }

    private suspend fun fetchFleetFromServer(lat: Double, lon: Double, radiusMeters: Int) {
        _isLoading.value = true
        val nearbyResult = fleetRepository.refreshNearbyScooters(lat, lon, radiusMeters)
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
            locationTracker: LocationTracker,
            fleetRepository: FleetRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return MapDiscoveryViewModel(userId, locationTracker, fleetRepository) as T
            }
        }
    }
}