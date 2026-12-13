package com.example.micromobility.data.remote.sse

import com.example.micromobility.data.remote.dto.EdgeRideStopResponseDto
import com.example.micromobility.data.remote.dto.EdgeTelemetryDto
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

sealed interface EdgeSseEvent {
    data class Connected(val rideId: String) : EdgeSseEvent
    data class ConnectionState(val isConnected: Boolean) : EdgeSseEvent
    data class Telemetry(val data: EdgeTelemetryDto) : EdgeSseEvent
    data class RideCompleted(val receipt: EdgeRideStopResponseDto) : EdgeSseEvent
}

class EdgeSseClient(
    private val sseOkHttpClient: OkHttpClient,
    private val gson: Gson = Gson()
) {
    fun observeRideStream(edgeBaseUrl: String, rideId: String): Flow<EdgeSseEvent> = callbackFlow {
        val cancelled = AtomicBoolean(false)
        var currentCall: Call? = null

        val job = launch(Dispatchers.IO) {
            val streamUrl = "${edgeBaseUrl.trimEnd('/')}/api/v1/rides/$rideId/stream"
            var terminalReached = false

            while (!cancelled.get() && !terminalReached) {
                val request = Request.Builder()
                    .url(streamUrl)
                    .header("Accept", "text/event-stream")
                    .header("Cache-Control", "no-cache")
                    .get()
                    .build()

                val call = sseOkHttpClient.newCall(request)
                currentCall = call

                try {
                    call.execute().use { response ->
                        if (!response.isSuccessful) {
                            trySend(EdgeSseEvent.ConnectionState(false))
                            if (response.code == 404 || response.code == 410) {
                                terminalReached = true
                            }
                        } else {
                            trySend(EdgeSseEvent.ConnectionState(true))
                            val source = response.body?.source()
                            if (source != null) {
                                var eventName = "message"
                                val dataBuffer = StringBuilder()

                                while (!cancelled.get()) {
                                    val line = source.readUtf8Line() ?: break

                                    when {
                                        line.isEmpty() -> {
                                            if (dataBuffer.isNotEmpty()) {
                                                val payload = dataBuffer.toString().trimEnd('\n')
                                                val completed = dispatchEvent(
                                                    eventName = eventName,
                                                    payload = payload,
                                                    rideId = rideId,
                                                    emit = { trySend(it) }
                                                )
                                                dataBuffer.clear()
                                                if (completed) {
                                                    terminalReached = true
                                                    break
                                                }
                                            }
                                            eventName = "message"
                                        }
                                        line.startsWith(":") -> Unit
                                        line.startsWith("event:") -> {
                                            eventName = line.substringAfter("event:").trim()
                                        }
                                        line.startsWith("data:") -> {
                                            val chunk = line.substringAfter("data:").removePrefix(" ")
                                            dataBuffer.append(chunk).append('\n')
                                        }
                                    }
                                }
                            }
                        }
                    }
                } catch (_: IOException) {
                    if (!cancelled.get()) {
                        trySend(EdgeSseEvent.ConnectionState(false))
                    }
                } catch (_: Exception) {
                    if (!cancelled.get()) {
                        trySend(EdgeSseEvent.ConnectionState(false))
                    }
                }

                if (!cancelled.get() && !terminalReached) {
                    delay(1500L)
                }
            }
            close()
        }

        awaitClose {
            cancelled.set(true)
            currentCall?.cancel()
            job.cancel()
        }
    }

    private fun dispatchEvent(
        eventName: String,
        payload: String,
        rideId: String,
        emit: (EdgeSseEvent) -> Unit
    ): Boolean {
        return when (eventName.lowercase()) {
            "connected" -> {
                emit(EdgeSseEvent.Connected(rideId))
                false
            }
            "telemetry" -> {
                runCatching { gson.fromJson(payload, EdgeTelemetryDto::class.java) }
                    .getOrNull()
                    ?.let { emit(EdgeSseEvent.Telemetry(it)) }
                false
            }
            "ride_completed" -> {
                val receipt = runCatching {
                    gson.fromJson(payload, EdgeRideStopResponseDto::class.java)
                }.getOrNull()
                if (receipt != null) {
                    emit(EdgeSseEvent.RideCompleted(receipt))
                    true
                } else {
                    false
                }
            }
            else -> false
        }
    }
}