package com.example.micromobility.domain.policy

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PasswordValidatorTest {

    @Test
    fun `rejects short, whitespace, or weak passwords`() {
        assertNotNull(PasswordValidator.validate("Ab1!"))
        assertNotNull(PasswordValidator.validate("Abcdef 1!"))
        assertNotNull(PasswordValidator.validate("12345678!"))
        assertNotNull(PasswordValidator.validate("Abcdefgh!"))
        assertNotNull(PasswordValidator.validate("Abcdefg1"))
    }

    @Test
    fun `accepts compliant password`() {
        assertNull(PasswordValidator.validate("Scooter2026!"))
    }
}