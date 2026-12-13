package com.example.micromobility.data.remote.api

import com.example.micromobility.data.remote.dto.EdgeReservationResponseDto
import com.example.micromobility.data.remote.dto.EdgeReserveRequestDto
import com.example.micromobility.data.remote.dto.EdgeRideActionRequestDto
import com.example.micromobility.data.remote.dto.EdgeRideResponseDto
import com.example.micromobility.data.remote.dto.EdgeRideStopResponseDto
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path

interface EdgeStationApi {

    @POST("api/v1/rides/reserve")
    suspend fun reserveScooter(
        @Body request: EdgeReserveRequestDto
    ): Response<EdgeReservationResponseDto>

    @POST("api/v1/rides/reserve/cancel")
    suspend fun cancelReservation(
        @Body request: EdgeReserveRequestDto
    ): Response<EdgeReservationResponseDto>

    @POST("api/v1/rides/start")
    suspend fun startRide(
        @Body request: EdgeRideActionRequestDto
    ): Response<EdgeRideResponseDto>

    @POST("api/v1/rides/pause")
    suspend fun pauseRide(
        @Body request: EdgeRideActionRequestDto
    ): Response<EdgeRideResponseDto>

    @POST("api/v1/rides/resume")
    suspend fun resumeRide(
        @Body request: EdgeRideActionRequestDto
    ): Response<EdgeRideResponseDto>

    @GET("api/v1/rides/{rideId}")
    suspend fun getRide(
        @Path("rideId") rideId: String
    ): Response<EdgeRideResponseDto>

    @Multipart
    @POST("api/v1/rides/stop")
    suspend fun stopRideMultipart(
        @Part("rideId") rideId: RequestBody,
        @Part("lat") lat: RequestBody?,
        @Part("lon") lon: RequestBody?,
        @Part photoFile: MultipartBody.Part
    ): Response<EdgeRideStopResponseDto>
}