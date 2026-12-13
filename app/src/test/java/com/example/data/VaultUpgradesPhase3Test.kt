package com.example.data

import com.example.splits.FriendNetBalanceAggregator
import com.example.splits.SharedExpenseSplit
import com.example.splits.SplitParticipantShare
import com.example.splits.SplitShareStatus
import com.example.splits.SplitType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale

class VaultUpgradesPhase3Test {

    // -------------------------------------------------------------------------
    // #3: Unified Net Balance per Friend Aggregator
    // -------------------------------------------------------------------------

    @Test
    fun aggregateNetBalance_combinesMultipleBillsAndNetsBidirectionalDebts() {
        val viewerUid = "u_me"
        val rahulUid = "u_rahul"
        val priyaUid = "u_priya"

        val teaSplit = SharedExpenseSplit(
            id = "split_tea",
            payerUid = viewerUid,
            payerName = "Me",
            title = "Evening Tea",
            currencyCode = "INR",
            totalAmountCents = 10_000L,
            participantUids = listOf(viewerUid, rahulUid),
            shares = mapOf(
                viewerUid to SplitParticipantShare(viewerUid, "Me", 5_000L, SplitShareStatus.PAID),
                rahulUid to SplitParticipantShare(rahulUid, "Rahul", 5_000L, SplitShareStatus.UNPAID)
            )
        )
        val lunchSplit = SharedExpenseSplit(
            id = "split_lunch",
            payerUid = viewerUid,
            payerName = "Me",
            title = "Lunch",
            currencyCode = "INR",
            totalAmountCents = 25_000L,
            participantUids = listOf(viewerUid, rahulUid),
            shares = mapOf(
                viewerUid to SplitParticipantShare(viewerUid, "Me", 10_000L, SplitShareStatus.PAID),
                rahulUid to SplitParticipantShare(rahulUid, "Rahul", 15_000L, SplitShareStatus.PAYMENT_CLAIMED)
            )
        )
        val autoSplit = SharedExpenseSplit(
            id = "split_auto",
            payerUid = rahulUid,
            payerName = "Rahul",
            title = "Auto Fare",
            currencyCode = "INR",
            totalAmountCents = 3_000L,
            payerUpiId = "rahul@okicici",
            participantUids = listOf(rahulUid, viewerUid),
            shares = mapOf(
                rahulUid to SplitParticipantShare(rahulUid, "Rahul", 1_500L, SplitShareStatus.PAID),
                viewerUid to SplitParticipantShare(viewerUid, "Me", 1_500L, SplitShareStatus.UNPAID)
            )
        )
        val priyaCoffee = SharedExpenseSplit(
            id = "split_coffee",
            payerUid = priyaUid,
            payerName = "Priya",
            title = "Coffee",
            currencyCode = "INR",
            totalAmountCents = 12_000L,
            payerUpiId = "priya@ybl",
            participantUids = listOf(priyaUid, viewerUid),
            shares = mapOf(
                priyaUid to SplitParticipantShare(priyaUid, "Priya", 6_000L, SplitShareStatus.PAID),
                viewerUid to SplitParticipantShare(viewerUid, "Me", 6_000L, SplitShareStatus.UNPAID)
            )
        )
        val settledOldSplit = SharedExpenseSplit(
            id = "split_old",
            payerUid = viewerUid,
            payerName = "Me",
            title = "Old Dinner",
            currencyCode = "INR",
            totalAmountCents = 40_000L,
            status = "settled",
            participantUids = listOf(viewerUid, rahulUid),
            shares = mapOf(
                viewerUid to SplitParticipantShare(viewerUid, "Me", 20_000L, SplitShareStatus.PAID),
                rahulUid to SplitParticipantShare(rahulUid, "Rahul", 20_000L, SplitShareStatus.PAID)
            )
        )

        val summaries = FriendNetBalanceAggregator.aggregate(
            viewerUid = viewerUid,
            splits = listOf(teaSplit, lunchSplit, autoSplit, priyaCoffee, settledOldSplit)
        )

        assertEquals(2, summaries.size)
        // Sorted by absolute net balance descending: Rahul (+18,500) before Priya (-6,000)
        val rahul = summaries[0]
        assertEquals(rahulUid, rahul.friendUid)
        assertEquals(20_000L, rahul.friendOwesMeCents)
        assertEquals(1_500L, rahul.iOweFriendCents)
        assertEquals(18_500L, rahul.netBalanceCents)
        assertTrue(rahul.friendOwesMeNet)
        assertEquals(3, rahul.totalOpenBillCount)
        assertEquals(listOf("split_tea", "split_lunch"), rahul.settleableByMeSplitIds)
        assertEquals(listOf("split_auto"), rahul.claimableByMeSplitIds)
        assertEquals(1, rahul.pendingConfirmationCount)
        assertEquals("rahul@okicici", rahul.preferredFriendUpiId)

        val priya = summaries[1]
        assertEquals(priyaUid, priya.friendUid)
        assertEquals(-6_000L, priya.netBalanceCents)
        assertTrue(priya.iOweFriendNet)
        assertEquals(1, priya.totalOpenBillCount)
        assertEquals("priya@ybl", priya.preferredFriendUpiId)
    }

