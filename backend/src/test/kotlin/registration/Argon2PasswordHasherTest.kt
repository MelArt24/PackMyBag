package com.am24.registration

import com.password4j.Argon2Function
import com.password4j.Password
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
        val password = "StrongPassword123!"
        val storedHash = hash(password)
        val algorithm = Argon2Function.getInstanceFromHash(storedHash)

        assertTrue(Password.check(password, storedHash).with(algorithm))
    }

    @Test
    fun `stored hash rejects a different password`() {
        val storedHash = hash("StrongPassword123!")
        val algorithm = Argon2Function.getInstanceFromHash(storedHash)

        assertFalse(Password.check("StrongPassword124!", storedHash).with(algorithm))
    }
}
