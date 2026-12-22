package com.example.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * Pure-JVM verification of Task 23E central reversible AI feature flag and error sanitization.
 */
class VaultAiFeatureConfigTest {

    @Test
    fun `cloud AI feature flag defaults to false with user-friendly message`() {
        assertFalse(VaultAiFeatureConfig.IS_CLOUD_AI_AVAILABLE)
        assertEquals(
            "AI features are temporarily unavailable. Manual entry and analytics remain available.",
            VaultAiFeatureConfig.TEMPORARILY_UNAVAILABLE_MESSAGE
        )
        assertFalse(
            VaultAiFeatureConfig.TEMPORARILY_UNAVAILABLE_MESSAGE.contains("App Check", ignoreCase = true)
        )
    }

    @Test
    fun `sanitizeCloudAiError suppresses raw App Check and attestation messages`() {
        val fallback = "Unable to fetch AI financial insights right now."

        assertEquals(
            VaultAiFeatureConfig.TEMPORARILY_UNAVAILABLE_MESSAGE,
            VaultAiFeatureConfig.sanitizeCloudAiError("Firebase App Check token is invalid.", fallback)
        )
        assertEquals(
            VaultAiFeatureConfig.TEMPORARILY_UNAVAILABLE_MESSAGE,
            VaultAiFeatureConfig.sanitizeCloudAiError("App attestation failed (403).", fallback)
        )
        assertEquals(
            VaultAiFeatureConfig.TEMPORARILY_UNAVAILABLE_MESSAGE,
            VaultAiFeatureConfig.sanitizeCloudAiError("The supplied token is invalid.", fallback)
        )
        assertEquals(
            fallback,
            VaultAiFeatureConfig.sanitizeCloudAiError("SocketTimeoutException: internal host", fallback)
        )
        assertEquals(
            fallback,
            VaultAiFeatureConfig.sanitizeCloudAiError(null, fallback)
        )
    }
}
