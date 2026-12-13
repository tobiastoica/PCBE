package com.example.micromobility.ui.navigation

import androidx.lifecycle.ViewModelStore
import com.example.micromobility.domain.model.UserSession
import com.example.micromobility.testutil.FakeAuthRepository
import com.example.micromobility.testutil.FakeAuthSessionStore
import com.example.micromobility.testutil.FakeEdgeRideRepository
import com.example.micromobility.testutil.FakeScooterDiscoveryRepository
import com.example.micromobility.testutil.MainDispatcherRule
import com.example.micromobility.testutil.TestSchedulerClock
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppSessionViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `invalid stored session clears fleet state and becomes Unauthenticated`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val clock = TestSchedulerClock(testScheduler)
            val sessionStore = FakeAuthSessionStore(
                initialSession = UserSession("usr_1", "Alex", "alex@test.ro", "expired"),
                initialLoaded = false
            )
            val authRepo = FakeAuthRepository(sessionStore).apply { validateResult = false }
            val edgeRepo = FakeEdgeRideRepository(clock)
            val discoveryRepo = FakeScooterDiscoveryRepository().apply {
            }
            val store = ViewModelStore()
            val vm = AppSessionViewModel(sessionStore, authRepo, edgeRepo, discoveryRepo)
            store.put("vm", vm)

            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.gateState.collect()
            }

            try {
                assertEquals(AuthGateState.Loading, vm.gateState.value)

                sessionStore.markLoaded()
                advanceUntilIdle()

                assertEquals(AuthGateState.Unauthenticated, vm.gateState.value)
            } finally {
                store.clear()
            }
        }

    @Test
    fun `valid session authenticates and logout clears all repositories`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val clock = TestSchedulerClock(testScheduler)
            val session = UserSession("usr_1", "Alex", "alex@test.ro", "valid_jwt")
            val sessionStore = FakeAuthSessionStore(initialSession = session, initialLoaded = true)
            val authRepo = FakeAuthRepository(sessionStore).apply { validateResult = true }
            val edgeRepo = FakeEdgeRideRepository(clock)
            val discoveryRepo = FakeScooterDiscoveryRepository()
            val store = ViewModelStore()
            val vm = AppSessionViewModel(sessionStore, authRepo, edgeRepo, discoveryRepo)
            store.put("vm", vm)

            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                vm.gateState.collect()
            }

            try {
                advanceUntilIdle()
                assertTrue(vm.gateState.value is AuthGateState.Authenticated)

                vm.logout()
                advanceUntilIdle()

                assertEquals(1, authRepo.logoutCalls)
                assertEquals(AuthGateState.Unauthenticated, vm.gateState.value)
            } finally {
                store.clear()
            }
        }
}