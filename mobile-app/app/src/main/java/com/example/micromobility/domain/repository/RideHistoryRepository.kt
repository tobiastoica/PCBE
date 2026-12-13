package com.example.micromobility.domain.repository

import com.example.micromobility.domain.model.RideHistoryItem

interface RideHistoryRepository {
    suspend fun getUserRideHistory(userId: String): Result<List<RideHistoryItem>>
}