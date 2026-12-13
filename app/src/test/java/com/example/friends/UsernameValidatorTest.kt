package com.example.friends

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsernameValidatorTest {

    @Test
    fun `normalize strips leading at-sign, trims whitespace, and lowercases`() {
        assertEquals("alice_vance", UsernameValidator.normalize("  @Alice_Vance  "))
        assertEquals("dev99", UsernameValidator.normalize("DEV99"))
    }

    @Test
    fun `valid usernames matching firestore rules are accepted`() {
        val validHandles = listOf(
            "abc",
            "alice_vance",
            "@Alice_01",
            "user_1_2_3",
            "a1234567890123456789012b" // 24 chars
        )
        validHandles.forEach { handle ->
            assertNull("Expected valid handle: $handle", UsernameValidator.validate(handle))
            assertTrue("Expected isValid=true: $handle", UsernameValidator.isValid(handle))
        }
    }

    @Test
    fun `invalid or reserved usernames are rejected`() {
        val invalidHandles = listOf(
            "",
            "   ",
            "ab", // too short
            "a123456789012345678901234", // 25 chars (too long)
            "_alice", // leading underscore
            "alice_", // trailing underscore
            "alice__vance", // consecutive underscores
            "alice-vance", // hyphen disallowed
            "alice.vance", // dot disallowed
            "alice vance", // space disallowed
            "admin", // reserved
            "@VaultLedger", // reserved after normalization
            "support" // reserved
        )
        invalidHandles.forEach { handle ->
            assertNotNull("Expected invalid handle: $handle", UsernameValidator.validate(handle))
            assertFalse("Expected isValid=false: $handle", UsernameValidator.isValid(handle))
        }
    }
}
