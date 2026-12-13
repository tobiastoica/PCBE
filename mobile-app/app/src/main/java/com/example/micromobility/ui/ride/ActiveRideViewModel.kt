package com.example.micromobility.ui.ride

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.micromobility.domain.common.Clock
import com.example.micromobility.domain.common.SystemClock
import com.example.micromobility.domain.model.ActiveConnectionTarget
import com.example.micromobility.domain.model.ActiveRideSession
import com.example.micromobility.domain.model.ActiveRideStatus
import com.example.micromobility.domain.model.RideCompletionReceipt
import com.example.micromobility.domain.model.Scooter
import com.example.micromobility.domain.policy.RidePolicies
import com.example.micromobility.domain.repository.EdgeRideRepository
import com.example.micromobility.domain.service.RideMetricsCalculator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private data class RideTickerState(
    val elapsedRideSeconds: Long = 0L,
    val remainingPauseSeconds: Int = 0,
    val estimatedFareCents: Int = 0
)

private data class LiveRideStreamState(
    val activeRide: ActiveRideSession?,
    val isSseConnected: Boolean,
    val activeConnection: ActiveConnectionTarget,
    val ticker: RideTickerState
)

private data class RideOverlayFlags(
    val isParkingCameraOpen: Boolean = false,
    val isLoading: Boolean = false,
    val snackbarMessage: String? = null
)

private data class RideModalState(
    val completedReceipt: RideCompletionReceipt?,
    val flags: RideOverlayFlags
)

