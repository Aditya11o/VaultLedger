package com.example.notifications

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.example.BuildConfig
import com.example.firebase.FirestoreProvider
import com.example.firebase.SyncErrorClassifier
import com.example.firebase.SyncFailureKind
import com.example.firebase.configureAppCheck
import com.example.firebase.ensureAuthAndAppCheckReady
import com.example.security.LocalPreferencesStore
import com.example.splits.SharedExpenseSplit
import com.example.splits.toSharedExpenseSplit
import com.example.version.AppVersionEvaluator
import com.example.version.FirestoreAppConfigRepository
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/**
 * Pure, deterministic evaluator deciding:
 * 1. Which unpaid split expenses should fire a background debtor reminder (and which PAID or
 *    PAYMENT_CLAIMED shares should cancel active debtor notifications).
 * 2. Which friend "I've Paid" claims should fire a confirmation nudge for the payer (and which
 *    resolved claims should be cancelled).
 */
object SplitReminderEvaluator {
    data class DueReminderItem(
        val splitId: String,
        val title: String,
        val message: String
    )

    data class EvaluationResult(
        val remindersToPost: List<DueReminderItem>,
        val splitIdsToCancel: List<String>,
        val updatedNotifiedTimestamps: Map<String, Long>
    )

    fun claimNotificationKey(splitId: String, debtorUid: String): String =
        "claim_${splitId}_${debtorUid}"

    fun evaluate(
        uid: String,
        splits: List<SharedExpenseSplit>,
        nowMs: Long,
        lastNotifiedBySplitId: Map<String, Long>,
        cooldownMs: Long,
        forceNotifyUnpaid: Boolean = false
    ): EvaluationResult {
        val toPost = mutableListOf<DueReminderItem>()
        val toCancel = mutableListOf<String>()
        val updatedTimestamps = LinkedHashMap(lastNotifiedBySplitId)
        val safeCooldownMs = cooldownMs.coerceAtLeast(TimeUnit.MINUTES.toMillis(15))

        splits.forEach { split ->
            if (split.payerUid == uid) {
                // Payer view: notify when any friend taps "I've Paid" and awaits confirmation
                split.nonPayerShares.forEach { share ->
                    val claimKey = claimNotificationKey(split.id, share.uid)
                    if (share.isClaimedPaid) {
                        val lastNotified = lastNotifiedBySplitId[claimKey] ?: 0L
                        val neverNotified = lastNotified <= 0L
                        val freshClaim = share.claimedPaidAtMs > lastNotified
                        val cooldownElapsed = (nowMs - lastNotified) >= safeCooldownMs
                        if (forceNotifyUnpaid || neverNotified || freshClaim || cooldownElapsed) {
                            toPost.add(
                                DueReminderItem(
                                    splitId = claimKey,
                                    title = "Confirm Payment: ${split.title}",
                                    message = split.formatPayerConfirmationMessage(share.uid)
                                )
                            )
                            updatedTimestamps[claimKey] = maxOf(nowMs, share.claimedPaidAtMs)
                        }
                    } else if (lastNotifiedBySplitId.containsKey(claimKey)) {
                        toCancel.add(claimKey)
                        updatedTimestamps.remove(claimKey)
                    }
                }
                return@forEach
            }

            val myShare = split.shareFor(uid) ?: return@forEach

            if (myShare.isPaid || myShare.isClaimedPaid) {
                // Stop nagging debtor once confirmed Paid OR while awaiting payer confirmation
                toCancel.add(split.id)
                updatedTimestamps.remove(split.id)
                return@forEach
            }

            val lastNotified = lastNotifiedBySplitId[split.id] ?: 0L
            val neverNotified = lastNotified <= 0L
            val payerSentFreshPing = myShare.lastRemindedAtMs > lastNotified
            val cooldownElapsed = (nowMs - lastNotified) >= safeCooldownMs

            if (forceNotifyUnpaid || neverNotified || payerSentFreshPing || cooldownElapsed) {
                toPost.add(
                    DueReminderItem(
                        splitId = split.id,
                        title = "Payment Reminder: ${split.title}",
                        message = split.formatDebtorReminderMessage(uid)
                    )
                )
                updatedTimestamps[split.id] = maxOf(nowMs, myShare.lastRemindedAtMs)
            }
        }

        return EvaluationResult(
            remindersToPost = toPost,
            splitIdsToCancel = toCancel,
            updatedNotifiedTimestamps = updatedTimestamps
        )
    }
}

