package com.example.micromobility.domain.policy

object AuthFormValidator {
    private const val MIN_NAME_LENGTH = 3
    private const val MAX_EMAIL_LENGTH = 64
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun validateLogin(email: String, password: String): String? {
        return when {
            email.trim().isEmpty() -> "Please enter your username or email."
            password.isEmpty() -> "Please enter your password."
            else -> null
        }
    }

    fun validateRegistration(
        fullName: String,
        email: String,
        password: String,
        confirmPassword: String
    ): String? {
        val trimmedEmail = email.trim()
        return when {
            fullName.trim().length < MIN_NAME_LENGTH ->
                "Please enter your full name (at least $MIN_NAME_LENGTH characters)."
            !EMAIL_REGEX.matches(trimmedEmail) ->
                "Please enter a valid email address."
            trimmedEmail.length > MAX_EMAIL_LENGTH ->
                "Email must be at most $MAX_EMAIL_LENGTH characters."
            else -> PasswordValidator.validate(password)
                ?: if (password != confirmPassword) "Passwords do not match." else null
        }
    }
}