package com.example.micromobility.data.remote.datasource

import com.example.micromobility.data.mapper.extractErrorMessage
import com.example.micromobility.data.remote.config.EdgeStationClientManager
import com.example.micromobility.data.remote.dto.EdgeReservationResponseDto
import com.example.micromobility.data.remote.dto.EdgeReserveRequestDto
import com.example.micromobility.data.remote.dto.EdgeRideActionRequestDto
import com.example.micromobility.data.remote.dto.EdgeRideResponseDto
import com.example.micromobility.data.remote.dto.EdgeRideStopResponseDto
import com.example.micromobility.domain.common.DomainException
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

sealed interface EdgeRideLookupResult {
    data class Found(val ride: EdgeRideResponseDto) : EdgeRideLookupResult
    data object NotFound : EdgeRideLookupResult
    data object Unreachable : EdgeRideLookupResult
}

sealed interface EdgeStopRideResult {
    data class Stopped(val response: EdgeRideStopResponseDto) : EdgeStopRideResult
    data class BadRequest(val errorMessage: String) : EdgeStopRideResult
}

class EdgeRideDataSource(
    private val edgeClientManager: EdgeStationClientManager
) {
    suspend fun reserveScooter(
        stationPort: Int,
        stationName: String,
        scooterId: String,
        userId: String
    ): Result<EdgeReservationResponseDto> = safeApiCall(
        networkErrorMessage = "Cannot reach Edge Station $stationName (:$stationPort). Check Docker and adb reverse.",
        httpErrorFallback = { code -> "Could not reserve $scooterId on $stationName (HTTP $code)." },
        call = {
            edgeClientManager.getService(stationPort).reserveScooter(
                EdgeReserveRequestDto(scooterId = scooterId, userId = userId)
            )
        }
    )

    suspend fun cancelReservation(
        stationPort: Int,
        scooterId: String,
        userId: String
    ): Result<Unit> {
        return try {
            val response = edgeClientManager.getService(stationPort).cancelReservation(
                EdgeReserveRequestDto(scooterId = scooterId, userId = userId)
            )
            if (!response.isSuccessful && response.code() != 400) {
                val code = response.code()
                val msg = response.extractErrorMessage(
                    "Could not cancel reservation on Edge Station (HTTP $code)."
                )
                return Result.failure(toDomainHttpError(code, msg))
            }
            Result.success(Unit)
        } catch (e: IOException) {
            Result.failure(
                DomainException.NetworkUnavailable(
                    "Cannot reach Edge Station (:$stationPort) to cancel reservation.",
                    e
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun startRide(
        stationPort: Int,
        stationName: String,
        rideId: String
    ): Result<EdgeRideResponseDto> = safeApiCall(
        networkErrorMessage = "Cannot reach Edge Station $stationName (:$stationPort). Check Docker and adb reverse.",
        httpErrorFallback = { code -> "Could not start ride on $stationName (HTTP $code)." },
        call = {
            edgeClientManager.getService(stationPort).startRide(EdgeRideActionRequestDto(rideId))
        }
    )

    suspend fun pauseRide(
        stationPort: Int,
        stationName: String,
        rideId: String
    ): Result<EdgeRideResponseDto> = safeApiCall(
        networkErrorMessage = "Cannot reach Edge Station $stationName (:$stationPort) to pause ride.",
        httpErrorFallback = { code -> "Could not pause ride (HTTP $code)." },
        call = {
            edgeClientManager.getService(stationPort).pauseRide(EdgeRideActionRequestDto(rideId))
        }
    )

    suspend fun resumeRide(
        stationPort: Int,
        stationName: String,
        rideId: String
    ): Result<EdgeRideResponseDto> = safeApiCall(
        networkErrorMessage = "Cannot reach Edge Station $stationName (:$stationPort) to resume ride.",
        httpErrorFallback = { code -> "Could not resume ride (HTTP $code)." },
        call = {
            edgeClientManager.getService(stationPort).resumeRide(EdgeRideActionRequestDto(rideId))
        }
    )

    suspend fun getRide(stationPort: Int, rideId: String): EdgeRideLookupResult {
        return try {
            val res = edgeClientManager.getService(stationPort).getRide(rideId)
            val body = res.body()
            when {
                res.isSuccessful && body != null -> EdgeRideLookupResult.Found(body)
                res.code() == 404 -> EdgeRideLookupResult.NotFound
                else -> EdgeRideLookupResult.Unreachable
            }
        } catch (_: IOException) {
            EdgeRideLookupResult.Unreachable
        }
    }

    suspend fun stopRideWithPhoto(
        stationPort: Int,
        stationName: String,
        rideId: String,
        lat: Double,
        lon: Double,
        photoBytes: ByteArray,
        filename: String
    ): Result<EdgeStopRideResult> {
        return try {
            val rideIdBody = rideId.toRequestBody("text/plain".toMediaType())
            val latBody = lat.toString().toRequestBody("text/plain".toMediaType())
            val lonBody = lon.toString().toRequestBody("text/plain".toMediaType())
            val photoBody = photoBytes.toRequestBody("image/jpeg".toMediaType())
            val photoPart = MultipartBody.Part.createFormData("photoFile", filename, photoBody)

            val response = edgeClientManager.getService(stationPort)
                .stopRideMultipart(rideIdBody, latBody, lonBody, photoPart)

            if (response.isSuccessful) {
                val dto = response.body()
                    ?: return Result.failure(
                        DomainException.ServerError(
                            response.code(),
                            "Empty stop response from Edge Station."
                        )
                    )
                return Result.success(EdgeStopRideResult.Stopped(dto))
            }

            val code = response.code()
            if (code == 400) {
                return Result.success(
                    EdgeStopRideResult.BadRequest(
                        response.extractErrorMessage("Could not stop ride (HTTP 400).")
                    )
                )
            }

            val msg = response.extractErrorMessage("Could not stop ride (HTTP $code).")
            Result.failure(toDomainHttpError(code, msg))
        } catch (e: IOException) {
            Result.failure(
                DomainException.NetworkUnavailable(
                    "Cannot reach Edge Station $stationName (:$stationPort) to upload parking photo.",
                    e
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun toDomainHttpError(code: Int, message: String): DomainException = when (code) {
        401, 403 -> DomainException.Unauthorized(message)
        409 -> DomainException.Conflict(message)
        else -> DomainException.ServerError(code, message)
    }
}