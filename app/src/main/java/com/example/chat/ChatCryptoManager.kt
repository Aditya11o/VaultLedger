package com.example.chat

import android.content.Context
import android.content.SharedPreferences
import com.example.security.VaultCryptoManager
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Abstraction for protecting the user's ECDH P-256 private key at rest and in cloud backup
 * using the user's personal VaultLedger AES-256-GCM DEK.
 *
 * Notice the strict cryptographic separation:
 * - The personal Vault DEK is NEVER used as a conversation encryption key.
 * - The personal Vault DEK ONLY wraps the user's own ECDH P-256 identity private key for
 *   encrypted backup & new-device recovery under `/users/{uid}/chat_keys/identity`.
 * - Every 1:1 conversation uses its own freshly generated 256-bit symmetric CEK wrapped via
 *   ephemeral ECDH P-256 + HKDF-SHA256 + AES-256-GCM (ECIES) for each participant's public key.
 */
interface VaultIdentitySecretProtector {
    fun encryptForOwner(uid: String, plaintextUtf8: String): String
    fun decryptForOwner(uid: String, ciphertextV1: String): String
}

class VaultCryptoIdentityProtector(
    private val vaultCryptoManager: VaultCryptoManager
) : VaultIdentitySecretProtector {
    override fun encryptForOwner(uid: String, plaintextUtf8: String): String =
        vaultCryptoManager.encryptUtf8Payload(uid, plaintextUtf8)

    override fun decryptForOwner(uid: String, ciphertextV1: String): String =
        vaultCryptoManager.decryptUtf8Payload(uid, ciphertextV1)
            ?: throw IllegalStateException("Unable to decrypt chat identity backup with Vault DEK.")
}

/**
 * Storage abstraction for persisting encrypted ECDH private keys on-device (injectable for pure JVM tests).
 */
interface ChatKeyLocalStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

class SharedPrefsChatKeyStore(context: Context) : ChatKeyLocalStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    companion object {
        private const val PREFS_NAME = "vaultledger_chat_e2ee_keys"
    }
}

data class ChatIdentityKeyMaterial(
    val keyId: String,
    val publicKeyB64: String,
    val publicKey: PublicKey,
    val privateKey: PrivateKey
)

data class CloudIdentityKeyBackup(
    val keyId: String,
    val publicKeyB64: String,
    val encryptedPrivateKey: String,
    val encryptionVersion: Int = 1
)

/**
 * Zero-dependency, standards-compliant End-to-End Encryption (E2EE) manager for VaultLedger Chat.
 *
 * Cryptographic Primitives (all standard JCA):
 * - Identity Key Agreement: ECDH over NIST P-256 (`secp256r1`)
 * - Key Derivation: RFC 5869 HKDF-SHA256 (`HmacSHA256`)
 * - Key Wrapping (ECIES): Ephemeral ECDH P-256 + HKDF-SHA256 + AES-256-GCM with AAD
 * - Message Encryption: Per-conversation random 256-bit AES-256-GCM with 96-bit random IV
 *   and strict AAD binding (`msg|conversationId|messageId|senderUid|messageType|v{keyVersion}`).
 *
 * Security Invariants:
 * - Never stores plaintext messages in Firestore.
 * - Never logs private keys, shared secrets, CEKs, or decrypted message text.
 * - Never reuses a user's personal Vault DEK as a shared conversation key.
 * - Supports key rotation (`keyVersion`) while keeping historical message versions readable.
 */
