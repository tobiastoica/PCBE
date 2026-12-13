package com.example.micromobility.data.remote.datasource

import com.example.micromobility.data.remote.api.CentralHistoryApi
import com.example.micromobility.data.remote.dto.RideHistoryDto

class CentralHistoryDataSource(
    private val api: CentralHistoryApi
) {
    suspend fun fetchUserRideHistory(userId: String): Result<List<RideHistoryDto>> = safeApiCall(
        networkErrorMessage = "Cannot reach Central Server for ride history.",
        httpErrorFallback = { code ->
            if (code == 401 || code == 403) {
                "Session expired. Please sign in again."
            } else {
                "Failed to load ride history (HTTP $code)."
            }
        },
        call = { api.getUserRides(userId) }
    )
}