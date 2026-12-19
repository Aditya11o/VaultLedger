package com.example.chat

import com.example.data.ExpenseItem
import com.example.data.LedgerFormatting
import com.example.widget.WidgetSnapshotStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyNumberAndWidgetSnapshotTest {

    @Test
    fun computeSafetyNumber_isSymmetricSixtyDigitsAndChangesOnKeyRotation() {
        val codeAB = ChatCryptoManager.computeSafetyNumber(
            uidA = "uid_alice",
            publicKeyB64A = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEAliceKey",
            uidB = "uid_bob",
            publicKeyB64B = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEBobKey"
        )
        val codeBA = ChatCryptoManager.computeSafetyNumber(
            uidA = "uid_bob",
            publicKeyB64A = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEBobKey",
            uidB = "uid_alice",
            publicKeyB64B = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEAliceKey"
        )

        assertEquals(codeAB, codeBA)
        assertEquals(60, codeAB.count { it.isDigit() })

        val rotated = ChatCryptoManager.computeSafetyNumber(
            uidA = "uid_alice",
            publicKeyB64A = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEAliceRotated",
            uidB = "uid_bob",
            publicKeyB64B = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEBobKey"
        )
        assertNotEquals(codeAB, rotated)
    }

    @Test
    fun widgetSnapshotStore_computesAccurateTodayMonthAndRemainingTotals() {
        val now = System.currentTimeMillis()
        val monthKey = LedgerFormatting.monthKeyFromMillis(now)
        val expenses = listOf(
            ExpenseItem(
                id = "e1",
                categoryId = "cat_food",
                monthKey = monthKey,
                occurredAtMs = now,
                merchant = "Lunch",
                amountCents = 25_000L
            ),
            ExpenseItem(
                id = "e2",
                categoryId = "cat_travel",
                monthKey = monthKey,
                occurredAtMs = now - 2L * 86_400_000L,
                merchant = "Cab",
                amountCents = 15_000L
            ),
            ExpenseItem(
                id = "e3",
                categoryId = "cat_other",
                monthKey = monthKey,
                occurredAtMs = now,
                merchant = "Locked",
                amountCents = 99_999L,
                decryptionError = true
            )
        )

        val snapshot = WidgetSnapshotStore.computeSnapshot(
            expenses = expenses,
            monthlyBudgetCents = 100_000L,
            currencyCode = "INR",
            showAmounts = true,
            nowMs = now
        )

        assertEquals(40, snapshot.budgetPercentUsed)
        assertEquals(LedgerFormatting.formatCents(25_000L, "INR"), snapshot.todaySpendFormatted)
        assertEquals(LedgerFormatting.formatCents(40_000L, "INR"), snapshot.monthSpendFormatted)
        assertEquals(LedgerFormatting.formatCents(60_000L, "INR"), snapshot.remainingBudgetFormatted)
        assertTrue(snapshot.showAmounts)
    }
}
