package com.example.micromobility.data.repository

import com.example.micromobility.core.session.SessionStorage
import com.example.micromobility.core.validation.PasswordValidator
import com.example.micromobility.data.remote.CentralApiService
import com.example.micromobility.data.remote.dto.LoginRequestDto
import com.example.micromobility.data.remote.dto.RegisterRequestDto
import com.example.micromobility.domain.model.UserSession
import com.example.micromobility.domain.repository.AuthRepository
import com.google.gson.JsonSyntaxException
import java.io.EOFException
import java.io.IOException

class RemoteAuthRepository(
    private val api: CentralApiService,
    private val sessionStorage: SessionStorage
) : AuthRepository {

    override suspend fun login(email: String, password: String): Result<UserSession> {
        return try {
            val username = email.trim().lowercase()
            val response = api.login(LoginRequestDto(username = username, password = password))

            if (!response.isSuccessful) {
                val msg = when (response.code()) {
                    401, 403 -> "Invalid username/email or password."
                    else -> "Login failed (HTTP ${response.code()})."
                }
                return Result.failure(IllegalArgumentException(msg))
            }

            val auth = response.body()
                ?: return Result.failure(IllegalStateException("Empty auth response from server."))

            val userId = fetchUserId(auth.token, auth.username)
            val session = UserSession(
                userId = userId,
                fullName = auth.fullName ?: auth.username,
                email = auth.username,
                accessToken = auth.token
            )
            sessionStorage.saveSession(session)
            Result.success(session)
        } catch (e: IOException) {
            Result.failure(IllegalStateException("Cannot reach Central Server. Check Docker and network settings.", e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun register(
        fullName: String,
        email: String,
        password: String
    ): Result<UserSession> {
        val passwordError = PasswordValidator.validate(password)
        if (passwordError != null) {
            return Result.failure(IllegalArgumentException(passwordError))
        }

        return try {
            val normalizedUsername = email.trim().lowercase()
            val response = api.register(
                RegisterRequestDto(
                    username = normalizedUsername,
                    password = password,
                    fullName = fullName.trim()
                )
            )

            if (response.code() == 409) {
                return Result.failure(IllegalStateException("An account with this email already exists."))
            }
            if (!response.isSuccessful) {
                return Result.failure(IllegalStateException("Registration failed (HTTP ${response.code()})."))
            }

            val auth = response.body()
                ?: return Result.failure(IllegalStateException("Empty registration response from server."))

            val userId = fetchUserId(auth.token, auth.username)
            val session = UserSession(
                userId = userId,
                fullName = auth.fullName ?: fullName.trim(),
                email = auth.username,
                accessToken = auth.token
            )
            sessionStorage.saveSession(session)
            Result.success(session)
        } catch (e: IOException) {
            Result.failure(IllegalStateException("Cannot reach Central Server. Check Docker and network settings.", e))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun logout() {
        sessionStorage.clearSession()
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
        val current = sessionStorage.session.value ?: return false
        return try {
            val res = api.getCurrentUser("Bearer ${current.accessToken}")
            val me = res.body()
            val valid = res.isSuccessful && !me?.userId.isNullOrBlank()
            if (!valid) {
                sessionStorage.clearSession()
            } else if (me != null && (me.userId != current.userId || (!me.fullName.isNullOrBlank() && me.fullName != current.fullName))) {
                sessionStorage.saveSession(
                    current.copy(
                        userId = me.userId,
                        fullName = me.fullName?.takeIf { it.isNotBlank() } ?: current.fullName
                    )
                )
            }
            valid
        } catch (_: EOFException) {
            sessionStorage.clearSession()
            false
        } catch (_: JsonSyntaxException) {
            sessionStorage.clearSession()
            false
        } catch (_: IOException) {
            true
        }
    }
}