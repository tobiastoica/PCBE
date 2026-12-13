package com.example.micromobility.ui.ride

import androidx.lifecycle.ViewModelStore
import com.example.micromobility.domain.model.ActiveRideStatus
import com.example.micromobility.testutil.FakeEdgeRideRepository
import com.example.micromobility.testutil.FakeScooterDiscoveryRepository
import com.example.micromobility.testutil.MainDispatcherRule
import com.example.micromobility.testutil.TestSchedulerClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ActiveRideViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `startRide updates elapsed duration and fare estimate over virtual time`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val clock = TestSchedulerClock(testScheduler)
            val edgeRepo = FakeEdgeRideRepository(clock)
            val store = ViewModelStore()
            val viewModel = ActiveRideViewModel("usr_1", edgeRepo, clock)
            store.put("vm", viewModel)

            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect()
            }

            try {
                val scooter = FakeScooterDiscoveryRepository.sampleScooters().first()
                viewModel.startRide(scooter)
                runCurrent()

                assertNotNull(viewModel.uiState.value.activeRide)
                assertEquals(100, viewModel.uiState.value.estimatedFareCents)

                advanceTimeBy(65_000L)
                runCurrent()

                assertEquals(65L, viewModel.uiState.value.elapsedRideSeconds)
                assertEquals(150, viewModel.uiState.value.estimatedFareCents)
            } finally {
                store.clear()
            }
        }

    @Test
    fun `pauseRide tracks 60-minute hold timer and refreshes status on timeout`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val clock = TestSchedulerClock(testScheduler)
            val edgeRepo = FakeEdgeRideRepository(clock)
            val store = ViewModelStore()
            val viewModel = ActiveRideViewModel("usr_1", edgeRepo, clock)
            store.put("vm", viewModel)

            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect()
            }

            try {
                viewModel.startRide(FakeScooterDiscoveryRepository.sampleScooters().first())
                runCurrent()

                viewModel.pauseRide()
                runCurrent()

                assertEquals(ActiveRideStatus.PAUSED, viewModel.uiState.value.activeRide?.status)
                assertEquals(3600, viewModel.uiState.value.remainingPauseSeconds)

                advanceTimeBy(1_800_000L)
                runCurrent()
                assertEquals(1800, viewModel.uiState.value.remainingPauseSeconds)

                advanceTimeBy(1_800_000L)
                runCurrent()
                assertEquals(0, viewModel.uiState.value.remainingPauseSeconds)
                assertEquals(1, edgeRepo.refreshStatusCalls)
            } finally {
                store.clear()
            }
        }

    @Test
    fun `submitStopRidePhoto closes camera and exposes completion receipt`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val clock = TestSchedulerClock(testScheduler)
            val edgeRepo = FakeEdgeRideRepository(clock)
            val store = ViewModelStore()
            val viewModel = ActiveRideViewModel("usr_1", edgeRepo, clock)
            store.put("vm", viewModel)

            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                viewModel.uiState.collect()
            }

            try {
                viewModel.startRide(FakeScooterDiscoveryRepository.sampleScooters().first())
                runCurrent()

                viewModel.openParkingCamera()
                runCurrent()
                assertTrue(viewModel.uiState.value.isParkingCameraOpen)

                viewModel.submitStopRidePhoto(byteArrayOf(1, 2, 3), "compliant.jpg")
                runCurrent()

                assertFalse(viewModel.uiState.value.isParkingCameraOpen)
                assertNull(viewModel.uiState.value.activeRide)
                assertEquals(225, viewModel.uiState.value.completedReceipt?.fareCents)
            } finally {
                store.clear()
            }
        }
}