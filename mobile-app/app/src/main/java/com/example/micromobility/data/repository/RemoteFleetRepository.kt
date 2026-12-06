package com.example.micromobility.data.repository

import com.example.micromobility.core.session.SessionStorage
import com.example.micromobility.data.remote.CentralApiService
import com.example.micromobility.data.remote.NetworkModule
import com.example.micromobility.data.remote.dto.ReservationRequestDto
import com.example.micromobility.domain.model.ActiveConnectionTarget
import com.example.micromobility.domain.model.RideHistoryItem
import com.example.micromobility.domain.model.Scooter
import com.example.micromobility.domain.model.ScooterReservation
import com.example.micromobility.domain.model.ScooterStatus
import com.example.micromobility.domain.repository.FleetRepository
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException

class RemoteFleetRepository(
    private val api: CentralApiService,
    private val sessionStorage: SessionStorage
) : FleetRepository {

    private val _allScooters = MutableStateFlow<List<Scooter>>(emptyList())
    override val allScooters: StateFlow<List<Scooter>> = _allScooters.asStateFlow()

    private val _activeConnection = MutableStateFlow<ActiveConnectionTarget>(
        ActiveConnectionTarget.CentralServer(8081)
    )
    override val activeConnection: StateFlow<ActiveConnectionTarget> = _activeConnection.asStateFlow()

    override val activeReservation: StateFlow<ScooterReservation?> = sessionStorage.activeReservation

    override suspend fun refreshNearbyScooters(
        userLat: Double,
        userLon: Double,
        radiusMeters: Int
    ): Result<List<Scooter>> {
        return try {
            val response = api.getNearbyScooters(userLat, userLon, radiusMeters.toDouble())
            if (!response.isSuccessful) {
                return Result.failure(
                    IllegalStateException(
                        extractErrorMessage(
                            response.errorBody()?.string(),
                            "Nearby query failed (HTTP ${response.code()})."
                        )
                    )
                )
            }

            val dtos = response.body().orEmpty()
            val mapped = dtos.map { dto ->
                val port = dto.stationPort ?: 8084
                Scooter(
                    scooterId = dto.scooterId,
                    model = dto.model,
                    batteryLevel = dto.batteryLevel,
                    status = runCatching { ScooterStatus.valueOf(dto.status) }.getOrDefault(ScooterStatus.AVAILABLE),
                    lat = dto.lat,
                    lon = dto.lon,
                    stationId = dto.stationId ?: "station_a",
                    stationName = dto.stationName ?: "Station",
                    stationUrl = NetworkModule.resolveEdgeBaseUrl(port),
                    stationPort = port,
                    distanceFromUserMeters = dto.distanceMeters ?: 0
                )
            }
            _allScooters.value = mapped

            Result.success(mapped)
        } catch (e: IOException) {
            Result.failure(IllegalStateException("Cannot reach Central Server for nearby scooters.", e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun syncActiveReservation(userId: String) {
        val saved = sessionStorage.activeReservation.value
        if (saved == null) {
            _activeConnection.value = ActiveConnectionTarget.CentralServer(8081)
            return
        }

        if (saved.userId != userId) {
            sessionStorage.saveActiveReservation(null)
            _activeConnection.value = ActiveConnectionTarget.CentralServer(8081)
            return
        }

        if (saved.expiresAtEpochMillis <= System.currentTimeMillis()) {
            runCatching {
                api.cancelReservation(ReservationRequestDto(userId = userId, scooterId = saved.scooterId))
            }
            sessionStorage.saveActiveReservation(null)
            _activeConnection.value = ActiveConnectionTarget.CentralServer(8081)
            return
        }

        try {
            val detailsResponse = api.getScooterDetails(saved.scooterId)
            val remoteStatus = detailsResponse.body()?.status
            val stillReserved = detailsResponse.isSuccessful && remoteStatus == "RESERVED"

            if (stillReserved) {
                _activeConnection.value = ActiveConnectionTarget.EdgeStationNode(
                    stationId = saved.stationId,
                    stationName = saved.stationName,
                    port = saved.stationPort
                )
            } else {
                sessionStorage.saveActiveReservation(null)
                _activeConnection.value = ActiveConnectionTarget.CentralServer(8081)
            }
        } catch (_: IOException) {
            _activeConnection.value = ActiveConnectionTarget.EdgeStationNode(
                stationId = saved.stationId,
                stationName = saved.stationName,
                port = saved.stationPort
            )
        }
    }

    override suspend fun reserveScooter(scooterId: String, userId: String): Result<ScooterReservation> {
        return try {
            val response = api.reserveScooter(ReservationRequestDto(userId = userId, scooterId = scooterId))
            if (!response.isSuccessful) {
                return Result.failure(
                    IllegalStateException(
                        extractErrorMessage(
                            response.errorBody()?.string(),
                            "Could not reserve $scooterId (HTTP ${response.code()})."
                        )
                    )
                )
            }
            val dto = response.body()
                ?: return Result.failure(IllegalStateException("Empty reservation response."))

            val stationId = dto.stationId ?: "station_a"
            val stationName = dto.stationName ?: "Edge Station"
            val stationPort = dto.stationPort ?: 8084
            val expiresAt = System.currentTimeMillis() + dto.expiresInSeconds * 1000L

            val reservation = ScooterReservation(
                scooterId = dto.scooterId,
                userId = dto.userId ?: userId,
                rideId = dto.rideId,
                reservationStatus = dto.reservationStatus,
                expiresInSeconds = dto.expiresInSeconds,
                expiresAtEpochMillis = expiresAt,
                stationId = stationId,
                stationName = stationName,
                stationUrl = NetworkModule.resolveEdgeBaseUrl(stationPort),
                stationPort = stationPort,
                message = dto.message ?: "Locked for user"
            )

            sessionStorage.saveActiveReservation(reservation)
            _activeConnection.value = ActiveConnectionTarget.EdgeStationNode(
                stationId = stationId,
                stationName = stationName,
                port = stationPort
            )
            _allScooters.update { list -> list.filterNot { it.scooterId == scooterId } }

            Result.success(reservation)
        } catch (e: IOException) {
            Result.failure(IllegalStateException("Cannot reach Central Server to reserve scooter.", e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun cancelReservation(scooterId: String, userId: String): Result<Unit> {
        return try {
            val response = api.cancelReservation(ReservationRequestDto(userId = userId, scooterId = scooterId))
            if (!response.isSuccessful) {
                return Result.failure(
                    IllegalStateException(
                        extractErrorMessage(
                            response.errorBody()?.string(),
                            "Could not cancel reservation (HTTP ${response.code()})."
                        )
                    )
                )
            }
            sessionStorage.saveActiveReservation(null)
            _activeConnection.value = ActiveConnectionTarget.CentralServer(8081)

            Result.success(Unit)
        } catch (e: IOException) {
            Result.failure(IllegalStateException("Cannot reach Central Server to cancel reservation.", e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun getUserRideHistory(userId: String): Result<List<RideHistoryItem>> {
        return try {
            val response = api.getUserRides(userId)
            if (response.code() == 401 || response.code() == 403) {
                return Result.failure(IllegalStateException("Session expired. Please sign in again."))
            }
            if (!response.isSuccessful) {
                return Result.failure(
                    IllegalStateException(
                        extractErrorMessage(
                            response.errorBody()?.string(),
                            "Failed to load ride history (HTTP ${response.code()})."
                        )
                    )
                )
            }

            val items = response.body().orEmpty().map { dto ->
                RideHistoryItem(
                    rideId = dto.rideId,
                    scooterId = dto.scooterId,
                    userId = dto.userId,
                    startTime = dto.startTime,
                    endTime = dto.endTime,
                    startLat = dto.startLat,
                    startLon = dto.startLon,
                    endLat = dto.endLat,
                    endLon = dto.endLon,
                    photoUrl = dto.photoUrl,
                    isCompliantParking = dto.isCompliantParking,
                    parkingViolationReason = dto.parkingViolationReason,
                    fareCents = dto.fareCents
                )
            }
            Result.success(items)
        } catch (e: IOException) {
            Result.failure(IllegalStateException("Cannot reach Central Server for ride history.", e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun clearSessionState() {
        sessionStorage.saveActiveReservation(null)
        _activeConnection.value = ActiveConnectionTarget.CentralServer(8081)
        _allScooters.value = emptyList()
    }

    private fun extractErrorMessage(errorBody: String?, fallback: String): String {
        if (errorBody.isNullOrBlank()) return fallback
        return runCatching {
            val jsonObj = JsonParser.parseString(errorBody).asJsonObject
            jsonObj.get("message")?.asString?.takeIf { it.isNotBlank() } ?: fallback
        }.getOrDefault(fallback)
    }
}