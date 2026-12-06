package com.example.micromobility.core.session

import com.example.micromobility.domain.model.ScooterReservation
import com.example.micromobility.domain.model.UserSession
import kotlinx.coroutines.flow.StateFlow

interface SessionStorage {
    val session: StateFlow<UserSession?>
    val activeReservation: StateFlow<ScooterReservation?>
    val isLoaded: StateFlow<Boolean>
    suspend fun saveSession(userSession: UserSession)
    suspend fun saveActiveReservation(reservation: ScooterReservation?)
    suspend fun clearSession()
}