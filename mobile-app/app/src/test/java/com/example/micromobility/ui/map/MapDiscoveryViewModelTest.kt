package com.example.micromobility.ui.map

import androidx.lifecycle.ViewModelStore
import com.example.micromobility.testutil.FakeEdgeRideRepository
import com.example.micromobility.testutil.FakeLocationProvider
import com.example.micromobility.testutil.FakeScooterDiscoveryRepository
import com.example.micromobility.testutil.MainDispatcherRule
import com.example.micromobility.testutil.TestSchedulerClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MapDiscoveryViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `initial load populates nearby scooters and selects first`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val clock = TestSchedulerClock(testScheduler)
            val discoveryRepo = FakeScooterDiscoveryRepository()
            val edgeRepo = FakeEdgeRideRepository(clock)
            val store = ViewModelStore()
            val viewModel = MapDiscoveryViewModel(
                userId = "usr_1",
                locationProvider = FakeLocationProvider(),
                scooterDiscoveryRepository = discoveryRepo,
                edgeRideRepository = edgeRepo,
                clock = clock
            )
            store.put("vm", viewModel)

            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect()
            }

            try {
                advanceUntilIdle()
                assertEquals(1, discoveryRepo.refreshCalls)
                assertEquals(2, viewModel.uiState.value.nearbyScooters.size)
                assertEquals("sc_101", viewModel.uiState.value.selectedScooterId)
            } finally {
                store.clear()
            }
        }

    @Test
    fun `reserving scooter starts 60-minute countdown and auto-cancels at expiration`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val clock = TestSchedulerClock(testScheduler)
            val discoveryRepo = FakeScooterDiscoveryRepository()
            val edgeRepo = FakeEdgeRideRepository(clock)
            val store = ViewModelStore()
            val viewModel = MapDiscoveryViewModel(
                userId = "usr_1",
                locationProvider = FakeLocationProvider(),
                scooterDiscoveryRepository = discoveryRepo,
                edgeRideRepository = edgeRepo,
                clock = clock
            )
            store.put("vm", viewModel)

            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect()
            }

            try {
                advanceUntilIdle()
                viewModel.reserveSelectedScooter()
                runCurrent()

                assertEquals("sc_101", viewModel.uiState.value.activeReservation?.scooterId)
                assertEquals(3600, viewModel.uiState.value.remainingReservationSeconds)

                advanceTimeBy(1_800_000L)
                runCurrent()
                assertEquals(1800, viewModel.uiState.value.remainingReservationSeconds)

                advanceTimeBy(1_800_000L)
                advanceUntilIdle()

                assertEquals(1, edgeRepo.cancelCalls)
                assertNull(viewModel.uiState.value.activeReservation)
                assertEquals(listOf("sc_101"), discoveryRepo.waitForAvailableCalls)
            } finally {
                store.clear()
            }
        }

    @Test
    fun `external activeRide cancels reservation timer and removes scooter`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val clock = TestSchedulerClock(testScheduler)
            val discoveryRepo = FakeScooterDiscoveryRepository()
            val edgeRepo = FakeEdgeRideRepository(clock)
            val store = ViewModelStore()
            val viewModel = MapDiscoveryViewModel(
                userId = "usr_1",
                locationProvider = FakeLocationProvider(),
                scooterDiscoveryRepository = discoveryRepo,
                edgeRideRepository = edgeRepo,
                clock = clock
            )
            store.put("vm", viewModel)

            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect()
            }

            try {
                advanceUntilIdle()
                viewModel.reserveSelectedScooter()
                runCurrent()
                assertEquals(3600, viewModel.uiState.value.remainingReservationSeconds)

                edgeRepo.emitExternalActiveRide(
                    com.example.micromobility.domain.model.ActiveRideSession(
                        rideId = "rd_ext",
                        scooterId = "sc_101",
                        model = "Ninebot Max",
                        userId = "usr_1",
                        stationId = "station_a",
                        stationName = "Victory Square",
                        stationPort = 8084,
                        stationUrl = "http://127.0.0.1:8084/",
                        status = com.example.micromobility.domain.model.ActiveRideStatus.MOVING,
                        startedAtEpochMs = clock.nowEpochMillis(),
                        currentLat = 45.754,
                        currentLon = 21.226
                    )
                )
                advanceUntilIdle()

                assertEquals(0, viewModel.uiState.value.remainingReservationSeconds)
                assertEquals(0, edgeRepo.cancelCalls)
                assertEquals(listOf("sc_101", "sc_101"), discoveryRepo.removedIds)
            } finally {
                store.clear()
            }
        }
}