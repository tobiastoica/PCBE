package com.example.micromobility.di

import android.content.Context
import com.example.micromobility.BuildConfig
import com.example.micromobility.core.location.LocationTracker
import com.example.micromobility.core.media.ParkingPhotoProcessor
import com.example.micromobility.data.local.DataStoreActiveRideStore
import com.example.micromobility.data.local.DataStoreAuthSessionStore
import com.example.micromobility.data.remote.api.CentralAuthApi
import com.example.micromobility.data.remote.api.CentralDiscoveryApi
import com.example.micromobility.data.remote.api.CentralHistoryApi
import com.example.micromobility.data.remote.config.EdgeStationClientManager
import com.example.micromobility.data.remote.config.EndpointConfig
import com.example.micromobility.data.remote.config.NetworkModule
import com.example.micromobility.data.remote.datasource.CentralDiscoveryDataSource
import com.example.micromobility.data.remote.datasource.CentralHistoryDataSource
import com.example.micromobility.data.remote.datasource.EdgeRideDataSource
import com.example.micromobility.data.remote.sse.RideTelemetryCoordinator
import com.example.micromobility.data.repository.RemoteAuthRepository
import com.example.micromobility.data.repository.RemoteEdgeRideRepository
import com.example.micromobility.data.repository.RemoteRideHistoryRepository
import com.example.micromobility.data.repository.RemoteScooterDiscoveryRepository
import com.example.micromobility.domain.common.Clock
import com.example.micromobility.domain.common.SystemClock
import com.example.micromobility.domain.location.LocationProvider
import com.example.micromobility.domain.repository.AuthRepository
import com.example.micromobility.domain.repository.EdgeRideRepository
import com.example.micromobility.domain.repository.RideHistoryRepository
import com.example.micromobility.domain.repository.ScooterDiscoveryRepository
import com.example.micromobility.domain.session.ActiveRideStore
import com.example.micromobility.domain.session.AuthSessionStore
import com.example.micromobility.domain.session.TokenProvider

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val isDebugBuild: Boolean = BuildConfig.DEBUG
    val clock: Clock = SystemClock
    val endpointConfig = EndpointConfig(BuildConfig.CENTRAL_BASE_URL)
    val authSessionStore: AuthSessionStore = DataStoreAuthSessionStore(appContext)
    val activeRideStore: ActiveRideStore = DataStoreActiveRideStore(appContext)
    val parkingPhotoProcessor: ParkingPhotoProcessor by lazy { ParkingPhotoProcessor() }

    private val tokenProvider = TokenProvider { authSessionStore.session.value?.accessToken }

    private val centralRetrofit by lazy {
        NetworkModule.createCentralRetrofit(endpointConfig, tokenProvider)
    }

    private val edgeStationClientManager: EdgeStationClientManager by lazy {
        NetworkModule.createEdgeStationClientManager(endpointConfig)
    }

    val authRepository: AuthRepository by lazy {
        RemoteAuthRepository(
            api = centralRetrofit.create(CentralAuthApi::class.java),
            authSessionStore = authSessionStore
        )
    }

    val scooterDiscoveryRepository: ScooterDiscoveryRepository by lazy {
        RemoteScooterDiscoveryRepository(
            dataSource = CentralDiscoveryDataSource(centralRetrofit.create(CentralDiscoveryApi::class.java)),
            endpointConfig = endpointConfig
        )
    }

    val edgeRideRepository: EdgeRideRepository by lazy {
        RemoteEdgeRideRepository(
            edgeDataSource = EdgeRideDataSource(edgeStationClientManager),
            telemetryCoordinator = RideTelemetryCoordinator(edgeStationClientManager.sseClient),
            activeRideStore = activeRideStore,
            endpointConfig = endpointConfig,
            clock = clock
        )
    }

    val rideHistoryRepository: RideHistoryRepository by lazy {
        RemoteRideHistoryRepository(
            CentralHistoryDataSource(centralRetrofit.create(CentralHistoryApi::class.java))
        )
    }

    val locationProvider: LocationProvider by lazy {
        LocationTracker(appContext)
    }
}