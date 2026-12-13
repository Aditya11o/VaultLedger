package com.example.data

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

enum class RecurringCadence(val wireValue: String, val label: String) {
    DAILY("daily", "Daily"),
    WEEKLY("weekly", "Weekly"),
    MONTHLY("monthly", "Monthly"),
    YEARLY("yearly", "Yearly");

    companion object {
        fun fromWire(raw: String?): RecurringCadence =
            entries.firstOrNull { it.wireValue.equals(raw?.trim(), ignoreCase = true) } ?: MONTHLY
    }
}

data class RecurringBill(
    val id: String = "",
    val title: String = "",
    val amountCents: Long = 0L,
    val categoryId: String = DefaultCategories.presets.first().id,
    val paymentMethod: String = "UPI",
    val note: String = "",
    val cadence: RecurringCadence = RecurringCadence.MONTHLY,
    val nextDueAtMs: Long = System.currentTimeMillis(),
    val active: Boolean = true,
    val decryptionError: Boolean = false,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

object RecurringScheduleMath {

    /**
     * Advances [currentDueMs] forward by [cadence] steps until the next due timestamp is strictly
     * after [nowMs], preserving the original day-of-month / time-of-day anchor cleanly.
     */
    fun advanceNextDue(
        currentDueMs: Long,
        cadence: RecurringCadence,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val anchor = if (currentDueMs > 0L) currentDueMs else nowMs
        val cal = Calendar.getInstance().apply { timeInMillis = anchor }
        var steps = 0
        do {
            when (cadence) {
                RecurringCadence.DAILY -> cal.add(Calendar.DAY_OF_YEAR, 1)
                RecurringCadence.WEEKLY -> cal.add(Calendar.WEEK_OF_YEAR, 7 / 7)
                RecurringCadence.MONTHLY -> cal.add(Calendar.MONTH, 1)
                RecurringCadence.YEARLY -> cal.add(Calendar.YEAR, 1)
            }
            steps++
        } while (cal.timeInMillis <= nowMs && steps < 400)
        return cal.timeInMillis
    }

    fun isDueNow(bill: RecurringBill, nowMs: Long = System.currentTimeMillis()): Boolean {
        return bill.active && !bill.decryptionError && bill.nextDueAtMs in 1L..nowMs
    }

    fun formatDueBadge(bill: RecurringBill, nowMs: Long = System.currentTimeMillis()): String {
        if (!bill.active) return "Paused"
        if (bill.nextDueAtMs <= nowMs) return "Due now"
        val daysLeft = ((bill.nextDueAtMs - nowMs) / 86_400_000L).toInt()
        return when {
            daysLeft <= 0 -> "Due today"
            daysLeft == 1 -> "Due tomorrow"
            daysLeft <= 7 -> "In $daysLeft days"
            else -> "Due ${LedgerFormatting.formatShortDate(bill.nextDueAtMs)}"
        }
    }
}

/**
 * Pure multi-token search matcher for decrypted expenses.
 * Matches across merchant name, note, payment method, category name, formatted date, month key, and amount.
 */
object ExpenseSearchFilter {

    fun matches(
        expense: ExpenseItem,
        categoryName: String,
        currencyCode: String,
        rawQuery: String
    ): Boolean {
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) return true
        val tokens = trimmed.lowercase(Locale.US)
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return true

        val shortDate = LedgerFormatting.formatShortDate(expense.occurredAtMs)
        val numericDate = SimpleDateFormat("dd/MM/yyyy yyyy-MM-dd", Locale.US)
            .format(Date(expense.occurredAtMs))
        val formattedAmount = LedgerFormatting.formatCents(expense.amountCents, currencyCode)
        val plainAmount = LedgerFormatting.formatMinorUnitsForInput(
            minorUnits = expense.amountCents,
            currencyCode = currencyCode,
            stripZeroDecimals = true
        )
        val haystack = buildString {
            append(expense.merchant).append(' ')
            append(expense.note).append(' ')
            append(expense.paymentMethod).append(' ')
            append(categoryName).append(' ')
            append(expense.monthKey).append(' ')
            append(shortDate).append(' ')
            append(numericDate).append(' ')
            append(formattedAmount).append(' ')
            append(plainAmount)
        }.lowercase(Locale.US)

        return tokens.all { token -> haystack.contains(token) }
    }
}
