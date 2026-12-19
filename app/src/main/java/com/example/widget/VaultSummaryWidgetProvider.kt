package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.R

/**
 * VaultLedger Home Screen Widget displaying Today's Spend, Monthly Spend, Remaining Budget,
 * an inline privacy mask toggle, and 1-tap deep links to + Expense and Scan Receipt.
 */
class VaultSummaryWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val snapshot = WidgetSnapshotStore.load(context)
        appWidgetIds.forEach { widgetId ->
            updateSingleWidget(context, appWidgetManager, widgetId, snapshot)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_TOGGLE_PRIVACY) {
            WidgetSnapshotStore.togglePrivacy(context)
        }
    }

    companion object {
        const val ACTION_TOGGLE_PRIVACY = "com.vaultledger.app.widget.ACTION_TOGGLE_PRIVACY"
        private const val MASKED_AMOUNT = "••••"

        fun requestUpdateAll(context: Context) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context)
                val component = ComponentName(context, VaultSummaryWidgetProvider::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isEmpty()) return
                val snapshot = WidgetSnapshotStore.load(context)
                ids.forEach { id -> updateSingleWidget(context, manager, id, snapshot) }
            }
        }

        private fun updateSingleWidget(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int,
            snapshot: VaultWidgetSnapshot
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_vault_summary)
            val show = snapshot.showAmounts
            views.setTextViewText(
                R.id.widget_today_amount,
                if (show) snapshot.todaySpendFormatted else MASKED_AMOUNT
            )
            views.setTextViewText(
                R.id.widget_month_amount,
                if (show) snapshot.monthSpendFormatted else MASKED_AMOUNT
            )
            views.setTextViewText(
                R.id.widget_remaining_amount,
                if (show) snapshot.remainingBudgetFormatted else MASKED_AMOUNT
            )
            views.setTextViewText(
                R.id.widget_privacy_toggle,
                if (show) "Hide" else "Show"
            )

            // Privacy toggle broadcast
            val toggleIntent = Intent(context, VaultSummaryWidgetProvider::class.java).apply {
                action = ACTION_TOGGLE_PRIVACY
            }
            val togglePi = PendingIntent.getBroadcast(
                context,
                1001,
                toggleIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_privacy_toggle, togglePi)

            // + Expense deep-link
            val addExpensePi = PendingIntent.getActivity(
                context,
                1002,
                WidgetSnapshotStore.buildQuickActionIntent(context, WidgetSnapshotStore.ACTION_ADD_EXPENSE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_add_expense, addExpensePi)

            // Scan Receipt deep-link
            val scanPi = PendingIntent.getActivity(
                context,
                1003,
                WidgetSnapshotStore.buildQuickActionIntent(context, WidgetSnapshotStore.ACTION_SCAN_RECEIPT),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_btn_scan_receipt, scanPi)

            manager.updateAppWidget(appWidgetId, views)
        }
    }
}
