package com.example.micromobility.data.mapper

import com.google.gson.JsonParser
import retrofit2.Response

internal fun Response<*>.extractErrorMessage(fallback: String): String {
    val body = runCatching { errorBody()?.string() }.getOrNull()
    if (body.isNullOrBlank()) return fallback
    return runCatching {
        val jsonObj = JsonParser.parseString(body).asJsonObject
        jsonObj.get("message")?.asString?.takeIf { it.isNotBlank() } ?: fallback
    }.getOrDefault(fallback)
}