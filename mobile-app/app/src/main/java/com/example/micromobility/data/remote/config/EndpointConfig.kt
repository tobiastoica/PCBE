package com.example.micromobility.data.remote.config

import java.net.URI

data class EndpointConfig(
    val centralBaseUrl: String
) {
    private val host: String by lazy {
        URI(centralBaseUrl).host ?: "10.0.2.2"
    }

    fun resolveEdgeBaseUrl(stationPort: Int): String = "http://$host:$stationPort/"
}