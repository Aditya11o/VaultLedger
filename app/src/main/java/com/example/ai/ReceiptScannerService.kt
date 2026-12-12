package com.example.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.data.ScannedReceiptResult
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import kotlin.math.roundToLong

class ReceiptScannerService(private val context: Context) {

    companion object {
        private const val TAG = "VaultReceiptScanner"
        private const val MAX_IMAGE_DIMENSION = 1024
        private const val PRIMARY_MODEL = "gemini-4-hydrogen"
        private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
    }

    private val receiptSchema = Schema.obj(
        properties = mapOf(
            "merchant" to Schema.string("Store or merchant name shown on the receipt"),
            "totalAmount" to Schema.double("Final total amount paid as a decimal number"),
            "dateIso" to Schema.string("Receipt purchase date in YYYY-MM-DD format, or empty string if unclear"),
            "suggestedCategory" to Schema.string("Best matching spending category name from the provided list"),
            "paymentMethod" to Schema.string("Payment method such as Card, Cash, Apple Pay, Google Pay, or UPI"),
            "notes" to Schema.string("Brief 1-sentence summary of the purchase"),
            "lineItems" to Schema.array(
                items = Schema.string("Concise line item description with price"),
                description = "Up to 8 key line items parsed from the receipt"
            )
        )
    )

    suspend fun scanReceipt(
        imageUri: Uri,
        availableCategoryNames: List<String>,
        currencyCode: String = "USD"
    ): Result<ScannedReceiptResult> = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = decodeScaledBitmap(imageUri)
                ?: error("Could not read the selected receipt image.")

            val categoriesList = availableCategoryNames.ifEmpty {
                listOf("Dining & Coffee", "Groceries", "Transport", "Bills & Utilities", "Health & Wellness", "Shopping")
            }.joinToString(", ")

            val promptText = """
                Analyze this receipt image and extract accurate expense details.
                Choose suggestedCategory from this exact list when possible: $categoriesList.
                Return the final total amount paid (including tax/tip) as totalAmount.
                If a field is unreadable, provide a sensible concise fallback.
            """.trimIndent()

            val responseText = try {
                callModel(
                    modelName = PRIMARY_MODEL,
                    thinkingLevel = ThinkingLevel.LOW,
                    bitmap = bitmap,
                    promptText = promptText,
                    timeoutMs = 28_000L
                )
            } catch (primaryErr: Exception) {
                Log.w(TAG, "Primary model $PRIMARY_MODEL failed, falling back to $FALLBACK_MODEL", primaryErr)
                callModel(
                    modelName = FALLBACK_MODEL,
                    thinkingLevel = ThinkingLevel.MINIMAL,
                    bitmap = bitmap,
                    promptText = promptText,
                    timeoutMs = 22_000L
                )
            }

            parseReceiptJson(responseText, currencyCode)
        }
    }

    private suspend fun callModel(
        modelName: String,
        thinkingLevel: ThinkingLevel,
        bitmap: Bitmap,
        promptText: String,
        timeoutMs: Long
    ): String = withTimeout(timeoutMs) {
        val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = receiptSchema
                maxOutputTokens = 4096
                this.thinkingConfig = thinkingConfig {
                    this.thinkingLevel = thinkingLevel
                }
            }
        )
        val inputContent = content {
            image(bitmap)
            text(promptText)
        }
        val response = model.generateContent(inputContent)
        response.text?.takeIf { it.isNotBlank() }
            ?: error("Receipt analysis returned an empty response.")
    }

    private fun parseReceiptJson(rawJson: String, currencyCode: String): ScannedReceiptResult {
        val cleaned = rawJson.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val obj = JSONObject(cleaned)

        val merchant = obj.optString("merchant", "Receipt Purchase").trim().ifBlank { "Receipt Purchase" }
        val rawAmountStr = obj.opt("totalAmount")?.toString().orEmpty()
        val totalCents = com.example.data.LedgerFormatting.parseAmountToMinorUnits(
            rawInput = rawAmountStr,
            currencyCode = currencyCode,
            allowZero = true
        ) ?: 0L
        val dateIso = obj.optString("dateIso", "").trim()
        val dateMs = parseIsoDateOrNow(dateIso)
        val suggestedCategory = obj.optString("suggestedCategory", "Dining & Coffee").trim()
        val paymentMethod = obj.optString("paymentMethod", "Card").trim().ifBlank { "Card" }
        val notes = obj.optString("notes", "").trim()

        val itemsArray = obj.optJSONArray("lineItems")
        val items = buildList {
            if (itemsArray != null) {
                for (i in 0 until itemsArray.length()) {
                    val item = itemsArray.optString(i).trim()
                    if (item.isNotBlank()) add(item)
                }
            }
        }

        return ScannedReceiptResult(
            merchant = merchant,
            totalAmountCents = totalCents,
            dateMs = dateMs,
            suggestedCategoryName = suggestedCategory,
            paymentMethod = paymentMethod,
            notes = notes,
            lineItems = items
        )
    }

    private fun parseIsoDateOrNow(dateIso: String): Long {
        if (dateIso.isBlank()) return System.currentTimeMillis()
        return runCatching {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            sdf.parse(dateIso)?.time ?: System.currentTimeMillis()
        }.getOrDefault(System.currentTimeMillis())
    }

    private fun decodeScaledBitmap(uri: Uri): Bitmap? {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val maxSide = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        var sampleSize = 1
        while (maxSide / sampleSize > MAX_IMAGE_DIMENSION) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        return context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        }
    }
}
