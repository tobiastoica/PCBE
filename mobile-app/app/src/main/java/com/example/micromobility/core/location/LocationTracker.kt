package com.example.micromobility.core.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.example.micromobility.domain.location.LocationDefaults
import com.example.micromobility.domain.location.LocationProvider
import com.example.micromobility.domain.location.UserLocationState
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class LocationTracker(private val context: Context) : LocationProvider {

    private val fusedClient by lazy {
        LocationServices.getFusedLocationProviderClient(context)
    }

    override fun hasLocationPermission(): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    @SuppressLint("MissingPermission")
    override suspend fun fetchCurrentLocation(): UserLocationState {
        if (!hasLocationPermission()) {
            return LocationDefaults.defaultCityLocation("Timișoara Center (Demo Mode)")
        }

        val lastOrCurrent = suspendCancellableCoroutine<android.location.Location?> { cont ->
            val cts = CancellationTokenSource()
            cont.invokeOnCancellation { cts.cancel() }

            fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, cts.token)
                .addOnSuccessListener { location ->
                    if (location != null) {
                        cont.resume(location)
                    } else {
                        fusedClient.lastLocation
                            .addOnSuccessListener { last -> cont.resume(last) }
                            .addOnFailureListener { cont.resume(null) }
                    }
                }
                .addOnFailureListener {
                    cont.resume(null)
                }
        }

        return when {
            lastOrCurrent != null && isInServiceArea(lastOrCurrent.latitude, lastOrCurrent.longitude) -> {
                UserLocationState(
                    lat = lastOrCurrent.latitude,
                    lon = lastOrCurrent.longitude,
                    isRealGpsFix = true,
                    label = "Active Device GPS"
                )
            }
            else -> LocationDefaults.defaultCityLocation("Timișoara Demo")
        }
    }

    private fun isInServiceArea(lat: Double, lon: Double): Boolean {
        return lat in 45.65..45.85 && lon in 21.10..21.35
    }
}