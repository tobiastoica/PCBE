package com.example.micromobility.testutil

import com.example.micromobility.domain.common.Clock
import com.example.micromobility.domain.location.LocationDefaults
import com.example.micromobility.domain.location.LocationProvider
import com.example.micromobility.domain.location.UserLocationState
import com.example.micromobility.domain.model.ActiveConnectionTarget
import com.example.micromobility.domain.model.ActiveRideSession
import com.example.micromobility.domain.model.ActiveRideStatus
import com.example.micromobility.domain.model.ParkingComplianceVerdict
import com.example.micromobility.domain.model.RideCompletionReceipt
import com.example.micromobility.domain.model.RideHistoryItem
import com.example.micromobility.domain.model.Scooter
import com.example.micromobility.domain.model.ScooterReservation
import com.example.micromobility.domain.model.ScooterStatus
import com.example.micromobility.domain.model.UserSession
import com.example.micromobility.domain.policy.RidePolicies
import com.example.micromobility.domain.repository.AuthRepository
import com.example.micromobility.domain.repository.EdgeRideRepository
import com.example.micromobility.domain.repository.RideHistoryRepository
import com.example.micromobility.domain.repository.ScooterDiscoveryRepository
import com.example.micromobility.domain.session.AuthSessionStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class FakeLocationProvider(
    private val location: UserLocationState = LocationDefaults.defaultCityLocation()
) : LocationProvider {
    override fun hasLocationPermission(): Boolean = true
    override suspend fun fetchCurrentLocation(): UserLocationState = location
}

class FakeScooterDiscoveryRepository(
    initialScooters: List<Scooter> = sampleScooters()
) : ScooterDiscoveryRepository {
    private val seedScooters = initialScooters
    private val _nearbyScooters = MutableStateFlow<List<Scooter>>(emptyList())
    override val nearbyScooters: StateFlow<List<Scooter>> = _nearbyScooters.asStateFlow()

    var refreshCalls = 0
    val waitForAvailableCalls = mutableListOf<String>()
    val removedIds = mutableListOf<String>()
    var nextRefreshFailure: Throwable? = null

    override suspend fun refreshNearbyScooters(
        userLat: Double,
        userLon: Double,
        radiusMeters: Int
    ): Result<List<Scooter>> {
        refreshCalls++
        nextRefreshFailure?.let {
            nextRefreshFailure = null
            return Result.failure(it)
        }
        _nearbyScooters.value = seedScooters
        return Result.success(seedScooters)
    }

    override suspend fun waitForScooterAvailable(scooterId: String) {
        waitForAvailableCalls.add(scooterId)
    }

    override fun removeScooterOptimistically(scooterId: String) {
        removedIds.add(scooterId)
        _nearbyScooters.update { list -> list.filterNot { it.scooterId == scooterId } }
    }

    override fun clear() {
        _nearbyScooters.value = emptyList()
    }

    companion object {
        fun sampleScooters(): List<Scooter> = listOf(
            Scooter(
                scooterId = "sc_101",
                model = "Ninebot Max G2",
                batteryLevel = 92,
                status = ScooterStatus.AVAILABLE,
                lat = 45.7540,
                lon = 21.2259,
                stationId = "station_a",
                stationName = "Victory Square Station",
                stationUrl = "http://127.0.0.1:8084/",
                stationPort = 8084,
                distanceFromUserMeters = 45
            ),
            Scooter(
                scooterId = "sc_102",
                model = "Xiaomi Pro 4",
                batteryLevel = 84,
                status = ScooterStatus.AVAILABLE,
                lat = 45.7534,
                lon = 21.2252,
                stationId = "station_a",
                stationName = "Victory Square Station",
                stationUrl = "http://127.0.0.1:8084/",
                stationPort = 8084,
                distanceFromUserMeters = 90
            )
        )
    }
}

