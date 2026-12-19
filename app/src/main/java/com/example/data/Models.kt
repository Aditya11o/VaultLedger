package com.example.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Currency
import java.util.Date
import java.util.Locale

data class UserProfile(
    val uid: String = "",
    val displayName: String = "",
    val email: String = "",
    val currencyCode: String = "USD",
    val monthlyBudgetCents: Long = 250_000L,
    val budgetAlertThresholdPct: Int = 80,
    val e2eeEnabled: Boolean = true,
    val e2eeKeyFingerprint: String = "",
    val wrappedVaultKey: String? = null,
    val vaultKeySalt: String? = null,
    val biometricLockEnabled: Boolean = false,
    val twoFactorEnabled: Boolean = false,
    val discoverabilityEnabled: Boolean = false,
    val phoneDiscoverabilityEnabled: Boolean = false,
    val phoneVerified: Boolean = false,
    val phoneLast4: String? = null,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

data class SpendingCategory(
    val id: String = "",
    val name: String = "",
    val iconKey: String = "category",
    val colorHex: String = "#10B981",
    val monthlyBudgetCents: Long = 50_000L,
    val customCategory: Boolean = false,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

data class ExpenseItem(
    val id: String = "",
    val categoryId: String = "",
    val monthKey: String = "",
    val occurredAtMs: Long = 0L,
    val merchant: String = "",
    val amountCents: Long = 0L,
    val note: String = "",
    val paymentMethod: String = "Card",
    val accountId: String = "",
    val originalCurrencyCode: String = "",
    val originalAmountCents: Long = 0L,
    val receiptItems: List<String> = emptyList(),
    val receiptScanned: Boolean = false,
    val encryptedOnCloud: Boolean = true,
    val decryptionError: Boolean = false,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

data class SharedLendingLedger(
    val id: String = "",
    val ownerUid: String = "",
    val title: String = "",
    val friendName: String = "",
    val inviteCode: String = "",
    val currencyCode: String = "USD",
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val lendCount: Int = 0,
    val borrowCount: Int = 0,
    val settledCount: Int = 0,
    val reversalCount: Int = 0,
    val totalLentCents: Long = 0L,
    val totalBorrowedCents: Long = 0L,
    val netSettlementDeltaCents: Long = 0L,
    val netBalanceCents: Long = 0L,
    val entrySeq: Int = 0,
    val lastEntryId: String? = null,
    val reminderIntervalDays: Int = 7,
    val nextReminderAtMs: Long = 0L,
    val status: String = "active",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val lastJoinedAtMs: Long? = null
) {
    val isArchived: Boolean get() = status == "archived"
    val totalExchangeCount: Int get() = lendCount + borrowCount
    val effectiveLastActivityMs: Long get() = maxOf(updatedAtMs, lastJoinedAtMs ?: 0L)
    val canDeleteEmpty: Boolean
        get() = memberUids.size == 1 &&
            entrySeq == 0 &&
            lendCount == 0 &&
            borrowCount == 0 &&
            settledCount == 0 &&
            reversalCount == 0 &&
            lastEntryId == null
}

data class JoinedLedgerResult(
    val ledgerId: String,
    val title: String
)

data class ExpensePageCursor(
    val occurredAtMs: Long,
    val documentId: String,
    val anchor: Any? = null
)

data class ExpensePageWindow(
    val items: List<ExpenseItem>,
    val nextCursor: ExpensePageCursor? = null,
    val hasMore: Boolean = false
)

data class LendingEntry(
    val id: String = "",
    val ledgerId: String = "",
    val memberUids: List<String> = emptyList(),
    val createdByUid: String = "",
    val createdByName: String = "",
    val entryType: String = "lend",
    val amountCents: Long = 0L,
    val netDeltaCents: Long = 0L,
    val reversesEntryId: String? = null,
    val note: String = "",
    val occurredAtMs: Long = 0L,
    val createdAtMs: Long = 0L
) {
    val isReversal: Boolean get() = entryType == "reversal"
}

enum class BudgetAlertSeverity {
    WARNING,
    EXCEEDED
}

data class BudgetAlert(
    val id: String,
    val title: String,
    val message: String,
    val severity: BudgetAlertSeverity,
    val percentUsed: Int,
    val categoryId: String? = null
)

data class CategoryAnalytics(
    val category: SpendingCategory,
    val spentCents: Long,
    val transactionCount: Int,
    val shareFraction: Float,
    val budgetUtilization: Float
)

data class DailySpendPoint(
    val dayOfMonth: Int,
    val amountCents: Long
)

data class MonthlyAnalyticsSummary(
    val monthKey: String,
    val totalSpentCents: Long,
    val previousMonthSpentCents: Long,
    val momDeltaPct: Double?,
    val transactionCount: Int,
    val dailyAverageCents: Long,
    val projectedMonthCents: Long,
    val categoryBreakdown: List<CategoryAnalytics>,
    val dailySeries: List<DailySpendPoint>
)

data class MonthlyTrendPoint(
    val monthKey: String,
    val shortLabel: String,
    val incomeCents: Long,
    val expenseCents: Long,
    val netSavingsCents: Long,
    val savingsRatePct: Int?
)

data class ScannedReceiptResult(
    val merchant: String,
    val totalAmountCents: Long,
    val dateMs: Long,
    val suggestedCategoryName: String,
    val paymentMethod: String,
    val notes: String,
    val lineItems: List<String>,
    val detectedCurrencyCode: String = "",
    val warnings: List<String> = emptyList(),
    val encryptedReceiptId: String? = null,
    val rawTextLineCount: Int = 0
)

object DefaultCategories {
    const val UNCATEGORIZED_ID = "cat_uncategorized_fallback"

    val presets: List<SpendingCategory> = listOf(
        SpendingCategory(
            id = "cat_dining",
            name = "Dining & Coffee",
            iconKey = "restaurant",
            colorHex = "#10B981",
            monthlyBudgetCents = 45_000L,
            customCategory = false
        ),
        SpendingCategory(
            id = "cat_groceries",
            name = "Groceries",
            iconKey = "shopping_cart",
            colorHex = "#34D399",
            monthlyBudgetCents = 65_000L,
            customCategory = false
        ),
        SpendingCategory(
            id = "cat_transport",
            name = "Transport",
            iconKey = "directions_car",
            colorHex = "#60A5FA",
            monthlyBudgetCents = 30_000L,
            customCategory = false
        ),
        SpendingCategory(
            id = "cat_housing",
            name = "Bills & Utilities",
            iconKey = "home",
            colorHex = "#F59E0B",
            monthlyBudgetCents = 90_000L,
            customCategory = false
        ),
        SpendingCategory(
            id = "cat_health",
            name = "Health & Wellness",
            iconKey = "favorite",
            colorHex = "#FB7185",
            monthlyBudgetCents = 25_000L,
            customCategory = false
        ),
        SpendingCategory(
            id = "cat_shopping",
            name = "Shopping",
            iconKey = "shopping_bag",
            colorHex = "#A78BFA",
            monthlyBudgetCents = 35_000L,
            customCategory = false
        )
    )
}

object LedgerFormatting {

    const val MAX_MINOR_UNITS = 1_000_000_000L

    val SUPPORTED_CURRENCIES: Set<String> = setOf("INR", "USD", "EUR", "GBP", "CAD", "JPY")

    /**
     * Auto-detects the user's preferred currency from the device locale on first sign-in.
     * Defaults to INR in India, maps other supported ISO 4217 currencies directly, and falls back to USD.
     */
    fun detectLocalCurrencyCode(locale: Locale = Locale.getDefault()): String {
        val country = locale.country.trim().uppercase(Locale.US)
        if (country == "IN") return "INR"
        val detected = runCatching { Currency.getInstance(locale).currencyCode.uppercase(Locale.US) }
            .getOrNull()
        return if (detected != null && detected in SUPPORTED_CURRENCIES) detected else "USD"
    }

    /**
     * Returns a sensible default monthly budget in minor units for newly initialized accounts.
     * For INR: ₹25,000.00 (2,500,000 paise). For JPY: ¥250,000 (250,000 yen). Otherwise 2,500.00.
     */
    fun defaultMonthlyBudgetForCurrency(currencyCode: String): Long {
        return when (currencyCode.trim().uppercase(Locale.US)) {
            "INR" -> 2_500_000L
            "JPY" -> 250_000L
            else -> 250_000L
        }
    }

    /**
     * Returns the ISO 4217 minor-unit fraction digits for [currencyCode] (e.g., 2 for USD, 0 for JPY).
     */
    fun fractionDigitsFor(currencyCode: String): Int {
        return runCatching {
            val digits = Currency.getInstance(currencyCode.trim().uppercase(Locale.US)).defaultFractionDigits
            if (digits < 0) 2 else digits
        }.getOrDefault(2)
    }

    /**
     * Deterministic BigDecimal parser converting user-entered decimal text into integer minor units.
     * Respects [Currency.getDefaultFractionDigits] (e.g., JPY = 0 decimals, USD = 2 decimals).
     * Returns null for invalid, negative, or out-of-range inputs.
     */
    fun parseAmountToMinorUnits(
        rawInput: String,
        currencyCode: String = "USD",
        allowZero: Boolean = false
    ): Long? {
        val cleaned = rawInput.trim()
            .removePrefix("$")
            .removePrefix("€")
            .removePrefix("£")
            .removePrefix("¥")
            .removePrefix("₹")
            .trim()
            .replace(",", "")
        if (cleaned.isEmpty()) return null
        return runCatching {
            val decimal = BigDecimal(cleaned)
            if (decimal < BigDecimal.ZERO) return null
            if (!allowZero && decimal.compareTo(BigDecimal.ZERO) == 0) return null
            val digits = fractionDigitsFor(currencyCode)
            val scaled = decimal.movePointRight(digits).setScale(0, RoundingMode.HALF_UP)
            val minorUnits = scaled.longValueExact()
            if (minorUnits < 0L || minorUnits > MAX_MINOR_UNITS) return null
            if (!allowZero && minorUnits == 0L) return null
            minorUnits
        }.getOrNull()
    }

    /**
     * Formats stored minor units back into a plain numeric string for text field editing.
     */
    fun formatMinorUnitsForInput(
        minorUnits: Long,
        currencyCode: String = "USD",
        stripZeroDecimals: Boolean = false
    ): String {
        val digits = fractionDigitsFor(currencyCode)
        val decimal = BigDecimal.valueOf(minorUnits, digits)
        return if (stripZeroDecimals && decimal.stripTrailingZeros().scale() <= 0) {
            decimal.setScale(0, RoundingMode.DOWN).toPlainString()
        } else {
            decimal.toPlainString()
        }
    }

    /**
     * Formats stored integer minor units using BigDecimal and Currency.defaultFractionDigits
     * so 2-decimal (USD/EUR/INR) and 0-decimal (JPY) currencies render accurately without float drift.
     */
    fun formatCents(cents: Long, currencyCode: String = "USD"): String {
        val normalizedCode = currencyCode.trim().uppercase(Locale.US).ifBlank { "USD" }
        val digits = fractionDigitsFor(normalizedCode)
        val amount = BigDecimal.valueOf(cents, digits)
        val displayLocale = when (normalizedCode) {
            "INR" -> Locale("en", "IN")
            "GBP" -> Locale.UK
            "EUR" -> Locale.GERMANY
            else -> Locale.US
        }
        val nf = NumberFormat.getCurrencyInstance(displayLocale)
        runCatching {
            nf.currency = Currency.getInstance(normalizedCode)
        }
        nf.minimumFractionDigits = digits
        nf.maximumFractionDigits = digits
        return nf.format(amount)
    }

    fun formatSignedCents(cents: Long, currencyCode: String = "USD"): String {
        val absMinor = if (cents == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(cents)
        val absFormatted = formatCents(absMinor, currencyCode)
        return when {
            cents > 0L -> "+$absFormatted"
            cents < 0L -> "-$absFormatted"
            else -> absFormatted
        }
    }

    fun formatEditableAmount(cents: Long, currencyCode: String = "USD"): String {
        val digits = fractionDigitsFor(currencyCode)
        return BigDecimal.valueOf(cents, digits)
            .stripTrailingZeros()
            .toPlainString()
    }

    fun monthKeyFromMillis(millis: Long): String {
        val sdf = SimpleDateFormat("yyyy-MM", Locale.US)
        return sdf.format(Date(millis))
    }

    fun currentMonthKey(): String = monthKeyFromMillis(System.currentTimeMillis())

    fun shiftMonthKey(monthKey: String, deltaMonths: Int): String {
        val parts = monthKey.split("-")
        val year = parts.getOrNull(0)?.toIntOrNull() ?: Calendar.getInstance().get(Calendar.YEAR)
        val month = (parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, 1)
            add(Calendar.MONTH, deltaMonths)
        }
        return String.format(Locale.US, "%04d-%02d", cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
    }

    fun formatMonthLabel(monthKey: String): String {
        val parts = monthKey.split("-")
        val year = parts.getOrNull(0)?.toIntOrNull() ?: return monthKey
        val month = (parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        return SimpleDateFormat("MMMM yyyy", Locale.US).format(cal.time)
    }

    fun formatShortDate(millis: Long): String {
        return SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(millis))
    }

    fun formatShortDateTime(millis: Long): String {
        return SimpleDateFormat("MMM d · h:mm a", Locale.US).format(Date(millis))
    }

    fun daysInMonth(monthKey: String): Int {
        val parts = monthKey.split("-")
        val year = parts.getOrNull(0)?.toIntOrNull() ?: return 30
        val month = (parts.getOrNull(1)?.toIntOrNull() ?: 1) - 1
        val cal = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, 1)
        }
        return cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    }

    fun dayOfMonth(millis: Long): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        return cal.get(Calendar.DAY_OF_MONTH)
    }
}
