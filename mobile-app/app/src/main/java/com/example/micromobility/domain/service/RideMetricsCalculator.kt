package com.example.micromobility.domain.service

import com.example.micromobility.domain.model.RouteGeoPoint
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

object RideMetricsCalculator {
    const val BASE_UNLOCK_FEE_CENTS = 100
    const val ACTIVE_RATE_CENTS_PER_MIN = 25
    const val PAUSE_RATE_CENTS_PER_MIN = 10

    fun calculateRouteDistanceMeters(points: List<RouteGeoPoint>): Long {
        if (points.size < 2) return 0L
        var total = 0.0
        for (i in 0 until points.size - 1) {
            total += haversineMeters(
                points[i].lat,
                points[i].lon,
                points[i + 1].lat,
                points[i + 1].lon
            )
        }
        return total.roundToLong()
    }

    fun haversineMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadiusMeters = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
                sin(dLon / 2) * sin(dLon / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return earthRadiusMeters * c
    }

    fun estimateFareCents(activeSeconds: Long, pauseSeconds: Long): Int {
        if (activeSeconds <= 0L && pauseSeconds <= 0L) return BASE_UNLOCK_FEE_CENTS
        val activeMinutes = (activeSeconds + 59L) / 60L
        val pauseMinutes = (pauseSeconds + 59L) / 60L
        return (BASE_UNLOCK_FEE_CENTS +
                activeMinutes * ACTIVE_RATE_CENTS_PER_MIN +
                pauseMinutes * PAUSE_RATE_CENTS_PER_MIN).toInt()
    }
}