class ChatCryptoManager(
    private val localStore: ChatKeyLocalStore,
    private val secretProtector: VaultIdentitySecretProtector,
    private val secureRandom: SecureRandom = SecureRandom()
) {
    private val identityCache = ConcurrentHashMap<String, ChatIdentityKeyMaterial>()
    private val cekCache = ConcurrentHashMap<String, SecretKey>()

    /**
     * Loads the user's ECDH P-256 identity keypair from memory or local encrypted store,
     * restoring from [cloudBackup] if present on a new device, or generating a brand-new keypair
     * and returning a ready-to-upload [CloudIdentityKeyBackup].
     */
    @Synchronized
    fun getOrCreateIdentity(
        uid: String,
        cloudBackup: CloudIdentityKeyBackup? = null
    ): Pair<ChatIdentityKeyMaterial, CloudIdentityKeyBackup> {
        require(uid.isNotBlank()) { "User UID is required for chat E2EE identity." }

        // 1. Prefer cloud backup if local store does not yet hold the key (new device / reinstall)
        val localEnc = localStore.getString(localPrivateKeySlot(uid))
        if (localEnc.isNullOrBlank() && cloudBackup != null && cloudBackup.encryptedPrivateKey.startsWith(V1_PREFIX)) {
            val restored = runCatching {
                val pkcs8B64 = secretProtector.decryptForOwner(uid, cloudBackup.encryptedPrivateKey)
                val material = reconstructIdentityFromPkcs8(
                    pkcs8Bytes = ChatBase64.decode(pkcs8B64),
                    publicKeyB64 = cloudBackup.publicKeyB64
                )
                localStore.putString(localPrivateKeySlot(uid), cloudBackup.encryptedPrivateKey)
                localStore.putString(localPublicKeySlot(uid), material.publicKeyB64)
                identityCache[uid] = material
                material
            }.getOrNull()
            if (restored != null) {
                return restored to cloudBackup
            }
        }

        // 2. Check in-memory cache
        identityCache[uid]?.let { cached ->
            val encPriv = localStore.getString(localPrivateKeySlot(uid))
                ?: wrapPrivateKeyForBackup(uid, cached.privateKey)
            return cached to CloudIdentityKeyBackup(
                keyId = cached.keyId,
                publicKeyB64 = cached.publicKeyB64,
                encryptedPrivateKey = encPriv
            )
        }

        // 3. Load from local encrypted store
        val localPub = localStore.getString(localPublicKeySlot(uid))
        if (!localEnc.isNullOrBlank() && !localPub.isNullOrBlank()) {
            val loaded = runCatching {
                val pkcs8B64 = secretProtector.decryptForOwner(uid, localEnc)
                val material = reconstructIdentityFromPkcs8(
                    pkcs8Bytes = ChatBase64.decode(pkcs8B64),
                    publicKeyB64 = localPub
                )
                identityCache[uid] = material
                material
            }.getOrNull()
            if (loaded != null) {
                return loaded to CloudIdentityKeyBackup(
                    keyId = loaded.keyId,
                    publicKeyB64 = loaded.publicKeyB64,
                    encryptedPrivateKey = localEnc
                )
            }
        }

        // 4. Generate a fresh ECDH P-256 identity keypair
        val kp = generateEcP256KeyPair()
        val pubB64 = ChatBase64.encode(kp.public.encoded)
        val keyId = computeKeyFingerprint(kp.public.encoded)
        val encryptedPriv = wrapPrivateKeyForBackup(uid, kp.private)
        localStore.putString(localPrivateKeySlot(uid), encryptedPriv)
        localStore.putString(localPublicKeySlot(uid), pubB64)

        val material = ChatIdentityKeyMaterial(
            keyId = keyId,
            publicKeyB64 = pubB64,
            publicKey = kp.public,
            privateKey = kp.private
        )
        identityCache[uid] = material
        return material to CloudIdentityKeyBackup(
            keyId = keyId,
            publicKeyB64 = pubB64,
            encryptedPrivateKey = encryptedPriv
        )
    }

    /**
     * Generates a fresh cryptographically random 256-bit Conversation Encryption Key (CEK).
     */
    fun generateConversationKey(): SecretKey {
        val raw = ByteArray(AES_KEY_BYTES)
        secureRandom.nextBytes(raw)
        return SecretKeySpec(raw, "AES")
    }

    /**
     * Wraps a conversation CEK for a single participant using ephemeral ECDH P-256 + HKDF-SHA256
     * + AES-256-GCM (ECIES) bound to `(conversationId, keyVersion, recipientUid)`.
     *
     * Output format: `ecdh1:<ephemeralSpkiB64>:<iv12B64>:<ciphertextAndTagB64>`
     */
    fun wrapConversationKeyForRecipient(
        cek: SecretKey,
        conversationId: String,
        keyVersion: Int,
        recipientUid: String,
        recipientPublicKeyB64: String
    ): String {
        val recipientPub = decodeEcPublicKey(recipientPublicKeyB64)
        val ephemeralPair = generateEcP256KeyPair()
        val sharedSecret = computeEcdhSharedSecret(ephemeralPair.private, recipientPub)

        val salt = "VaultLedger-Chat-KeyWrap-v1|$conversationId|v$keyVersion"
            .toByteArray(StandardCharsets.UTF_8)
        val info = "recipient:$recipientUid|ecies-p256-aes256gcm"
            .toByteArray(StandardCharsets.UTF_8)
        val kekBytes = hkdfSha256(ikm = sharedSecret, salt = salt, info = info, length = AES_KEY_BYTES)
        sharedSecret.fill(0)

        val kek = SecretKeySpec(kekBytes, "AES")
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val aad = keyWrapAad(conversationId, keyVersion, recipientUid)
        val ciphertext = aesGcmEncrypt(cek.encoded, kek, iv, aad)
        kekBytes.fill(0)

        val ephemPubB64 = ChatBase64.encode(ephemeralPair.public.encoded)
        return "$ECDH_V1_PREFIX$ephemPubB64:${ChatBase64.encode(iv)}:${ChatBase64.encode(ciphertext)}"
    }

    /**
     * Unwraps a participant's `ecdh1:...` wrapped conversation CEK using their own ECDH P-256
     * private key and caches the resulting CEK in memory for `(conversationId, keyVersion)`.
     */
    fun unwrapConversationKey(
        uid: String,
        wrappedEnvelope: String,
        conversationId: String,
        keyVersion: Int
    ): SecretKey {
        val cacheKey = cekCacheKey(uid, conversationId, keyVersion)
        cekCache[cacheKey]?.let { return it }

        require(wrappedEnvelope.startsWith(ECDH_V1_PREFIX)) {
            "Unsupported wrapped conversation key format."
        }
        val parts = wrappedEnvelope.removePrefix(ECDH_V1_PREFIX).split(':')
        require(parts.size == 3) { "Malformed wrapped conversation key envelope." }

        val identity = identityCache[uid] ?: getOrCreateIdentity(uid).first
        val ephemeralPub = decodeEcPublicKey(parts[0])
        val iv = ChatBase64.decode(parts[1])
        val ciphertext = ChatBase64.decode(parts[2])

        val sharedSecret = computeEcdhSharedSecret(identity.privateKey, ephemeralPub)
        val salt = "VaultLedger-Chat-KeyWrap-v1|$conversationId|v$keyVersion"
            .toByteArray(StandardCharsets.UTF_8)
        val info = "recipient:$uid|ecies-p256-aes256gcm"
            .toByteArray(StandardCharsets.UTF_8)
        val kekBytes = hkdfSha256(ikm = sharedSecret, salt = salt, info = info, length = AES_KEY_BYTES)
        sharedSecret.fill(0)

        val kek = SecretKeySpec(kekBytes, "AES")
        val aad = keyWrapAad(conversationId, keyVersion, uid)
        val cekBytes = aesGcmDecrypt(ciphertext, kek, iv, aad)
        kekBytes.fill(0)

        require(cekBytes.size == AES_KEY_BYTES) { "Unwrapped conversation key has invalid length." }
        val cek = SecretKeySpec(cekBytes, "AES")
        cekCache[cacheKey] = cek
        return cek
    }

    /**
     * Caches a known CEK in memory (e.g. immediately after generating/rotating a conversation key).
     */
    fun cacheConversationKey(uid: String, conversationId: String, keyVersion: Int, cek: SecretKey) {
        cekCache[cekCacheKey(uid, conversationId, keyVersion)] = cek
    }

    /**
     * Resolves the CEK for a given [conversation] and [keyVersion] for [uid], checking current
     * `wrappedKeys` as well as archived `keyHistory` so rotated historical messages remain readable.
     */
    fun resolveConversationKey(
        uid: String,
        conversation: ChatConversation,
        keyVersion: Int
    ): SecretKey? {
        val cacheKey = cekCacheKey(uid, conversation.conversationId, keyVersion)
        cekCache[cacheKey]?.let { return it }

        val envelope = if (keyVersion == conversation.keyVersion) {
            conversation.wrappedKeys[uid]
        } else {
            conversation.keyHistory[keyVersion.toString()]?.get(uid)
                ?: conversation.wrappedKeys[uid].takeIf { keyVersion == conversation.keyVersion }
        } ?: return null

        return runCatching {
            unwrapConversationKey(
                uid = uid,
                wrappedEnvelope = envelope,
                conversationId = conversation.conversationId,
                keyVersion = keyVersion
            )
        }.getOrNull()
    }

    /**
     * Encrypts a serialized message payload using AES-256-GCM with strict AAD binding:
     * `msg|<conversationId>|<messageId>|<senderUid>|<messageType>|v<keyVersion>`.
     *
     * Output format: `v1:<iv12B64>:<ciphertextAndTagB64>`.
     */
    fun encryptMessagePayload(
        cek: SecretKey,
        conversationId: String,
        messageId: String,
        senderUid: String,
        messageType: ChatMessageType,
        keyVersion: Int,
        plaintextJson: String
    ): String {
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val aad = messageAad(conversationId, messageId, senderUid, messageType.name, keyVersion)
        val ciphertext = aesGcmEncrypt(
            plaintext = plaintextJson.toByteArray(StandardCharsets.UTF_8),
            key = cek,
            iv = iv,
            aad = aad
        )
        return "$V1_PREFIX${ChatBase64.encode(iv)}:${ChatBase64.encode(ciphertext)}"
    }

    /**
     * Decrypts a `v1:<iv>:<ct>` message payload, authenticating the exact `(conversationId,
     * messageId, senderUid, messageType, keyVersion)` metadata via GCM AAD.
     */
    fun decryptMessagePayload(
        cek: SecretKey,
        conversationId: String,
        messageId: String,
        senderUid: String,
        messageType: ChatMessageType,
        keyVersion: Int,
        ciphertextV1: String
    ): String {
        require(ciphertextV1.startsWith(V1_PREFIX)) { "Invalid encrypted message envelope." }
        val parts = ciphertextV1.removePrefix(V1_PREFIX).split(':')
        require(parts.size == 2) { "Malformed encrypted message envelope." }

        val iv = ChatBase64.decode(parts[0])
        val ciphertext = ChatBase64.decode(parts[1])
        require(iv.size == GCM_IV_BYTES) { "Invalid AES-GCM IV length." }

        val aad = messageAad(conversationId, messageId, senderUid, messageType.name, keyVersion)
        val plainBytes = aesGcmDecrypt(ciphertext, cek, iv, aad)
        return String(plainBytes, StandardCharsets.UTF_8)
    }

    /**
     * Encrypts a short conversation last-message preview snippet using the conversation CEK
     * bound to `preview|<conversationId>|v<keyVersion>` so even conversation previews are E2EE.
     */
    fun encryptConversationPreview(
        cek: SecretKey,
        conversationId: String,
        keyVersion: Int,
        previewText: String
    ): String {
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val aad = previewAad(conversationId, keyVersion)
        val ciphertext = aesGcmEncrypt(
            plaintext = previewText.take(120).toByteArray(StandardCharsets.UTF_8),
            key = cek,
            iv = iv,
            aad = aad
        )
        return "$V1_PREFIX${ChatBase64.encode(iv)}:${ChatBase64.encode(ciphertext)}"
    }

    /**
     * Decrypts a conversation's encrypted last-message preview snippet.
     */
    fun decryptConversationPreview(
        cek: SecretKey,
        conversationId: String,
        keyVersion: Int,
        ciphertextV1: String
    ): String {
        require(ciphertextV1.startsWith(V1_PREFIX)) { "Invalid preview ciphertext." }
        val parts = ciphertextV1.removePrefix(V1_PREFIX).split(':')
        require(parts.size == 2) { "Malformed preview ciphertext." }
        val iv = ChatBase64.decode(parts[0])
        val ciphertext = ChatBase64.decode(parts[1])
        val plain = aesGcmDecrypt(ciphertext, cek, iv, previewAad(conversationId, keyVersion))
        return String(plain, StandardCharsets.UTF_8)
    }

    /**
     * Clears in-memory identity keys and unwrapped CEKs on sign-out or vault lock.
     */
    fun clearMemoryCaches() {
        identityCache.clear()
        cekCache.clear()
    }

    /**
     * Re-wraps the user's current ECDH private key with their updated Vault DEK (e.g., after recovery).
     */
    fun reencryptIdentityBackup(uid: String): CloudIdentityKeyBackup? {
        val identity = identityCache[uid] ?: return null
        val rewrapped = wrapPrivateKeyForBackup(uid, identity.privateKey)
        localStore.putString(localPrivateKeySlot(uid), rewrapped)
        return CloudIdentityKeyBackup(
            keyId = identity.keyId,
            publicKeyB64 = identity.publicKeyB64,
            encryptedPrivateKey = rewrapped
        )
    }

    private fun wrapPrivateKeyForBackup(uid: String, privateKey: PrivateKey): String {
        val pkcs8Bytes = privateKey.encoded
        val pkcs8B64 = ChatBase64.encode(pkcs8Bytes)
        pkcs8Bytes.fill(0)
        return secretProtector.encryptForOwner(uid, pkcs8B64)
    }

    private fun generateEcP256KeyPair(): KeyPair {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        return kpg.generateKeyPair()
    }

    private fun decodeEcPublicKey(spkiB64: String): PublicKey {
        val bytes = ChatBase64.decode(spkiB64)
        val kf = KeyFactory.getInstance("EC")
        return kf.generatePublic(X509EncodedKeySpec(bytes))
    }

    private fun reconstructIdentityFromPkcs8(
        pkcs8Bytes: ByteArray,
        publicKeyB64: String
    ): ChatIdentityKeyMaterial {
        val kf = KeyFactory.getInstance("EC")
        val priv = kf.generatePrivate(PKCS8EncodedKeySpec(pkcs8Bytes))
        pkcs8Bytes.fill(0)
        val pub = decodeEcPublicKey(publicKeyB64)
        val keyId = computeKeyFingerprint(pub.encoded)
        return ChatIdentityKeyMaterial(
            keyId = keyId,
            publicKeyB64 = publicKeyB64,
            publicKey = pub,
            privateKey = priv
        )
    }

    private fun computeEcdhSharedSecret(privateKey: PrivateKey, peerPublicKey: PublicKey): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(peerPublicKey, true)
        return agreement.generateSecret()
    }

    /**
     * RFC 5869 HKDF-SHA256 (Extract + Expand) using standard JCA `HmacSHA256`.
     */
    internal fun hkdfSha256(
        ikm: ByteArray,
        salt: ByteArray,
        info: ByteArray,
        length: Int
    ): ByteArray {
        require(length in 1..(255 * 32)) { "Invalid HKDF output length." }
        // HKDF-Extract
        val prk = hmacSha256(key = if (salt.isEmpty()) ByteArray(32) else salt, data = ikm)
        // HKDF-Expand
        val output = ByteArray(length)
        var t = ByteArray(0)
        var offset = 0
        var counter = 1
        while (offset < length) {
            val input = ByteArray(t.size + info.size + 1)
            System.arraycopy(t, 0, input, 0, t.size)
            System.arraycopy(info, 0, input, t.size, info.size)
            input[t.size + info.size] = counter.toByte()
            t = hmacSha256(key = prk, data = input)
            val copyLen = minOf(t.size, length - offset)
            System.arraycopy(t, 0, output, offset, copyLen)
            offset += copyLen
            counter++
        }
        prk.fill(0)
        return output
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    private fun aesGcmEncrypt(
        plaintext: ByteArray,
        key: SecretKey,
        iv: ByteArray,
        aad: ByteArray
    ): ByteArray {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(plaintext)
    }

    private fun aesGcmDecrypt(
        ciphertext: ByteArray,
        key: SecretKey,
        iv: ByteArray,
        aad: ByteArray
    ): ByteArray {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    private fun keyWrapAad(conversationId: String, keyVersion: Int, recipientUid: String): ByteArray =
        "keywrap|$conversationId|v$keyVersion|$recipientUid".toByteArray(StandardCharsets.UTF_8)

    private fun messageAad(
        conversationId: String,
        messageId: String,
        senderUid: String,
        messageType: String,
        keyVersion: Int
    ): ByteArray =
        "msg|$conversationId|$messageId|$senderUid|$messageType|v$keyVersion"
            .toByteArray(StandardCharsets.UTF_8)

    private fun previewAad(conversationId: String, keyVersion: Int): ByteArray =
        "preview|$conversationId|v$keyVersion".toByteArray(StandardCharsets.UTF_8)

    private fun computeKeyFingerprint(spkiBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(spkiBytes)
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    private fun localPrivateKeySlot(uid: String) = "chat_ecdh_priv_enc_$uid"
    private fun localPublicKeySlot(uid: String) = "chat_ecdh_pub_$uid"
    private fun cekCacheKey(uid: String, conversationId: String, keyVersion: Int) =
        "$uid|$conversationId|v$keyVersion"

    companion object {
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val AES_KEY_BYTES = 32
        private const val GCM_IV_BYTES = 12
        private const val GCM_TAG_BITS = 128
        const val V1_PREFIX = "v1:"
        const val ECDH_V1_PREFIX = "ecdh1:"

        /**
         * Computes a symmetric 60-digit Safety Number (12 groups of 5 digits) from both
         * participants' UIDs and ECDH P-256 public keys. Order-independent so both users
         * see the exact same verification code out-of-band.
         */
        fun computeSafetyNumber(
            uidA: String,
            publicKeyB64A: String,
            uidB: String,
            publicKeyB64B: String
        ): String {
            val pair1 = uidA.trim() to publicKeyB64A.trim()
            val pair2 = uidB.trim() to publicKeyB64B.trim()
            val (first, second) = if (pair1.first <= pair2.first) pair1 to pair2 else pair2 to pair1
            val input = "VaultLedger-SafetyNumber-v1|${first.first}|${first.second}|${second.first}|${second.second}"
                .toByteArray(StandardCharsets.UTF_8)
            val md = MessageDigest.getInstance("SHA-256")
            val digest1 = md.digest(input)
            md.reset()
            val digest2 = md.digest(digest1 + input)
            val combined = digest1 + digest2 // 64 bytes -> 12 groups of 5 bytes each (60 bytes used)

            val groups = (0 until 12).map { idx ->
                val base = idx * 5
                var value = 0L
                for (b in 0 until 5) {
                    value = (value shl 8) or (combined[base + b].toLong() and 0xFFL)
                }
                "%05d".format(java.util.Locale.US, (value % 100_000L))
            }
            return groups.chunked(4).joinToString("\n") { it.joinToString(" ") }
        }
    }
}

/**
 * Pure-Kotlin RFC 4648 Base64 codec (no line wraps) so chat E2EE works identically across
 * all Android API levels and pure-JVM unit tests without depending on `android.util.Base64`.
 */
internal object ChatBase64 {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val DECODE_TABLE = IntArray(128) { -1 }.apply {
        for (i in ALPHABET.indices) {
            this[ALPHABET[i].code] = i
        }
    }

    fun encode(input: ByteArray): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(((input.size + 2) / 3) * 4)
        var i = 0
        while (i < input.size) {
            val b0 = input[i++].toInt() and 0xFF
            val hasB1 = i < input.size
            val b1 = if (hasB1) input[i++].toInt() and 0xFF else 0
            val hasB2 = i < input.size
            val b2 = if (hasB2) input[i++].toInt() and 0xFF else 0

            sb.append(ALPHABET[b0 ushr 2])
            sb.append(ALPHABET[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            sb.append(if (hasB1) ALPHABET[((b1 and 0x0F) shl 2) or (b2 ushr 6)] else '=')
            sb.append(if (hasB2) ALPHABET[b2 and 0x3F] else '=')
        }
        return sb.toString()
    }

    fun decode(input: String): ByteArray {
        val clean = input.trim()
        if (clean.isEmpty()) return ByteArray(0)
        require(clean.length % 4 == 0) { "Invalid Base64 length." }
        val padding = when {
            clean.endsWith("==") -> 2
            clean.endsWith("=") -> 1
            else -> 0
        }
        val outLen = (clean.length / 4) * 3 - padding
        val out = ByteArray(outLen)
        var outIdx = 0
        var i = 0
        while (i < clean.length) {
            val c0 = decodeChar(clean[i++])
            val c1 = decodeChar(clean[i++])
            val c2Char = clean[i++]
            val c3Char = clean[i++]
            val c2 = if (c2Char == '=') 0 else decodeChar(c2Char)
            val c3 = if (c3Char == '=') 0 else decodeChar(c3Char)

            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            if (outIdx < outLen) out[outIdx++] = ((triple ushr 16) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = ((triple ushr 8) and 0xFF).toByte()
            if (outIdx < outLen) out[outIdx++] = (triple and 0xFF).toByte()
        }
        return out
    }

    private fun decodeChar(ch: Char): Int {
        val code = ch.code
        val value = if (code in 0..127) DECODE_TABLE[code] else -1
        require(value >= 0) { "Invalid Base64 character." }
        return value
    }
}
