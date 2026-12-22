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

    @Test
    fun `new passphrase backup uses versioned kdf2 envelope with 600000 iterations`() {
        val uid = "user_kdf2_new"
        val sourceManager = newManager("test_crypto_kdf2_src", ControllableMasterWrapper())
        val wrapped = sourceManager.wrapKeyWithPassphrase(uid, "StrongPass#2026")
        assertNotNull(wrapped)

        val parts = wrapped!!.wrappedKeyB64.split(":")
        assertEquals(4, parts.size)
        assertEquals(VaultCryptoManager.WRAPPED_KEY_V2_PREFIX, parts[0])
        assertEquals(VaultCryptoManager.CURRENT_PBKDF2_ITERATIONS.toString(), parts[1])
        assertEquals(600_000, parts[1].toInt())
        assertTrue("Envelope must fit Firestore 2048-char limit", wrapped.wrappedKeyB64.length <= 2048)
        assertEquals(16, Base64.decode(wrapped.saltB64, Base64.NO_WRAP).size)
    }

    @Test
    fun `legacy 120000-iteration backup restores cleanly without automatic migration`() {
        val uid = "user_legacy_kdf"
        val sourceManager = newManager("test_crypto_legacy_src", ControllableMasterWrapper())
        val payload = DecryptedExpensePayload(
            merchant = "Legacy Store",
            amountCents = 2500L,
            note = "Pre-upgrade backup",
            paymentMethod = "Card"
        )
        val ciphertext = sourceManager.encryptExpense(uid, payload)
        val rawDekHex = sourceManager.exportRecoveryKeyHex(uid)!!
        val rawDek = ByteArray(rawDekHex.length / 2) { idx ->
            rawDekHex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }

        // Construct genuine legacy 2-part backup using 120,000 PBKDF2-HMAC-SHA256 iterations
        val passphrase = "legacy-password-123"
        val salt = ByteArray(16) { (it + 1).toByte() }
        val iv = ByteArray(12) { (it + 10).toByte() }
        val factory = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = javax.crypto.spec.PBEKeySpec(passphrase.toCharArray(), salt, 120_000, 256)
        val kek = javax.crypto.spec.SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, kek, javax.crypto.spec.GCMParameterSpec(128, iv))
        val legacyWrapped = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(cipher.doFinal(rawDek), Base64.NO_WRAP)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)

        val targetManager = newManager("test_crypto_legacy_dst", ControllableMasterWrapper())
        assertFalse(targetManager.restoreKeyFromPassphrase(uid, "wrong", legacyWrapped, saltB64))
        assertTrue(targetManager.restoreKeyFromPassphrase(uid, passphrase, legacyWrapped, saltB64))
        assertEquals(payload, targetManager.decryptExpense(uid, ciphertext))
    }

    @Test
    fun `versioned kdf2 backup restores using its recorded iteration count and rejects unsupported versions`() {
        val uid = "user_kdf2_custom"
        val sourceManager = newManager("test_crypto_kdf2_custom_src", ControllableMasterWrapper())
        val rawDekHex = sourceManager.exportRecoveryKeyHex(uid)!!
        val rawDek = ByteArray(rawDekHex.length / 2) { idx ->
            rawDekHex.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }

        val passphrase = "custom-iter-password"
        val customIterations = 250_000
        val salt = ByteArray(16) { (it + 21).toByte() }
        val iv = ByteArray(12) { (it + 31).toByte() }
        val factory = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = javax.crypto.spec.PBEKeySpec(passphrase.toCharArray(), salt, customIterations, 256)
        val kek = javax.crypto.spec.SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, kek, javax.crypto.spec.GCMParameterSpec(128, iv))
        val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ctB64 = Base64.encodeToString(cipher.doFinal(rawDek), Base64.NO_WRAP)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)

        val customEnvelope = "kdf2:$customIterations:$ivB64:$ctB64"
        val targetManager = newManager("test_crypto_kdf2_custom_dst", ControllableMasterWrapper())
        assertTrue(targetManager.restoreKeyFromPassphrase(uid, passphrase, customEnvelope, saltB64))
        assertEquals(rawDekHex, targetManager.exportRecoveryKeyHex(uid))

        // Unsupported version, malformed metadata, and out-of-range iterations must fail safely
        assertEquals(
            RestoreKeyResult.UnsupportedVersion,
            targetManager.restoreKeyFromPassphraseDetailed(uid, passphrase, "kdf3:600000:$ivB64:$ctB64", saltB64)
        )
        assertEquals(
            RestoreKeyResult.InvalidEnvelope,
            targetManager.restoreKeyFromPassphraseDetailed(uid, passphrase, "kdf2:100000:$ivB64:$ctB64", saltB64)
        )
        assertEquals(
            RestoreKeyResult.InvalidEnvelope,
            targetManager.restoreKeyFromPassphraseDetailed(uid, passphrase, "kdf2:119999:$ivB64:$ctB64", saltB64)
        )
        assertEquals(
            RestoreKeyResult.InvalidEnvelope,
            targetManager.restoreKeyFromPassphraseDetailed(uid, passphrase, "kdf2:2000001:$ivB64:$ctB64", saltB64)
        )
        assertEquals(
            RestoreKeyResult.InvalidEnvelope,
            targetManager.restoreKeyFromPassphraseDetailed(uid, passphrase, "kdf2:notanumber:$ivB64:$ctB64", saltB64)
        )
        assertEquals(
            RestoreKeyResult.InvalidEnvelope,
            targetManager.restoreKeyFromPassphraseDetailed(uid, passphrase, "onlyonepart", saltB64)
        )
        assertEquals(
            RestoreKeyResult.InvalidEnvelope,
            targetManager.restoreKeyFromPassphraseDetailed(uid, passphrase, customEnvelope, "")
        )
        assertEquals(
            RestoreKeyResult.WrongPassphrase,
            targetManager.restoreKeyFromPassphraseDetailed(uid, "wrong-passphrase", customEnvelope, saltB64)
        )
        // Stored backup / existing unlocked DEK remains intact after failed restore calls
        assertEquals(rawDekHex, targetManager.exportRecoveryKeyHex(uid))
    }
}
