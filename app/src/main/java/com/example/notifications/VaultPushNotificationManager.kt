package com.example.notifications

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

data class PushDeliveryStatus(
    val notificationPermissionGranted: Boolean,
    val foregroundRealtimeActive: Boolean,
    val backgroundSplitWorkerActive: Boolean,
    val blazeCloudFunctionsDeployed: Boolean,
    val summaryLabel: String
)

/**
 * Transparent push-notification readiness inspector.
 *
 * On Firebase Spark (free) plan, VaultLedger delivers:
 * - Real-time foreground & background-cached chat/payment alerts via Firestore listeners.
 * - Periodic offline/closed-app split due reminders via Android WorkManager.
 *
 * When the owner optionally upgrades to Firebase Blaze and deploys the Cloud Functions trigger
 * documented in `docs/FCM_PUSH_SETUP.md`, true closed-app FCM push notifications activate automatically.
 */
object VaultPushNotificationManager {

    fun inspectStatus(
        context: Context,
        backgroundRemindersEnabled: Boolean
    ): PushDeliveryStatus {
        val permGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        val summary = when {
            !permGranted -> "Notification permission is off · Allow notifications to receive alerts"
            backgroundRemindersEnabled -> "Active: Real-time chat & payment alerts + due-bill reminders"
            else -> "Real-time alerts active · Background bill reminders paused"
        }
        return PushDeliveryStatus(
            notificationPermissionGranted = permGranted,
            foregroundRealtimeActive = permGranted,
            backgroundSplitWorkerActive = permGranted && backgroundRemindersEnabled,
            blazeCloudFunctionsDeployed = false,
            summaryLabel = summary
        )
    }
}
