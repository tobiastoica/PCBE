package com.example.micromobility.ui.map

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.micromobility.core.media.ParkingPhotoProcessor
import com.example.micromobility.domain.model.ActiveRideStatus
import com.example.micromobility.ui.components.ConnectionBanner
import com.example.micromobility.ui.components.map.OsmMapCanvas
import com.example.micromobility.ui.map.components.DiscoveryDeck
import com.example.micromobility.ui.map.components.RadiusSelectorRow
import com.example.micromobility.ui.ride.ActiveRideDeck
import com.example.micromobility.ui.ride.ActiveRideUiState
import com.example.micromobility.ui.ride.ParkingCameraDialog
import com.example.micromobility.ui.ride.RideReceiptDialog

@Composable
fun MapDiscoveryScreen(
    mapUiState: MapDiscoveryUiState,
    rideUiState: ActiveRideUiState,
    photoProcessor: ParkingPhotoProcessor,
    onRefreshLocation: () -> Unit,
    onSelectRadius: (Int) -> Unit,
    onSelectScooter: (String) -> Unit,
    onReserveClick: () -> Unit,
    onCancelReservationClick: () -> Unit,
    onStartRideClick: () -> Unit,
    onPauseRideClick: () -> Unit,
    onResumeRideClick: () -> Unit,
    onEndRidePhotoClick: () -> Unit,
    onCloseParkingCamera: () -> Unit,
    onSubmitParkingPhoto: (ByteArray, String) -> Unit,
    onDismissReceipt: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeRide = rideUiState.activeRide
    val activeReservation = mapUiState.activeReservation
    val isLoading = mapUiState.isLoading || rideUiState.isLoading

    val edgeSubtitle = when {
        activeRide != null && activeRide.status == ActiveRideStatus.PAUSED ->
            "Ride paused • Exclusive link with ${activeRide.stationName}"
        activeRide != null && rideUiState.isSseConnected ->
            "Live SSE telemetry • Exclusive link with ${activeRide.stationName}"
        activeRide != null ->
            "Reconnecting SSE • ${activeRide.stationName}"
        activeReservation != null ->
            "Reserved • Exclusive link with ${activeReservation.stationName}"
        else -> null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .testTag("map_discovery_screen")
    ) {
        OsmMapCanvas(
            userLat = mapUiState.userLocation.lat,
            userLon = mapUiState.userLocation.lon,
            searchRadiusMeters = mapUiState.searchRadiusMeters,
            scooters = mapUiState.nearbyScooters,
            selectedScooterId = mapUiState.selectedScooterId,
            reservedScooter = activeReservation,
            activeRide = activeRide,
            onSelectScooter = onSelectScooter,
            modifier = Modifier.fillMaxSize()
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ConnectionBanner(
                activeConnection = rideUiState.activeConnection,
                locationLabel = mapUiState.userLocation.label,
                isRealGpsFix = mapUiState.userLocation.isRealGpsFix,
                edgeSubtitle = edgeSubtitle,
                onRefreshLocation = onRefreshLocation
            )

            if (activeRide == null && activeReservation == null) {
                RadiusSelectorRow(
                    selectedRadius = mapUiState.searchRadiusMeters,
                    scooterCount = mapUiState.nearbyScooters.size,
                    onSelectRadius = onSelectRadius
                )
            }

            if (isLoading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 600.dp)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            if (activeRide != null) {
                ActiveRideDeck(
                    ride = activeRide,
                    isSseConnected = rideUiState.isSseConnected,
                    elapsedSeconds = rideUiState.elapsedRideSeconds,
                    remainingPauseSeconds = rideUiState.remainingPauseSeconds,
                    estimatedFareCents = rideUiState.estimatedFareCents,
                    isLoading = isLoading,
                    onPauseClick = onPauseRideClick,
                    onResumeClick = onResumeRideClick,
                    onEndRidePhotoClick = onEndRidePhotoClick
                )
            } else {
                DiscoveryDeck(
                    nearbyScooters = mapUiState.nearbyScooters,
                    selectedScooter = mapUiState.selectedScooter,
                    activeReservation = activeReservation,
                    remainingReservationSeconds = mapUiState.remainingReservationSeconds,
                    isLoading = isLoading,
                    onSelectScooter = onSelectScooter,
                    onReserveClick = onReserveClick,
                    onCancelReservationClick = onCancelReservationClick,
                    onStartRideClick = onStartRideClick
                )
            }
        }
    }

    if (rideUiState.isParkingCameraOpen && activeRide != null) {
        ParkingCameraDialog(
            rideId = activeRide.rideId,
            scooterId = activeRide.scooterId,
            isUploading = rideUiState.isLoading,
            photoProcessor = photoProcessor,
            onDismiss = onCloseParkingCamera,
            onSubmitPhoto = onSubmitParkingPhoto
        )
    }

    rideUiState.completedReceipt?.let { receipt ->
        RideReceiptDialog(
            receipt = receipt,
            onDoneClick = onDismissReceipt
        )
    }
}