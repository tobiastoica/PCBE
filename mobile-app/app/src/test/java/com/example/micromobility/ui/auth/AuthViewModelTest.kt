package com.example.micromobility.ui.auth

import androidx.lifecycle.ViewModelStore
import com.example.micromobility.testutil.FakeAuthRepository
import com.example.micromobility.testutil.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @Test
    fun `login validates empty email locally before calling repository`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val repo = FakeAuthRepository()
            val viewModel = AuthViewModel(repo, isDemoLoginEnabled = false)
            viewModel.onEmailChange("   ")
            viewModel.onPasswordChange("rider123")

            viewModel.login()

            assertEquals(0, repo.loginCalls)
            assertNotNull(viewModel.uiState.value.errorMessage)
        }

    @Test
    fun `loginAsDefaultRider only works when demo login is enabled`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val disabledRepo = FakeAuthRepository()
            val disabledVm = AuthViewModel(disabledRepo, isDemoLoginEnabled = false)
            disabledVm.loginAsDefaultRider()
            advanceUntilIdle()
            assertEquals(0, disabledRepo.loginCalls)

            val enabledRepo = FakeAuthRepository()
            val store = ViewModelStore().apply {
                val vm = AuthViewModel(enabledRepo, isDemoLoginEnabled = true)
                put("vm", vm)
                vm.loginAsDefaultRider()
            }
            try {
                advanceUntilIdle()
                assertEquals(1, enabledRepo.loginCalls)
            } finally {
                store.clear()
            }
        }

    @Test
    fun `register delegates valid form and clears errors`() =
        runTest(mainDispatcherRule.testDispatcher) {
            val repo = FakeAuthRepository()
            val store = ViewModelStore()
            val vm = AuthViewModel(repo)
            store.put("vm", vm)

            try {
                vm.onFullNameChange("Alex Rider")
                vm.onEmailChange("alex@test.ro")
                vm.onPasswordChange("Scooter2026!")
                vm.onConfirmPasswordChange("Scooter2026!")
                vm.register()
                advanceUntilIdle()

                assertEquals(1, repo.registerCalls)
                assertNull(vm.uiState.value.errorMessage)
            } finally {
                store.clear()
            }
        }
}