class FakeEdgeRideRepository(
    private val clock: Clock
) : EdgeRideRepository {

    private val _activeConnection = MutableStateFlow<ActiveConnectionTarget>(
        ActiveConnectionTarget.CentralServer(RidePolicies.CENTRAL_SERVER_PORT)
    )
    override val activeConnection: StateFlow<ActiveConnectionTarget> = _activeConnection.asStateFlow()

    private val _activeReservation = MutableStateFlow<ScooterReservation?>(null)
    override val activeReservation: StateFlow<ScooterReservation?> = _activeReservation.asStateFlow()

    private val _activeRide = MutableStateFlow<ActiveRideSession?>(null)
    override val activeRide: StateFlow<ActiveRideSession?> = _activeRide.asStateFlow()

    private val _isSseConnected = MutableStateFlow(false)
    override val isSseConnected: StateFlow<Boolean> = _isSseConnected.asStateFlow()

    private val _completedReceipt = MutableStateFlow<RideCompletionReceipt?>(null)
    override val completedReceipt: StateFlow<RideCompletionReceipt?> = _completedReceipt.asStateFlow()

    var cancelCalls = 0
    var refreshStatusCalls = 0

    override suspend fun syncActiveSession(userId: String) = Unit

    override suspend fun reserveScooter(scooter: Scooter, userId: String): Result<ScooterReservation> {
        val reservation = ScooterReservation(
            scooterId = scooter.scooterId,
            userId = userId,
            rideId = "rd_test_1",
            reservationStatus = "LOCKED_FOR_USER",
            expiresInSeconds = 3600,
            expiresAtEpochMillis = clock.nowEpochMillis() + RidePolicies.MAX_RESERVATION_HOLD_MILLIS,
            stationId = scooter.stationId,
            stationName = scooter.stationName,
            stationUrl = scooter.stationUrl,
            stationPort = scooter.stationPort,
            message = "Locked",
            model = scooter.model,
            batteryLevel = scooter.batteryLevel,
            lat = scooter.lat,
            lon = scooter.lon
        )
        _activeReservation.value = reservation
        _activeConnection.value = ActiveConnectionTarget.EdgeStationNode(
            scooter.stationId, scooter.stationName, scooter.stationPort
        )
        return Result.success(reservation)
    }

    override suspend fun cancelReservation(reservation: ScooterReservation, userId: String): Result<Unit> {
        cancelCalls++
        _activeReservation.value = null
        _activeConnection.value = ActiveConnectionTarget.CentralServer(RidePolicies.CENTRAL_SERVER_PORT)
        return Result.success(Unit)
    }

    override suspend fun startRide(userId: String, selectedScooter: Scooter?): Result<ActiveRideSession> {
        val scooter = selectedScooter
            ?: return Result.failure(IllegalStateException("Select scooter first."))
        val session = ActiveRideSession(
            rideId = "rd_active_1",
            scooterId = scooter.scooterId,
            model = scooter.model,
            userId = userId,
            stationId = scooter.stationId,
            stationName = scooter.stationName,
            stationPort = scooter.stationPort,
            stationUrl = scooter.stationUrl,
            status = ActiveRideStatus.MOVING,
            startedAtEpochMs = clock.nowEpochMillis(),
            batteryLevel = scooter.batteryLevel,
            speedKmh = 18.0,
            currentLat = scooter.lat,
            currentLon = scooter.lon
        )
        _activeReservation.value = null
        _activeRide.value = session
        _isSseConnected.value = true
        _activeConnection.value = ActiveConnectionTarget.EdgeStationNode(
            scooter.stationId, scooter.stationName, scooter.stationPort
        )
        return Result.success(session)
    }

    override suspend fun pauseRide(): Result<ActiveRideSession> {
        val current = _activeRide.value ?: return Result.failure(IllegalStateException("No ride"))
        val paused = current.copy(
            status = ActiveRideStatus.PAUSED,
            pausedAtEpochMs = clock.nowEpochMillis(),
            speedKmh = 0.0
        )
        _activeRide.value = paused
        return Result.success(paused)
    }

    override suspend fun resumeRide(): Result<ActiveRideSession> {
        val current = _activeRide.value ?: return Result.failure(IllegalStateException("No ride"))
        val pausedDelta = current.pausedAtEpochMs?.let { (clock.nowEpochMillis() - it) / 1000L } ?: 0L
        val resumed = current.copy(
            status = ActiveRideStatus.MOVING,
            pausedAtEpochMs = null,
            totalPauseSeconds = current.totalPauseSeconds + pausedDelta
        )
        _activeRide.value = resumed
        return Result.success(resumed)
    }

    override suspend fun stopRideWithPhoto(
        lat: Double,
        lon: Double,
        photoBytes: ByteArray,
        filename: String
    ): Result<RideCompletionReceipt> {
        val current = _activeRide.value ?: return Result.failure(IllegalStateException("No ride"))
        val receipt = RideCompletionReceipt(
            rideId = current.rideId,
            scooterId = current.scooterId,
            durationSeconds = 300L,
            distanceMeters = 640L,
            fareCents = 225,
            parkingCompliance = ParkingComplianceVerdict(
                compliant = true,
                violationType = "NONE",
                confidence = 0.96,
                reasoning = "Compliant sidewalk parking."
            )
        )
        _activeRide.value = null
        _isSseConnected.value = false
        _activeConnection.value = ActiveConnectionTarget.CentralServer(RidePolicies.CENTRAL_SERVER_PORT)
        _completedReceipt.value = receipt
        return Result.success(receipt)
    }

    override suspend fun refreshActiveRideStatus() {
        refreshStatusCalls++
    }

    override fun dismissCompletedReceipt() {
        _completedReceipt.value = null
    }

    override suspend fun clearSessionState() {
        _activeRide.value = null
        _activeReservation.value = null
        _completedReceipt.value = null
        _isSseConnected.value = false
    }

    fun emitExternalActiveRide(ride: ActiveRideSession) {
        _activeReservation.value = null
        _activeRide.value = ride
    }
}

