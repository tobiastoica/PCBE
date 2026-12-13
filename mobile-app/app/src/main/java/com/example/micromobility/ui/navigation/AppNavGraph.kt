package com.example.micromobility.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.micromobility.di.AppContainer
import com.example.micromobility.ui.auth.AuthViewModel
import com.example.micromobility.ui.auth.LoginScreen
import com.example.micromobility.ui.auth.RegisterScreen
import com.example.micromobility.ui.history.RideHistoryViewModel
import com.example.micromobility.ui.home.MainShellScreen
import com.example.micromobility.ui.map.MapDiscoveryViewModel
import com.example.micromobility.ui.ride.ActiveRideViewModel

private object Routes {
    const val LOGIN = "login"
    const val REGISTER = "register"
    const val HOME = "home"
}

@Composable
fun AppNavGraph(container: AppContainer) {
    val sessionViewModel: AppSessionViewModel = viewModel(
        factory = AppSessionViewModel.provideFactory(
            authSessionStore = container.authSessionStore,
            authRepository = container.authRepository,
            edgeRideRepository = container.edgeRideRepository,
            scooterDiscoveryRepository = container.scooterDiscoveryRepository
        )
    )
    val gateState by sessionViewModel.gateState.collectAsStateWithLifecycle()

    if (gateState is AuthGateState.Loading) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    val navController = rememberNavController()
    val startDestination = remember {
        if (gateState is AuthGateState.Authenticated) Routes.HOME else Routes.LOGIN
    }

    LaunchedEffect(gateState) {
        val currentRoute = navController.currentBackStackEntry?.destination?.route ?: return@LaunchedEffect
        when (gateState) {
            is AuthGateState.Authenticated -> if (currentRoute != Routes.HOME) {
                navController.navigate(Routes.HOME) {
                    popUpTo(0) { inclusive = true }
                }
            }
            AuthGateState.Unauthenticated -> if (currentRoute == Routes.HOME) {
                navController.navigate(Routes.LOGIN) {
                    popUpTo(0) { inclusive = true }
                }
            }
            AuthGateState.Loading -> Unit
        }
    }

    NavHost(
        navController = navController,
        startDestination = startDestination
    ) {
        composable(Routes.LOGIN) {
            val viewModel: AuthViewModel = viewModel(
                factory = AuthViewModel.provideFactory(
                    authRepository = container.authRepository,
                    isDemoLoginEnabled = container.isDebugBuild
                )
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            LoginScreen(
                uiState = uiState,
                onEmailChange = viewModel::onEmailChange,
                onPasswordChange = viewModel::onPasswordChange,
                onLoginClick = viewModel::login,
                isDemoLoginEnabled = viewModel.isDemoLoginEnabled,
                onDemoLoginClick = viewModel::loginAsDefaultRider,
                onNavigateToRegister = {
                    viewModel.clearFormErrors()
                    navController.navigate(Routes.REGISTER)
                }
            )
        }

        composable(Routes.REGISTER) {
            val viewModel: AuthViewModel = viewModel(
                factory = AuthViewModel.provideFactory(container.authRepository)
            )
            val uiState by viewModel.uiState.collectAsStateWithLifecycle()

            RegisterScreen(
                uiState = uiState,
                onFullNameChange = viewModel::onFullNameChange,
                onEmailChange = viewModel::onEmailChange,
                onPasswordChange = viewModel::onPasswordChange,
                onConfirmPasswordChange = viewModel::onConfirmPasswordChange,
                onRegisterClick = viewModel::register,
                onNavigateBackToLogin = {
                    viewModel.clearFormErrors()
                    navController.popBackStack()
                }
            )
        }

        composable(Routes.HOME) {
            val session = (gateState as? AuthGateState.Authenticated)?.session
            if (session != null) {
                val mapViewModel: MapDiscoveryViewModel = viewModel(
                    factory = MapDiscoveryViewModel.provideFactory(
                        userId = session.userId,
                        locationProvider = container.locationProvider,
                        scooterDiscoveryRepository = container.scooterDiscoveryRepository,
                        edgeRideRepository = container.edgeRideRepository,
                        clock = container.clock
                    )
                )
                val activeRideViewModel: ActiveRideViewModel = viewModel(
                    factory = ActiveRideViewModel.provideFactory(
                        userId = session.userId,
                        edgeRideRepository = container.edgeRideRepository,
                        clock = container.clock
                    )
                )
                val rideHistoryViewModel: RideHistoryViewModel = viewModel(
                    factory = RideHistoryViewModel.provideFactory(
                        userId = session.userId,
                        rideHistoryRepository = container.rideHistoryRepository
                    )
                )
                MainShellScreen(
                    session = session,
                    mapViewModel = mapViewModel,
                    activeRideViewModel = activeRideViewModel,
                    rideHistoryViewModel = rideHistoryViewModel,
                    photoProcessor = container.parkingPhotoProcessor,
                    onLogoutClick = sessionViewModel::logout
                )
            }
        }
    }
}