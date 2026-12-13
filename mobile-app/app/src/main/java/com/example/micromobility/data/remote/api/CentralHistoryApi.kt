package com.example.micromobility.data.remote.api

import com.example.micromobility.data.remote.dto.RideHistoryDto
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path

interface CentralHistoryApi {

    @GET("api/v1/users/{id}/rides")
    suspend fun getUserRides(@Path("id") userId: String): Response<List<RideHistoryDto>>
}