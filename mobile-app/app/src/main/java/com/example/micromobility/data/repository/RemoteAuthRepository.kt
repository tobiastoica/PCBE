package com.example.micromobility.data.repository

import com.example.micromobility.data.remote.api.CentralAuthApi
import com.example.micromobility.data.remote.datasource.safeApiCall
import com.example.micromobility.data.remote.dto.LoginRequestDto
import com.example.micromobility.data.remote.dto.RegisterRequestDto
import com.example.micromobility.domain.common.DomainException
import com.example.micromobility.domain.model.UserSession
import com.example.micromobility.domain.policy.PasswordValidator
import com.example.micromobility.domain.repository.AuthRepository
import com.example.micromobility.domain.session.AuthSessionStore
import com.google.gson.JsonSyntaxException
import java.io.EOFException
import java.io.IOException

class RemoteAuthRepository(
    private val api: CentralAuthApi,
    private val authSessionStore: AuthSessionStore
) : AuthRepository {

    override suspend fun login(email: String, password: String): Result<UserSession> {
        val username = email.trim().lowercase()
        val auth = safeApiCall(
            networkErrorMessage = "Cannot reach Central Server. Check Docker and network settings.",
            httpErrorFallback = { code ->
                when (code) {
                    401, 403 -> "Invalid username/email or password."
                    else -> "Login failed (HTTP $code)."
                }
            },
            call = { api.login(LoginRequestDto(username = username, password = password)) }
        ).getOrElse { return Result.failure(it) }

        val userId = fetchUserId(auth.token, auth.username)
        val session = UserSession(
            userId = userId,
            fullName = auth.fullName ?: auth.username,
            email = auth.username,
            accessToken = auth.token
        )
        authSessionStore.saveSession(session)
        return Result.success(session)
    }

    override suspend fun register(
        fullName: String,
        email: String,
        password: String
    ): Result<UserSession> {
        val passwordError = PasswordValidator.validate(password)
        if (passwordError != null) {
            return Result.failure(DomainException.ValidationFailed(passwordError))
        }

        val normalizedUsername = email.trim().lowercase()
        val auth = safeApiCall(
            networkErrorMessage = "Cannot reach Central Server. Check Docker and network settings.",
            httpErrorFallback = { code ->
                if (code == 409) {
                    "An account with this email already exists."
                } else {
                    "Registration failed (HTTP $code)."
                }
            },
            call = {
                api.register(
                    RegisterRequestDto(
                        username = normalizedUsername,
                        password = password,
                        fullName = fullName.trim()
                    )
                )
            }
        ).getOrElse { return Result.failure(it) }

        val userId = fetchUserId(auth.token, auth.username)
        val session = UserSession(
            userId = userId,
            fullName = auth.fullName ?: fullName.trim(),
            email = auth.username,
            accessToken = auth.token
        )
        authSessionStore.saveSession(session)
        return Result.success(session)
    }

    override suspend fun logout() {
        authSessionStore.clearSession()
    }

    private suspend fun fetchUserId(token: String, fallbackUsername: String): String {
        return try {
            val meResponse = api.getCurrentUser("Bearer $token")
            meResponse.body()?.userId?.takeIf { it.isNotBlank() } ?: fallbackUsername
        } catch (_: Exception) {
            fallbackUsername
        }
    }

    override suspend fun validateSession(): Boolean {
        val current = authSessionStore.session.value ?: return false
        return try {
            val res = api.getCurrentUser("Bearer ${current.accessToken}")
            val me = res.body()
            val valid = res.isSuccessful && !me?.userId.isNullOrBlank()
            if (!valid) {
                authSessionStore.clearSession()
            } else if (me != null && (me.userId != current.userId || (!me.fullName.isNullOrBlank() && me.fullName != current.fullName))) {
                authSessionStore.saveSession(
                    current.copy(
                        userId = me.userId,
                        fullName = me.fullName?.takeIf { it.isNotBlank() } ?: current.fullName
                    )
                )
            }
            valid
        } catch (_: EOFException) {
            authSessionStore.clearSession()
            false
        } catch (_: JsonSyntaxException) {
            authSessionStore.clearSession()
            false
        } catch (_: IOException) {
            true
        }
    }
}