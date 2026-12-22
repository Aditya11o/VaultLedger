package com.example.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class DecryptedExpensePayload(
    val merchant: String,
    val amountCents: Long,
    val note: String,
    val paymentMethod: String,
    val receiptItems: List<String> = emptyList(),
    val accountId: String = "",
    val originalCurrencyCode: String = "",
    val originalAmountCents: Long = 0L
)

data class WrappedCloudKey(
    val wrappedKeyB64: String,
    val saltB64: String
)

sealed interface VaultKeyStatus {
    data object Ready : VaultKeyStatus
    data class KeyLocked(val reason: String) : VaultKeyStatus
}

/**
 * Explicit, non-sensitive result classification for passphrase-based cloud key restoration.
 */
sealed interface RestoreKeyResult {
    data object Success : RestoreKeyResult
    data object WrongPassphrase : RestoreKeyResult
    data object UnsupportedVersion : RestoreKeyResult
    data object InvalidEnvelope : RestoreKeyResult
    data object Error : RestoreKeyResult
}

class VaultKeyLockedException(message: String) : IllegalStateException(message)

/**
 * Abstraction for local master key wrapping (Android Keystore in production;
 * injectable in JVM unit tests for deterministic regression verification).
 */
interface MasterKeyWrapper {
    fun wrap(uid: String, plainBytes: ByteArray): String
    fun unwrap(uid: String, encoded: String): ByteArray
}

class AndroidKeyStoreMasterWrapper : MasterKeyWrapper {
    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val MASTER_KEY_ALIAS_PREFIX = "vaultledger_master_kek_"
        private const val GCM_TAG_BITS = 128
    }

    private fun getOrCreateMasterKey(uid: String): SecretKey {
        val alias = "$MASTER_KEY_ALIAS_PREFIX${uid.take(24)}"
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        keyStore.getKey(alias, null)?.let { return it as SecretKey }

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    override fun wrap(uid: String, plainBytes: ByteArray): String {
        val masterKey = getOrCreateMasterKey(uid)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, masterKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plainBytes)
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
    }

    override fun unwrap(uid: String, encoded: String): ByteArray {
        val parts = encoded.split(":")
        require(parts.size == 2) { "Corrupted wrapped key format" }
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
        val masterKey = getOrCreateMasterKey(uid)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }
}

/**
 * End-to-End Encryption manager using AES-256-GCM (v1 ciphertext format preserved).
 *
 * A per-user 256-bit Data Encryption Key (DEK) encrypts sensitive expense payloads before they
 * leave the device. If a persisted local DEK fails to unwrap from Android Keystore, this manager
 * enters a recoverable [VaultKeyStatus.KeyLocked] state instead of silently overwriting the key.
 */
