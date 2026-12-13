package com.example.notifications

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.example.security.LocalPreferencesStore
import java.util.concurrent.TimeUnit

interface BackgroundReminderScheduler {
    fun schedulePeriodicReminders(intervalHours: Int)
    fun cancelPeriodicReminders()
    fun triggerImmediateCheck()
}

object NoOpBackgroundReminderScheduler : BackgroundReminderScheduler {
    override fun schedulePeriodicReminders(intervalHours: Int) = Unit
    override fun cancelPeriodicReminders() = Unit
    override fun triggerImmediateCheck() = Unit
}

/**
 * Schedules and cancels VaultLedger's lightweight WorkManager periodic check for unpaid
 * group split expenses. Uses [NetworkType.CONNECTED] so Android only wakes the worker when
 * internet is available and preserves device battery life.
 */
class WorkManagerSplitReminderScheduler(
    private val context: Context
) : BackgroundReminderScheduler {

    override fun schedulePeriodicReminders(intervalHours: Int) {
        val safeHours = LocalPreferencesStore.normalizeReminderIntervalHours(intervalHours)
        val flexMinutes = (safeHours * 60L / 4L).coerceIn(15L, 120L)

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<SplitReminderWorker>(
            safeHours.toLong(),
            TimeUnit.HOURS,
            flexMinutes,
            TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.MINUTES)
            .addTag(TAG_PERIODIC_REMINDERS)
            .build()

        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        }
    }

    override fun cancelPeriodicReminders() {
        runCatching {
            WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(UNIQUE_PERIODIC_WORK_NAME)
        }
    }

    override fun triggerImmediateCheck() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val input = Data.Builder()
            .putBoolean(SplitReminderWorker.KEY_FORCE_IMMEDIATE, true)
            .build()

        val request = OneTimeWorkRequestBuilder<SplitReminderWorker>()
            .setConstraints(constraints)
            .setInputData(input)
            .addTag(TAG_IMMEDIATE_REMINDER_CHECK)
            .build()

        runCatching {
            WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                UNIQUE_IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }
    }

    companion object {
        const val UNIQUE_PERIODIC_WORK_NAME = "vaultledger_split_due_reminders"
        const val UNIQUE_IMMEDIATE_WORK_NAME = "vaultledger_split_due_reminders_now"
        const val TAG_PERIODIC_REMINDERS = "vaultledger_periodic_split_reminders"
        const val TAG_IMMEDIATE_REMINDER_CHECK = "vaultledger_immediate_split_reminders"
    }
}
