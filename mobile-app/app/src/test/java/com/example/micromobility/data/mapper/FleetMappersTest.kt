package com.example.micromobility.data.mapper

import com.example.micromobility.data.remote.dto.EdgeParkingComplianceDto
import com.example.micromobility.data.remote.dto.EdgeRideResponseDto
import com.example.micromobility.data.remote.dto.EdgeRideStopResponseDto
import com.example.micromobility.data.remote.dto.ScooterNearbyDto
import com.example.micromobility.domain.model.ActiveRideSession
import com.example.micromobility.domain.model.ActiveRideStatus
import com.example.micromobility.domain.model.RouteGeoPoint
import com.example.micromobility.domain.model.ScooterStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class FleetMappersTest {

    @Test
    fun `ScooterNearbyDto maps stationUrl via injected resolver`() {
        val dto = ScooterNearbyDto(
            scooterId = "sc_101",
            model = "Ninebot Max",
            batteryLevel = 88,
            status = "AVAILABLE",
            lat = 45.7538,
            lon = 21.2257,
            stationId = "station_b",
            stationName = "Central Park",
            stationUrl = "http://station_b:8085",
            stationPort = 8085,
            distanceMeters = 120
        )

        val mapped = dto.toDomain { port -> "http://127.0.0.1:$port/" }
        assertEquals(ScooterStatus.AVAILABLE, mapped.status)
        assertEquals("http://127.0.0.1:8085/", mapped.stationUrl)
        assertEquals(8085, mapped.stationPort)
    }

    @Test
    fun `EdgeRideStopResponseDto maps parking violation into receipt`() {
        val dto = EdgeRideStopResponseDto(
            rideId = "rd_1",
            status = "COMPLETED",
            durationSeconds = 300L,
            distanceMeters = 520L,
            fareCents = 725,
            parkingCompliance = EdgeParkingComplianceDto(
                compliant = false,
                violationType = "WHEELCHAIR_RAMP_BLOCKED",
                confidence = 0.94,
                reasoning = "Blocked ramp"
            )
        )

        val receipt = dto.toReceipt("sc_101")
        assertFalse(receipt.parkingCompliance.compliant)
        assertEquals("WHEELCHAIR_RAMP_BLOCKED", receipt.parkingCompliance.violationType)
        assertEquals(725, receipt.fareCents)
    }

    @Test
    fun `mergeInto preserves existing routePoints when transitioning to PAUSED`() {
        val local = ActiveRideSession(
            rideId = "rd_1",
            scooterId = "sc_101",
            model = "Ninebot Max",
            userId = "usr_1",
            stationId = "station_a",
            stationName = "Victory Square",
            stationPort = 8084,
            stationUrl = "http://127.0.0.1:8084/",
            status = ActiveRideStatus.MOVING,
            startedAtEpochMs = 1_000L,
            speedKmh = 18.0,
            currentLat = 45.754,
            currentLon = 21.226,
            routePoints = listOf(RouteGeoPoint(45.7538, 21.2257))
        )
        val server = EdgeRideResponseDto(
            rideId = "rd_1",
            scooterId = "sc_101",
            userId = "usr_1",
            status = "PAUSED",
            reservedAt = null,
            startedAt = "2026-12-13T10:00:00Z",
            pausedAt = "2026-12-13T10:05:00Z",
            completedAt = null,
            totalPauseSeconds = 12L,
            fareCents = 225,
            isCompliantParking = null,
            violationReason = null,
            durationSeconds = 300L,
            message = null
        )

        val merged = server.mergeInto(local)
        assertEquals(ActiveRideStatus.PAUSED, merged.status)
        assertEquals(0.0, merged.speedKmh, 0.001)
        assertEquals(1, merged.routePoints.size)
        assertEquals(12L, merged.totalPauseSeconds)
        assertNotNull(merged.pausedAtEpochMs)
        assertNull(parseIsoEpochMillis("invalid-iso"))
    }
}