package com.example.chat

import android.util.LruCache
import com.google.firebase.Firebase
import com.google.firebase.storage.StorageMetadata
import com.google.firebase.storage.storage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedMediaBlob(
    val ciphertextBytes: ByteArray,
    val keyB64: String,
    val ivB64: String
)

data class UploadedChatMedia(
    val storagePath: String,
    val keyB64: String,
    val ivB64: String,
    val plainByteSize: Long
)

/**
 * Per-attachment AES-256-GCM encryption helper.
 * Each photo/receipt blob gets its own random 256-bit key and 96-bit IV; the key & IV are stored
 * exclusively inside the E2EE Firestore message envelope (never in plaintext Storage metadata).
 */
object ChatMediaCrypto {
    private const val ALGORITHM = "AES/GCM/NoPadding"
    private const val KEY_BYTES = 32
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    private val secureRandom = SecureRandom()

    fun encrypt(plainBytes: ByteArray): EncryptedMediaBlob {
        val keyBytes = ByteArray(KEY_BYTES).also(secureRandom::nextBytes)
        val ivBytes = ByteArray(IV_BYTES).also(secureRandom::nextBytes)
        return try {
            val cipher = Cipher.getInstance(ALGORITHM)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, ivBytes))
            val ciphertext = cipher.doFinal(plainBytes)
            val encoder = Base64.getEncoder()
            EncryptedMediaBlob(
                ciphertextBytes = ciphertext,
                keyB64 = encoder.encodeToString(keyBytes),
                ivB64 = encoder.encodeToString(ivBytes)
            )
        } finally {
            keyBytes.fill(0)
        }
    }

    fun decrypt(ciphertextBytes: ByteArray, keyB64: String, ivB64: String): ByteArray {
        val decoder = Base64.getDecoder()
        val keyBytes = decoder.decode(keyB64)
        val ivBytes = decoder.decode(ivB64)
        return try {
            val cipher = Cipher.getInstance(ALGORITHM)
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(TAG_BITS, ivBytes))
            cipher.doFinal(ciphertextBytes)
        } finally {
            keyBytes.fill(0)
        }
    }
}

interface ChatMediaDataSource {
    suspend fun uploadEncryptedImage(
        conversationId: String,
        mediaId: String,
        plainJpegBytes: ByteArray
    ): Result<UploadedChatMedia> = Result.failure(UnsupportedOperationException("Chat media storage not configured."))

    suspend fun downloadAndDecryptImage(
        storagePath: String,
        keyB64: String,
        ivB64: String
    ): Result<ByteArray> = Result.failure(UnsupportedOperationException("Chat media storage not configured."))
}

object NoOpChatMediaStore : ChatMediaDataSource

/**
 * Firebase Storage transport for encrypted high-resolution chat images & receipts.
 * Keeps decrypted bytes strictly in an in-memory LRU cache (zero plaintext files at rest).
 */
class FirebaseChatMediaStore : ChatMediaDataSource {

    override suspend fun uploadEncryptedImage(
        conversationId: String,
        mediaId: String,
        plainJpegBytes: ByteArray
    ): Result<UploadedChatMedia> = withContext(Dispatchers.IO) {
        try {
            require(conversationId.isNotBlank() && mediaId.isNotBlank()) { "Invalid media identifier." }
            require(plainJpegBytes.isNotEmpty() && plainJpegBytes.size <= MAX_PLAIN_UPLOAD_BYTES) {
                "Image exceeds maximum encrypted upload size."
            }
            val encrypted = ChatMediaCrypto.encrypt(plainJpegBytes)
            val storagePath = "chat_media/$conversationId/$mediaId.enc"
            val ref = Firebase.storage.reference.child(storagePath)
            val metadata = StorageMetadata.Builder()
                .setContentType("application/octet-stream")
                .build()
            ref.putBytes(encrypted.ciphertextBytes, metadata).await()
            decryptedCache.put(storagePath, plainJpegBytes.copyOf())
            Result.success(
                UploadedChatMedia(
                    storagePath = storagePath,
                    keyB64 = encrypted.keyB64,
                    ivB64 = encrypted.ivB64,
                    plainByteSize = plainJpegBytes.size.toLong()
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    override suspend fun downloadAndDecryptImage(
        storagePath: String,
        keyB64: String,
        ivB64: String
    ): Result<ByteArray> = withContext(Dispatchers.IO) {
        try {
            if (storagePath.isBlank() || keyB64.isBlank() || ivB64.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Missing encrypted media metadata."))
            }
            decryptedCache.get(storagePath)?.let { cached ->
                return@withContext Result.success(cached)
            }
            val ref = Firebase.storage.reference.child(storagePath)
            val ciphertext = ref.getBytes(MAX_ENCRYPTED_DOWNLOAD_BYTES).await()
            val plain = ChatMediaCrypto.decrypt(ciphertext, keyB64, ivB64)
            decryptedCache.put(storagePath, plain)
            Result.success(plain)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    companion object {
        const val MAX_PLAIN_UPLOAD_BYTES = 1_500_000L
        private const val MAX_ENCRYPTED_DOWNLOAD_BYTES = 2_097_152L
        private const val MEMORY_CACHE_BYTES = 16 * 1024 * 1024

        // Process-wide in-memory cache for already-decrypted chat images (cleared on app exit).
        private val decryptedCache = object : LruCache<String, ByteArray>(MEMORY_CACHE_BYTES) {
            override fun sizeOf(key: String, value: ByteArray): Int = value.size.coerceAtLeast(1)
        }

        fun resolveCached(storagePath: String): ByteArray? =
            if (storagePath.isBlank()) null else decryptedCache.get(storagePath)

        fun clearMemoryCache() {
            decryptedCache.evictAll()
        }
    }
}
