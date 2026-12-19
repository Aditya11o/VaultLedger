package com.example.widget

import android.content.Context
import android.content.Intent
import com.example.data.ExpenseItem
import com.example.data.LedgerFormatting
import java.util.Calendar

data class VaultWidgetSnapshot(
    val todaySpendFormatted: String = "$0.00",
    val monthSpendFormatted: String = "$0.00",
    val remainingBudgetFormatted: String = "$0.00",
    val budgetPercentUsed: Int = 0,
    val showAmounts: Boolean = true,
    val updatedAtMs: Long = 0L
)

/**
 * Lightweight local snapshot store backing [VaultSummaryWidgetProvider].
 * Stores only aggregated display totals (never individual merchants or private notes).
 */
object WidgetSnapshotStore {
    private const val PREFS_NAME = "vaultledger_widget_snapshot"
    private const val KEY_TODAY = "today_spend"
    private const val KEY_MONTH = "month_spend"
    private const val KEY_REMAINING = "remaining_budget"
    private const val KEY_PCT = "budget_pct"
    private const val KEY_SHOW_AMOUNTS = "show_amounts"
    private const val KEY_UPDATED_AT = "updated_at"

    fun computeSnapshot(
        expenses: List<ExpenseItem>,
        monthlyBudgetCents: Long,
        currencyCode: String,
        showAmounts: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): VaultWidgetSnapshot {
        val currentMonthKey = LedgerFormatting.monthKeyFromMillis(nowMs)
        val todayStartMs = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val valid = expenses.filter { !it.decryptionError }
        val monthSpend = valid.filter { it.monthKey == currentMonthKey }.sumOf { it.amountCents }
        val todaySpend = valid.filter { it.occurredAtMs >= todayStartMs }.sumOf { it.amountCents }
        val remaining = (monthlyBudgetCents - monthSpend).coerceAtLeast(0L)
        val pct = if (monthlyBudgetCents > 0L) {
            ((monthSpend * 100L) / monthlyBudgetCents).toInt().coerceIn(0, 999)
        } else 0

        return VaultWidgetSnapshot(
            todaySpendFormatted = LedgerFormatting.formatCents(todaySpend, currencyCode),
            monthSpendFormatted = LedgerFormatting.formatCents(monthSpend, currencyCode),
            remainingBudgetFormatted = LedgerFormatting.formatCents(remaining, currencyCode),
            budgetPercentUsed = pct,
            showAmounts = showAmounts,
            updatedAtMs = nowMs
        )
    }

    fun saveAndRefresh(context: Context, snapshot: VaultWidgetSnapshot) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_TODAY, snapshot.todaySpendFormatted)
            .putString(KEY_MONTH, snapshot.monthSpendFormatted)
            .putString(KEY_REMAINING, snapshot.remainingBudgetFormatted)
            .putInt(KEY_PCT, snapshot.budgetPercentUsed)
            .putBoolean(KEY_SHOW_AMOUNTS, snapshot.showAmounts)
            .putLong(KEY_UPDATED_AT, snapshot.updatedAtMs)
            .apply()
        VaultSummaryWidgetProvider.requestUpdateAll(context.applicationContext)
    }

    fun togglePrivacy(context: Context): Boolean {
        val current = load(context)
        val next = !current.showAmounts
        saveAndRefresh(context, current.copy(showAmounts = next))
        return next
    }

    fun load(context: Context): VaultWidgetSnapshot {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return VaultWidgetSnapshot(
            todaySpendFormatted = prefs.getString(KEY_TODAY, "—") ?: "—",
            monthSpendFormatted = prefs.getString(KEY_MONTH, "—") ?: "—",
            remainingBudgetFormatted = prefs.getString(KEY_REMAINING, "—") ?: "—",
            budgetPercentUsed = prefs.getInt(KEY_PCT, 0),
            showAmounts = prefs.getBoolean(KEY_SHOW_AMOUNTS, true),
            updatedAtMs = prefs.getLong(KEY_UPDATED_AT, 0L)
        )
    }

    fun buildQuickActionIntent(context: Context, quickAction: String): Intent {
        return Intent(context, com.example.MainActivity::class.java).apply {
            action = "com.vaultledger.app.ACTION_QUICK_$quickAction"
            putExtra(EXTRA_QUICK_ACTION, quickAction)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
    }

    const val EXTRA_QUICK_ACTION = "extra_vault_quick_action"
    const val ACTION_ADD_EXPENSE = "add_expense"
    const val ACTION_SCAN_RECEIPT = "scan_receipt"
    const val ACTION_LOG_INCOME = "log_income"
}
