package com.example.micromobility.ui.navigation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.micromobility.domain.model.UserSession
import com.example.micromobility.domain.repository.AuthRepository
import com.example.micromobility.domain.repository.EdgeRideRepository
import com.example.micromobility.domain.repository.ScooterDiscoveryRepository
import com.example.micromobility.domain.session.AuthSessionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AuthGateState {
    data object Loading : AuthGateState
    data object Unauthenticated : AuthGateState
    data class Authenticated(val session: UserSession) : AuthGateState
}

class AppSessionViewModel(
    private val authSessionStore: AuthSessionStore,
    private val authRepository: AuthRepository,
    private val edgeRideRepository: EdgeRideRepository,
    private val scooterDiscoveryRepository: ScooterDiscoveryRepository
) : ViewModel() {

    private val _isValidated = MutableStateFlow(false)

    val gateState: StateFlow<AuthGateState> = combine(
        authSessionStore.session,
        _isValidated
    ) { session, validated ->
        when {
            !validated -> AuthGateState.Loading
            session == null -> AuthGateState.Unauthenticated
            else -> AuthGateState.Authenticated(session)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = AuthGateState.Loading
    )

    init {
        viewModelScope.launch {
            authSessionStore.isLoaded.first { it }
            if (authSessionStore.session.value != null) {
                val valid = authRepository.validateSession()
                if (!valid) {
                    authSessionStore.clearSession()
                    edgeRideRepository.clearSessionState()
                    scooterDiscoveryRepository.clear()
                }
            }
            _isValidated.value = true
        }
    }

    fun logout() {
        viewModelScope.launch {
            edgeRideRepository.clearSessionState()
            scooterDiscoveryRepository.clear()
            authRepository.logout()
        }
    }

    companion object {
        fun provideFactory(
            authSessionStore: AuthSessionStore,
            authRepository: AuthRepository,
            edgeRideRepository: EdgeRideRepository,
            scooterDiscoveryRepository: ScooterDiscoveryRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return AppSessionViewModel(
                    authSessionStore = authSessionStore,
                    authRepository = authRepository,
                    edgeRideRepository = edgeRideRepository,
                    scooterDiscoveryRepository = scooterDiscoveryRepository
                ) as T
            }
        }
    }
}