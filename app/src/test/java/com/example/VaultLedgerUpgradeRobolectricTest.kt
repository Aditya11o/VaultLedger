package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.chat.ChatCryptoManager
import com.example.data.ExpenseItem
import com.example.data.LedgerFormatting
import com.example.notifications.VaultPushNotificationManager
import com.example.widget.WidgetSnapshotStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VaultLedgerUpgradeRobolectricTest {

    @Test
    fun widgetSnapshotStore_computesPersistsAndTogglesPrivacyMask() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val now = System.currentTimeMillis()
        val monthKey = LedgerFormatting.monthKeyFromMillis(now)
        val expenses = listOf(
            ExpenseItem(id = "e1", categoryId = "cat_food", monthKey = monthKey, occurredAtMs = now, merchant = "Lunch", amountCents = 25_000L),
            ExpenseItem(id = "e2", categoryId = "cat_travel", monthKey = monthKey, occurredAtMs = now - 2L * 86_400_000L, merchant = "Cab", amountCents = 15_000L)
        )

        val computed = WidgetSnapshotStore.computeSnapshot(
            expenses = expenses,
            monthlyBudgetCents = 100_000L,
            currencyCode = "INR",
            showAmounts = true,
            nowMs = now
        )
        assertEquals(40, computed.budgetPercentUsed)
        assertTrue(computed.showAmounts)

        WidgetSnapshotStore.saveAndRefresh(context, computed)
        val loaded = WidgetSnapshotStore.load(context)
        assertEquals(computed.todaySpendFormatted, loaded.todaySpendFormatted)
        assertEquals(computed.monthSpendFormatted, loaded.monthSpendFormatted)
        assertEquals(computed.remainingBudgetFormatted, loaded.remainingBudgetFormatted)
        assertTrue(loaded.showAmounts)

        val afterToggle = WidgetSnapshotStore.togglePrivacy(context)
        assertFalse(afterToggle)
        assertFalse(WidgetSnapshotStore.load(context).showAmounts)
    }

    @Test
    fun safetyNumber_isSymmetricSixtyDigitsAndChangesWhenKeyChanges() {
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
        val digitsOnly = codeAB.filter { it.isDigit() }
        assertEquals(60, digitsOnly.length)

        val rotatedCode = ChatCryptoManager.computeSafetyNumber(
            uidA = "uid_alice",
            publicKeyB64A = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEAliceNewKey",
            uidB = "uid_bob",
            publicKeyB64B = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEBobKey"
        )
        assertNotEquals(codeAB, rotatedCode)
    }

    @Test
    fun pushNotificationManager_reportsHonestSparkReadiness() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val status = VaultPushNotificationManager.inspectStatus(
            context = context,
            backgroundRemindersEnabled = true
        )
        assertFalse(status.blazeCloudFunctionsDeployed)
        assertTrue(status.summaryLabel.isNotBlank())
    }
}
