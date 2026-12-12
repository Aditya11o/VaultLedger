package com.example.security

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Deterministic regression tests for [VaultCryptoManager] covering:
 * - v1 AES-256-GCM ciphertext format preservation and round-trip encryption
 * - Non-destructive KeyLocked state when Android Keystore unwrap fails (no silent DEK replacement!)
 * - Passphrase wrap + restore recovery
 * - 64-character hex export + import recovery
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VaultCryptoManagerTest {

    private class ControllableMasterWrapper : MasterKeyWrapper {
        var failUnwrap: Boolean = false

        override fun wrap(uid: String, plainBytes: ByteArray): String {
            return "wrapped:" + Base64.encodeToString(plainBytes, Base64.NO_WRAP)
        }

        override fun unwrap(uid: String, encoded: String): ByteArray {
            if (failUnwrap) throw IllegalStateException("Simulated Android Keystore invalidation")
            require(encoded.startsWith("wrapped:"))
            return Base64.decode(encoded.removePrefix("wrapped:"), Base64.NO_WRAP)
        }
    }

    private fun newManager(
        prefsName: String,
        wrapper: MasterKeyWrapper
    ): VaultCryptoManager {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        return VaultCryptoManager(
            prefsProvider = { prefs },
            masterKeyWrapper = wrapper
        )
    }

    @Test
    fun `encrypt and decrypt preserve v1 ciphertext format and full expense payload`() {
        val wrapper = ControllableMasterWrapper()
        val manager = newManager("test_crypto_roundtrip", wrapper)
        val uid = "user_roundtrip"

        val original = DecryptedExpensePayload(
            merchant = "Blue Bottle Coffee",
            amountCents = 1475L,
            note = "Morning pour-over & pastry",
            paymentMethod = "Card",
            receiptItems = listOf("Latte $6.50", "Croissant $8.25")
        )

        val ciphertext = manager.encryptExpense(uid, original)
        assertTrue("Ciphertext must keep v1: prefix", ciphertext.startsWith("v1:"))
        assertEquals(3, ciphertext.split(":").size)
        assertFalse("Plaintext merchant must not leak", ciphertext.contains("Blue Bottle"))

        val decrypted = manager.decryptExpense(uid, ciphertext)
        assertEquals(original, decrypted)
        assertEquals(VaultKeyStatus.Ready, manager.getKeyStatus(uid))
        assertTrue(manager.getKeyFingerprint(uid).isNotBlank())
    }

    @Test
    fun `unwrap failure enters recoverable KeyLocked state without overwriting existing wrapped DEK`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("test_crypto_keylocked", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        val wrapper = ControllableMasterWrapper()
        val manager = VaultCryptoManager(prefsProvider = { prefs }, masterKeyWrapper = wrapper)
        val uid = "user_locked"

        val payload = DecryptedExpensePayload(
            merchant = "Whole Foods",
            amountCents = 8240L,
            note = "Weekly groceries",
            paymentMethod = "Google Pay"
        )
        val ciphertext = manager.encryptExpense(uid, payload)
        val savedBlobBeforeFailure = prefs.getString("dek_$uid", null)
        assertNotNull(savedBlobBeforeFailure)

        // Simulate Keystore invalidation / unwrap failure
        wrapper.failUnwrap = true

        assertTrue(manager.getKeyStatus(uid) is VaultKeyStatus.KeyLocked)
        assertEquals("", manager.getKeyFingerprint(uid))
        assertNull(manager.exportRecoveryKeyHex(uid))
        assertNull(manager.wrapKeyWithPassphrase(uid, "strong-passphrase"))
        assertNull(manager.decryptExpense(uid, ciphertext))

        // Attempt to encrypt must fail cleanly with VaultKeyLockedException instead of replacing DEK
        try {
            manager.encryptExpense(uid, payload)
            fail("Expected VaultKeyLockedException when local DEK cannot be unwrapped")
        } catch (_: VaultKeyLockedException) {
            // Expected
        }

        // CRITICAL REGRESSION ASSERTION: Existing wrapped blob in SharedPreferences was NEVER overwritten!
        assertEquals(savedBlobBeforeFailure, prefs.getString("dek_$uid", null))

        // Once keystore unwrap works again, original ciphertext still decrypts cleanly
        wrapper.failUnwrap = false
        assertEquals(VaultKeyStatus.Ready, manager.getKeyStatus(uid))
        assertEquals(payload, manager.decryptExpense(uid, ciphertext))
    }

    @Test
    fun `passphrase backup and restore recovers original DEK and decrypts prior ciphertext`() {
        val uid = "user_passphrase"
        val sourceWrapper = ControllableMasterWrapper()
        val sourceManager = newManager("test_crypto_src_pass", sourceWrapper)

        val payload = DecryptedExpensePayload(
            merchant = "REI Co-op",
            amountCents = 15999L,
            note = "Hiking boots",
            paymentMethod = "Card"
        )
        val ciphertext = sourceManager.encryptExpense(uid, payload)
        val expectedFingerprint = sourceManager.getKeyFingerprint(uid)
        val wrappedBackup = sourceManager.wrapKeyWithPassphrase(uid, "vault-secret-2026")
        assertNotNull(wrappedBackup)

        // Simulate a second device / fresh keystore with its own preferences
        val targetWrapper = ControllableMasterWrapper()
        val targetManager = newManager("test_crypto_dst_pass", targetWrapper)

        // Wrong passphrase fails cleanly
        assertFalse(
            targetManager.restoreKeyFromPassphrase(
                uid = uid,
                passphrase = "wrong-passphrase",
                wrappedKeyB64 = wrappedBackup!!.wrappedKeyB64,
                saltB64 = wrappedBackup.saltB64
            )
        )
        assertNull(targetManager.decryptExpense(uid, ciphertext))

        // Correct passphrase restores exact key and immediately decrypts prior ciphertext
        assertTrue(
            targetManager.restoreKeyFromPassphrase(
                uid = uid,
                passphrase = "vault-secret-2026",
                wrappedKeyB64 = wrappedBackup.wrappedKeyB64,
                saltB64 = wrappedBackup.saltB64
            )
        )
        assertEquals(expectedFingerprint, targetManager.getKeyFingerprint(uid))
        assertEquals(payload, targetManager.decryptExpense(uid, ciphertext))
    }

    @Test
    fun `hex recovery key export and import recovers DEK and rejects malformed input`() {
        val uid = "user_hex"
        val sourceManager = newManager("test_crypto_src_hex", ControllableMasterWrapper())

        val payload = DecryptedExpensePayload(
            merchant = "Trader Joe's",
            amountCents = 4215L,
            note = "Snacks",
            paymentMethod = "Cash"
        )
        val ciphertext = sourceManager.encryptExpense(uid, payload)
        val hexKey = sourceManager.exportRecoveryKeyHex(uid)
        assertNotNull(hexKey)
        assertEquals(64, hexKey!!.length)

        val targetManager = newManager("test_crypto_dst_hex", ControllableMasterWrapper())
        assertFalse(targetManager.importRecoveryKeyHex(uid, "short-hex"))
        assertFalse(targetManager.importRecoveryKeyHex(uid, "z".repeat(64)))

        // Formatted hex with dashes/spaces is normalized and accepted
        val spacedHex = hexKey.chunked(8).joinToString("-")
        assertTrue(targetManager.importRecoveryKeyHex(uid, spacedHex))
        assertEquals(payload, targetManager.decryptExpense(uid, ciphertext))
    }
}
