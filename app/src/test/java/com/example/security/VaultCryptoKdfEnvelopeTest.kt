package com.example.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-JVM tests for VL-004, IR-003, and IR-004:
 * - KDF iteration boundaries (100000, 119999, 120000, 600000, 2000000, 2000001)
 * - Legacy 2-part envelope always resolves to exactly 120,000 iterations
 * - Explicit classification of UnsupportedVersion vs InvalidEnvelope vs Parsed
 * - Wrong passphrase AEADBadTagException detection
 */
class VaultCryptoKdfEnvelopeTest {

    @Test
    fun `constants enforce upgraded 600000 iteration count and 120000 minimum bound`() {
        assertEquals(120_000, VaultCryptoManager.LEGACY_PBKDF2_ITERATIONS)
        assertEquals(120_000, VaultCryptoManager.MIN_ALLOWED_PBKDF2_ITERATIONS)
        assertEquals(600_000, VaultCryptoManager.CURRENT_PBKDF2_ITERATIONS)
        assertEquals(2_000_000, VaultCryptoManager.MAX_ALLOWED_PBKDF2_ITERATIONS)
    }

    @Test
    fun `kdf2 iteration boundary validation matches exact specification`() {
        val iv = "YWJjZGVmZ2hpamts"
        val ct = "Y2lwaGVydGV4dA=="

        // Rejected below minimum
        assertEquals(
            VaultCryptoManager.Companion.WrappedKeyParseResult.InvalidEnvelope,
            VaultCryptoManager.parseWrappedKeyEnvelopeDetailed("kdf2:100000:$iv:$ct")
        )
        assertEquals(
            VaultCryptoManager.Companion.WrappedKeyParseResult.InvalidEnvelope,
            VaultCryptoManager.parseWrappedKeyEnvelopeDetailed("kdf2:119999:$iv:$ct")
        )

        // Accepted within inclusive range [120_000, 2_000_000]
        listOf(120_000, 600_000, 2_000_000).forEach { iters ->
            val parsed = VaultCryptoManager.parseWrappedKeyEnvelopeDetailed("kdf2:$iters:$iv:$ct")
            assertTrue("Expected Parsed for $iters but got $parsed", parsed is VaultCryptoManager.Companion.WrappedKeyParseResult.Parsed)
            val env = (parsed as VaultCryptoManager.Companion.WrappedKeyParseResult.Parsed).envelope
            assertEquals(2, env.kdfVersion)
            assertEquals(iters, env.iterations)
            assertEquals(iv, env.ivB64)
            assertEquals(ct, env.encryptedDekB64)
        }

        // Rejected above maximum
        assertEquals(
            VaultCryptoManager.Companion.WrappedKeyParseResult.InvalidEnvelope,
            VaultCryptoManager.parseWrappedKeyEnvelopeDetailed("kdf2:2000001:$iv:$ct")
        )
    }

    @Test
    fun `parseWrappedKeyEnvelope parses legacy 2-part backup as v1 with exactly 120000 iterations`() {
        val parsed = VaultCryptoManager.parseWrappedKeyEnvelope("YWJjZGVmZ2hpamts:Y2lwaGVydGV4dA==")
        assertNotNull(parsed)
        assertEquals(1, parsed!!.kdfVersion)
        assertEquals(120_000, parsed.iterations)
        assertEquals("YWJjZGVmZ2hpamts", parsed.ivB64)
        assertEquals("Y2lwaGVydGV4dA==", parsed.encryptedDekB64)
    }

