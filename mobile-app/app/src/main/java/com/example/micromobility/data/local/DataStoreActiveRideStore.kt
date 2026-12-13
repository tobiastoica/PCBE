package com.example.micromobility.data.local

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.micromobility.domain.model.ActiveRideSession
import com.example.micromobility.domain.model.ScooterReservation
import com.example.micromobility.domain.session.ActiveRideStore
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException

private val Context.rideDataStore by preferencesDataStore(name = "micromobility_ride_prefs")

class DataStoreActiveRideStore(private val context: Context) : ActiveRideStore {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()
    private val mutex = Mutex()

    private val _activeReservation = MutableStateFlow<ScooterReservation?>(null)
    override val activeReservation: StateFlow<ScooterReservation?> = _activeReservation.asStateFlow()

    private val _activeRide = MutableStateFlow<ActiveRideSession?>(null)
    override val activeRide: StateFlow<ActiveRideSession?> = _activeRide.asStateFlow()

    private val _isLoaded = MutableStateFlow(false)

    companion object {
        private val KEY_ACTIVE_RESERVATION = stringPreferencesKey("active_reservation_json")
        private val KEY_ACTIVE_RIDE = stringPreferencesKey("active_ride_json")
    }

    init {
        scope.launch {
            val prefs = context.rideDataStore.data
                .catch { e ->
                    if (e is IOException) emit(emptyPreferences()) else throw e
                }
                .first()

            mutex.withLock {
                _activeReservation.value = prefs[KEY_ACTIVE_RESERVATION]?.let { json ->
                    runCatching { gson.fromJson(json, ScooterReservation::class.java) }.getOrNull()
                }
                _activeRide.value = prefs[KEY_ACTIVE_RIDE]?.let { json ->
                    runCatching { gson.fromJson(json, ActiveRideSession::class.java) }.getOrNull()
                }
            }
            _isLoaded.value = true
        }
    }

    override suspend fun awaitLoadedForUser(userId: String) {
        _isLoaded.first { it }
        mutex.withLock {
            val res = _activeReservation.value
            if (res != null && res.userId != userId) {
                _activeReservation.value = null
                persistReservation(null)
            }
            val ride = _activeRide.value
            if (ride != null && ride.userId != userId) {
                _activeRide.value = null
                persistRide(null)
            }
        }
    }

    override suspend fun saveActiveReservation(reservation: ScooterReservation?) {
        mutex.withLock {
            _activeReservation.value = reservation
            persistReservation(reservation)
        }
    }

    override suspend fun saveActiveRide(ride: ActiveRideSession?) {
        mutex.withLock {
            _activeRide.value = ride
            persistRide(ride)
        }
    }

    override suspend fun updateActiveRide(
        rideId: String,
        persistToDisk: Boolean,
        transform: (ActiveRideSession) -> ActiveRideSession
    ): ActiveRideSession? {
        return mutex.withLock {
            val current = _activeRide.value
            if (current == null || current.rideId != rideId) {
                return@withLock null
            }
            val updated = transform(current)
            _activeRide.value = updated
            if (persistToDisk) {
                persistRide(updated)
            }
            updated
        }
    }

    override suspend fun clear() {
        mutex.withLock {
            _activeReservation.value = null
            _activeRide.value = null
            context.rideDataStore.edit { it.clear() }
        }
    }

    private suspend fun persistReservation(reservation: ScooterReservation?) {
        context.rideDataStore.edit { prefs ->
            if (reservation == null) {
                prefs.remove(KEY_ACTIVE_RESERVATION)
            } else {
                prefs[KEY_ACTIVE_RESERVATION] = gson.toJson(reservation)
            }
        }
    }

    private suspend fun persistRide(ride: ActiveRideSession?) {
        context.rideDataStore.edit { prefs ->
            if (ride == null) {
                prefs.remove(KEY_ACTIVE_RIDE)
            } else {
                prefs[KEY_ACTIVE_RIDE] = gson.toJson(ride)
            }
        }
    }
}