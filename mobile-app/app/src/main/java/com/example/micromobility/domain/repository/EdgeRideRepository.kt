package com.example.micromobility.domain.repository

import com.example.micromobility.domain.model.ActiveConnectionTarget
import com.example.micromobility.domain.model.ActiveRideSession
import com.example.micromobility.domain.model.RideCompletionReceipt
import com.example.micromobility.domain.model.Scooter
import com.example.micromobility.domain.model.ScooterReservation
import kotlinx.coroutines.flow.StateFlow

interface EdgeRideRepository {
    val activeConnection: StateFlow<ActiveConnectionTarget>
    val activeReservation: StateFlow<ScooterReservation?>
    val activeRide: StateFlow<ActiveRideSession?>
    val isSseConnected: StateFlow<Boolean>
    val completedReceipt: StateFlow<RideCompletionReceipt?>

    suspend fun syncActiveSession(userId: String)
    suspend fun reserveScooter(scooter: Scooter, userId: String): Result<ScooterReservation>
    suspend fun cancelReservation(reservation: ScooterReservation, userId: String): Result<Unit>
    suspend fun startRide(userId: String, selectedScooter: Scooter?): Result<ActiveRideSession>
    suspend fun pauseRide(): Result<ActiveRideSession>
    suspend fun resumeRide(): Result<ActiveRideSession>
    suspend fun stopRideWithPhoto(
        lat: Double,
        lon: Double,
        photoBytes: ByteArray,
        filename: String
    ): Result<RideCompletionReceipt>
    suspend fun refreshActiveRideStatus()
    fun dismissCompletedReceipt()
    suspend fun clearSessionState()
}