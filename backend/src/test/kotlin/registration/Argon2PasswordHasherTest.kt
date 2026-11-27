package com.am24.registration

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class Argon2PasswordHasherTest {
    @Test
    fun `hashing the same password twice produces different hashes`() {
        val password = "password"
        val hash1 = hash(password)
        val hash2 = hash(password)

        assertNotEquals(hash1, hash2)
    }

    @Test
    fun `stored hash accepts the original password`() {
        val password = " StrongPassword123! "
        val storedHash = hash(password)

        assertTrue(verifyPassword(password, storedHash))
        assertFalse(verifyPassword(password.trim(), storedHash))
    }

    @Test
    fun `stored hash rejects a different password`() {
        val storedHash = hash("StrongPassword123!")

        assertFalse(verifyPassword("StrongPassword124!", storedHash))
    }
}
