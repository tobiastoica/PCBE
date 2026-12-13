package com.example.micromobility.data.repository

import com.example.micromobility.data.mapper.mergeInto
import com.example.micromobility.data.mapper.parseIsoEpochMillis
import com.example.micromobility.data.mapper.toActiveRideSession
import com.example.micromobility.data.mapper.toReceipt
import com.example.micromobility.data.remote.config.EndpointConfig
import com.example.micromobility.data.remote.datasource.EdgeRideDataSource
import com.example.micromobility.data.remote.datasource.EdgeRideLookupResult
import com.example.micromobility.data.remote.datasource.EdgeStopRideResult
import com.example.micromobility.data.remote.sse.RideTelemetryCoordinator
import com.example.micromobility.domain.common.Clock
import com.example.micromobility.domain.common.DomainException
import com.example.micromobility.domain.common.SystemClock
import com.example.micromobility.domain.model.ActiveConnectionTarget
import com.example.micromobility.domain.model.ActiveRideSession
import com.example.micromobility.domain.model.ActiveRideStatus
import com.example.micromobility.domain.model.RideCompletionReceipt
import com.example.micromobility.domain.model.RouteGeoPoint
import com.example.micromobility.domain.model.Scooter
import com.example.micromobility.domain.model.ScooterReservation
import com.example.micromobility.domain.policy.RidePolicies
import com.example.micromobility.domain.repository.EdgeRideRepository
import com.example.micromobility.domain.session.ActiveRideStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

