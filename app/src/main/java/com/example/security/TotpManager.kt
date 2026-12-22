package com.example.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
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
 * Explicit non-destructive state for a user's stored TOTP secret.
 * Missing data ([NotProvisioned]) is strictly separated from decryption failure ([KeyLocked]),
 * malformed ciphertext ([InvalidData]), and unexpected failures ([Error]).
 */
sealed interface TotpSecretStatus {
    data object NotProvisioned : TotpSecretStatus
    data class Unlocked(val base32Secret: String) : TotpSecretStatus
    data class KeyLocked(val reason: String, val cause: Throwable? = null) : TotpSecretStatus
    data class InvalidData(val reason: String, val cause: Throwable? = null) : TotpSecretStatus
    data class Error(val reason: String, val cause: Throwable? = null) : TotpSecretStatus
}

class TotpKeyLockedException(
    message: String,
    cause: Throwable? = null
) : IllegalStateException(message, cause)

/**
 * Abstraction for local TOTP secret wrapping (Android Keystore in production;
 * injectable in JVM unit tests for deterministic non-destructive failure testing).
 */
internal interface TotpSecretWrapper {
    fun wrap(uid: String, plainBytes: ByteArray): String
    fun unwrap(uid: String, encoded: String): ByteArray
}

internal class AndroidKeyStoreTotpWrapper : TotpSecretWrapper {
    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val TOTP_KEY_ALIAS_PREFIX = "vaultledger_totp_kek_"
        private const val GCM_TAG_BITS = 128
    }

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

    override fun wrap(uid: String, plainBytes: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateWrappingKey(uid))
        val iv = cipher.iv
        val encrypted = cipher.doFinal(plainBytes)
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
    }

    override fun unwrap(uid: String, encoded: String): ByteArray {
        val parts = encoded.split(":")
        require(parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
            "Invalid encrypted TOTP envelope format."
        }
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateWrappingKey(uid), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(cipherBytes)
    }
}

/**
 * RFC 6238 TOTP (HMAC-SHA1, 6 digits, 30s time step) two-factor authenticator.
 * Protects sensitive VaultLedger account actions such as deleting records, settling debts,
 * exporting reports, revealing recovery keys, or disabling security protections.
 *
 * Non-destructive recovery guarantee (VL-003):
 * If an encrypted TOTP secret already exists and cannot be decrypted (e.g., Keystore invalidation
 * or corrupted ciphertext), this manager NEVER overwrites or silently regenerates it. It returns
 * an explicit locked/invalid/error [TotpSecretStatus] to preserve the user's authenticator pairing.
 */
