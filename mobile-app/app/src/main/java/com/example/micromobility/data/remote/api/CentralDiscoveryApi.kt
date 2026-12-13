package com.example.micromobility.data.remote.api

import com.example.micromobility.data.remote.dto.ScooterNearbyDto
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface CentralDiscoveryApi {

    @GET("api/v1/scooters/nearby")
    suspend fun getNearbyScooters(
        @Query("lat") lat: Double,
        @Query("lon") lon: Double,
        @Query("radiusMeters") radiusMeters: Double
    ): Response<List<ScooterNearbyDto>>

    @GET("api/v1/scooters/{id}")
    suspend fun getScooterDetails(@Path("id") scooterId: String): Response<ScooterNearbyDto>
}