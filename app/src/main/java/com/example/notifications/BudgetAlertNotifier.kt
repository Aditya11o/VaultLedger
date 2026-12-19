package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.BudgetAlert
import com.example.data.BudgetAlertSeverity

interface ChatNotificationSink {
    fun postChatNotification(
        conversationId: String,
        friendUid: String,
        title: String,
        message: String
    )
}

object NoOpChatNotificationSink : ChatNotificationSink {
    override fun postChatNotification(
        conversationId: String,
        friendUid: String,
        title: String,
        message: String
    ) = Unit
}

class BudgetAlertNotifier(private val context: Context) : ChatNotificationSink {

    companion object {
        private const val BUDGET_CHANNEL_ID = "vaultledger_budget_alerts"
        private const val SETTLEMENT_CHANNEL_ID = "vaultledger_settlement_reminders"
        private const val CHAT_CHANNEL_ID = "vaultledger_friend_chat"
        const val EXTRA_OPEN_SPLITS_TAB = "vaultledger_open_splits_tab"
        const val EXTRA_OPEN_CHAT_FRIEND_UID = "vaultledger_open_chat_friend_uid"
    }

    init {
        createChannels()
    }

    private fun createChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val budgetChannel = NotificationChannel(
                BUDGET_CHANNEL_ID,
                "Real-Time Budget Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when monthly or category spending approaches or exceeds your budget cap."
            }
            val settlementChannel = NotificationChannel(
                SETTLEMENT_CHANNEL_ID,
                "Payment & Split Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Automatic periodic and live reminders for unpaid split bills and lending balances."
            }
            val chatChannel = NotificationChannel(
                CHAT_CHANNEL_ID,
                "Friend Messages & Payment Requests",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Encrypted messages, payment requests, and settlement confirmations from friends."
            }
            manager.createNotificationChannel(budgetChannel)
            manager.createNotificationChannel(settlementChannel)
            manager.createNotificationChannel(chatChannel)
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun createOpenSplitsPendingIntent(requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_SPLITS_TAB, true)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun postBudgetAlert(alert: BudgetAlert) {
        if (!hasNotificationPermission()) return
        val priority = if (alert.severity == BudgetAlertSeverity.EXCEEDED) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }
        val notification = NotificationCompat.Builder(context, BUDGET_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vaultledger)
            .setContentTitle(alert.title)
            .setContentText(alert.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.message))
            .setPriority(priority)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(alert.id.hashCode(), notification)
        }
    }

    fun postSettlementReminder(ledgerId: String, title: String, message: String) {
        if (!hasNotificationPermission()) return
        val notificationId = ("settle_$ledgerId").hashCode()
        val notification = NotificationCompat.Builder(context, SETTLEMENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vaultledger)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(createOpenSplitsPendingIntent(notificationId))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    fun postSplitDueReminder(splitId: String, title: String, message: String) {
        if (!hasNotificationPermission()) return
        val notificationId = ("split_due_$splitId").hashCode()
        val notification = NotificationCompat.Builder(context, SETTLEMENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vaultledger)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(createOpenSplitsPendingIntent(notificationId))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    fun cancelSplitDueReminder(splitId: String) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(("split_due_$splitId").hashCode())
        }
    }

    fun postRecurringBillDueReminder(billId: String, title: String, message: String) {
        if (!hasNotificationPermission()) return
        val notificationId = ("recurring_due_$billId").hashCode()
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, SETTLEMENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vaultledger)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    fun cancelRecurringBillDueReminder(billId: String) {
        runCatching {
            NotificationManagerCompat.from(context).cancel(("recurring_due_$billId").hashCode())
        }
    }

    private fun createOpenChatPendingIntent(friendUid: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_CHAT_FRIEND_UID, friendUid)
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    override fun postChatNotification(
        conversationId: String,
        friendUid: String,
        title: String,
        message: String
    ) {
        if (!hasNotificationPermission()) return
        val notificationId = ("chat_$conversationId").hashCode()
        val notification = NotificationCompat.Builder(context, CHAT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vaultledger)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(createOpenChatPendingIntent(friendUid, notificationId))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }
}