    @Test
    fun `parseWrappedKeyEnvelopeDetailed distinguishes UnsupportedVersion from InvalidEnvelope`() {
        // Unsupported KDF versions
        assertEquals(
            VaultCryptoManager.Companion.WrappedKeyParseResult.UnsupportedVersion,
            VaultCryptoManager.parseWrappedKeyEnvelopeDetailed("kdf3:600000:iv:ct")
        )
        assertEquals(
            VaultCryptoManager.Companion.WrappedKeyParseResult.UnsupportedVersion,
            VaultCryptoManager.parseWrappedKeyEnvelopeDetailed("kdf3:ct")
        )
        assertEquals(
            VaultCryptoManager.Companion.WrappedKeyParseResult.UnsupportedVersion,
            VaultCryptoManager.parseWrappedKeyEnvelopeDetailed("kdf99:600000:iv:ct")
        )
        assertEquals(
            VaultCryptoManager.Companion.WrappedKeyParseResult.UnsupportedVersion,
            VaultCryptoManager.parseWrappedKeyEnvelopeDetailed("kdf3:iv:ct")
        )

        // Malformed / invalid metadata
        listOf(
            "",
            "   ",
            "singlepart",
            ":missingiv",
            "missingct:",
            "kdf2:abc:iv:ct",
            "kdf2:600000::ct",
            "kdf2:600000:iv:",
            "a:b:c",
            "a:b:c:d:e",
            "notkdf:600000:iv:ct"
        ).forEach { bad ->
            assertEquals(
                "Expected InvalidEnvelope for '$bad'",
                VaultCryptoManager.Companion.WrappedKeyParseResult.InvalidEnvelope,
                VaultCryptoManager.parseWrappedKeyEnvelopeDetailed(bad)
            )
            assertNull(VaultCryptoManager.parseWrappedKeyEnvelope(bad))
        }
    }

    @Test
    fun `PBKDF2WithHmacSHA256 round-trip succeeds for legacy 120000 and upgraded 600000 and rejects wrong passphrase`() {
        val dek = ByteArray(32) { it.toByte() }
        val salt = ByteArray(16) { (it + 10).toByte() }
        val iv = ByteArray(12) { (it + 20).toByte() }
        val passphrase = "VaultLedger-KDF-Test!".toCharArray()
        val wrongPassphrase = "Wrong-Password!".toCharArray()

        listOf(
            VaultCryptoManager.LEGACY_PBKDF2_ITERATIONS to false,
            VaultCryptoManager.CURRENT_PBKDF2_ITERATIONS to true
        ).forEach { (iterations, versioned) ->
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val key = SecretKeySpec(
                factory.generateSecret(PBEKeySpec(passphrase, salt, iterations, 256)).encoded,
                "AES"
            )
            val wrongKey = SecretKeySpec(
                factory.generateSecret(PBEKeySpec(wrongPassphrase, salt, iterations, 256)).encoded,
                "AES"
            )

            val encCipher = Cipher.getInstance("AES/GCM/NoPadding")
            encCipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            val ct = encCipher.doFinal(dek)

            val ivB64 = Base64.getEncoder().encodeToString(iv)
            val ctB64 = Base64.getEncoder().encodeToString(ct)
            val envelopeString = if (versioned) "kdf2:$iterations:$ivB64:$ctB64" else "$ivB64:$ctB64"

            val parsed = VaultCryptoManager.parseWrappedKeyEnvelope(envelopeString)
            assertNotNull(parsed)
            assertEquals(iterations, parsed!!.iterations)

            // Correct passphrase recovers exact DEK
            val decCipher = Cipher.getInstance("AES/GCM/NoPadding")
            decCipher.init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(128, Base64.getDecoder().decode(parsed.ivB64))
            )
            val recovered = decCipher.doFinal(Base64.getDecoder().decode(parsed.encryptedDekB64))
            assertEquals(dek.toList(), recovered.toList())

            // Wrong passphrase fails with AEADBadTagException (maps to WrongPassphrase)
            var sawAuthFailure = false
            try {
                val badCipher = Cipher.getInstance("AES/GCM/NoPadding")
                badCipher.init(
                    Cipher.DECRYPT_MODE,
                    wrongKey,
                    GCMParameterSpec(128, Base64.getDecoder().decode(parsed.ivB64))
                )
                badCipher.doFinal(Base64.getDecoder().decode(parsed.encryptedDekB64))
            } catch (_: AEADBadTagException) {
                sawAuthFailure = true
            }
            assertTrue("Expected AEADBadTagException for wrong passphrase", sawAuthFailure)
        }
    }
}
