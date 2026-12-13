package com.example.micromobility.domain.session

fun interface TokenProvider {
    fun accessToken(): String?
}