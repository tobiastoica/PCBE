package com.example.micromobility.data.remote.interceptor

import com.example.micromobility.domain.session.TokenProvider
import okhttp3.Interceptor
import okhttp3.Response

class AuthInterceptor(
    private val tokenProvider: TokenProvider
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val original = chain.request()
        val path = original.url.encodedPath

        val isPublicAuth = path.endsWith("/api/v1/auth/login") || path.endsWith("/api/v1/auth/register")
        val hasExplicitAuth = original.header("Authorization") != null
        val token = tokenProvider.accessToken()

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