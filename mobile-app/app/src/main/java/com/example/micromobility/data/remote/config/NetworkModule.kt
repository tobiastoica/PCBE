package com.example.micromobility.data.remote.config

import com.example.micromobility.BuildConfig
import com.example.micromobility.data.remote.api.EdgeStationApi
import com.example.micromobility.data.remote.interceptor.AuthInterceptor
import com.example.micromobility.data.remote.sse.EdgeSseClient
import com.example.micromobility.domain.session.TokenProvider
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class EdgeStationClientManager(
    private val endpointConfig: EndpointConfig
) {
    private val restClient: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.HEADERS
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }
        OkHttpClient.Builder()
            .addInterceptor(logging)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private val sseOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    val sseClient: EdgeSseClient by lazy {
        EdgeSseClient(sseOkHttpClient)
    }

    private val serviceCache = ConcurrentHashMap<Int, EdgeStationApi>()

    fun getService(stationPort: Int): EdgeStationApi {
        return serviceCache.computeIfAbsent(stationPort) { port ->
            Retrofit.Builder()
                .baseUrl(endpointConfig.resolveEdgeBaseUrl(port))
                .client(restClient)
                .addConverterFactory(GsonConverterFactory.create())
                .build()
                .create(EdgeStationApi::class.java)
        }
    }
}

object NetworkModule {

    fun createCentralRetrofit(
        endpointConfig: EndpointConfig,
        tokenProvider: TokenProvider
    ): Retrofit {
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BODY
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }

        val okHttp = OkHttpClient.Builder()
            .addInterceptor(AuthInterceptor(tokenProvider))
            .addInterceptor(logging)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

        return Retrofit.Builder()
            .baseUrl(endpointConfig.centralBaseUrl)
            .client(okHttp)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
    }

    fun createEdgeStationClientManager(endpointConfig: EndpointConfig): EdgeStationClientManager {
        return EdgeStationClientManager(endpointConfig)
    }
}