package com.example.notifications

import android.content.Context
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.example.security.LocalPreferencesStore
import com.example.splits.SharedExpenseSplit
import com.example.splits.SplitParticipantShare
import com.example.splits.SplitShareStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SplitReminderWorkerTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val config = Configuration.Builder()
            .setMinimumLoggingLevel(Log.DEBUG)
            .setExecutor(SynchronousExecutor())
            .build()
        WorkManagerTestInitHelper.initializeTestWorkManager(context, config)
    }

    private fun sampleSplit(
        id: String = "split_tea_1",
        payerUid: String = "uid_payer",
        debtorUid: String = "uid_friend",
        debtorStatus: SplitShareStatus = SplitShareStatus.UNPAID,
        lastRemindedAtMs: Long = 1_000_000L
    ): SharedExpenseSplit = SharedExpenseSplit(
        id = id,
        title = "Evening Tea",
        currencyCode = "INR",
        totalAmountCents = 10_000L, // ₹100.00 across 5 people -> ₹20 each
        payerUid = payerUid,
        payerName = "Aarav",
        participantUids = listOf(payerUid, debtorUid),
        shares = mapOf(
            payerUid to SplitParticipantShare(
                uid = payerUid,
                displayName = "Aarav",
                shareCents = 2_000L,
                status = SplitShareStatus.PAID,
                paidAtMs = 1_000_000L
            ),
            debtorUid to SplitParticipantShare(
                uid = debtorUid,
                displayName = "Riya",
                shareCents = 2_000L,
                status = debtorStatus,
                paidAtMs = if (debtorStatus == SplitShareStatus.PAID) 2_000_000L else 0L,
                lastRemindedAtMs = lastRemindedAtMs
            )
        ),
        createdAtMs = 1_000_000L,
        updatedAtMs = lastRemindedAtMs
    )

    @Test
    fun `first time unpaid split triggers reminder and records timestamp`() {
        val now = TimeUnit.HOURS.toMillis(10)
        val split = sampleSplit(lastRemindedAtMs = now - TimeUnit.MINUTES.toMillis(30))

        val result = SplitReminderEvaluator.evaluate(
            uid = "uid_friend",
            splits = listOf(split),
            nowMs = now,
            lastNotifiedBySplitId = emptyMap(),
            cooldownMs = TimeUnit.HOURS.toMillis(6)
        )

        assertEquals(1, result.remindersToPost.size)
        assertEquals("split_tea_1", result.remindersToPost.first().splitId)
        assertTrue(result.remindersToPost.first().title.contains("Evening Tea"))
        assertTrue(result.splitIdsToCancel.isEmpty())
        assertEquals(now, result.updatedNotifiedTimestamps["split_tea_1"])
    }

    @Test
    fun `unpaid split within cooldown does not duplicate notification`() {
        val lastNotified = TimeUnit.HOURS.toMillis(10)
        val now = lastNotified + TimeUnit.HOURS.toMillis(2)
        val split = sampleSplit(lastRemindedAtMs = lastNotified - TimeUnit.MINUTES.toMillis(5))

        val result = SplitReminderEvaluator.evaluate(
            uid = "uid_friend",
            splits = listOf(split),
            nowMs = now,
            lastNotifiedBySplitId = mapOf("split_tea_1" to lastNotified),
            cooldownMs = TimeUnit.HOURS.toMillis(6)
        )

        assertTrue(result.remindersToPost.isEmpty())
        assertTrue(result.splitIdsToCancel.isEmpty())
        assertEquals(lastNotified, result.updatedNotifiedTimestamps["split_tea_1"])
    }

    @Test
    fun `unpaid split after cooldown elapses fires periodic reminder again`() {
        val lastNotified = TimeUnit.HOURS.toMillis(10)
        val now = lastNotified + TimeUnit.HOURS.toMillis(6)
        val split = sampleSplit(lastRemindedAtMs = lastNotified - TimeUnit.MINUTES.toMillis(5))

        val result = SplitReminderEvaluator.evaluate(
            uid = "uid_friend",
            splits = listOf(split),
            nowMs = now,
            lastNotifiedBySplitId = mapOf("split_tea_1" to lastNotified),
            cooldownMs = TimeUnit.HOURS.toMillis(6)
        )

        assertEquals(1, result.remindersToPost.size)
        assertEquals(now, result.updatedNotifiedTimestamps["split_tea_1"])
    }

    @Test
    fun `payer fresh manual reminder ping bypasses cooldown`() {
        val lastNotified = TimeUnit.HOURS.toMillis(10)
        val freshPing = lastNotified + TimeUnit.MINUTES.toMillis(20)
        val now = freshPing + TimeUnit.MINUTES.toMillis(1)
        val split = sampleSplit(lastRemindedAtMs = freshPing)

        val result = SplitReminderEvaluator.evaluate(
            uid = "uid_friend",
            splits = listOf(split),
            nowMs = now,
            lastNotifiedBySplitId = mapOf("split_tea_1" to lastNotified),
            cooldownMs = TimeUnit.HOURS.toMillis(6)
        )

        assertEquals(1, result.remindersToPost.size)
        assertEquals(now, result.updatedNotifiedTimestamps["split_tea_1"])
    }

    @Test
    fun `forceNotifyUnpaid triggers immediate reminder even within cooldown`() {
        val lastNotified = TimeUnit.HOURS.toMillis(10)
        val now = lastNotified + TimeUnit.MINUTES.toMillis(5)
        val split = sampleSplit(lastRemindedAtMs = lastNotified)

        val result = SplitReminderEvaluator.evaluate(
            uid = "uid_friend",
            splits = listOf(split),
            nowMs = now,
            lastNotifiedBySplitId = mapOf("split_tea_1" to lastNotified),
            cooldownMs = TimeUnit.HOURS.toMillis(6),
            forceNotifyUnpaid = true
        )

        assertEquals(1, result.remindersToPost.size)
        assertEquals(now, result.updatedNotifiedTimestamps["split_tea_1"])
    }

    @Test
    fun `paid share cancels notification and purges stored reminder timestamp`() {
        val lastNotified = TimeUnit.HOURS.toMillis(10)
        val now = lastNotified + TimeUnit.HOURS.toMillis(8)
        val paidSplit = sampleSplit(debtorStatus = SplitShareStatus.PAID)

        val result = SplitReminderEvaluator.evaluate(
            uid = "uid_friend",
            splits = listOf(paidSplit),
            nowMs = now,
            lastNotifiedBySplitId = mapOf("split_tea_1" to lastNotified),
            cooldownMs = TimeUnit.HOURS.toMillis(6),
            forceNotifyUnpaid = true
        )

        assertTrue(result.remindersToPost.isEmpty())
        assertEquals(listOf("split_tea_1"), result.splitIdsToCancel)
        assertFalse(result.updatedNotifiedTimestamps.containsKey("split_tea_1"))
    }

    @Test
    fun `payer never receives debtor reminders for own split`() {
        val now = TimeUnit.HOURS.toMillis(10)
        val split = sampleSplit(payerUid = "uid_payer", debtorUid = "uid_friend")

        val result = SplitReminderEvaluator.evaluate(
            uid = "uid_payer",
            splits = listOf(split),
            nowMs = now,
            lastNotifiedBySplitId = emptyMap(),
            cooldownMs = TimeUnit.HOURS.toMillis(6),
            forceNotifyUnpaid = true
        )

        assertTrue(result.remindersToPost.isEmpty())
        assertTrue(result.splitIdsToCancel.isEmpty())
    }

    @Test
    fun `interval normalization and timestamp map serialization round-trip cleanly`() {
        assertEquals(6, LocalPreferencesStore.normalizeReminderIntervalHours(6))
        assertEquals(12, LocalPreferencesStore.normalizeReminderIntervalHours(12))
        assertEquals(24, LocalPreferencesStore.normalizeReminderIntervalHours(24))
        assertEquals(6, LocalPreferencesStore.normalizeReminderIntervalHours(3))
        assertEquals(6, LocalPreferencesStore.normalizeReminderIntervalHours(-1))

        val original = mapOf(
            "split_1" to 1700000001000L,
            "split_2" to 1700000002000L,
            "invalid_zero" to 0L
        )
        val encoded = LocalPreferencesStore.serializeTimestampMap(original)
        val decoded = LocalPreferencesStore.parseTimestampMap(encoded)

        assertEquals(2, decoded.size)
        assertEquals(1700000001000L, decoded["split_1"])
        assertEquals(1700000002000L, decoded["split_2"])
        assertFalse(decoded.containsKey("invalid_zero"))
    }

    @Test
    fun `WorkManager scheduler enqueues updates cancels periodic and triggers immediate work`() {
        val scheduler = WorkManagerSplitReminderScheduler(context)
        val workManager = WorkManager.getInstance(context)

        scheduler.schedulePeriodicReminders(6)
        val periodicAfterSchedule = workManager
            .getWorkInfosForUniqueWork(WorkManagerSplitReminderScheduler.UNIQUE_PERIODIC_WORK_NAME)
            .get()
        assertEquals(1, periodicAfterSchedule.size)
        assertEquals(WorkInfo.State.ENQUEUED, periodicAfterSchedule.first().state)
        assertTrue(
            periodicAfterSchedule.first().tags.contains(
                WorkManagerSplitReminderScheduler.TAG_PERIODIC_REMINDERS
            )
        )

        // Updating interval keeps a single unique periodic work item
        scheduler.schedulePeriodicReminders(12)
        val periodicAfterUpdate = workManager
            .getWorkInfosForUniqueWork(WorkManagerSplitReminderScheduler.UNIQUE_PERIODIC_WORK_NAME)
            .get()
        assertEquals(1, periodicAfterUpdate.size)
        assertEquals(WorkInfo.State.ENQUEUED, periodicAfterUpdate.first().state)

        // Cancelling (e.g. toggle off or sign-out) transitions state to CANCELLED
        scheduler.cancelPeriodicReminders()
        val periodicAfterCancel = workManager
            .getWorkInfosForUniqueWork(WorkManagerSplitReminderScheduler.UNIQUE_PERIODIC_WORK_NAME)
            .get()
        assertEquals(1, periodicAfterCancel.size)
        assertEquals(WorkInfo.State.CANCELLED, periodicAfterCancel.first().state)

        // Manual immediate check enqueues unique one-time work
        scheduler.triggerImmediateCheck()
        val immediateWork = workManager
            .getWorkInfosForUniqueWork(WorkManagerSplitReminderScheduler.UNIQUE_IMMEDIATE_WORK_NAME)
            .get()
        assertEquals(1, immediateWork.size)
        assertTrue(
            immediateWork.first().tags.contains(
                WorkManagerSplitReminderScheduler.TAG_IMMEDIATE_REMINDER_CHECK
            )
        )
    }
}
