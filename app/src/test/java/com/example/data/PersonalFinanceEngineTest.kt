package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class PersonalFinanceEngineTest {

    @Test
    fun computeCashflowSummary_calculatesNetCashflowSavingsRateAndAccountBalances() {
        val monthKey = "2026-05"
        val accounts = listOf(
            FinancialAccount(id = "acc_bank", name = "HDFC Bank", type = AccountType.BANK, openingBalanceCents = 100_000L),
            FinancialAccount(id = "acc_upi", name = "UPI Wallet", type = AccountType.UPI_WALLET, openingBalanceCents = 20_000L),
            FinancialAccount(id = "acc_old", name = "Closed Card", type = AccountType.CREDIT_CARD, openingBalanceCents = 50_000L, archived = true)
        )
        val incomes = listOf(
            IncomeEntry(id = "inc_1", monthKey = monthKey, title = "Salary", source = IncomeSource.SALARY, amountCents = 200_000L, accountId = "acc_bank"),
            IncomeEntry(id = "inc_prev", monthKey = "2026-04", title = "Bonus", source = IncomeSource.FREELANCE, amountCents = 50_000L, accountId = "acc_bank")
        )
        val expenses = listOf(
            ExpenseItem(id = "exp_1", categoryId = "cat_food", monthKey = monthKey, merchant = "Swiggy", amountCents = 40_000L, accountId = "acc_upi"),
            ExpenseItem(id = "exp_2", categoryId = "cat_rent", monthKey = monthKey, merchant = "Rent", amountCents = 60_000L, accountId = "acc_bank"),
            ExpenseItem(id = "exp_bad", categoryId = "cat_food", monthKey = monthKey, merchant = "Locked", amountCents = 99_999L, accountId = "acc_bank", decryptionError = true)
        )

        val summary = PersonalFinanceEngine.computeCashflowSummary(
            monthKey = monthKey,
            accounts = accounts,
            incomes = incomes,
            expenses = expenses,
            goals = emptyList()
        )

        assertEquals(200_000L, summary.monthlyIncomeCents)
        assertEquals(100_000L, summary.monthlyExpenseCents)
        assertEquals(100_000L, summary.netCashflowCents)
        assertEquals(50, summary.savingsRatePct)
        // Archived account excluded
        assertEquals(2, summary.accountBalances.size)

        val bankBal = summary.accountBalances.first { it.account.id == "acc_bank" }
        // Opening 100k + (200k + 50k all-time income) - 60k expense = 290k
        assertEquals(290_000L, bankBal.currentBalanceCents)

        val upiBal = summary.accountBalances.first { it.account.id == "acc_upi" }
        // Opening 20k - 40k = -20k
        assertEquals(-20_000L, upiBal.currentBalanceCents)
        assertEquals(270_000L, summary.totalAccountBalanceCents)
    }

    @Test
    fun computeCashflowSummary_nullSavingsRateWhenNoIncome() {
        val summary = PersonalFinanceEngine.computeCashflowSummary(
            monthKey = "2026-05",
            accounts = emptyList(),
            incomes = emptyList(),
            expenses = listOf(
                ExpenseItem(id = "e1", categoryId = "cat_food", monthKey = "2026-05", merchant = "Coffee", amountCents = 500L)
            ),
            goals = emptyList()
        )
        assertNull(summary.savingsRatePct)
        assertEquals(-500L, summary.netCashflowCents)
    }

    @Test
    fun computeGoalPacing_calculatesRequiredMonthlyContributionAndCompletion() {
        val nowCal = Calendar.getInstance().apply { set(2026, Calendar.JANUARY, 1, 0, 0, 0) }
        val targetCal = Calendar.getInstance().apply { set(2026, Calendar.MAY, 1, 0, 0, 0) }

        val activeGoal = SavingsGoal(
            id = "goal_1",
            name = "Emergency Fund",
            targetAmountCents = 100_000L,
            savedAmountCents = 20_000L,
            targetDateMs = targetCal.timeInMillis
        )
        val pacing = PersonalFinanceEngine.computeGoalPacing(activeGoal, nowCal.timeInMillis)
        assertEquals(20, pacing.percentComplete)
        assertEquals(80_000L, pacing.remainingCents)
        assertEquals(4, pacing.monthsRemaining)
        assertEquals(20_000L, pacing.requiredMonthlyContributionCents)
        assertFalse(pacing.isCompleted)

        val completedGoal = activeGoal.copy(savedAmountCents = 120_000L)
        val completedPacing = PersonalFinanceEngine.computeGoalPacing(completedGoal, nowCal.timeInMillis)
        assertTrue(completedPacing.isCompleted)
        assertEquals(100, completedPacing.percentComplete)
        assertEquals(0L, completedPacing.remainingCents)
        assertEquals(0L, completedPacing.requiredMonthlyContributionCents)
    }
}