data class ActiveRideUiState(
    val activeConnection: ActiveConnectionTarget = ActiveConnectionTarget.CentralServer(RidePolicies.CENTRAL_SERVER_PORT),
    val activeRide: ActiveRideSession? = null,
    val isSseConnected: Boolean = false,
    val elapsedRideSeconds: Long = 0L,
    val remainingPauseSeconds: Int = 0,
    val estimatedFareCents: Int = 0,
    val isParkingCameraOpen: Boolean = false,
    val completedReceipt: RideCompletionReceipt? = null,
    val isLoading: Boolean = false,
    val snackbarMessage: String? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
class ActiveRideViewModel(
    private val userId: String,
    private val edgeRideRepository: EdgeRideRepository,
    private val clock: Clock = SystemClock
) : ViewModel() {

    private val _rideTicker = MutableStateFlow(RideTickerState())
    private val _overlayFlags = MutableStateFlow(RideOverlayFlags())

    private val liveRideFlow = combine(
        edgeRideRepository.activeRide,
        edgeRideRepository.isSseConnected,
        edgeRideRepository.activeConnection,
        _rideTicker
    ) { ride, sseConnected, conn, ticker ->
        LiveRideStreamState(ride, sseConnected, conn, ticker)
    }

    private val modalFlow = combine(
        edgeRideRepository.completedReceipt,
        _overlayFlags
    ) { receipt, flags ->
        RideModalState(receipt, flags)
    }

    val uiState: StateFlow<ActiveRideUiState> = combine(
        liveRideFlow,
        modalFlow
    ) { live, modal ->
        ActiveRideUiState(
            activeConnection = live.activeConnection,
            activeRide = live.activeRide,
            isSseConnected = live.isSseConnected,
            elapsedRideSeconds = live.ticker.elapsedRideSeconds,
            remainingPauseSeconds = live.ticker.remainingPauseSeconds,
            estimatedFareCents = live.ticker.estimatedFareCents,
            isParkingCameraOpen = modal.flags.isParkingCameraOpen,
            completedReceipt = modal.completedReceipt,
            isLoading = modal.flags.isLoading,
            snackbarMessage = modal.flags.snackbarMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = ActiveRideUiState()
    )

    init {
        viewModelScope.launch {
            edgeRideRepository.activeRide
                .distinctUntilChangedBy {
                    it?.let { r -> "${r.rideId}_${r.status}_${r.pausedAtEpochMs}_${r.totalPauseSeconds}" }
                }
                .collectLatest { ride ->
                    if (ride == null) {
                        _rideTicker.value = RideTickerState()
                        _overlayFlags.value = _overlayFlags.value.copy(isParkingCameraOpen = false)
                        return@collectLatest
                    }

                    var pauseRefreshTriggered = false
                    while (true) {
                        val snapshot = computeTickerSnapshot(ride)
                        _rideTicker.value = snapshot

                        if (ride.status == ActiveRideStatus.PAUSED &&
                            snapshot.remainingPauseSeconds == 0 &&
                            !pauseRefreshTriggered
                        ) {
                            pauseRefreshTriggered = true
                            edgeRideRepository.refreshActiveRideStatus()
                        }
                        delay(1000L)
                    }
                }
        }
    }

    fun startRide(selectedScooter: Scooter?) {
        if (_overlayFlags.value.isLoading) return
        viewModelScope.launch {
            setLoading(true)
            val result = edgeRideRepository.startRide(userId = userId, selectedScooter = selectedScooter)
            setLoading(false)

            result.onSuccess { ride ->
                setSnackbar("Ride ${ride.rideId} started via ${ride.stationName}.")
            }.onFailure { err ->
                setSnackbar(err.message ?: "Failed to start ride.")
            }
        }
    }

    fun pauseRide() {
        if (_overlayFlags.value.isLoading) return
        viewModelScope.launch {
            setLoading(true)
            val result = edgeRideRepository.pauseRide()
            setLoading(false)

            result.onSuccess {
                setSnackbar("Ride paused. 60-minute pause timer active.")
            }.onFailure { err ->
                setSnackbar(err.message ?: "Failed to pause ride.")
            }
        }
    }

    fun resumeRide() {
        if (_overlayFlags.value.isLoading) return
        viewModelScope.launch {
            setLoading(true)
            val result = edgeRideRepository.resumeRide()
            setLoading(false)

            result.onSuccess {
                setSnackbar("Ride resumed.")
            }.onFailure { err ->
                setSnackbar(err.message ?: "Failed to resume ride.")
            }
        }
    }

    fun openParkingCamera() {
        if (edgeRideRepository.activeRide.value == null) return
        _overlayFlags.value = _overlayFlags.value.copy(isParkingCameraOpen = true)
    }

    fun closeParkingCamera() {
        _overlayFlags.value = _overlayFlags.value.copy(isParkingCameraOpen = false)
    }

    fun submitStopRidePhoto(photoBytes: ByteArray, filename: String) {
        val ride = edgeRideRepository.activeRide.value ?: return
        if (_overlayFlags.value.isLoading) return

        viewModelScope.launch {
            setLoading(true)
            val result = edgeRideRepository.stopRideWithPhoto(
                lat = ride.currentLat,
                lon = ride.currentLon,
                photoBytes = photoBytes,
                filename = filename
            )
            setLoading(false)

            result.onSuccess {
                _overlayFlags.value = _overlayFlags.value.copy(isParkingCameraOpen = false)
            }.onFailure { err ->
                setSnackbar(err.message ?: "Failed to stop ride.")
            }
        }
    }

    fun dismissReceipt() {
        edgeRideRepository.dismissCompletedReceipt()
    }

    fun clearSnackbar() {
        setSnackbar(null)
    }

    private fun computeTickerSnapshot(ride: ActiveRideSession): RideTickerState {
        val now = clock.nowEpochMillis()
        val totalElapsedSec = ((now - ride.startedAtEpochMs) / 1000L).coerceAtLeast(0L)
        val currentPauseDeltaSec = if (ride.status == ActiveRideStatus.PAUSED && ride.pausedAtEpochMs != null) {
            ((now - ride.pausedAtEpochMs) / 1000L).coerceAtLeast(0L)
        } else {
            0L
        }
        val totalPauseSec = ride.totalPauseSeconds + currentPauseDeltaSec
        val activeSec = (totalElapsedSec - totalPauseSec).coerceAtLeast(0L)
        val estFare = RideMetricsCalculator.estimateFareCents(activeSec, totalPauseSec)

        val pauseRemainingSec = if (ride.status == ActiveRideStatus.PAUSED && ride.pausedAtEpochMs != null) {
            val pauseExpiresAt = ride.pausedAtEpochMs + RidePolicies.MAX_PAUSE_HOLD_MILLIS
            ((pauseExpiresAt - now) / 1000L).toInt().coerceAtLeast(0)
        } else {
            0
        }

        return RideTickerState(
            elapsedRideSeconds = totalElapsedSec,
            remainingPauseSeconds = pauseRemainingSec,
            estimatedFareCents = estFare
        )
    }

    private fun setLoading(loading: Boolean) {
        _overlayFlags.value = _overlayFlags.value.copy(isLoading = loading)
    }

    private fun setSnackbar(message: String?) {
        _overlayFlags.value = _overlayFlags.value.copy(snackbarMessage = message)
    }

    companion object {
        fun provideFactory(
            userId: String,
            edgeRideRepository: EdgeRideRepository,
            clock: Clock = SystemClock
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ActiveRideViewModel(userId, edgeRideRepository, clock) as T
            }
        }
    }
}