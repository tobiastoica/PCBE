package com.example.micromobility.data.remote.sse

import com.example.micromobility.data.mapper.toReceipt
import com.example.micromobility.data.remote.dto.EdgeTelemetryDto
import com.example.micromobility.domain.model.RideCompletionReceipt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class RideTelemetryCoordinator(
    private val sseClient: EdgeSseClient,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {
    private var sseJob: Job? = null

    private val _isSseConnected = MutableStateFlow(false)
    val isSseConnected: StateFlow<Boolean> = _isSseConnected.asStateFlow()

    fun start(
        rideId: String,
        edgeBaseUrl: String,
        scooterId: String,
        onTelemetry: suspend (EdgeTelemetryDto) -> Unit,
        onRideCompleted: suspend (RideCompletionReceipt, String) -> Unit
    ) {
        stop()

        sseJob = scope.launch {
            sseClient.observeRideStream(edgeBaseUrl, rideId).collect { event ->
                when (event) {
                    is EdgeSseEvent.Connected -> _isSseConnected.value = true
                    is EdgeSseEvent.ConnectionState -> _isSseConnected.value = event.isConnected
                    is EdgeSseEvent.Telemetry -> onTelemetry(event.data)
                    is EdgeSseEvent.RideCompleted -> {
                        onRideCompleted(event.receipt.toReceipt(scooterId), scooterId)
                    }
                }
            }
        }
    }

    fun stop() {
        sseJob?.cancel()
        sseJob = null
        _isSseConnected.value = false
    }
}