package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.example.data.ScannedReceiptResult
import com.example.security.EncryptedReceiptImageStore
import com.example.security.VaultCryptoManager
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * Spark-only, 100% on-device receipt OCR service powered by Google ML Kit Text Recognition.
 *
 * - Runs completely offline on-device (zero cloud AI calls, zero Firebase AI / Blaze dependencies).
 * - Encrypts a local receipt copy with AES-256-GCM via [EncryptedReceiptImageStore] when a user
 *   vault key is unlocked, and never uploads receipt images to Cloud Storage.
 * - Immediately overwrites and deletes temporary plaintext camera capture files in `finally`.
 * - Never logs raw OCR text, merchant names, amounts, or personal financial data.
 */
class ReceiptScannerService(
    private val context: Context,
    cryptoManager: VaultCryptoManager = VaultCryptoManager(context.applicationContext)
) {
    private val encryptedStore = EncryptedReceiptImageStore(context.applicationContext, cryptoManager)

    suspend fun scanReceipt(
        uid: String,
        imageUri: Uri,
        availableCategoryNames: List<String>,
        currencyCode: String
    ): Result<ScannedReceiptResult> = withContext(Dispatchers.Default) {
        var bitmap: Bitmap? = null
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            bitmap = decodeOrientedReceiptBitmap(imageUri)
                ?: return@withContext Result.failure(
                    IllegalArgumentException("Unable to read receipt image. Please try another photo or enter details manually.")
                )

            val inputImage = InputImage.fromBitmap(bitmap, 0)
            val recognized = recognizer.process(inputImage).await()
            val rawText = recognized.text.orEmpty()

            if (rawText.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("No readable text found on this receipt. You can still enter the expense manually.")
                )
            }

            val parsed = ReceiptOcrParser.parse(
                rawText = rawText,
                availableCategoryNames = availableCategoryNames,
                fallbackCurrencyCode = currencyCode
            )

            // Encrypt compressed receipt copy strictly on-device with user's AES-256-GCM key.
            val encryptedReceiptId = runCatching {
                val baos = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 78, baos)
                val jpegBytes = baos.toByteArray()
                try {
                    encryptedStore.saveEncryptedReceipt(uid, jpegBytes)
                } finally {
                    jpegBytes.fill(0)
                }
            }.getOrNull()

            Result.success(
                parsed.copy(encryptedReceiptId = encryptedReceiptId)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(
                IllegalStateException(
                    "On-device receipt scan failed. You can still enter the expense manually.",
                    e
                )
            )
        } finally {
            runCatching { recognizer.close() }
            runCatching { bitmap?.recycle() }
            // Always remove temporary plaintext camera capture file immediately after processing.
            encryptedStore.cleanupTempCaptureUri(imageUri)
        }
    }

    fun cleanupTempCaptureUri(imageUri: Uri?) {
        encryptedStore.cleanupTempCaptureUri(imageUri)
    }

    private fun decodeOrientedReceiptBitmap(uri: Uri): Bitmap? {
        val resolver = context.contentResolver
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null

        val maxDim = max(boundsOpts.outWidth, boundsOpts.outHeight)
        var sampleSize = 1
        while (maxDim / sampleSize > MAX_RECEIPT_DIMENSION_PX) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val rotationDegrees = readExifRotationDegrees(uri)
        if (rotationDegrees == 0) return decoded

        val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
        val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
        if (rotated !== decoded) {
            decoded.recycle()
        }
        return rotated
    }

    private fun readExifRotationDegrees(uri: Uri): Int = runCatching {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90
                ExifInterface.ORIENTATION_ROTATE_180 -> 180
                ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    }.getOrDefault(0)

    companion object {
        private const val MAX_RECEIPT_DIMENSION_PX = 1600
    }
}