/**
 * Lightweight, battery-friendly WorkManager worker that periodically checks `/shared_expenses`
 * in Cloud Firestore (Spark Free compatible, zero composite indexes, zero Cloud Functions)
 * so friends with unpaid split bills receive payment reminders — and payers receive "I've Paid"
 * confirmation nudges — even when the app is closed.
 */
class SplitReminderWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val prefsStore = LocalPreferencesStore(applicationContext)
        val forceImmediate = inputData.getBoolean(KEY_FORCE_IMMEDIATE, false)

        if (!forceImmediate && !prefsStore.isBackgroundRemindersEnabled()) {
            return Result.success()
        }

        val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
        if (currentUser == null || !currentUser.isEmailVerified) {
            return Result.success()
        }

        val notifier = BudgetAlertNotifier(applicationContext)
        if (!notifier.hasNotificationPermission()) {
            return Result.success()
        }

        val uid = currentUser.uid

        return try {
            runCatching { configureAppCheck(applicationContext, null) }

            val readiness = ensureAuthAndAppCheckReady(
                expectedUid = uid,
                forceRefreshIdToken = false,
                forceRefreshAppCheck = false
            )
            if (!readiness.isAuthReady) {
                return Result.success()
            }

            val db = FirestoreProvider.getInstance(applicationContext)
            // Respect remote MAINTENANCE / FORCE_UPDATE gates without cancelling periodic work.
            // Missing or unreadable config fails open to normal reminder execution.
            val remoteConfig = runCatching {
                FirestoreAppConfigRepository(db).fetchAndroidConfigOnce().getOrNull()
            }.getOrNull()
            val remoteStatus = AppVersionEvaluator.evaluate(BuildConfig.VERSION_CODE, remoteConfig)
            if (remoteStatus.blocksBackgroundActivity) {
                Log.i(TAG, "Skipping split reminder check: app status=$remoteStatus")
                return Result.success()
            }

            val snaps = db.collection("shared_expenses")
                .whereArrayContains("participantUids", uid)
                .get()
                .await()

            val splits = snaps.documents.map { it.toSharedExpenseSplit() }
            val intervalHours = prefsStore.getBackgroundReminderIntervalHours()
            val cooldownMs = TimeUnit.HOURS.toMillis(intervalHours.toLong())
            val previousTimestamps = prefsStore.getSplitReminderNotifiedTimestamps()
            val nowMs = System.currentTimeMillis()

            val evaluation = SplitReminderEvaluator.evaluate(
                uid = uid,
                splits = splits,
                nowMs = nowMs,
                lastNotifiedBySplitId = previousTimestamps,
                cooldownMs = cooldownMs,
                forceNotifyUnpaid = forceImmediate
            )

            evaluation.splitIdsToCancel.forEach { splitId ->
                notifier.cancelSplitDueReminder(splitId)
            }
            evaluation.remindersToPost.forEach { due ->
                notifier.postSplitDueReminder(
                    splitId = due.splitId,
                    title = due.title,
                    message = due.message
                )
            }
            prefsStore.saveSplitReminderNotifiedTimestamps(evaluation.updatedNotifiedTimestamps)

            Log.i(
                TAG,
                "Background split reminder check finished: scanned=${splits.size}, posted=${evaluation.remindersToPost.size}, cleared=${evaluation.splitIdsToCancel.size}"
            )
            Result.success()
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val failureKind = SyncErrorClassifier.classify(t)
            Log.w(TAG, "Background split reminder check failed: kind=$failureKind attempt=$runAttemptCount")
            if (failureKind == SyncFailureKind.TRANSIENT && runAttemptCount < MAX_RETRY_ATTEMPTS) {
                Result.retry()
            } else {
                Result.success()
            }
        }
    }

    companion object {
        private const val TAG = "VaultSplitReminderWork"
        private const val MAX_RETRY_ATTEMPTS = 3
        const val KEY_FORCE_IMMEDIATE = "force_immediate_reminder_check"
    }
}
