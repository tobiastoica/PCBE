package com.example.micromobility.domain.policy

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AuthFormValidatorTest {

    @Test
    fun `validateLogin rejects empty email or password`() {
        assertNotNull(AuthFormValidator.validateLogin("   ", "secret"))
        assertNotNull(AuthFormValidator.validateLogin("rider", ""))
        assertNull(AuthFormValidator.validateLogin("rider", "rider123"))
    }

    @Test
    fun `validateRegistration enforces name, email, password, and match`() {
        assertNotNull(AuthFormValidator.validateRegistration("Al", "a@b.ro", "Scooter2026!", "Scooter2026!"))
        assertNotNull(AuthFormValidator.validateRegistration("Alex Pop", "invalid", "Scooter2026!", "Scooter2026!"))
        assertNotNull(AuthFormValidator.validateRegistration("Alex Pop", "a@b.ro", "Scooter2026!", "Different2026!"))
        assertNull(AuthFormValidator.validateRegistration("Alex Pop", "alex@b.ro", "Scooter2026!", "Scooter2026!"))
    }
}