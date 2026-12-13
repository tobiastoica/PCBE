package com.example.micromobility.domain.service

import com.example.micromobility.domain.model.RouteGeoPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RideMetricsCalculatorTest {

    @Test
    fun `estimateFareCents matches backend base unlock plus ceiling minutes`() {
        assertEquals(100, RideMetricsCalculator.estimateFareCents(0L, 0L))
        assertEquals(150, RideMetricsCalculator.estimateFareCents(65L, 0L))
        assertEquals(400, RideMetricsCalculator.estimateFareCents(600L, 300L))
    }

    @Test
    fun `calculateRouteDistanceMeters returns zero for fewer than two points`() {
        assertEquals(0L, RideMetricsCalculator.calculateRouteDistanceMeters(emptyList()))
        assertEquals(
            0L,
            RideMetricsCalculator.calculateRouteDistanceMeters(
                listOf(RouteGeoPoint(lat = 45.7538, lon = 21.2257))
            )
        )
    }

    @Test
    fun `calculateRouteDistanceMeters computes realistic urban distance`() {
        val points = listOf(
            RouteGeoPoint(lat = 45.7538, lon = 21.2257),
            RouteGeoPoint(lat = 45.7508, lon = 21.2211)
        )
        val distance = RideMetricsCalculator.calculateRouteDistanceMeters(points)
        assertTrue("Expected ~480m between Victory Square and Central Park, got $distance", distance in 430L..540L)
    }
}