    // -------------------------------------------------------------------------
    // #4: Expense Search Filter & Recurring Schedule Math
    // -------------------------------------------------------------------------

    @Test
    fun expenseSearchFilter_matchesMerchantNoteCategoryPaymentDateAndMultiToken() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.MARCH, 15, 10, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val expense = ExpenseItem(
            id = "exp_1",
            categoryId = "cat_dining",
            monthKey = "2026-03",
            occurredAtMs = cal.timeInMillis,
            merchant = "Chai Point",
            amountCents = 18_500L,
            note = "Evening snacks with Rahul",
            paymentMethod = "UPI"
        )

        assertTrue(ExpenseSearchFilter.matches(expense, "Dining & Coffee", "INR", ""))
        assertTrue(ExpenseSearchFilter.matches(expense, "Dining & Coffee", "INR", "chai"))
        assertTrue(ExpenseSearchFilter.matches(expense, "Dining & Coffee", "INR", "rahul upi"))
        assertTrue(ExpenseSearchFilter.matches(expense, "Dining & Coffee", "INR", "dining 185"))
        assertTrue(ExpenseSearchFilter.matches(expense, "Dining & Coffee", "INR", "Mar 15"))
        assertTrue(ExpenseSearchFilter.matches(expense, "Dining & Coffee", "INR", "2026-03"))
        assertFalse(ExpenseSearchFilter.matches(expense, "Dining & Coffee", "INR", "groceries"))
        assertFalse(ExpenseSearchFilter.matches(expense, "Dining & Coffee", "INR", "chai priya"))
    }

    @Test
    fun recurringScheduleMath_advancesAllCadencesPastNow() {
        val base = Calendar.getInstance().apply {
            set(2026, Calendar.JANUARY, 5, 9, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMs = base.timeInMillis + 1_000L

        val nextDaily = RecurringScheduleMath.advanceNextDue(base.timeInMillis, RecurringCadence.DAILY, nowMs)
        val nextWeekly = RecurringScheduleMath.advanceNextDue(base.timeInMillis, RecurringCadence.WEEKLY, nowMs)
        val nextMonthly = RecurringScheduleMath.advanceNextDue(base.timeInMillis, RecurringCadence.MONTHLY, nowMs)
        val nextYearly = RecurringScheduleMath.advanceNextDue(base.timeInMillis, RecurringCadence.YEARLY, nowMs)

        val cal = Calendar.getInstance()
        cal.timeInMillis = nextDaily
        assertEquals(6, cal.get(Calendar.DAY_OF_MONTH))

        cal.timeInMillis = nextWeekly
        assertEquals(12, cal.get(Calendar.DAY_OF_MONTH))

        cal.timeInMillis = nextMonthly
        assertEquals(Calendar.FEBRUARY, cal.get(Calendar.MONTH))
        assertEquals(5, cal.get(Calendar.DAY_OF_MONTH))

        cal.timeInMillis = nextYearly
        assertEquals(2027, cal.get(Calendar.YEAR))

        val dueBill = RecurringBill(
            id = "rec_1",
            title = "Rent",
            amountCents = 1_200_000L,
            nextDueAtMs = base.timeInMillis,
            active = true
        )
        assertTrue(RecurringScheduleMath.isDueNow(dueBill, nowMs))
        assertFalse(RecurringScheduleMath.isDueNow(dueBill.copy(active = false), nowMs))
        assertFalse(RecurringScheduleMath.isDueNow(dueBill.copy(nextDueAtMs = nextMonthly), nowMs))
    }

    // -------------------------------------------------------------------------
    // #5: Local Currency Auto-Detect & RFC-4180 CSV Statement Export
    // -------------------------------------------------------------------------

    @Test
    fun detectLocalCurrencyCode_mapsIndiaToInrAndSupportedRegions() {
        assertEquals("INR", LedgerFormatting.detectLocalCurrencyCode(Locale("en", "IN")))
        assertEquals("INR", LedgerFormatting.detectLocalCurrencyCode(Locale("hi", "IN")))
        assertEquals("USD", LedgerFormatting.detectLocalCurrencyCode(Locale.US))
        assertEquals("GBP", LedgerFormatting.detectLocalCurrencyCode(Locale.UK))
        assertEquals("JPY", LedgerFormatting.detectLocalCurrencyCode(Locale.JAPAN))
        assertEquals("EUR", LedgerFormatting.detectLocalCurrencyCode(Locale.GERMANY))
        assertEquals("CAD", LedgerFormatting.detectLocalCurrencyCode(Locale.CANADA))
        // Unsupported region gracefully defaults to USD
        assertEquals("USD", LedgerFormatting.detectLocalCurrencyCode(Locale("pt", "BR")))

        assertEquals(2_500_000L, LedgerFormatting.defaultMonthlyBudgetForCurrency("INR"))
        assertEquals(250_000L, LedgerFormatting.defaultMonthlyBudgetForCurrency("USD"))

        val formattedInr = LedgerFormatting.formatCents(18_500L, "INR")
        assertTrue("Expected ₹ symbol or INR in $formattedInr", formattedInr.contains("₹") || formattedInr.contains("INR"))
        assertTrue("Expected 185.00 in $formattedInr", formattedInr.contains("185.00"))
    }

    @Test
    fun statementExportManager_buildsValidRfc4180CsvWithEscaping() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.APRIL, 10, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val categories = listOf(
            SpendingCategory(id = "cat_dining", name = "Dining, Tea & Snacks")
        )
        val expenses = listOf(
            ExpenseItem(
                id = "e1",
                categoryId = "cat_dining",
                monthKey = "2026-04",
                occurredAtMs = cal.timeInMillis,
                merchant = "Chai \"Special\", Cafe",
                amountCents = 18_550L,
                note = "Tea, samosa",
                paymentMethod = "UPI"
            )
        )
        val summary = MonthlyAnalyticsSummary(
            monthKey = "2026-04",
            totalSpentCents = 18_550L,
            previousMonthSpentCents = 10_000L,
            momDeltaPct = 85.5,
            transactionCount = 1,
            dailyAverageCents = 1_855L,
            projectedMonthCents = 55_650L,
            categoryBreakdown = emptyList(),
            dailySeries = emptyList()
        )

        val csv = StatementExportManager.buildCsvContent(
            monthKey = "2026-04",
            currencyCode = "INR",
            summary = summary,
            expenses = expenses,
            categories = categories
        )

        assertTrue(csv.startsWith("Date,Merchant,Category,Payment Method,Amount,Currency,Note"))
        assertTrue(csv.contains("\"Chai \"\"Special\"\", Cafe\""))
        assertTrue(csv.contains("\"Dining, Tea & Snacks\""))
        assertTrue(csv.contains("\"Tea, samosa\""))
        assertTrue(csv.contains("185.50,INR"))
        assertTrue(csv.contains("TOTAL (2026-04),1 transactions,,,185.50,INR"))
    }
}
