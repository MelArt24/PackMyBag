package com.am24.registration

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RegistrationValidationTest {
    @Test
    fun `validates nickname length after trimming spaces`() {
        assertTrue(isValidNickname("  Ab  "))
        assertTrue(isValidNickname("a".repeat(50)))
        assertFalse(isValidNickname("a".repeat(51)))
        assertFalse(isValidNickname("   "))
        assertFalse(isValidNickname("🚀"))
    }
}
