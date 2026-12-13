package com.example.micromobility.data.mapper

import com.example.micromobility.data.remote.dto.EdgeRideResponseDto
import com.example.micromobility.data.remote.dto.EdgeRideStopResponseDto
import com.example.micromobility.data.remote.dto.RideHistoryDto
import com.example.micromobility.data.remote.dto.ScooterNearbyDto
import com.example.micromobility.domain.model.ActiveRideSession
import com.example.micromobility.domain.model.ActiveRideStatus
import com.example.micromobility.domain.model.ParkingComplianceVerdict
import com.example.micromobility.domain.model.RideCompletionReceipt
import com.example.micromobility.domain.model.RideHistoryItem
import com.example.micromobility.domain.model.RouteGeoPoint
import com.example.micromobility.domain.model.Scooter
import com.example.micromobility.domain.model.ScooterReservation
import com.example.micromobility.domain.model.ScooterStatus
import com.example.micromobility.domain.service.RideMetricsCalculator
import java.time.Instant

internal fun ScooterNearbyDto.toDomain(
    edgeUrlResolver: (Int) -> String
): Scooter {
    val port = stationPort ?: 8084
    return Scooter(
        scooterId = scooterId,
        model = model,
        batteryLevel = batteryLevel,
        status = runCatching { ScooterStatus.valueOf(status) }.getOrDefault(ScooterStatus.AVAILABLE),
        lat = lat,
        lon = lon,
        stationId = stationId ?: "station_a",
        stationName = stationName ?: "Station",
        stationUrl = edgeUrlResolver(port),
        stationPort = port,
        distanceFromUserMeters = distanceMeters ?: 0
    )
}

internal fun RideHistoryDto.toDomain(): RideHistoryItem = RideHistoryItem(
    rideId = rideId,
    scooterId = scooterId,
    userId = userId,
    startTime = startTime,
    endTime = endTime,
    startLat = startLat,
    startLon = startLon,
    endLat = endLat,
    endLon = endLon,
    photoUrl = photoUrl,
    isCompliantParking = isCompliantParking,
    parkingViolationReason = parkingViolationReason,
    fareCents = fareCents
)

internal fun EdgeRideStopResponseDto.toReceipt(fallbackScooterId: String): RideCompletionReceipt {
    val comp = parkingCompliance
    val compliant = comp?.compliant ?: true
    val violationType = comp?.violationType ?: "NONE"
    val confidence = comp?.confidence ?: 1.0
    val reasoning = comp?.reasoning ?: if (compliant) {
        "Parking complies with municipal regulations."
    } else {
        "Parking violation detected ($violationType)."
    }

    return RideCompletionReceipt(
        rideId = rideId,
        scooterId = fallbackScooterId,
        durationSeconds = durationSeconds,
        distanceMeters = distanceMeters,
        fareCents = fareCents,
        parkingCompliance = ParkingComplianceVerdict(
            compliant = compliant,
            violationType = violationType,
            confidence = confidence,
            reasoning = reasoning
        )
    )
}

internal fun EdgeRideResponseDto.toReceipt(routePoints: List<RouteGeoPoint>): RideCompletionReceipt {
    val compliant = isCompliantParking ?: true
    val violation = violationReason ?: "NONE"
    return RideCompletionReceipt(
        rideId = rideId,
        scooterId = scooterId,
        durationSeconds = durationSeconds ?: 0L,
        distanceMeters = RideMetricsCalculator.calculateRouteDistanceMeters(routePoints),
        fareCents = fareCents ?: 0,
        parkingCompliance = ParkingComplianceVerdict(
            compliant = compliant,
            violationType = violation,
            confidence = 1.0,
            reasoning = if (compliant) {
                "Ride completed and verified on Edge Station."
            } else {
                "Parking violation recorded: $violation."
            }
        )
    )
}

internal fun EdgeRideResponseDto.mergeInto(local: ActiveRideSession): ActiveRideSession {
    val newStatus = if (status.equals("PAUSED", ignoreCase = true)) {
        ActiveRideStatus.PAUSED
    } else {
        ActiveRideStatus.MOVING
    }
    return local.copy(
        status = newStatus,
        startedAtEpochMs = parseIsoEpochMillis(startedAt) ?: local.startedAtEpochMs,
        pausedAtEpochMs = if (newStatus == ActiveRideStatus.PAUSED) {
            parseIsoEpochMillis(pausedAt) ?: local.pausedAtEpochMs
        } else {
            null
        },
        totalPauseSeconds = totalPauseSeconds ?: local.totalPauseSeconds,
        speedKmh = if (newStatus == ActiveRideStatus.PAUSED) 0.0 else local.speedKmh
    )
}

internal fun ScooterReservation.toActiveRideSession(
    server: EdgeRideResponseDto,
    fallbackNowMs: Long = System.currentTimeMillis()
): ActiveRideSession {
    val rideStatus = if (server.status.equals("PAUSED", ignoreCase = true)) {
        ActiveRideStatus.PAUSED
    } else {
        ActiveRideStatus.MOVING
    }
    val startedMs = parseIsoEpochMillis(server.startedAt) ?: fallbackNowMs
    val initialLat = lat ?: 45.7538
    val initialLon = lon ?: 21.2257
    return ActiveRideSession(
        rideId = server.rideId,
        scooterId = scooterId,
        model = model,
        userId = userId,
        stationId = stationId,
        stationName = stationName,
        stationPort = stationPort,
        stationUrl = stationUrl,
        status = rideStatus,
        startedAtEpochMs = startedMs,
        pausedAtEpochMs = if (rideStatus == ActiveRideStatus.PAUSED) parseIsoEpochMillis(server.pausedAt) else null,
        totalPauseSeconds = server.totalPauseSeconds ?: 0L,
        batteryLevel = batteryLevel,
        speedKmh = 0.0,
        currentLat = initialLat,
        currentLon = initialLon,
        routePoints = listOf(
            RouteGeoPoint(
                lat = initialLat,
                lon = initialLon,
                batteryLevel = batteryLevel,
                timestampEpochMs = startedMs
            )
        )
    )
}

internal fun parseIsoEpochMillis(iso: String?): Long? {
    if (iso.isNullOrBlank()) return null
    return runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
}