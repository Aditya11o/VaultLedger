package com.example.security

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.StandardCharsets

/**
 * Verifies RFC 6238 Appendix B SHA-1 test vectors and Base32 encoding/decoding
 * directly against [TotpManager.Rfc6238].
 */
class TotpManagerTest {

    // RFC 6238 Appendix B 20-byte ASCII test secret: "12345678901234567890"
    private val rfcSecretBytes = "12345678901234567890".toByteArray(StandardCharsets.US_ASCII)

    @Test
    fun `RFC 6238 Appendix B SHA-1 8-digit test vectors match exactly`() {
        val vectors = listOf(
            59L to "94287082",
            1111111109L to "07081804",
            1111111111L to "14050471",
            1234567890L to "89005924",
            2000000000L to "69279037",
            20000000000L to "65353130"
        )

        vectors.forEach { (unixSec, expected8Digits) ->
            val counter = unixSec / 30L
            val actual8 = TotpManager.Rfc6238.generateCodeForRawKey(rfcSecretBytes, counter, digits = 8)
            assertEquals("Mismatch at unixSec=$unixSec", expected8Digits, actual8)

            // 6-digit TOTP is the last 6 digits of the same truncated HMAC value
            val actual6 = TotpManager.Rfc6238.generateCodeForRawKey(rfcSecretBytes, counter, digits = 6)
            assertEquals(expected8Digits.takeLast(6), actual6)
        }
    }

    @Test
    fun `Base32 encode and decode round-trips RFC test secret and generates identical TOTP codes`() {
        val base32 = TotpManager.Rfc6238.encodeBase32(rfcSecretBytes)
        assertEquals("GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ", base32)

        val decoded = TotpManager.Rfc6238.decodeBase32(base32)
        assertArrayEquals(rfcSecretBytes, decoded)

        // Verify timestamp-based helper using decoded Base32 secret matches RFC vector at t=59s
        val codeAt59s = TotpManager.Rfc6238.generateCodeForTimestamp(
            keyBytes = decoded,
            epochSeconds = 59L,
            digits = 6
        )
        assertEquals("287082", codeAt59s)
    }
}
