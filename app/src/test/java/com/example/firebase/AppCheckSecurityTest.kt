package com.example.firebase

import android.content.Intent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppCheckSecurityTest {

    @Before
    fun setUp() {
        resetAppCheckConfiguredForTest()
    }

    @Test
    fun `debug build uses debug provider with or without intent token`() {
        assertEquals(
            AppCheckProviderKind.DEBUG,
            resolveAppCheckProviderKind(isDebugBuild = true, intentTokenPresent = false)
        )
        assertEquals(
            AppCheckProviderKind.DEBUG,
            resolveAppCheckProviderKind(isDebugBuild = true, intentTokenPresent = true)
        )
    }

    @Test
    fun `release build always uses production provider even when debug intent token is present`() {
        assertEquals(
            AppCheckProviderKind.PRODUCTION,
            resolveAppCheckProviderKind(isDebugBuild = false, intentTokenPresent = false)
        )
        assertEquals(
            AppCheckProviderKind.PRODUCTION,
            resolveAppCheckProviderKind(isDebugBuild = false, intentTokenPresent = true)
        )
    }

    @Test
    fun `debug intent token extraction supports uppercase and lowercase keys`() {
        val upperIntent = Intent().apply {
            putExtra("FIREBASE_APPCHECK_DEBUG_TOKEN", "test-token-upper")
        }
        val lowerIntent = Intent().apply {
            putExtra("firebase_app_check_debug_token", "test-token-lower")
        }
        val emptyIntent = Intent()

        assertEquals(
            "test-token-upper",
            AppCheckProviderInstaller.extractDebugTokenFromIntent(upperIntent)
        )
        assertEquals(
            "test-token-lower",
            AppCheckProviderInstaller.extractDebugTokenFromIntent(lowerIntent)
        )
        assertNull(AppCheckProviderInstaller.extractDebugTokenFromIntent(emptyIntent))
        assertNull(AppCheckProviderInstaller.extractDebugTokenFromIntent(null))
    }

    @Test
    fun `classifyAppCheckFailure maps known errors without leaking raw messages`() {
        assertEquals(
            "NO_PROVIDER_INSTALLED",
            classifyAppCheckFailure(IllegalStateException("No AppCheckProvider installed."))
        )
        assertEquals(
            "ATTESTATION_REJECTED_403",
            classifyAppCheckFailure(RuntimeException("HTTP 403 attestation failed for secret-token"))
        )
        assertEquals(
            "INVALID_REQUEST_400",
            classifyAppCheckFailure(RuntimeException("HTTP 400 bad request"))
        )
        assertEquals(
            "RATE_LIMITED_BACKOFF",
            classifyAppCheckFailure(RuntimeException("Too many attempts, please wait"))
        )
    }

    @Test
    fun `appCheckConfigured starts false when reset`() {
        assertFalse(isAppCheckConfiguredForTest())
    }
}
