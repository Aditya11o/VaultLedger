package com.example.data

import java.util.Calendar
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class AccountType(val wireValue: String, val label: String) {
    BANK("bank", "Bank Account"),
    CASH("cash", "Cash"),
    CREDIT_CARD("credit_card", "Credit Card"),
    UPI_WALLET("upi_wallet", "UPI Wallet"),
    SAVINGS("savings", "Savings");

    companion object {
        fun fromWire(value: String?): AccountType =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: BANK
    }
}

data class FinancialAccount(
    val id: String = "",
    val name: String = "",
    val type: AccountType = AccountType.BANK,
    val openingBalanceCents: Long = 0L,
    val institution: String = "",
    val colorHex: String = "#36C98F",
    val archived: Boolean = false,
    val decryptionError: Boolean = false,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

enum class IncomeSource(val wireValue: String, val label: String) {
    SALARY("salary", "Salary"),
    FREELANCE("freelance", "Freelance"),
    REFUND("refund", "Refund"),
    DIVIDEND("dividend", "Dividend / Interest"),
    GIFT("gift", "Gift / Transfer"),
    OTHER("other", "Other Income");

    companion object {
        fun fromWire(value: String?): IncomeSource =
            entries.firstOrNull { it.wireValue.equals(value?.trim(), ignoreCase = true) } ?: OTHER
    }
}

data class IncomeEntry(
    val id: String = "",
    val monthKey: String = "",
    val occurredAtMs: Long = 0L,
    val title: String = "",
    val source: IncomeSource = IncomeSource.SALARY,
    val amountCents: Long = 0L,
    val accountId: String = "",
    val note: String = "",
    val originalCurrencyCode: String = "",
    val originalAmountCents: Long = 0L,
    val decryptionError: Boolean = false,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

data class SavingsGoal(
    val id: String = "",
    val name: String = "",
    val targetAmountCents: Long = 0L,
    val savedAmountCents: Long = 0L,
    val targetDateMs: Long = 0L,
    val colorHex: String = "#36C98F",
    val note: String = "",
    val linkedAccountId: String = "",
    val decryptionError: Boolean = false,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

data class SavingsGoalPacing(
    val goal: SavingsGoal,
    val progressFraction: Float,
    val percentComplete: Int,
    val remainingCents: Long,
    val monthsRemaining: Int,
    val requiredMonthlyContributionCents: Long,
    val isCompleted: Boolean
)

data class AccountBalanceSnapshot(
    val account: FinancialAccount,
    val totalIncomeCents: Long,
    val totalExpenseCents: Long,
    val currentBalanceCents: Long
)

data class CashflowSummary(
    val monthKey: String = LedgerFormatting.currentMonthKey(),
    val monthlyIncomeCents: Long = 0L,
    val monthlyExpenseCents: Long = 0L,
    val netCashflowCents: Long = 0L,
    val savingsRatePct: Int? = null,
    val totalAccountBalanceCents: Long = 0L,
    val accountBalances: List<AccountBalanceSnapshot> = emptyList(),
    val goalPacings: List<SavingsGoalPacing> = emptyList()
)

/**
 * Pure Kotlin computation engine for cashflow, savings rate, multi-account balances,
 * and sinking-fund goal contribution pacing.
 */
object PersonalFinanceEngine {

    fun computeAccountBalances(
        accounts: List<FinancialAccount>,
        incomes: List<IncomeEntry>,
        expenses: List<ExpenseItem>
    ): List<AccountBalanceSnapshot> {
        val validIncomes = incomes.filter { !it.decryptionError }
        val validExpenses = expenses.filter { !it.decryptionError }
        return accounts.filter { !it.archived && !it.decryptionError }.map { account ->
            val incomeSum = validIncomes.filter { it.accountId == account.id }.sumOf { it.amountCents }
            val expenseSum = validExpenses.filter { it.accountId == account.id }.sumOf { it.amountCents }
            AccountBalanceSnapshot(
                account = account,
                totalIncomeCents = incomeSum,
                totalExpenseCents = expenseSum,
                currentBalanceCents = account.openingBalanceCents + incomeSum - expenseSum
            )
        }
    }

    fun computeGoalPacing(
        goal: SavingsGoal,
        nowMs: Long = System.currentTimeMillis()
    ): SavingsGoalPacing {
        val target = goal.targetAmountCents.coerceAtLeast(0L)
        val saved = goal.savedAmountCents.coerceAtLeast(0L)
        val remaining = (target - saved).coerceAtLeast(0L)
        val progress = if (target > 0L) (saved.toFloat() / target.toFloat()).coerceIn(0f, 1f) else 0f
        val pct = (progress * 100f).roundToInt().coerceIn(0, 100)
        val isCompleted = target > 0L && saved >= target

        val monthsRemaining = if (goal.targetDateMs > nowMs) {
            val nowCal = Calendar.getInstance().apply { timeInMillis = nowMs }
            val targetCal = Calendar.getInstance().apply { timeInMillis = goal.targetDateMs }
            val rawMonths = (targetCal.get(Calendar.YEAR) - nowCal.get(Calendar.YEAR)) * 12 +
                (targetCal.get(Calendar.MONTH) - nowCal.get(Calendar.MONTH))
            val extraDay = if (targetCal.get(Calendar.DAY_OF_MONTH) > nowCal.get(Calendar.DAY_OF_MONTH)) 1 else 0
            (rawMonths + extraDay).coerceAtLeast(1)
        } else {
            1
        }

        val requiredMonthly = if (isCompleted) {
            0L
        } else {
            ceil(remaining.toDouble() / monthsRemaining.toDouble()).toLong().coerceAtLeast(0L)
        }

        return SavingsGoalPacing(
            goal = goal,
            progressFraction = progress,
            percentComplete = pct,
            remainingCents = remaining,
            monthsRemaining = monthsRemaining,
            requiredMonthlyContributionCents = requiredMonthly,
            isCompleted = isCompleted
        )
    }

    fun computeCashflowSummary(
        monthKey: String,
        accounts: List<FinancialAccount>,
        incomes: List<IncomeEntry>,
        expenses: List<ExpenseItem>,
        goals: List<SavingsGoal>,
        nowMs: Long = System.currentTimeMillis()
    ): CashflowSummary {
        val monthIncome = incomes
            .filter { !it.decryptionError && it.monthKey == monthKey }
            .sumOf { it.amountCents }
        val monthExpense = expenses
            .filter { !it.decryptionError && it.monthKey == monthKey }
            .sumOf { it.amountCents }
        val netCashflow = monthIncome - monthExpense
        val savingsRate = if (monthIncome > 0L) {
            ((netCashflow.toDouble() / monthIncome.toDouble()) * 100.0).roundToInt()
        } else {
            null
        }
        val accountBalances = computeAccountBalances(accounts, incomes, expenses)
        val totalBalance = accountBalances.sumOf { it.currentBalanceCents }
        val goalPacings = goals
            .filter { !it.decryptionError }
            .map { computeGoalPacing(it, nowMs) }

        return CashflowSummary(
            monthKey = monthKey,
            monthlyIncomeCents = monthIncome,
            monthlyExpenseCents = monthExpense,
            netCashflowCents = netCashflow,
            savingsRatePct = savingsRate,
            totalAccountBalanceCents = totalBalance,
            accountBalances = accountBalances,
            goalPacings = goalPacings
        )
    }
}
