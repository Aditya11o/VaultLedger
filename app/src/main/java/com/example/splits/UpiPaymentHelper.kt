package com.example.splits

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.LedgerFormatting
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * NPCI UPI deep-link builder and launcher for settling split expenses directly in
 * GPay, PhonePe, Paytm, BHIM, or any installed UPI app with the exact due amount pre-filled.
 */
object UpiPaymentHelper {

    private val UPI_VPA_REGEX = Regex("^[a-zA-Z0-9._-]{2,64}@[a-zA-Z0-9]{2,32}$")

    fun normalizeUpiId(raw: String?): String =
        raw.orEmpty().trim().lowercase(Locale.ROOT).take(80)

    fun isValidUpiId(raw: String?): Boolean {
        val normalized = normalizeUpiId(raw)
        return normalized.isNotEmpty() && UPI_VPA_REGEX.matches(normalized)
    }

    /**
     * Formats minor units into an NPCI-compatible decimal amount string (e.g. `40.00`).
     */
    fun formatUpiAmount(amountMinorUnits: Long, currencyCode: String): String {
        val digits = LedgerFormatting.fractionDigitsFor(currencyCode)
        val safeMinor = amountMinorUnits.coerceAtLeast(0L)
        return if (digits == 0) {
            String.format(Locale.US, "%d.00", safeMinor)
        } else {
            val major = safeMinor / 100.0
            String.format(Locale.US, "%.2f", major)
        }
    }

    private fun encodeParam(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")

    /**
     * Pure JVM builder returning a standards-compliant `upi://pay` deep-link string with
     * strict RFC-3986 percent-encoding. Returns `null` if UPI ID is invalid or amount <= 0.
     */
    fun buildUpiPayUriString(
        payerUpiId: String,
        payerName: String,
        amountMinorUnits: Long,
        currencyCode: String,
        transactionNote: String
    ): String? {
        val cleanVpa = normalizeUpiId(payerUpiId)
        if (!isValidUpiId(cleanVpa) || amountMinorUnits <= 0L) return null

        val cleanName = payerName.trim().ifBlank { "VaultLedger Friend" }.take(50)
        val cleanNote = transactionNote.trim()
            .replace(Regex("[^A-Za-z0-9 .,_\\-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "VaultLedger Split" }
            .take(50)
        val amountStr = formatUpiAmount(amountMinorUnits, currencyCode)

        return "upi://pay" +
            "?pa=${encodeParam(cleanVpa)}" +
            "&pn=${encodeParam(cleanName)}" +
            "&am=${encodeParam(amountStr)}" +
            "&cu=INR" +
            "&tn=${encodeParam(cleanNote)}"
    }

    /**
     * Builds an Android [Uri] for `upi://pay` intent launching.
     */
    fun buildUpiPayUri(
        payerUpiId: String,
        payerName: String,
        amountMinorUnits: Long,
        currencyCode: String,
        transactionNote: String
    ): Uri? {
        val raw = buildUpiPayUriString(
            payerUpiId = payerUpiId,
            payerName = payerName,
            amountMinorUnits = amountMinorUnits,
            currencyCode = currencyCode,
            transactionNote = transactionNote
        ) ?: return null
        return Uri.parse(raw)
    }

    /**
     * Launches the Android chooser for installed UPI apps (GPay, PhonePe, Paytm, BHIM, etc.).
     * Returns `Result.success(Unit)` if a UPI app chooser was opened, or a descriptive failure
     * if no UPI app is installed or inputs are invalid.
     */
    fun launchUpiPayment(
        context: Context,
        payerUpiId: String,
        payerName: String,
        amountMinorUnits: Long,
        currencyCode: String,
        transactionNote: String
    ): Result<Unit> {
        val uri = buildUpiPayUri(
            payerUpiId = payerUpiId,
            payerName = payerName,
            amountMinorUnits = amountMinorUnits,
            currencyCode = currencyCode,
            transactionNote = transactionNote
        ) ?: return Result.failure(
            IllegalArgumentException("Enter a valid UPI ID (e.g. name@okicici) to pay via UPI.")
        )

        val payIntent = Intent(Intent.ACTION_VIEW, uri)
        val pm = context.packageManager
        val matchingApps = pm.queryIntentActivities(payIntent, 0)
        if (matchingApps.isEmpty()) {
            return Result.failure(
                IllegalStateException("No UPI app (GPay, PhonePe, Paytm, BHIM) found on this device.")
            )
        }

        val chooser = Intent.createChooser(payIntent, "Pay $payerName via UPI").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching {
            context.startActivity(chooser)
        }
    }
}