class VaultCryptoManager internal constructor(
    private val prefsProvider: () -> SharedPreferences,
    private val masterKeyWrapper: MasterKeyWrapper
) {

    constructor(context: Context) : this(
        prefsProvider = { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) },
        masterKeyWrapper = AndroidKeyStoreMasterWrapper()
    )

    companion object {
        const val PREFS_NAME = "vaultledger_e2ee_keys"
        private const val GCM_TAG_BITS = 128
        private const val GCM_IV_BYTES = 12
        private const val DEK_BYTES = 32
        private const val KDF_SALT_BYTES = 16
        internal const val LEGACY_PBKDF2_ITERATIONS = 120_000
        internal const val CURRENT_PBKDF2_ITERATIONS = 600_000
        internal const val MIN_ALLOWED_PBKDF2_ITERATIONS = 120_000
        internal const val MAX_ALLOWED_PBKDF2_ITERATIONS = 2_000_000
        internal const val WRAPPED_KEY_V2_PREFIX = "kdf2"
        private const val PAYLOAD_VERSION_PREFIX = "v1:"
        private const val BINARY_ENVELOPE_VERSION: Byte = 1
        private const val KEY_LOCKED_REASON =
            "Your security key could not be unlocked on this device. Restore access using your backup passphrase or recovery key."

        internal data class ParsedWrappedKeyEnvelope(
            val kdfVersion: Int,
            val iterations: Int,
            val ivB64: String,
            val encryptedDekB64: String
        )

        internal sealed interface WrappedKeyParseResult {
            data class Parsed(val envelope: ParsedWrappedKeyEnvelope) : WrappedKeyParseResult
            data object UnsupportedVersion : WrappedKeyParseResult
            data object InvalidEnvelope : WrappedKeyParseResult
        }

        private fun isVersionedKdfTag(token: String): Boolean {
            return token.startsWith("kdf") && token.length in 4..6 && token.drop(3).all { it.isDigit() }
        }

        /**
         * Parses a passphrase-wrapped cloud key envelope and classifies unsupported versions vs.
         * malformed metadata without guessing parameters:
         * - Versioned v2: `kdf2:<iterations>:<base64_iv>:<base64_ciphertext>` (`120_000..2_000_000`)
         * - Legacy v1: `<base64_iv>:<base64_ciphertext>` (strictly 2 parts, `120_000` iterations)
         */
        internal fun parseWrappedKeyEnvelopeDetailed(wrappedKeyB64: String): WrappedKeyParseResult {
            if (wrappedKeyB64.isBlank()) return WrappedKeyParseResult.InvalidEnvelope
            val parts = wrappedKeyB64.split(":")
            return when (parts.size) {
                2 -> {
                    val ivB64 = parts[0]
                    val encryptedB64 = parts[1]
                    if (ivB64.isBlank() || encryptedB64.isBlank()) {
                        return WrappedKeyParseResult.InvalidEnvelope
                    }
                    if (isVersionedKdfTag(ivB64)) {
                        return WrappedKeyParseResult.UnsupportedVersion
                    }
                    WrappedKeyParseResult.Parsed(
                        ParsedWrappedKeyEnvelope(
                            kdfVersion = 1,
                            iterations = LEGACY_PBKDF2_ITERATIONS,
                            ivB64 = ivB64,
                            encryptedDekB64 = encryptedB64
                        )
                    )
                }

                4 -> {
                    val tag = parts[0]
                    if (tag != WRAPPED_KEY_V2_PREFIX) {
                        return if (isVersionedKdfTag(tag)) {
                            WrappedKeyParseResult.UnsupportedVersion
                        } else {
                            WrappedKeyParseResult.InvalidEnvelope
                        }
                    }
                    val iterations = parts[1].toIntOrNull()
                        ?: return WrappedKeyParseResult.InvalidEnvelope
                    if (iterations !in MIN_ALLOWED_PBKDF2_ITERATIONS..MAX_ALLOWED_PBKDF2_ITERATIONS) {
                        return WrappedKeyParseResult.InvalidEnvelope
                    }
                    val ivB64 = parts[2]
                    val encryptedB64 = parts[3]
                    if (ivB64.isBlank() || encryptedB64.isBlank()) {
                        return WrappedKeyParseResult.InvalidEnvelope
                    }
                    WrappedKeyParseResult.Parsed(
                        ParsedWrappedKeyEnvelope(
                            kdfVersion = 2,
                            iterations = iterations,
                            ivB64 = ivB64,
                            encryptedDekB64 = encryptedB64
                        )
                    )
                }

                else -> {
                    if (parts.isNotEmpty() && isVersionedKdfTag(parts[0]) && parts[0] != WRAPPED_KEY_V2_PREFIX) {
                        WrappedKeyParseResult.UnsupportedVersion
                    } else {
                        WrappedKeyParseResult.InvalidEnvelope
                    }
                }
            }
        }

        /**
         * Backward-compatible envelope parser returning null on unsupported or malformed input.
         */
        internal fun parseWrappedKeyEnvelope(wrappedKeyB64: String): ParsedWrappedKeyEnvelope? {
            return (parseWrappedKeyEnvelopeDetailed(wrappedKeyB64) as? WrappedKeyParseResult.Parsed)?.envelope
        }
    }

    private val secureRandom = SecureRandom()

    private fun prefs(): SharedPreferences = prefsProvider()

    private fun dekPrefKey(uid: String) = "dek_$uid"

    /**
     * Checks whether the user's local encryption key is ready or in a recoverable locked state.
     * Does not mutate or overwrite any existing key material.
     */
    fun getKeyStatus(uid: String): VaultKeyStatus {
        val stored = prefs().getString(dekPrefKey(uid), null)
        if (stored.isNullOrBlank()) return VaultKeyStatus.Ready
        val unwrapped = runCatching { masterKeyWrapper.unwrap(uid, stored) }.getOrNull()
        return if (unwrapped != null && unwrapped.size == DEK_BYTES) {
            unwrapped.fill(0)
            VaultKeyStatus.Ready
        } else {
            VaultKeyStatus.KeyLocked(KEY_LOCKED_REASON)
        }
    }

    /**
     * Resolves the user's DEK.
     * - If a wrapped DEK already exists locally and unwraps cleanly, returns it.
     * - If a wrapped DEK already exists locally but FAILS to unwrap, NEVER overwrites it;
     *   returns null so the caller surfaces a recoverable key-locked state.
     * - Only generates a fresh DEK when no local key exists yet and [allowCreateIfMissing] is true.
     */
    private fun resolveUserDek(uid: String, allowCreateIfMissing: Boolean): ByteArray? {
        val stored = prefs().getString(dekPrefKey(uid), null)
        if (!stored.isNullOrBlank()) {
            val unwrapped = runCatching { masterKeyWrapper.unwrap(uid, stored) }.getOrNull()
            return if (unwrapped != null && unwrapped.size == DEK_BYTES) {
                unwrapped
            } else {
                null
            }
        }
        if (!allowCreateIfMissing) return null
        val dek = ByteArray(DEK_BYTES)
        secureRandom.nextBytes(dek)
        saveUserDek(uid, dek)
        return dek
    }

    private fun saveUserDek(uid: String, dek: ByteArray) {
        val wrapped = masterKeyWrapper.wrap(uid, dek)
        prefs().edit().putString(dekPrefKey(uid), wrapped).apply()
    }

    fun getKeyFingerprint(uid: String): String {
        val dek = resolveUserDek(uid, allowCreateIfMissing = true) ?: return ""
        return try {
            val digest = MessageDigest.getInstance("SHA-256").digest(dek)
            val hex = digest.take(8).joinToString("") { "%02X".format(it) }
            hex.chunked(4).joinToString("-")
        } finally {
            dek.fill(0)
        }
    }

    fun exportRecoveryKeyHex(uid: String): String? {
        val dek = resolveUserDek(uid, allowCreateIfMissing = true) ?: return null
        return try {
            dek.joinToString("") { "%02x".format(it) }
        } finally {
            dek.fill(0)
        }
    }

    fun importRecoveryKeyHex(uid: String, hexKey: String): Boolean {
        val cleaned = hexKey.trim().replace("-", "").replace(" ", "").lowercase()
        if (cleaned.length != DEK_BYTES * 2 || !cleaned.all { it in '0'..'9' || it in 'a'..'f' }) {
            return false
        }
        val dek = ByteArray(DEK_BYTES) { idx ->
            cleaned.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }
        return try {
            saveUserDek(uid, dek)
            true
        } catch (_: Exception) {
            false
        } finally {
            dek.fill(0)
        }
    }

    fun wrapKeyWithPassphrase(uid: String, passphrase: String): WrappedCloudKey? {
        val dek = resolveUserDek(uid, allowCreateIfMissing = true) ?: return null
        val salt = ByteArray(KDF_SALT_BYTES).also { secureRandom.nextBytes(it) }
        val iterations = CURRENT_PBKDF2_ITERATIONS
        val kek = derivePassphraseKey(passphrase, salt, iterations)
        return try {
            val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, kek, GCMParameterSpec(GCM_TAG_BITS, iv))
            val encrypted = cipher.doFinal(dek)
            val combined = "$WRAPPED_KEY_V2_PREFIX:$iterations:" +
                Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(encrypted, Base64.NO_WRAP)
            WrappedCloudKey(
                wrappedKeyB64 = combined,
                saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
            )
        } finally {
            dek.fill(0)
        }
    }

    /**
     * Restores the user's DEK from a passphrase-wrapped cloud key backup and returns an explicit
     * [RestoreKeyResult] without exposing internal exception details or modifying stored backups.
     */
    fun restoreKeyFromPassphraseDetailed(
        uid: String,
        passphrase: String,
        wrappedKeyB64: String,
        saltB64: String
    ): RestoreKeyResult {
        val envelope = when (val parsed = parseWrappedKeyEnvelopeDetailed(wrappedKeyB64)) {
            is WrappedKeyParseResult.Parsed -> parsed.envelope
            WrappedKeyParseResult.UnsupportedVersion -> return RestoreKeyResult.UnsupportedVersion
            WrappedKeyParseResult.InvalidEnvelope -> return RestoreKeyResult.InvalidEnvelope
        }

        if (saltB64.isBlank()) return RestoreKeyResult.InvalidEnvelope

        val iv: ByteArray
        val encrypted: ByteArray
        val salt: ByteArray
        try {
            iv = Base64.decode(envelope.ivB64, Base64.NO_WRAP)
            encrypted = Base64.decode(envelope.encryptedDekB64, Base64.NO_WRAP)
            salt = Base64.decode(saltB64, Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            return RestoreKeyResult.InvalidEnvelope
        }

        if (iv.size != GCM_IV_BYTES || salt.isEmpty() || encrypted.isEmpty()) {
            return RestoreKeyResult.InvalidEnvelope
        }

        val dek = try {
            val kek = derivePassphraseKey(passphrase, salt, envelope.iterations)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, kek, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(encrypted)
        } catch (_: AEADBadTagException) {
            return RestoreKeyResult.WrongPassphrase
        } catch (_: GeneralSecurityException) {
            return RestoreKeyResult.Error
        } catch (_: Throwable) {
            return RestoreKeyResult.Error
        }

        return try {
            if (dek.size != DEK_BYTES) {
                return RestoreKeyResult.InvalidEnvelope
            }
            saveUserDek(uid, dek)
            RestoreKeyResult.Success
        } catch (_: Throwable) {
            RestoreKeyResult.Error
        } finally {
            dek.fill(0)
        }
    }

    /**
     * Backward-compatible boolean wrapper around [restoreKeyFromPassphraseDetailed].
     */
    fun restoreKeyFromPassphrase(
        uid: String,
        passphrase: String,
        wrappedKeyB64: String,
        saltB64: String
    ): Boolean = restoreKeyFromPassphraseDetailed(uid, passphrase, wrappedKeyB64, saltB64) == RestoreKeyResult.Success

    private fun derivePassphraseKey(
        passphrase: String,
        salt: ByteArray,
        iterations: Int
    ): SecretKeySpec {
        val chars = passphrase.toCharArray()
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(chars, salt, iterations, 256)
        var encodedKey: ByteArray? = null
        return try {
            encodedKey = factory.generateSecret(spec).encoded
            SecretKeySpec(encodedKey, "AES")
        } finally {
            encodedKey?.fill(0)
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    /**
     * Encrypts an arbitrary UTF-8 JSON string using the user's existing 256-bit AES-GCM DEK
     * and the canonical `v1:<iv>:<ciphertext>` envelope. Reused by both expenses and private
     * E2EE manual contact payloads.
     */
    fun encryptUtf8Payload(uid: String, plaintextUtf8: String): String {
        val dek = resolveUserDek(uid, allowCreateIfMissing = true)
            ?: throw VaultKeyLockedException(KEY_LOCKED_REASON)
        return try {
            val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(dek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            val ciphertext = cipher.doFinal(plaintextUtf8.toByteArray(StandardCharsets.UTF_8))
            PAYLOAD_VERSION_PREFIX +
                Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        } finally {
            dek.fill(0)
        }
    }

    /**
     * Decrypts a `v1:<iv>:<ciphertext>` envelope using the user's existing 256-bit DEK.
     * Returns null if the payload is malformed, uses an unsupported prefix, or the local DEK is locked.
     */
    fun decryptUtf8Payload(uid: String, encryptedPayload: String): String? {
        if (!encryptedPayload.startsWith(PAYLOAD_VERSION_PREFIX)) return null
        val dek = resolveUserDek(uid, allowCreateIfMissing = false) ?: return null
        return try {
            runCatching {
                val parts = encryptedPayload.removePrefix(PAYLOAD_VERSION_PREFIX).split(":")
                if (parts.size != 2) return null
                val iv = Base64.decode(parts[0], Base64.NO_WRAP)
                val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(dek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
                String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8)
            }.getOrNull()
        } finally {
            dek.fill(0)
        }
    }

    fun encryptExpense(uid: String, payload: DecryptedExpensePayload): String {
        val json = JSONObject().apply {
            put("merchant", payload.merchant)
            put("amountCents", payload.amountCents)
            put("note", payload.note)
            put("paymentMethod", payload.paymentMethod)
            put("receiptItems", JSONArray(payload.receiptItems))
            if (payload.accountId.isNotBlank()) put("accountId", payload.accountId)
            if (payload.originalCurrencyCode.isNotBlank()) {
                put("originalCurrencyCode", payload.originalCurrencyCode)
                put("originalAmountCents", payload.originalAmountCents)
            }
        }.toString()
        return encryptUtf8Payload(uid, json)
    }

    fun decryptExpense(uid: String, encryptedPayload: String): DecryptedExpensePayload? {
        val plainJson = decryptUtf8Payload(uid, encryptedPayload) ?: return null
        return runCatching {
            val obj = JSONObject(plainJson)
            val itemsJson = obj.optJSONArray("receiptItems")
            val items = buildList {
                if (itemsJson != null) {
                    for (i in 0 until itemsJson.length()) {
                        add(itemsJson.optString(i))
                    }
                }
            }
            DecryptedExpensePayload(
                merchant = obj.optString("merchant", "Expense"),
                amountCents = obj.optLong("amountCents", 0L),
                note = obj.optString("note", ""),
                paymentMethod = obj.optString("paymentMethod", "Card"),
                receiptItems = items,
                accountId = obj.optString("accountId", ""),
                originalCurrencyCode = obj.optString("originalCurrencyCode", ""),
                originalAmountCents = obj.optLong("originalAmountCents", 0L)
            )
        }.getOrNull()
    }

    /**
     * Encrypts arbitrary binary bytes (such as local receipt images) with the user's existing
     * 256-bit AES-GCM DEK. Wire format: [1-byte version=1][12-byte random IV][ciphertext + GCM tag].
     */
    fun encryptBytes(uid: String, plaintext: ByteArray): ByteArray {
        val dek = resolveUserDek(uid, allowCreateIfMissing = true)
            ?: throw VaultKeyLockedException(KEY_LOCKED_REASON)
        return try {
            val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(dek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
            val ciphertext = cipher.doFinal(plaintext)
            ByteArray(1 + GCM_IV_BYTES + ciphertext.size).apply {
                this[0] = BINARY_ENVELOPE_VERSION
                System.arraycopy(iv, 0, this, 1, GCM_IV_BYTES)
                System.arraycopy(ciphertext, 0, this, 1 + GCM_IV_BYTES, ciphertext.size)
            }
        } finally {
            dek.fill(0)
        }
    }

    /**
     * Decrypts a binary envelope previously created by [encryptBytes].
     * Returns null if malformed, unsupported version, tampered, or the local DEK is locked.
     */
    fun decryptBytes(uid: String, encrypted: ByteArray): ByteArray? {
        if (encrypted.size <= 1 + GCM_IV_BYTES + 16) return null
        if (encrypted[0] != BINARY_ENVELOPE_VERSION) return null
        val dek = resolveUserDek(uid, allowCreateIfMissing = false) ?: return null
        return try {
            runCatching {
                val iv = encrypted.copyOfRange(1, 1 + GCM_IV_BYTES)
                val ciphertext = encrypted.copyOfRange(1 + GCM_IV_BYTES, encrypted.size)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(dek, "AES"), GCMParameterSpec(GCM_TAG_BITS, iv))
                cipher.doFinal(ciphertext)
            }.getOrNull()
        } finally {
            dek.fill(0)
        }
    }
}
