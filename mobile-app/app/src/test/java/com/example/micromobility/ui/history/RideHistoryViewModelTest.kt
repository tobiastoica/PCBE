package com.example.micromobility.ui.history

import androidx.lifecycle.ViewModelStore
import com.example.micromobility.domain.common.DomainException
import com.example.micromobility.domain.model.RideHistoryItem
import com.example.micromobility.testutil.FakeRideHistoryRepository
import com.example.micromobility.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RideHistoryViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `init loads history and retry recovers from failure`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val repo = FakeRideHistoryRepository().apply {
                nextResult = Result.failure(DomainException.NetworkUnavailable("Offline"))
            }
            val store = ViewModelStore()
            val vm = RideHistoryViewModel("usr_1", repo)
            store.put("vm", vm)

            try {
                advanceUntilIdle()
                assertFalse(vm.uiState.value.isLoading)
                assertEquals("Offline", vm.uiState.value.errorMessage)

                val item = RideHistoryItem(
                    rideId = "rd_1",
                    scooterId = "sc_101",
                    userId = "usr_1",
                    startTime = "2026-12-13T10:00:00Z",
                    endTime = "2026-12-13T10:05:00Z",
                    startLat = 45.7538,
                    startLon = 21.2257,
                    endLat = 45.7508,
                    endLon = 21.2211,
                    photoUrl = null,
                    isCompliantParking = true,
                    parkingViolationReason = null,
                    fareCents = 225
                )
                repo.nextResult = Result.success(listOf(item))

                vm.loadHistory()
                advanceUntilIdle()

                assertNull(vm.uiState.value.errorMessage)
                assertEquals(listOf(item), vm.uiState.value.rides)
            } finally {
                store.clear()
            }
        }
}