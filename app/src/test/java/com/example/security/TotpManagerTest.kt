package com.example.security

import android.content.SharedPreferences
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.AEADBadTagException

/**
 * Verifies RFC 6238 Appendix B SHA-1 test vectors, Base32 encoding/decoding,
 * and VL-003 non-destructive TOTP secret recovery guarantees.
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

        val codeAt59s = TotpManager.Rfc6238.generateCodeForTimestamp(
            keyBytes = decoded,
            epochSeconds = 59L,
            digits = 6
        )
        assertEquals("287082", codeAt59s)
    }

    @Test
    fun `no existing secret reports NotProvisioned then provisions once on create`() {
        val prefs = InMemorySharedPreferences()
        val wrapper = FakeTotpSecretWrapper()
        val manager = TotpManager(prefsProvider = { prefs }, secretWrapper = wrapper)

        assertEquals(TotpSecretStatus.NotProvisioned, manager.getSecretStatus("user_1"))

        val created = manager.getOrCreateSecretStatus("user_1")
        assertTrue(created is TotpSecretStatus.Unlocked)
        val firstSecret = (created as TotpSecretStatus.Unlocked).base32Secret
        assertTrue(firstSecret.isNotBlank())
        assertEquals(1, wrapper.wrapCalls.get())

        val reloaded = manager.getOrCreateSecretStatus("user_1")
        assertTrue(reloaded is TotpSecretStatus.Unlocked)
        assertEquals(firstSecret, (reloaded as TotpSecretStatus.Unlocked).base32Secret)
        assertEquals(1, wrapper.wrapCalls.get())
    }

    @Test
    fun `decryption failure returns KeyLocked and preserves existing ciphertext byte-for-byte`() {
        val prefs = InMemorySharedPreferences()
        val wrapper = FakeTotpSecretWrapper()
        val manager = TotpManager(prefsProvider = { prefs }, secretWrapper = wrapper)

        val initial = manager.getOrCreateSecret("user_2")
        val originalCiphertext = prefs.getString("totp_secret_user_2", null)!!

        // Simulate Android Keystore invalidation / GCM auth failure
        wrapper.failUnwrapWith = AEADBadTagException("Key invalidated")

        val status = manager.getOrCreateSecretStatus("user_2")
        assertTrue("Expected KeyLocked but got $status", status is TotpSecretStatus.KeyLocked)
        assertEquals(originalCiphertext, prefs.getString("totp_secret_user_2", null))
        assertEquals(1, wrapper.wrapCalls.get())

        // Backward-compatible accessor must throw instead of regenerating
        try {
            manager.getOrCreateSecret("user_2")
            fail("Expected TotpKeyLockedException")
        } catch (_: TotpKeyLockedException) {
            // Expected
        }
        assertEquals(originalCiphertext, prefs.getString("totp_secret_user_2", null))
        assertEquals(1, wrapper.wrapCalls.get())

        // Verification must fail closed while locked
        val validCodeWhenUnlocked = manager.generateCodeForSecret(initial, 1_700_000_000_000L)
        assertFalse(manager.verifyCode("user_2", validCodeWhenUnlocked, 1_700_000_000_000L))

        // Restoring the key unlocks the exact original secret
        wrapper.failUnwrapWith = null
        assertEquals(initial, manager.getOrCreateSecret("user_2"))
    }

    @Test
    fun `corrupted ciphertext returns InvalidData without automatic regeneration`() {
        val prefs = InMemorySharedPreferences()
        val wrapper = FakeTotpSecretWrapper()
        val manager = TotpManager(prefsProvider = { prefs }, secretWrapper = wrapper)

        val corrupted = "not-a-valid-envelope"
        prefs.edit().putString("totp_secret_user_3", corrupted).commit()

        val status = manager.getOrCreateSecretStatus("user_3")
        assertTrue("Expected InvalidData but got $status", status is TotpSecretStatus.InvalidData)
        assertEquals(corrupted, prefs.getString("totp_secret_user_3", null))
        assertEquals(0, wrapper.wrapCalls.get())
    }

    @Test
    fun `concurrent requests do not generate multiple secrets`() {
        val prefs = InMemorySharedPreferences()
        val wrapper = FakeTotpSecretWrapper()
        val manager = TotpManager(prefsProvider = { prefs }, secretWrapper = wrapper)

        val threadCount = 8
        val startLatch = CountDownLatch(1)
        val doneLatch = CountDownLatch(threadCount)
        val executor = Executors.newFixedThreadPool(threadCount)
        val results = ConcurrentHashMap<Int, String>()

        for (i in 0 until threadCount) {
            executor.submit {
                try {
                    startLatch.await()
                    results[i] = manager.getOrCreateSecret("concurrent_user")
                } finally {
                    doneLatch.countDown()
                }
            }
        }
        startLatch.countDown()
        assertTrue(doneLatch.await(10, TimeUnit.SECONDS))
        executor.shutdown()

        assertEquals(threadCount, results.size)
        assertEquals(1, results.values.toSet().size)
        assertEquals(1, wrapper.wrapCalls.get())
    }

    @Test
    fun `verifyCode accepts active code, tolerates drift, and rejects wrong code or unprovisioned user`() {
        val prefs = InMemorySharedPreferences()
        val wrapper = FakeTotpSecretWrapper()
        val manager = TotpManager(prefsProvider = { prefs }, secretWrapper = wrapper)

        assertFalse(manager.verifyCode("missing_user", "123456", 1_700_000_000_000L))
        assertEquals(0, wrapper.wrapCalls.get())

        val nowMs = 1_700_000_000_000L
        val activeCode = manager.currentCode("user_verify", nowMs)
        assertTrue(manager.verifyCode("user_verify", activeCode, nowMs))
        assertTrue(manager.verifyCode("user_verify", activeCode, nowMs + 25_000L))

        val wrongCode = if (activeCode == "000000") "999999" else "000000"
        assertFalse(manager.verifyCode("user_verify", wrongCode, nowMs))
    }

    @Test
    fun `explicit authorized re-enrollment requires authorization flag`() {
        val prefs = InMemorySharedPreferences()
        val wrapper = FakeTotpSecretWrapper()
        val manager = TotpManager(prefsProvider = { prefs }, secretWrapper = wrapper)

        val originalSecret = manager.getOrCreateSecret("user_reset")
        val originalCiphertext = prefs.getString("totp_secret_user_reset", null)!!

        val denied = manager.resetSecretForAuthorizedReEnrollment("user_reset", userAuthorized = false)
        assertTrue(denied is TotpSecretStatus.Error)
        assertEquals(originalCiphertext, prefs.getString("totp_secret_user_reset", null))

        val replaced = manager.resetSecretForAuthorizedReEnrollment("user_reset", userAuthorized = true)
        assertTrue(replaced is TotpSecretStatus.Unlocked)
        val newSecret = (replaced as TotpSecretStatus.Unlocked).base32Secret
        assertNotEquals(originalSecret, newSecret)
        assertEquals(newSecret, manager.getOrCreateSecret("user_reset"))
    }

    private class FakeTotpSecretWrapper : TotpSecretWrapper {
        val wrapCalls = AtomicInteger(0)
        @Volatile var failUnwrapWith: Throwable? = null

        override fun wrap(uid: String, plainBytes: ByteArray): String {
            wrapCalls.incrementAndGet()
            val iv = Base64.getEncoder().encodeToString("fake-iv-12by".toByteArray(StandardCharsets.UTF_8))
            val payload = Base64.getEncoder().encodeToString(plainBytes.copyOf())
            return "$iv:$payload"
        }

        override fun unwrap(uid: String, encoded: String): ByteArray {
            failUnwrapWith?.let { throw it }
            val parts = encoded.split(":")
            require(parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank())
            return Base64.getDecoder().decode(parts[1])
        }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val data = ConcurrentHashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = HashMap(data)
        override fun getString(key: String?, defValue: String?): String? =
            (data[key] as? String) ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (data[key] as? MutableSet<String>) ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (data[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (data[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (data[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (data[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = key != null && data.containsKey(key)
        override fun edit(): SharedPreferences.Editor = InMemoryEditor(data)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private class InMemoryEditor(
            private val target: ConcurrentHashMap<String, Any?>
        ) : SharedPreferences.Editor {
            private val pending = LinkedHashMap<String, Any?>()
            private var clearAll = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values }
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { clearAll = true }

            override fun commit(): Boolean {
                apply()
                return true
            }

            override fun apply() {
                if (clearAll) target.clear()
                pending.forEach { (k, v) ->
                    if (v == null) target.remove(k) else target[k] = v
                }
                pending.clear()
                clearAll = false
            }
        }
    }
}
