package com.example.micromobility.data.repository

import com.example.micromobility.data.mapper.toDomain
import com.example.micromobility.data.remote.datasource.CentralHistoryDataSource
import com.example.micromobility.domain.model.RideHistoryItem
import com.example.micromobility.domain.repository.RideHistoryRepository

class RemoteRideHistoryRepository(
    private val dataSource: CentralHistoryDataSource
) : RideHistoryRepository {

    override suspend fun getUserRideHistory(userId: String): Result<List<RideHistoryItem>> {
        return dataSource.fetchUserRideHistory(userId).map { list -> list.map { it.toDomain() } }
    }
}