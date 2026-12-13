package com.example.security

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID

/**
 * Stores captured receipt images strictly on-device encrypted with AES-256-GCM via
 * [VaultCryptoManager] and securely removes temporary plaintext capture files immediately
 * after OCR processing or cancellation.
 *
 * Never uploads receipt images to Firebase Cloud Storage or external APIs, and never logs
 * receipt contents.
 */
class EncryptedReceiptImageStore(
    private val context: Context,
    private val cryptoManager: VaultCryptoManager
) {
    private val receiptsRootDir: File
        get() = File(context.filesDir, ENCRYPTED_RECEIPTS_DIR)

    private fun userReceiptsDir(uid: String): File {
        val safeUid = uid.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "unknown" }
        val base = receiptsRootDir.canonicalFile
        val target = File(base, safeUid).canonicalFile
        require(target.path.startsWith(base.path + File.separator)) {
            "Invalid receipt storage path."
        }
        if (!target.exists()) target.mkdirs()
        return target
    }

    private fun receiptFile(uid: String, receiptId: String): File {
        val safeId = receiptId.replace(Regex("[^A-Za-z0-9_-]"), "")
        require(safeId.length in 8..64) { "Invalid receipt identifier." }
        val userDir = userReceiptsDir(uid).canonicalFile
        val file = File(userDir, "$safeId.enc").canonicalFile
        require(file.path.startsWith(userDir.path + File.separator)) {
            "Invalid encrypted receipt file path."
        }
        return file
    }

    /**
     * Encrypts [jpegBytes] with the user's AES-256-GCM DEK and persists them strictly inside
     * app-private internal storage. Returns the opaque receipt ID on success, or null if the
     * vault key is locked or empty input was supplied.
     */
    fun saveEncryptedReceipt(uid: String, jpegBytes: ByteArray): String? {
        if (uid.isBlank() || jpegBytes.isEmpty()) return null
        return runCatching {
            val receiptId = "rcpt_" + UUID.randomUUID().toString().replace("-", "").take(20)
            val encrypted = cryptoManager.encryptBytes(uid, jpegBytes)
            val target = receiptFile(uid, receiptId)
            target.writeBytes(encrypted)
            receiptId
        }.getOrNull()
    }

    fun readEncryptedReceipt(uid: String, receiptId: String): ByteArray? {
        if (uid.isBlank() || receiptId.isBlank()) return null
        return runCatching {
            val file = receiptFile(uid, receiptId)
            if (!file.exists()) return null
            val encrypted = file.readBytes()
            cryptoManager.decryptBytes(uid, encrypted)
        }.getOrNull()
    }

    fun deleteEncryptedReceipt(uid: String, receiptId: String): Boolean {
        if (uid.isBlank() || receiptId.isBlank()) return false
        return runCatching {
            val file = receiptFile(uid, receiptId)
            secureDeleteFile(file)
        }.getOrDefault(false)
    }

    /**
     * Best-effort overwrite-then-delete for plaintext temporary files inside the app's
     * private receipt capture cache directory (`cacheDir/receipts/`).
     */
    fun cleanupTempCaptureUri(uri: Uri?) {
        if (uri == null) return
        val tempDir = File(context.cacheDir, TEMP_CAPTURE_CACHE_DIR).canonicalFile
        val fileName = uri.lastPathSegment?.substringAfterLast('/') ?: return
        if (fileName.isBlank() || fileName.contains("..")) return
        val candidate = File(tempDir, fileName).canonicalFile
        if (!candidate.path.startsWith(tempDir.path + File.separator)) return
        if (candidate.exists()) {
            secureDeleteFile(candidate)
        }
    }

    companion object {
        const val ENCRYPTED_RECEIPTS_DIR = "encrypted_receipts"
        const val TEMP_CAPTURE_CACHE_DIR = "receipts"

        fun secureDeleteFile(file: File): Boolean {
            if (!file.exists()) return true
            return runCatching {
                val len = file.length()
                if (len > 0L && len <= 20L * 1024L * 1024L) {
                    file.outputStream().use { out ->
                        val zeros = ByteArray(4096)
                        var remaining = len
                        while (remaining > 0L) {
                            val chunk = minOf(remaining, zeros.size.toLong()).toInt()
                            out.write(zeros, 0, chunk)
                            remaining -= chunk
                        }
                        out.flush()
                    }
                }
                file.delete()
            }.getOrDefault(false)
        }
    }
}
