package com.example.micromobility.domain.session

import com.example.micromobility.domain.model.ActiveRideSession
import com.example.micromobility.domain.model.ScooterReservation
import kotlinx.coroutines.flow.StateFlow

interface ActiveRideStore {
    val activeReservation: StateFlow<ScooterReservation?>
    val activeRide: StateFlow<ActiveRideSession?>
    suspend fun awaitLoadedForUser(userId: String)
    suspend fun saveActiveReservation(reservation: ScooterReservation?)
    suspend fun saveActiveRide(ride: ActiveRideSession?)
    suspend fun updateActiveRide(
        rideId: String,
        persistToDisk: Boolean = true,
        transform: (ActiveRideSession) -> ActiveRideSession
    ): ActiveRideSession?
    suspend fun clear()
}