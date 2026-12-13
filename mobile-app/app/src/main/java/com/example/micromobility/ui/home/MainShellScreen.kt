package com.example.micromobility.ui.home

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.micromobility.core.media.ParkingPhotoProcessor
import com.example.micromobility.domain.model.UserSession
import com.example.micromobility.ui.history.RideHistoryScreen
import com.example.micromobility.ui.history.RideHistoryViewModel
import com.example.micromobility.ui.map.MapDiscoveryScreen
import com.example.micromobility.ui.map.MapDiscoveryViewModel
import com.example.micromobility.ui.ride.ActiveRideViewModel

private enum class HomeTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    MAP("Map", Icons.Rounded.Map, Icons.Outlined.Map, "nav_tab_map"),
    HISTORY("History", Icons.Rounded.History, Icons.Outlined.History, "nav_tab_history"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShellScreen(
    session: UserSession,
    mapViewModel: MapDiscoveryViewModel,
    activeRideViewModel: ActiveRideViewModel,
    rideHistoryViewModel: RideHistoryViewModel,
    photoProcessor: ParkingPhotoProcessor,
    onLogoutClick: () -> Unit
) {
    val mapUiState by mapViewModel.uiState.collectAsStateWithLifecycle()
    val rideUiState by activeRideViewModel.uiState.collectAsStateWithLifecycle()
    val historyUiState by rideHistoryViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var selectedTab by rememberSaveable { mutableStateOf(HomeTab.MAP) }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        mapViewModel.refreshUserLocation()
    }

    LaunchedEffect(Unit) {
        locationPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    LaunchedEffect(selectedTab) {
        if (selectedTab == HomeTab.HISTORY) {
            rideHistoryViewModel.loadHistory()
        }
    }

    LaunchedEffect(mapUiState.snackbarMessage) {
        val msg = mapUiState.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            mapViewModel.clearSnackbar()
        }
    }

    LaunchedEffect(rideUiState.snackbarMessage) {
        val msg = rideUiState.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            activeRideViewModel.clearSnackbar()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Micromobility",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = session.fullName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onLogoutClick,
                        modifier = Modifier.testTag("logout_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = "Sign out"
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                HomeTab.entries.forEach { tab ->
                    val selected = selectedTab == tab
                    NavigationBarItem(
                        selected = selected,
                        onClick = { selectedTab = tab },
                        icon = {
                            Icon(
                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                contentDescription = tab.label
                            )
                        },
                        label = { Text(tab.label) },
                        modifier = Modifier.testTag(tab.testTag)
                    )
                }
            }
        }
    ) { padding ->
        when (selectedTab) {
            HomeTab.MAP -> {
                MapDiscoveryScreen(
                    mapUiState = mapUiState,
                    rideUiState = rideUiState,
                    photoProcessor = photoProcessor,
                    onRefreshLocation = {
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION
                            )
                        )
                    },
                    onSelectRadius = mapViewModel::setSearchRadius,
                    onSelectScooter = mapViewModel::selectScooter,
                    onReserveClick = mapViewModel::reserveSelectedScooter,
                    onCancelReservationClick = mapViewModel::cancelActiveReservation,
                    onStartRideClick = { activeRideViewModel.startRide(mapUiState.selectedScooter) },
                    onPauseRideClick = activeRideViewModel::pauseRide,
                    onResumeRideClick = activeRideViewModel::resumeRide,
                    onEndRidePhotoClick = activeRideViewModel::openParkingCamera,
                    onCloseParkingCamera = activeRideViewModel::closeParkingCamera,
                    onSubmitParkingPhoto = activeRideViewModel::submitStopRidePhoto,
                    onDismissReceipt = {
                        val scooterId = rideUiState.completedReceipt?.scooterId
                        activeRideViewModel.dismissReceipt()
                        mapViewModel.refreshAfterRide(scooterId)
                    },
                    modifier = Modifier.padding(padding)
                )
            }

            HomeTab.HISTORY -> {
                RideHistoryScreen(
                    uiState = historyUiState,
                    onRefresh = rideHistoryViewModel::loadHistory,
                    modifier = Modifier.padding(padding)
                )
            }
        }
    }
}