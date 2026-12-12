package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.BudgetAlert
import com.example.data.BudgetAlertSeverity

class BudgetAlertNotifier(private val context: Context) {

    companion object {
        private const val BUDGET_CHANNEL_ID = "vaultledger_budget_alerts"
        private const val SETTLEMENT_CHANNEL_ID = "vaultledger_settlement_reminders"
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
                "Settlement Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Automatic reminders to reconcile shared lending balances with friends."
            }
            manager.createNotificationChannel(budgetChannel)
            manager.createNotificationChannel(settlementChannel)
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
        val notification = NotificationCompat.Builder(context, SETTLEMENT_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_vaultledger)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(("settle_$ledgerId").hashCode(), notification)
        }
    }
}
