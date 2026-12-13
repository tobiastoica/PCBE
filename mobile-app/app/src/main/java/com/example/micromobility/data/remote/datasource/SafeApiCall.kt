package com.example.micromobility.data.remote.datasource

import com.example.micromobility.data.mapper.extractErrorMessage
import com.example.micromobility.domain.common.DomainException
import retrofit2.Response
import java.io.IOException

internal suspend inline fun <T> safeApiCall(
    networkErrorMessage: String,
    crossinline httpErrorFallback: (code: Int) -> String,
    crossinline call: suspend () -> Response<T>
): Result<T> {
    return try {
        val response = call()
        if (!response.isSuccessful) {
            val code = response.code()
            val message = response.extractErrorMessage(httpErrorFallback(code))
            val error = when (code) {
                401, 403 -> DomainException.Unauthorized(message)
                409 -> DomainException.Conflict(message)
                else -> DomainException.ServerError(code, message)
            }
            return Result.failure(error)
        }
        val body = response.body()
            ?: return Result.failure(DomainException.ServerError(response.code(), "Empty response from server."))
        Result.success(body)
    } catch (e: IOException) {
        Result.failure(DomainException.NetworkUnavailable(networkErrorMessage, e))
    } catch (e: Exception) {
        Result.failure(e)
    }
}