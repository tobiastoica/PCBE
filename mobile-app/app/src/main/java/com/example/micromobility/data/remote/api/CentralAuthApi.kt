package com.example.micromobility.data.remote.api

import com.example.micromobility.data.remote.dto.AuthResponseDto
import com.example.micromobility.data.remote.dto.LoginRequestDto
import com.example.micromobility.data.remote.dto.RegisterRequestDto
import com.example.micromobility.data.remote.dto.UserMeDto
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST

interface CentralAuthApi {

    @POST("api/v1/auth/login")
    suspend fun login(@Body request: LoginRequestDto): Response<AuthResponseDto>

    @POST("api/v1/auth/register")
    suspend fun register(@Body request: RegisterRequestDto): Response<AuthResponseDto>

    @GET("api/v1/auth/me")
    suspend fun getCurrentUser(
        @Header("Authorization") bearerToken: String
    ): Response<UserMeDto>
}