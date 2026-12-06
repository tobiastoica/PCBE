package com.example.micromobility.data.remote

import com.example.micromobility.BuildConfig
import com.example.micromobility.core.session.SessionStorage
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.net.URI
import java.util.concurrent.TimeUnit

object NetworkModule {

    fun createCentralApiService(sessionStorage: SessionStorage): CentralApiService {
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BODY
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }

        val okHttp = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(sessionStorage))
            .addInterceptor(logging)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

        return Retrofit.Builder()
            .baseUrl(BuildConfig.CENTRAL_BASE_URL)
            .client(okHttp)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(CentralApiService::class.java)
    }

    fun resolveEdgeBaseUrl(stationPort: Int): String {
        val centralHost = URI(BuildConfig.CENTRAL_BASE_URL).host ?: "10.0.2.2"
        return "http://$centralHost:$stationPort/"
    }
}