class FakeAuthSessionStore(
    initialSession: UserSession? = null,
    initialLoaded: Boolean = true
) : AuthSessionStore {
    private val _session = MutableStateFlow(initialSession)
    override val session: StateFlow<UserSession?> = _session.asStateFlow()

    private val _isLoaded = MutableStateFlow(initialLoaded)
    override val isLoaded: StateFlow<Boolean> = _isLoaded.asStateFlow()

    fun markLoaded() {
        _isLoaded.value = true
    }

    override suspend fun saveSession(userSession: UserSession) {
        _session.value = userSession
    }

    override suspend fun clearSession() {
        _session.value = null
    }
}

class FakeAuthRepository(
    private val sessionStore: FakeAuthSessionStore? = null
) : AuthRepository {
    var loginCalls = 0
    var registerCalls = 0
    var logoutCalls = 0
    var validateResult = true
    var nextLoginResult: Result<UserSession> = Result.success(
        UserSession("usr_1", "Alex Rider", "rider", "jwt_token")
    )
    var nextRegisterResult: Result<UserSession> = Result.success(
        UserSession("usr_2", "New User", "new@test.ro", "jwt_token_2")
    )

    override suspend fun login(email: String, password: String): Result<UserSession> {
        loginCalls++
        nextLoginResult.onSuccess { sessionStore?.saveSession(it) }
        return nextLoginResult
    }

    override suspend fun register(fullName: String, email: String, password: String): Result<UserSession> {
        registerCalls++
        nextRegisterResult.onSuccess { sessionStore?.saveSession(it) }
        return nextRegisterResult
    }

    override suspend fun validateSession(): Boolean {
        if (!validateResult) {
            sessionStore?.clearSession()
        }
        return validateResult
    }

    override suspend fun logout() {
        logoutCalls++
        sessionStore?.clearSession()
    }
}

class FakeRideHistoryRepository : RideHistoryRepository {
    var nextResult: Result<List<RideHistoryItem>> = Result.success(emptyList())

    override suspend fun getUserRideHistory(userId: String): Result<List<RideHistoryItem>> = nextResult
}