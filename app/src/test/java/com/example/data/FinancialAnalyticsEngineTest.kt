package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class FinancialAnalyticsEngineTest {

    private fun millisFor(year: Int, month1Based: Int, day: Int): Long =
        Calendar.getInstance().apply {
            set(year, month1Based - 1, day, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun `computeMonthlyAnalytics avoids premature integer truncation in month projection`() {
        val catDining = SpendingCategory(
            id = "cat_dining",
            name = "Dining",
            monthlyBudgetCents = 50_000L
        )
        // $10.00 (1000 cents) spent across 3 elapsed days of a 30-day month (April 2026):
        // Old integer-truncated formula: (1000 / 3) * 30 = 333 * 30 = 9990 (lost 10 cents!).
        // Exact BigDecimal projection: (1000 * 30) / 3 = 10000 cents ($100.00).
        val expenses = listOf(
            ExpenseItem(
                id = "e1",
                categoryId = "cat_dining",
                monthKey = "2026-04",
                occurredAtMs = millisFor(2026, 4, 2),
                merchant = "Cafe",
                amountCents = 1000L
            )
        )

        val summary = FinancialAnalyticsEngine.computeMonthlyAnalytics(
            monthKey = "2026-04",
            expenses = expenses,
            categories = listOf(catDining),
            currentMonthKey = "2026-04",
            currentDayOfMonth = 3
        )

        assertEquals(1000L, summary.totalSpentCents)
        assertEquals(333L, summary.dailyAverageCents)
        assertEquals(10_000L, summary.projectedMonthCents)
        assertEquals(30, summary.dailySeries.size)
        assertEquals(1000L, summary.dailySeries[1].amountCents)
        assertNull(summary.momDeltaPct)
    }

    @Test
    fun `computeMonthlyAnalytics reconciles deleted category expenses under Uncategorized bucket`() {
        val catDining = SpendingCategory(id = "cat_dining", name = "Dining", monthlyBudgetCents = 30_000L)
        val expenses = listOf(
            ExpenseItem(
                id = "e1",
                categoryId = "cat_dining",
                monthKey = "2026-05",
                occurredAtMs = millisFor(2026, 5, 4),
                merchant = "Ramen",
                amountCents = 2500L
            ),
            ExpenseItem(
                id = "e2",
                categoryId = "cat_deleted_custom",
                monthKey = "2026-05",
                occurredAtMs = millisFor(2026, 5, 5),
                merchant = "Old Gym",
                amountCents = 7500L
            ),
            // Locked/undecryptable expense must be excluded from spend totals
            ExpenseItem(
                id = "e3_locked",
                categoryId = "cat_dining",
                monthKey = "2026-05",
                occurredAtMs = millisFor(2026, 5, 6),
                merchant = "Locked",
                amountCents = 9999L,
                decryptionError = true
            ),
            // Previous month expense for MoM delta check
            ExpenseItem(
                id = "e_prev",
                categoryId = "cat_dining",
                monthKey = "2026-04",
                occurredAtMs = millisFor(2026, 4, 15),
                merchant = "Previous",
                amountCents = 8000L
            )
        )

        val summary = FinancialAnalyticsEngine.computeMonthlyAnalytics(
            monthKey = "2026-05",
            expenses = expenses,
            categories = listOf(catDining),
            currentMonthKey = "2026-06",
            currentDayOfMonth = 1
        )

        assertEquals(10_000L, summary.totalSpentCents)
        assertEquals(2, summary.transactionCount)
        assertEquals(8000L, summary.previousMonthSpentCents)
        assertNotNull(summary.momDeltaPct)
        assertEquals(25.0, summary.momDeltaPct!!, 0.001)

        // Category breakdown sum must reconcile exactly with totalSpentCents
        assertEquals(summary.totalSpentCents, summary.categoryBreakdown.sumOf { it.spentCents })
        val uncat = summary.categoryBreakdown.firstOrNull { it.category.id == DefaultCategories.UNCATEGORIZED_ID }
        assertNotNull("Deleted category expenses must appear in Uncategorized", uncat)
        assertEquals("Uncategorized", uncat!!.category.name)
        assertEquals(7500L, uncat.spentCents)
        assertEquals(1, uncat.transactionCount)
        assertEquals(0.75f, uncat.shareFraction, 0.001f)
    }

    @Test
    fun `computeBudgetAlerts emits sorted EXCEEDED and WARNING alerts using exact BigDecimal thresholds`() {
        val catFood = SpendingCategory(id = "cat_food", name = "Dining", monthlyBudgetCents = 10_000L)
        val catCoffee = SpendingCategory(id = "cat_coffee", name = "Coffee", monthlyBudgetCents = 2_000L)
        val expenses = listOf(
            ExpenseItem(id = "e1", categoryId = "cat_food", monthKey = "2026-05", amountCents = 8_000L),
            ExpenseItem(id = "e2", categoryId = "cat_coffee", monthKey = "2026-05", amountCents = 2_500L)
        )

        // Global: 10500 / 12000 = 87.5% -> rounds HALF_UP to 88% (WARNING >= 80%)
        // Dining: 8000 / 10000 = 80% (WARNING)
        // Coffee: 2500 / 2000 = 125% (EXCEEDED)
        val alerts = FinancialAnalyticsEngine.computeBudgetAlerts(
            currentMonthKey = "2026-05",
            expenses = expenses,
            categories = listOf(catFood, catCoffee),
            globalBudgetCents = 12_000L,
            thresholdPct = 80,
            currencyCode = "USD"
        )

        assertEquals(3, alerts.size)
        // EXCEEDED must sort first
        assertEquals(BudgetAlertSeverity.EXCEEDED, alerts[0].severity)
        assertEquals("cat_coffee", alerts[0].categoryId)
        assertEquals(125, alerts[0].percentUsed)

        val globalAlert = alerts.first { it.categoryId == null }
        assertEquals(BudgetAlertSeverity.WARNING, globalAlert.severity)
        assertEquals(88, globalAlert.percentUsed)

        val foodAlert = alerts.first { it.categoryId == "cat_food" }
        assertEquals(BudgetAlertSeverity.WARNING, foodAlert.severity)
        assertEquals(80, foodAlert.percentUsed)
    }

    @Test
    fun `computeBudgetAlerts formats zero-decimal JPY messages cleanly`() {
        val expenses = listOf(
            ExpenseItem(id = "e1", categoryId = "cat_food", monthKey = "2026-05", amountCents = 15_000L)
        )
        val alerts = FinancialAnalyticsEngine.computeBudgetAlerts(
            currentMonthKey = "2026-05",
            expenses = expenses,
            categories = emptyList(),
            globalBudgetCents = 10_000L,
            thresholdPct = 80,
            currencyCode = "JPY"
        )

        assertEquals(1, alerts.size)
        assertEquals(BudgetAlertSeverity.EXCEEDED, alerts[0].severity)
        assertTrue(alerts[0].message.contains("15,000"))
        assertTrue(alerts[0].message.contains("10,000"))
        assertTrue(!alerts[0].message.contains(".00"))
    }
}