class TotpManager internal constructor(
    private val prefsProvider: () -> SharedPreferences,
    private val secretWrapper: TotpSecretWrapper
) {

    constructor(context: Context) : this(
        prefsProvider = { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) },
        secretWrapper = AndroidKeyStoreTotpWrapper()
    )

    companion object {
        private const val BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        private const val TIME_STEP_SECONDS = 30L
        private const val DIGITS = 6
        const val PREFS_NAME = "vaultledger_totp_store"
        private const val KEY_LOCKED_REASON =
            "Your Two-Factor authenticator key could not be unlocked on this device. Existing pairing was preserved and not overwritten."
        private const val INVALID_DATA_REASON =
            "Your stored Two-Factor authenticator data is malformed. Existing data was preserved and not overwritten."
    }

    private val secureRandom = SecureRandom()
    private val secretLock = Any()

    private fun prefs(): SharedPreferences = prefsProvider()

    private fun secretPrefKey(uid: String) = "totp_secret_$uid"

    /**
     * Reads the current status of the user's TOTP secret without mutating or creating anything.
     */
    fun getSecretStatus(uid: String): TotpSecretStatus = synchronized(secretLock) {
        resolveSecretLocked(uid = uid, allowCreateIfMissing = false)
    }

    /**
     * Returns the existing unlocked secret, or provisions a new secret ONLY if none has ever
     * been stored ([TotpSecretStatus.NotProvisioned]). Existing entries that fail decryption
     * or are corrupted are preserved byte-for-byte and NEVER overwritten.
     */
    fun getOrCreateSecretStatus(uid: String): TotpSecretStatus = synchronized(secretLock) {
        resolveSecretLocked(uid = uid, allowCreateIfMissing = true)
    }

    /**
     * Backward-compatible accessor returning the Base32 secret when unlocked or newly provisioned.
     * Throws [TotpKeyLockedException] instead of silently regenerating when an existing secret
     * is locked, invalid, or unreadable.
     */
    fun getOrCreateSecret(uid: String): String {
        return when (val status = getOrCreateSecretStatus(uid)) {
            is TotpSecretStatus.Unlocked -> status.base32Secret
            is TotpSecretStatus.KeyLocked -> throw TotpKeyLockedException(status.reason, status.cause)
            is TotpSecretStatus.InvalidData -> throw TotpKeyLockedException(status.reason, status.cause)
            is TotpSecretStatus.Error -> throw TotpKeyLockedException(status.reason, status.cause)
            TotpSecretStatus.NotProvisioned -> throw TotpKeyLockedException("No TOTP secret available.")
        }
    }

    /**
     * Explicitly replaces the user's TOTP secret ONLY when invoked through a verified,
     * user-authorized re-enrollment flow ([userAuthorized] must be true).
     */
    fun resetSecretForAuthorizedReEnrollment(
        uid: String,
        userAuthorized: Boolean
    ): TotpSecretStatus = synchronized(secretLock) {
        if (!userAuthorized) {
            return@synchronized TotpSecretStatus.Error(
                "Explicit user authorization is required before replacing a Two-Factor secret."
            )
        }
        provisionAndPersistSecretLocked(uid)
    }

    private fun resolveSecretLocked(
        uid: String,
        allowCreateIfMissing: Boolean
    ): TotpSecretStatus {
        val stored = try {
            prefs().getString(secretPrefKey(uid), null)
        } catch (t: Throwable) {
            return TotpSecretStatus.Error("Unable to read stored Two-Factor secret.", t)
        }

        if (stored == null || stored.isBlank()) {
            return if (allowCreateIfMissing) {
                provisionAndPersistSecretLocked(uid)
            } else {
                TotpSecretStatus.NotProvisioned
            }
        }

        val parts = stored.split(":")
        if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            return TotpSecretStatus.InvalidData(INVALID_DATA_REASON)
        }

        val plainBytes = try {
            secretWrapper.unwrap(uid, stored)
        } catch (e: IllegalArgumentException) {
            return TotpSecretStatus.InvalidData(INVALID_DATA_REASON, e)
        } catch (e: GeneralSecurityException) {
            return TotpSecretStatus.KeyLocked(KEY_LOCKED_REASON, e)
        } catch (t: Throwable) {
            return TotpSecretStatus.Error("Unable to unlock stored Two-Factor secret.", t)
        }

        return try {
            val decoded = String(plainBytes, StandardCharsets.UTF_8)
            if (decoded.isBlank() || !decoded.all { it in BASE32_ALPHABET }) {
                TotpSecretStatus.InvalidData(INVALID_DATA_REASON)
            } else {
                TotpSecretStatus.Unlocked(decoded)
            }
        } finally {
            plainBytes.fill(0)
        }
    }

    private fun provisionAndPersistSecretLocked(uid: String): TotpSecretStatus {
        val secretBytes = ByteArray(20).also { secureRandom.nextBytes(it) }
        val base32Secret = encodeBase32(secretBytes)
        secretBytes.fill(0)

        val secretUtf8 = base32Secret.toByteArray(StandardCharsets.UTF_8)
        return try {
            val packed = secretWrapper.wrap(uid, secretUtf8)
            val committed = prefs().edit().putString(secretPrefKey(uid), packed).commit()
            if (!committed) {
                TotpSecretStatus.Error("Failed to persist Two-Factor secret atomically.")
            } else {
                TotpSecretStatus.Unlocked(base32Secret)
            }
        } catch (t: Throwable) {
            TotpSecretStatus.Error("Failed to encrypt and store Two-Factor secret.", t)
        } finally {
            secretUtf8.fill(0)
        }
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

    /**
     * Non-mutating verification: fails closed (returns false) if no secret is provisioned or if
     * the existing secret is locked/invalid/unreadable.
     */
    fun verifyCode(uid: String, userCode: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val cleaned = userCode.trim().filter { it.isDigit() }
        if (cleaned.length != DIGITS) return false
        val status = getSecretStatus(uid)
        val secret = (status as? TotpSecretStatus.Unlocked)?.base32Secret ?: return false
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
