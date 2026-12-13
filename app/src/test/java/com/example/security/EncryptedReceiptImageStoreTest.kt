package com.example.security

import android.content.Context
import android.net.Uri
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EncryptedReceiptImageStoreTest {

    private class FakeMasterKeyWrapper : MasterKeyWrapper {
        override fun wrap(uid: String, plainBytes: ByteArray): String =
            "$uid:" + Base64.encodeToString(plainBytes, Base64.NO_WRAP)

        override fun unwrap(uid: String, encoded: String): ByteArray {
            val prefix = "$uid:"
            require(encoded.startsWith(prefix)) { "UID mismatch in wrapped DEK" }
            return Base64.decode(encoded.removePrefix(prefix), Base64.NO_WRAP)
        }
    }

    private fun createTestCrypto(context: Context): VaultCryptoManager =
        VaultCryptoManager(
            prefsProvider = {
                context.getSharedPreferences("test_receipt_e2ee_keys", Context.MODE_PRIVATE)
            },
            masterKeyWrapper = FakeMasterKeyWrapper()
        )

    @Test
    fun `encrypts receipt image bytes with AES-256-GCM on disk, enforces UID isolation, and detects tampering`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val crypto = createTestCrypto(context)
        val uidA = "uid_receipt_alice"
        val uidB = "uid_receipt_bob"

        val store = EncryptedReceiptImageStore(context, crypto)
        val fakeJpegBytes = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()
        ) + "SENSITIVE_RECEIPT_IMAGE_PAYLOAD_14.81".toByteArray(Charsets.UTF_8)

        val receiptId = store.saveEncryptedReceipt(uidA, fakeJpegBytes)
        assertNotNull(receiptId)
        val id = receiptId!!

        // Verify stored file exists and does NOT contain plaintext bytes
        val storedFile = File(
            File(File(context.filesDir, EncryptedReceiptImageStore.ENCRYPTED_RECEIPTS_DIR), uidA),
            "$id.enc"
        )
        assertTrue(storedFile.exists())
        val rawOnDisk = storedFile.readBytes()
        assertFalse(rawOnDisk.toString(Charsets.UTF_8).contains("SENSITIVE_RECEIPT_IMAGE_PAYLOAD"))
        assertTrue(rawOnDisk.size > fakeJpegBytes.size)

        // Authorized user decrypts exact original bytes
        val decrypted = store.readEncryptedReceipt(uidA, id)
        assertNotNull(decrypted)
        assertArrayEquals(fakeJpegBytes, decrypted)

        // Different UID cannot read or decrypt User A's receipt
        assertNull(store.readEncryptedReceipt(uidB, id))
        // Even if ciphertext were copied into uidB's directory, uidB's key fails GCM decryption
        val uidBDir = File(File(context.filesDir, EncryptedReceiptImageStore.ENCRYPTED_RECEIPTS_DIR), uidB).apply {
            mkdirs()
        }
        File(uidBDir, "$id.enc").writeBytes(rawOnDisk)
        assertNull(store.readEncryptedReceipt(uidB, id))

        // Tampering with ciphertext fails GCM authentication tag check cleanly
        val tampered = rawOnDisk.copyOf()
        tampered[tampered.lastIndex] = (tampered.last().toInt() xor 0xFF).toByte()
        storedFile.writeBytes(tampered)
        assertNull(store.readEncryptedReceipt(uidA, id))

        // Delete removes encrypted file cleanly
        assertTrue(store.deleteEncryptedReceipt(uidA, id))
        assertFalse(storedFile.exists())
    }

    @Test
    fun `cleanupTempCaptureUri securely deletes temporary capture files and ignores path traversal`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val crypto = createTestCrypto(context)
        val store = EncryptedReceiptImageStore(context, crypto)

        val tempDir = File(context.cacheDir, EncryptedReceiptImageStore.TEMP_CAPTURE_CACHE_DIR).apply {
            mkdirs()
        }
        val captureFile = File(tempDir, "receipt_temp_12345.jpg").apply {
            writeBytes("PLAINTEXT_CAMERA_CAPTURE".toByteArray())
        }
        val outsideFile = File(context.cacheDir, "unrelated_keep.txt").apply {
            writeText("KEEP_ME")
        }

        // Valid temp capture URI is wiped and deleted
        val captureUri = Uri.parse("content://${context.packageName}.fileprovider/receipt_cache/${captureFile.name}")
        store.cleanupTempCaptureUri(captureUri)
        assertFalse(captureFile.exists())

        // Path traversal attempt outside cacheDir/receipts/ is safely ignored
        val traversalUri = Uri.parse("content://${context.packageName}.fileprovider/receipt_cache/../unrelated_keep.txt")
        store.cleanupTempCaptureUri(traversalUri)
        assertTrue(outsideFile.exists())
        outsideFile.delete()
    }
}
