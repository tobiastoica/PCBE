package com.example.micromobility.data.remote

import com.example.micromobility.core.session.SessionStorage
import okhttp3.Interceptor
import okhttp3.Response

class AuthInterceptor(
    private val sessionStorage: SessionStorage
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val path = original.url.encodedPath

        val isPublicAuth = path.endsWith("/api/v1/auth/login") || path.endsWith("/api/v1/auth/register")
        val hasExplicitAuth = original.header("Authorization") != null
        val token = sessionStorage.session.value?.accessToken

        val request = if (!isPublicAuth && !hasExplicitAuth && !token.isNullOrBlank()) {
            original.newBuilder()
                .header("Authorization", "Bearer $token")
                .build()
        } else {
            original
        }
        return chain.proceed(request)
    }
}