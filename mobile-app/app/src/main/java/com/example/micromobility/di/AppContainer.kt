package com.example.micromobility.di

import android.content.Context
import com.example.micromobility.core.location.LocationTracker
import com.example.micromobility.core.session.DataStoreSessionManager
import com.example.micromobility.core.session.SessionStorage
import com.example.micromobility.data.remote.CentralApiService
import com.example.micromobility.data.remote.NetworkModule
import com.example.micromobility.data.repository.RemoteAuthRepository
import com.example.micromobility.data.repository.RemoteFleetRepository
import com.example.micromobility.domain.repository.AuthRepository
import com.example.micromobility.domain.repository.FleetRepository

class AppContainer(context: Context) {
    val sessionStorage: SessionStorage = DataStoreSessionManager(context)

    private val centralApiService: CentralApiService by lazy {
        NetworkModule.createCentralApiService(sessionStorage)
    }

    val authRepository: AuthRepository by lazy {
        RemoteAuthRepository(centralApiService, sessionStorage)
    }

    val locationTracker: LocationTracker by lazy {
        LocationTracker(context.applicationContext)
    }

    val fleetRepository: FleetRepository by lazy {
        RemoteFleetRepository(centralApiService, sessionStorage)
    }
}