class RemoteEdgeRideRepository(
    private val edgeDataSource: EdgeRideDataSource,
    private val telemetryCoordinator: RideTelemetryCoordinator,
    private val activeRideStore: ActiveRideStore,
    private val endpointConfig: EndpointConfig,
    private val clock: Clock = SystemClock,
    repoScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) : EdgeRideRepository {

    override val activeReservation: StateFlow<ScooterReservation?> = activeRideStore.activeReservation
    override val activeRide: StateFlow<ActiveRideSession?> = activeRideStore.activeRide
    override val isSseConnected: StateFlow<Boolean> = telemetryCoordinator.isSseConnected

    override val activeConnection: StateFlow<ActiveConnectionTarget> = combine(
        activeRideStore.activeRide,
        activeRideStore.activeReservation
    ) { ride, reservation ->
        when {
            ride != null -> ActiveConnectionTarget.EdgeStationNode(
                stationId = ride.stationId,
                stationName = ride.stationName,
                port = ride.stationPort
            )
            reservation != null -> ActiveConnectionTarget.EdgeStationNode(
                stationId = reservation.stationId,
                stationName = reservation.stationName,
                port = reservation.stationPort
            )
            else -> ActiveConnectionTarget.CentralServer(RidePolicies.CENTRAL_SERVER_PORT)
        }
    }.stateIn(
        scope = repoScope,
        started = SharingStarted.Eagerly,
        initialValue = ActiveConnectionTarget.CentralServer(RidePolicies.CENTRAL_SERVER_PORT)
    )

    private val _completedReceipt = MutableStateFlow<RideCompletionReceipt?>(null)
    override val completedReceipt: StateFlow<RideCompletionReceipt?> = _completedReceipt.asStateFlow()

    override suspend fun syncActiveSession(userId: String) {
        activeRideStore.awaitLoadedForUser(userId)

        val savedRide = activeRideStore.activeRide.value
        if (savedRide != null) {
            syncExistingRide(savedRide)
            return
        }

        val savedReservation = activeRideStore.activeReservation.value
        if (savedReservation != null) {
            syncExistingReservation(savedReservation, userId)
        }
    }

    override suspend fun reserveScooter(scooter: Scooter, userId: String): Result<ScooterReservation> {
        val dto = edgeDataSource.reserveScooter(
            stationPort = scooter.stationPort,
            stationName = scooter.stationName,
            scooterId = scooter.scooterId,
            userId = userId
        ).getOrElse { return Result.failure(it) }

        val stationId = dto.stationId?.takeIf { it.isNotBlank() } ?: scooter.stationId
        val reservation = ScooterReservation(
            scooterId = dto.scooterId,
            userId = dto.reservedForUserId ?: userId,
            rideId = dto.rideId,
            reservationStatus = dto.reservationStatus,
            expiresInSeconds = dto.expiresInSeconds,
            expiresAtEpochMillis = clock.nowEpochMillis() + dto.expiresInSeconds * 1000L,
            stationId = stationId,
            stationName = scooter.stationName,
            stationUrl = endpointConfig.resolveEdgeBaseUrl(scooter.stationPort),
            stationPort = scooter.stationPort,
            message = dto.message ?: "Locked for user",
            model = scooter.model,
            batteryLevel = scooter.batteryLevel,
            lat = scooter.lat,
            lon = scooter.lon
        )

        activeRideStore.saveActiveReservation(reservation)
        return Result.success(reservation)
    }

    override suspend fun cancelReservation(reservation: ScooterReservation, userId: String): Result<Unit> {
        edgeDataSource.cancelReservation(
            stationPort = reservation.stationPort,
            scooterId = reservation.scooterId,
            userId = userId
        ).getOrElse { return Result.failure(it) }

        activeRideStore.saveActiveReservation(null)
        return Result.success(Unit)
    }

    override suspend fun startRide(userId: String, selectedScooter: Scooter?): Result<ActiveRideSession> {
        val existingReservation = activeRideStore.activeReservation.value
        val stationPort: Int
        val stationId: String
        val stationName: String
        val scooterId: String
        val model: String
        val batteryLevel: Int
        val initialLat: Double
        val initialLon: Double
        val rideId: String
        var reservedOnTheFly = false

        if (existingReservation != null) {
            stationPort = existingReservation.stationPort
            stationId = existingReservation.stationId
            stationName = existingReservation.stationName
            scooterId = existingReservation.scooterId
            model = existingReservation.model
            batteryLevel = existingReservation.batteryLevel
            initialLat = existingReservation.lat ?: 45.7538
            initialLon = existingReservation.lon ?: 21.2257
            rideId = existingReservation.rideId?.takeIf { it.isNotBlank() }
                ?: edgeDataSource.reserveScooter(stationPort, stationName, scooterId, userId)
                    .getOrElse { return Result.failure(it) }
                    .rideId
                        ?: return Result.failure(DomainException.ServerError(500, "Edge Station did not return a rideId."))
        } else {
            val scooter = selectedScooter
                ?: return Result.failure(DomainException.ValidationFailed("Select or reserve a scooter first."))

            stationPort = scooter.stationPort
            stationId = scooter.stationId
            stationName = scooter.stationName
            scooterId = scooter.scooterId
            model = scooter.model
            batteryLevel = scooter.batteryLevel
            initialLat = scooter.lat
            initialLon = scooter.lon
            rideId = edgeDataSource.reserveScooter(stationPort, stationName, scooterId, userId)
                .getOrElse { return Result.failure(it) }
                .rideId
                ?: return Result.failure(DomainException.ServerError(500, "Edge Station did not return a rideId."))
            reservedOnTheFly = true
        }

        val startedDto = edgeDataSource.startRide(stationPort, stationName, rideId).getOrElse { err ->
            if (reservedOnTheFly) {
                edgeDataSource.cancelReservation(stationPort, scooterId, userId)
            }
            return Result.failure(err)
        }

        val startedAtMs = parseIsoEpochMillis(startedDto.startedAt) ?: clock.nowEpochMillis()
        val rideSession = ActiveRideSession(
            rideId = startedDto.rideId,
            scooterId = startedDto.scooterId,
            model = model,
            userId = startedDto.userId,
            stationId = stationId,
            stationName = stationName,
            stationPort = stationPort,
            stationUrl = endpointConfig.resolveEdgeBaseUrl(stationPort),
            status = ActiveRideStatus.MOVING,
            startedAtEpochMs = startedAtMs,
            pausedAtEpochMs = null,
            totalPauseSeconds = startedDto.totalPauseSeconds ?: 0L,
            batteryLevel = batteryLevel,
            speedKmh = 0.0,
            currentLat = initialLat,
            currentLon = initialLon,
            routePoints = listOf(
                RouteGeoPoint(
                    lat = initialLat,
                    lon = initialLon,
                    batteryLevel = batteryLevel,
                    timestampEpochMs = startedAtMs
                )
            )
        )

        _completedReceipt.value = null
        activeRideStore.saveActiveReservation(null)
        activeRideStore.saveActiveRide(rideSession)
        startTelemetryStream(rideSession.rideId, stationPort, scooterId)
        return Result.success(rideSession)
    }

    override suspend fun pauseRide(): Result<ActiveRideSession> {
        val current = activeRideStore.activeRide.value
            ?: return Result.failure(DomainException.ValidationFailed("No active ride to pause."))
        val body = edgeDataSource.pauseRide(current.stationPort, current.stationName, current.rideId)
            .getOrElse { return Result.failure(it) }

        val updated = activeRideStore.updateActiveRide(current.rideId, persistToDisk = true) { latest ->
            latest.copy(
                status = ActiveRideStatus.PAUSED,
                pausedAtEpochMs = parseIsoEpochMillis(body.pausedAt) ?: clock.nowEpochMillis(),
                totalPauseSeconds = body.totalPauseSeconds ?: latest.totalPauseSeconds,
                speedKmh = 0.0
            )
        } ?: return Result.failure(DomainException.Conflict("Ride already ended while pausing."))

        return Result.success(updated)
    }

    override suspend fun resumeRide(): Result<ActiveRideSession> {
        val current = activeRideStore.activeRide.value
            ?: return Result.failure(DomainException.ValidationFailed("No paused ride to resume."))
        val body = edgeDataSource.resumeRide(current.stationPort, current.stationName, current.rideId)
            .getOrElse { return Result.failure(it) }

        val updated = activeRideStore.updateActiveRide(current.rideId, persistToDisk = true) { latest ->
            latest.copy(
                status = ActiveRideStatus.MOVING,
                pausedAtEpochMs = null,
                totalPauseSeconds = body.totalPauseSeconds ?: latest.totalPauseSeconds
            )
        } ?: return Result.failure(DomainException.Conflict("Ride already ended while resuming."))

        return Result.success(updated)
    }

    override suspend fun stopRideWithPhoto(
        lat: Double,
        lon: Double,
        photoBytes: ByteArray,
        filename: String
    ): Result<RideCompletionReceipt> {
        val current = activeRideStore.activeRide.value
            ?: return Result.failure(DomainException.ValidationFailed("No active ride to stop."))

        val result = edgeDataSource.stopRideWithPhoto(
            stationPort = current.stationPort,
            stationName = current.stationName,
            rideId = current.rideId,
            lat = lat,
            lon = lon,
            photoBytes = photoBytes,
            filename = filename
        ).getOrElse { return Result.failure(it) }

        val receipt = when (result) {
            is EdgeStopRideResult.Stopped -> result.response.toReceipt(current.scooterId)
            is EdgeStopRideResult.BadRequest -> {
                val lookup = edgeDataSource.getRide(current.stationPort, current.rideId)
                if (lookup is EdgeRideLookupResult.Found &&
                    lookup.ride.status.equals("COMPLETED", ignoreCase = true)
                ) {
                    lookup.ride.toReceipt(current.routePoints)
                } else {
                    return Result.failure(DomainException.ServerError(400, result.errorMessage))
                }
            }
        }

        finalizeCompletedRide(receipt)
        return Result.success(receipt)
    }

    override suspend fun refreshActiveRideStatus() {
        val current = activeRideStore.activeRide.value ?: return
        val lookup = edgeDataSource.getRide(current.stationPort, current.rideId)
        if (lookup !is EdgeRideLookupResult.Found) return

        when (lookup.ride.status.uppercase()) {
            "COMPLETED" -> finalizeCompletedRide(lookup.ride.toReceipt(current.routePoints))
            "CANCELLED" -> clearActiveRideOnly()
            "MOVING", "PAUSED" -> {
                activeRideStore.updateActiveRide(current.rideId, persistToDisk = true) { latest ->
                    lookup.ride.mergeInto(latest)
                }
            }
        }
    }

    override fun dismissCompletedReceipt() {
        _completedReceipt.value = null
    }

    override suspend fun clearSessionState() {
        telemetryCoordinator.stop()
        activeRideStore.clear()
        _completedReceipt.value = null
    }

    private suspend fun syncExistingRide(savedRide: ActiveRideSession) {
        when (val lookup = edgeDataSource.getRide(savedRide.stationPort, savedRide.rideId)) {
            is EdgeRideLookupResult.Found -> {
                val body = lookup.ride
                when (body.status.uppercase()) {
                    "MOVING", "PAUSED" -> {
                        val updated = activeRideStore.updateActiveRide(
                            rideId = savedRide.rideId,
                            persistToDisk = true
                        ) { latest -> body.mergeInto(latest) } ?: savedRide
                        startTelemetryStream(updated.rideId, updated.stationPort, updated.scooterId)
                    }
                    "COMPLETED" -> finalizeCompletedRide(body.toReceipt(savedRide.routePoints))
                    else -> clearActiveRideOnly()
                }
            }
            EdgeRideLookupResult.NotFound -> clearActiveRideOnly()
            EdgeRideLookupResult.Unreachable -> {
                startTelemetryStream(savedRide.rideId, savedRide.stationPort, savedRide.scooterId)
            }
        }
    }

    private suspend fun syncExistingReservation(saved: ScooterReservation, userId: String) {
        val rideId = saved.rideId
        if (!rideId.isNullOrBlank()) {
            when (val lookup = edgeDataSource.getRide(saved.stationPort, rideId)) {
                is EdgeRideLookupResult.Found -> {
                    val body = lookup.ride
                    when (body.status.uppercase()) {
                        "RESERVED" -> {
                            val expiresAt = parseIsoEpochMillis(body.reservedAt)
                                ?.plus(RidePolicies.MAX_RESERVATION_HOLD_MILLIS)
                                ?: saved.expiresAtEpochMillis
                            if (expiresAt <= clock.nowEpochMillis()) {
                                cancelReservation(saved, userId)
                            } else {
                                activeRideStore.saveActiveReservation(saved.copy(expiresAtEpochMillis = expiresAt))
                            }
                        }
                        "MOVING", "PAUSED" -> {
                            val promoted = saved.toActiveRideSession(body, clock.nowEpochMillis())
                            activeRideStore.saveActiveReservation(null)
                            activeRideStore.saveActiveRide(promoted)
                            startTelemetryStream(promoted.rideId, promoted.stationPort, promoted.scooterId)
                        }
                        else -> activeRideStore.saveActiveReservation(null)
                    }
                    return
                }
                EdgeRideLookupResult.NotFound -> {
                    activeRideStore.saveActiveReservation(null)
                    return
                }
                EdgeRideLookupResult.Unreachable -> Unit
            }
        }

        if (saved.expiresAtEpochMillis <= clock.nowEpochMillis()) {
            activeRideStore.saveActiveReservation(null)
        }
    }

    private fun startTelemetryStream(rideId: String, stationPort: Int, scooterId: String) {
        var telemetryTicks = 0
        telemetryCoordinator.start(
            rideId = rideId,
            edgeBaseUrl = endpointConfig.resolveEdgeBaseUrl(stationPort),
            scooterId = scooterId,
            onTelemetry = { dto ->
                telemetryTicks++
                val persistSnapshot = (telemetryTicks % 5 == 0)
                activeRideStore.updateActiveRide(
                    rideId = dto.rideId,
                    persistToDisk = persistSnapshot
                ) { latest ->
                    val tsMs = parseIsoEpochMillis(dto.timestamp) ?: clock.nowEpochMillis()
                    val newPoint = RouteGeoPoint(
                        lat = dto.lat,
                        lon = dto.lon,
                        speedKmh = dto.speed,
                        batteryLevel = dto.batteryLevel,
                        timestampEpochMs = tsMs
                    )
                    val isDuplicate = latest.routePoints.lastOrNull()?.let {
                        it.lat == newPoint.lat &&
                                it.lon == newPoint.lon &&
                                it.timestampEpochMs == newPoint.timestampEpochMs
                    } == true

                    latest.copy(
                        currentLat = dto.lat,
                        currentLon = dto.lon,
                        speedKmh = if (latest.status == ActiveRideStatus.PAUSED) 0.0 else dto.speed,
                        batteryLevel = dto.batteryLevel,
                        routePoints = if (isDuplicate) latest.routePoints else latest.routePoints + newPoint
                    )
                }
            },
            onRideCompleted = { receipt, _ ->
                finalizeCompletedRide(receipt)
            }
        )
    }

    private suspend fun finalizeCompletedRide(receipt: RideCompletionReceipt) {
        telemetryCoordinator.stop()
        activeRideStore.clear()
        _completedReceipt.value = receipt
    }

    private suspend fun clearActiveRideOnly() {
        telemetryCoordinator.stop()
        activeRideStore.saveActiveRide(null)
    }
}