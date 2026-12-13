package com.example.micromobility.domain.common

sealed class DomainException(
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause) {
    class NetworkUnavailable(message: String, cause: Throwable? = null) : DomainException(message, cause)
    class Unauthorized(message: String) : DomainException(message)
    class Conflict(message: String) : DomainException(message)
    class ValidationFailed(message: String) : DomainException(message)
    class ServerError(val statusCode: Int, message: String) : DomainException(message)
}