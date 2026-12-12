package com.example.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * RFC 6238 TOTP (HMAC-SHA1, 6 digits, 30s time step) two-factor authenticator.
 * Protects sensitive VaultLedger account actions such as deleting records, settling debts,
 * exporting reports, revealing recovery keys, or disabling security protections.
 */
class TotpManager(private val context: Context) {

    companion object {
        private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        private const val TIME_STEP_SECONDS = 30L
        private const val DIGITS = 6
        private const val PREFS_NAME = "vaultledger_totp_store"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TOTP_KEY_ALIAS_PREFIX = "vaultledger_totp_kek_"
    }

    private val secureRandom = SecureRandom()

    private fun prefs() = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateWrappingKey(uid: String): SecretKey {
        val alias = "$TOTP_KEY_ALIAS_PREFIX${uid.take(24)}"
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        keyStore.getKey(alias, null)?.let { return it as SecretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun getOrCreateSecret(uid: String): String {
        val stored = prefs().getString("totp_secret_$uid", null)
        if (!stored.isNullOrBlank()) {
            runCatching {
                val parts = stored.split(":")
                if (parts.size == 2) {
                    val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                    val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
                    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                    cipher.init(Cipher.DECRYPT_MODE, getOrCreateWrappingKey(uid), GCMParameterSpec(128, iv))
                    return String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
                }
            }
        }
        val secretBytes = ByteArray(20).also { secureRandom.nextBytes(it) }
        val base32Secret = encodeBase32(secretBytes)
        storeSecret(uid, base32Secret)
        return base32Secret
    }

    private fun storeSecret(uid: String, base32Secret: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateWrappingKey(uid))
        val iv = cipher.iv
        val encrypted = cipher.doFinal(base32Secret.toByteArray(StandardCharsets.UTF_8))
        val packed = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
        prefs().edit().putString("totp_secret_$uid", packed).apply()
    }

    fun buildOtpAuthUri(uid: String, accountLabel: String): String {
        val secret = getOrCreateSecret(uid)
        val encodedLabel = URLEncoder.encode("VaultLedger:$accountLabel", "UTF-8")
        return "otpauth://totp/$encodedLabel?secret=$secret&issuer=VaultLedger&algorithm=SHA1&digits=$DIGITS&period=$TIME_STEP_SECONDS"
    }

    fun currentCode(uid: String, nowMs: Long = System.currentTimeMillis()): String {
        val secret = getOrCreateSecret(uid)
        val step = (nowMs / 1000L) / TIME_STEP_SECONDS
        return generateCodeForStep(secret, step)
    }

    fun secondsRemaining(nowMs: Long = System.currentTimeMillis()): Int {
        val elapsed = ((nowMs / 1000L) % TIME_STEP_SECONDS).toInt()
        return (TIME_STEP_SECONDS.toInt() - elapsed).coerceIn(1, TIME_STEP_SECONDS.toInt())
    }

    fun verifyCode(uid: String, userCode: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val cleaned = userCode.trim().filter { it.isDigit() }
        if (cleaned.length != DIGITS) return false
        val secret = getOrCreateSecret(uid)
        val currentStep = (nowMs / 1000L) / TIME_STEP_SECONDS
        // Accept current step plus +/-1 step window (30s drift tolerance) using constant-time equality
        for (offset in -1L..1L) {
            val expected = generateCodeForStep(secret, currentStep + offset)
            if (MessageDigest.isEqual(
                    cleaned.toByteArray(StandardCharsets.UTF_8),
                    expected.toByteArray(StandardCharsets.UTF_8)
                )
            ) {
                return true
            }
        }
        return false
    }

    private fun generateCodeForStep(base32Secret: String, timeStep: Long): String {
        val keyBytes = decodeBase32(base32Secret)
        return generateCodeForRawKey(keyBytes, timeStep, DIGITS)
    }

    internal fun generateCodeForSecret(base32Secret: String, nowMs: Long): String {
        val step = (nowMs / 1000L) / TIME_STEP_SECONDS
        return generateCodeForStep(base32Secret, step)
    }

    internal object Rfc6238 {
        fun generateCodeForRawKey(keyBytes: ByteArray, timeStep: Long, digits: Int = DIGITS): String {
            val data = ByteBuffer.allocate(8).putLong(timeStep).array()
            val mac = Mac.getInstance("HmacSHA1")
            mac.init(SecretKeySpec(keyBytes, "HmacSHA1"))
            val hash = mac.doFinal(data)
            val offset = hash[hash.size - 1].toInt() and 0x0F
            val binary = ((hash[offset].toInt() and 0x7F) shl 24) or
                ((hash[offset + 1].toInt() and 0xFF) shl 16) or
                ((hash[offset + 2].toInt() and 0xFF) shl 8) or
                (hash[offset + 3].toInt() and 0xFF)
            var mod = 1
            repeat(digits) { mod *= 10 }
            val otp = binary % mod
            return otp.toString().padStart(digits, '0')
        }

        fun generateCodeForTimestamp(keyBytes: ByteArray, epochSeconds: Long, digits: Int = DIGITS): String {
            val step = epochSeconds / TIME_STEP_SECONDS
            return generateCodeForRawKey(keyBytes, step, digits)
        }

        fun encodeBase32(data: ByteArray): String {
            val result = StringBuilder()
            var buffer = 0
            var bitsLeft = 0
            for (b in data) {
                buffer = (buffer shl 8) or (b.toInt() and 0xFF)
                bitsLeft += 8
                while (bitsLeft >= 5) {
                    bitsLeft -= 5
                    result.append(BASE32_ALPHABET[(buffer shr bitsLeft) and 0x1F])
                }
            }
            if (bitsLeft > 0) {
                result.append(BASE32_ALPHABET[(buffer shl (5 - bitsLeft)) and 0x1F])
            }
            return result.toString()
        }

        fun decodeBase32(input: String): ByteArray {
            val cleaned = input.uppercase().filter { it in BASE32_ALPHABET }
            val out = ArrayList<Byte>(cleaned.length * 5 / 8)
            var buffer = 0
            var bitsLeft = 0
            for (ch in cleaned) {
                val value = BASE32_ALPHABET.indexOf(ch)
                buffer = (buffer shl 5) or value
                bitsLeft += 5
                if (bitsLeft >= 8) {
                    bitsLeft -= 8
                    out.add(((buffer shr bitsLeft) and 0xFF).toByte())
                }
            }
            return out.toByteArray()
        }
    }

    private fun generateCodeForRawKey(keyBytes: ByteArray, timeStep: Long, digits: Int): String =
        Rfc6238.generateCodeForRawKey(keyBytes, timeStep, digits)

    private fun encodeBase32(data: ByteArray): String = Rfc6238.encodeBase32(data)

    private fun decodeBase32(input: String): ByteArray = Rfc6238.decodeBase32(input)
}
