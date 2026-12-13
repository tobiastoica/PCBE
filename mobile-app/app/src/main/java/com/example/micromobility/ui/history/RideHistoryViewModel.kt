package com.example.micromobility.ui.history

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.micromobility.domain.model.RideHistoryItem
import com.example.micromobility.domain.repository.RideHistoryRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RideHistoryUiState(
    val rides: List<RideHistoryItem> = emptyList(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null
)

class RideHistoryViewModel(
    private val userId: String,
    private val rideHistoryRepository: RideHistoryRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(RideHistoryUiState())
    val uiState: StateFlow<RideHistoryUiState> = _uiState.asStateFlow()

    init {
        loadHistory()
    }

    fun loadHistory() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }
            val result = rideHistoryRepository.getUserRideHistory(userId)
            _uiState.update { current ->
                result.fold(
                    onSuccess = { list -> current.copy(rides = list, isLoading = false) },
                    onFailure = { err -> current.copy(isLoading = false, errorMessage = err.message) }
                )
            }
        }
    }

    companion object {
        fun provideFactory(
            userId: String,
            rideHistoryRepository: RideHistoryRepository
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return RideHistoryViewModel(userId, rideHistoryRepository) as T
            }
        }
    }
}