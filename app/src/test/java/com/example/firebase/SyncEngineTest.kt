package com.example.firebase

import com.example.data.ExpenseItem
import com.example.data.ExpenseWindowMerger
import com.example.data.SharedLendingLedger
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SyncEngineTest {

    @Test
    fun `resilientSyncFlow retries transient failures with bounded exponential backoff and recovers`() = runTest {
        val policy = SyncRetryPolicy(
            maxRetries = 4,
            initialDelayMs = 1_000L,
            maxDelayMs = 5_000L,
            backoffMultiplier = 2.0
        )
        var subscriptions = 0
        val events = mutableListOf<SyncStreamEvent<String>>()

        val job = launch {
            resilientSyncFlow(
                policy = policy,
                sourceFactory = {
                    subscriptions += 1
                    val currentSub = subscriptions
                    flow {
                        if (currentSub <= 2) {
                            throw FirebaseFirestoreException(
                                "Temporary outage",
                                FirebaseFirestoreException.Code.UNAVAILABLE
                            )
                        }
                        emit(
                            SyncSnapshot(
                                data = "recovered-payload",
                                isFromCache = false,
                                hasPendingWrites = false,
                                syncedAtMs = 1234L
                            )
                        )
                    }
                }
            ).collect { events.add(it) }
        }

        advanceUntilIdle()
        job.join()

        assertEquals(3, subscriptions)
        val retries = events.filterIsInstance<SyncStreamEvent.Retrying>()
        assertEquals(2, retries.size)
        assertEquals(1_000L, retries[0].nextDelayMs)
        assertEquals(2_000L, retries[1].nextDelayMs)

        val dataEvents = events.filterIsInstance<SyncStreamEvent.Data<String>>()
        assertEquals(1, dataEvents.size)
        assertEquals("recovered-payload", dataEvents.first().snapshot.data)
        assertTrue(dataEvents.first().snapshot.isServerConfirmed)
        assertTrue(events.none { it is SyncStreamEvent.Failed })
    }

    @Test
    fun `resilientSyncFlow stops immediately on permanent PERMISSION_DENIED without retrying`() = runTest {
        val policy = SyncRetryPolicy(maxRetries = 5, initialDelayMs = 500L, maxDelayMs = 8_000L)
        var subscriptions = 0

        val events = resilientSyncFlow<String>(
            policy = policy,
            sourceFactory = {
                subscriptions += 1
                flow {
                    throw FirebaseFirestoreException(
                        "Missing or insufficient permissions",
                        FirebaseFirestoreException.Code.PERMISSION_DENIED
                    )
                }
            }
        ).toList()

        assertEquals(1, subscriptions)
        assertTrue(events.none { it is SyncStreamEvent.Retrying })
        val failure = events.filterIsInstance<SyncStreamEvent.Failed>().single()
        assertEquals(SyncFailureKind.PERMANENT_PERMISSION, failure.kind)
    }

    @Test
    fun `resilientSyncFlow stops immediately on permanent FAILED_PRECONDITION config error`() = runTest {
        var subscriptions = 0
        val events = resilientSyncFlow<String>(
            policy = SyncRetryPolicy(maxRetries = 3, initialDelayMs = 500L, maxDelayMs = 4_000L),
            sourceFactory = {
                subscriptions += 1
                flow {
                    throw FirebaseFirestoreException(
                        "The query requires an index",
                        FirebaseFirestoreException.Code.FAILED_PRECONDITION
                    )
                }
            }
        ).toList()

        assertEquals(1, subscriptions)
        val failure = events.filterIsInstance<SyncStreamEvent.Failed>().single()
        assertEquals(SyncFailureKind.PERMANENT_CONFIG, failure.kind)
    }

    @Test
    fun `resilientSyncFlow bounds retries and respects coroutine cancellation during backoff`() = runTest {
        val policy = SyncRetryPolicy(maxRetries = 3, initialDelayMs = 1_000L, maxDelayMs = 2_500L)
        assertEquals(1_000L, policy.delayForAttempt(1))
        assertEquals(2_000L, policy.delayForAttempt(2))
        assertEquals(2_500L, policy.delayForAttempt(3))
        assertEquals(2_500L, policy.delayForAttempt(4))

        var subscriptions = 0
        val events = mutableListOf<SyncStreamEvent<Int>>()
        val job = launch {
            resilientSyncFlow<Int>(
                policy = policy,
                sourceFactory = {
                    subscriptions += 1
                    flow { throw IOException("No route to host") }
                }
            ).collect { events.add(it) }
        }

        // Advance past first attempt into backoff wait, then cancel
        advanceTimeBy(500L)
        job.cancel(CancellationException("Lifecycle stopped"))
        advanceUntilIdle()

        assertEquals(1, subscriptions)
        assertTrue(events.any { it is SyncStreamEvent.Retrying })
        assertTrue(events.none { it is SyncStreamEvent.Failed })
    }

    @Test
    fun `SyncStatusAggregator distinguishes online, syncing, offline cached, pending writes, and sync error`() {
        val online = SyncStatusAggregator.aggregate(
            streams = mapOf(
                "profile" to StreamSyncState.Synced(isFromCache = false, hasPendingWrites = false, syncedAtMs = 100L),
                "expenses" to StreamSyncState.Synced(isFromCache = false, hasPendingWrites = false, syncedAtMs = 200L)
            ),
            isNetworkAvailable = true
        )
        assertEquals(VaultSyncPhase.ONLINE, online.phase)
        assertEquals(200L, online.lastServerSyncAtMs)
        assertFalse(online.isFromCache)
        assertFalse(online.hasPendingWrites)

        val syncing = SyncStatusAggregator.aggregate(
            streams = mapOf(
                "profile" to StreamSyncState.Synced(isFromCache = false, hasPendingWrites = false, syncedAtMs = 100L),
                "expenses" to StreamSyncState.Syncing
            ),
            isNetworkAvailable = true
        )
        assertEquals(VaultSyncPhase.SYNCING, syncing.phase)

        val offlineCached = SyncStatusAggregator.aggregate(
            streams = mapOf(
                "profile" to StreamSyncState.Synced(isFromCache = true, hasPendingWrites = false, syncedAtMs = 100L)
            ),
            isNetworkAvailable = false
        )
        assertEquals(VaultSyncPhase.OFFLINE_CACHED, offlineCached.phase)
        assertTrue(offlineCached.isFromCache)

        val pendingWrites = SyncStatusAggregator.aggregate(
            streams = mapOf(
                "profile" to StreamSyncState.Synced(isFromCache = false, hasPendingWrites = false, syncedAtMs = 100L),
                "expenses" to StreamSyncState.Synced(isFromCache = true, hasPendingWrites = true, syncedAtMs = 150L)
            ),
            isNetworkAvailable = false
        )
        assertEquals(VaultSyncPhase.PENDING_WRITES, pendingWrites.phase)
        assertTrue(pendingWrites.hasPendingWrites)

        val syncError = SyncStatusAggregator.aggregate(
            streams = mapOf(
                "profile" to StreamSyncState.Error(
                    kind = SyncFailureKind.PERMANENT_PERMISSION,
                    message = "Permission denied"
                ),
                "expenses" to StreamSyncState.Synced(isFromCache = false, hasPendingWrites = true, syncedAtMs = 150L)
            ),
            isNetworkAvailable = true
        )
        assertEquals(VaultSyncPhase.SYNC_ERROR, syncError.phase)
        assertTrue(syncError.isPermanentError)
        assertEquals("Permission denied", syncError.errorMessage)
    }

    @Test
    fun `ExpenseWindowMerger preserves selectedLedgerId on cached snapshots and clears on server-confirmed removal`() {
        val ledgerA = SharedLendingLedger(id = "led_a", title = "Trip")
        val ledgerB = SharedLendingLedger(id = "led_b", title = "Rent")

        // Cached snapshot does not contain led_b yet -> MUST preserve led_b
        val (cachedSelected, cachedPending) = ExpenseWindowMerger.resolveSelectedLedgerId(
            currentSelectedId = "led_b",
            pendingSelectedId = "led_b",
            ledgers = listOf(ledgerA),
            isFromCache = true,
            hasPendingWrites = false
        )
        assertEquals("led_b", cachedSelected)
        assertEquals("led_b", cachedPending)

        // Server-confirmed snapshot contains led_b -> keeps led_b and clears pending flag
        val (confirmedSelected, confirmedPending) = ExpenseWindowMerger.resolveSelectedLedgerId(
            currentSelectedId = "led_b",
            pendingSelectedId = "led_b",
            ledgers = listOf(ledgerA, ledgerB),
            isFromCache = false,
            hasPendingWrites = false
        )
        assertEquals("led_b", confirmedSelected)
        assertNull(confirmedPending)

        // Server-confirmed snapshot no longer contains led_b (deleted/removed) -> clears selection
        val (clearedSelected, clearedPending) = ExpenseWindowMerger.resolveSelectedLedgerId(
            currentSelectedId = "led_b",
            pendingSelectedId = null,
            ledgers = listOf(ledgerA),
            isFromCache = false,
            hasPendingWrites = false
        )
        assertNull(clearedSelected)
        assertNull(clearedPending)
    }

    @Test
    fun `ExpenseWindowMerger deduplicates recent, month-scoped, and paginated expenses without truncation`() {
        val recent = listOf(
            ExpenseItem(id = "exp_new", monthKey = "2026-12", occurredAtMs = 5000L, merchant = "Fresh Recent", amountCents = 1500L)
        )
        val monthWindows = mapOf(
            "2026-12" to listOf(
                ExpenseItem(id = "exp_new", monthKey = "2026-12", occurredAtMs = 5000L, merchant = "Stale Copy", amountCents = 1500L),
                ExpenseItem(id = "exp_dec_old", monthKey = "2026-12", occurredAtMs = 4000L, merchant = "Dec Item", amountCents = 2500L)
            ),
            "2026-06" to listOf(
                ExpenseItem(id = "exp_jun_1", monthKey = "2026-06", occurredAtMs = 1000L, merchant = "June Historical", amountCents = 8900L)
            )
        )
        val paginated = listOf(
            ExpenseItem(id = "exp_dec_deleted", monthKey = "2026-12", occurredAtMs = 4500L, merchant = "Deleted Dec", amountCents = 999L),
            ExpenseItem(id = "exp_oct_page", monthKey = "2026-10", occurredAtMs = 2000L, merchant = "Oct Paginated", amountCents = 3300L)
        )

        val merged = ExpenseWindowMerger.merge(recent, monthWindows, paginated)

        // exp_dec_deleted was excluded because 2026-12 is authoritatively observed in monthWindows
        assertEquals(listOf("exp_new", "exp_dec_old", "exp_oct_page", "exp_jun_1"), merged.map { it.id })
        // Recent head window takes freshest copy for overlapping ID
        assertEquals("Fresh Recent", merged.first().merchant)
    }

    @Test
    fun `resilientSyncFlow performs at most one bounded token-refresh recovery on PERMISSION_DENIED and recovers cleanly`() = runTest {
        var subscriptions = 0
        var recoveryCalls = 0

        val events = resilientSyncFlow(
            policy = SyncRetryPolicy(maxRetries = 3, initialDelayMs = 100L, maxDelayMs = 500L),
            operationLabel = "READ users/{uid}",
            onPermissionRecovery = {
                recoveryCalls += 1
                true
            },
            sourceFactory = {
                subscriptions += 1
                val sub = subscriptions
                flow {
                    if (sub == 1) {
                        throw FirebaseFirestoreException(
                            "Expired ID token",
                            FirebaseFirestoreException.Code.PERMISSION_DENIED
                        )
                    }
                    emit(SyncSnapshot(data = "synced-after-refresh", isFromCache = false, hasPendingWrites = false))
                }
            }
        ).toList()

        assertEquals(1, recoveryCalls)
        assertEquals(2, subscriptions)
        val data = events.filterIsInstance<SyncStreamEvent.Data<String>>().single()
        assertEquals("synced-after-refresh", data.snapshot.data)
        assertTrue(events.none { it is SyncStreamEvent.Failed })
    }

    @Test
    fun `resilientSyncFlow never loops infinitely when PERMISSION_DENIED persists after single token refresh`() = runTest {
        var subscriptions = 0
        var recoveryCalls = 0

        val events = resilientSyncFlow<String>(
            policy = SyncRetryPolicy(maxRetries = 5, initialDelayMs = 100L, maxDelayMs = 1_000L),
            operationLabel = "LIST shared_ledgers/{ledgerId}/entries",
            onPermissionRecovery = {
                recoveryCalls += 1
                true
            },
            sourceFactory = {
                subscriptions += 1
                flow {
                    throw FirebaseFirestoreException(
                        "Missing or insufficient permissions",
                        FirebaseFirestoreException.Code.PERMISSION_DENIED
                    )
                }
            }
        ).toList()

        assertEquals(1, recoveryCalls)
        assertEquals(2, subscriptions)
        val failure = events.filterIsInstance<SyncStreamEvent.Failed>().single()
        assertEquals(SyncFailureKind.PERMANENT_PERMISSION, failure.kind)
        assertEquals("LIST shared_ledgers/{ledgerId}/entries", failure.failedOperation)
        assertEquals("PERMISSION_DENIED", failure.diagnosticCode)
    }

    @Test
    fun `FirestoreErrorHandler distinguishes Auth, App Check, and Rules errors and sanitizes sensitive paths`() {
        val permDenied = FirebaseFirestoreException(
            "Missing or insufficient permissions",
            FirebaseFirestoreException.Code.PERMISSION_DENIED
        )

        // 1. Signed-out / UID mismatch diagnostic
        val authReport = FirestoreErrorHandler.diagnose(
            throwable = permDenied,
            operation = FirestoreOperation.READ,
            path = "users/secret_uid_999",
            expectedUid = "secret_uid_999",
            appCheckAvailable = true,
            streamName = "profile",
            currentAuthUidProvider = { null }
        )
        assertEquals(SyncAuthState.SIGNED_OUT, authReport.context.authState)
        assertFalse(authReport.context.uidMatchesExpected)
        assertEquals("users/{uid}", authReport.context.sanitizedPath)
        assertTrue(authReport.userMessage.contains("Sign-in session", ignoreCase = true))
        assertFalse("Raw UID must not leak in safeLogLine", authReport.safeLogLine.contains("secret_uid_999"))

        // 2. App Check unavailable diagnostic
        val appCheckReport = FirestoreErrorHandler.diagnose(
            throwable = permDenied,
            operation = FirestoreOperation.LIST,
            path = "users/uid_alice/expenses?monthKey=2026-12",
            expectedUid = "uid_alice",
            appCheckAvailable = false,
            streamName = "current_month",
            currentAuthUidProvider = { "uid_alice" }
        )
        assertEquals(SyncAuthState.AUTHENTICATED, appCheckReport.context.authState)
        assertTrue(appCheckReport.context.uidMatchesExpected)
        assertEquals(false, appCheckReport.context.appCheckAvailable)
        assertEquals("users/{uid}/expenses?monthKey={yyyy-MM}", appCheckReport.context.sanitizedPath)
        assertTrue(appCheckReport.userMessage.contains("App verification", ignoreCase = true))
        assertTrue(appCheckReport.userMessage.contains("expenses", ignoreCase = true))

        // 3. Authenticated + App Check valid -> collection-specific Firestore rules error
        val rulesReport = FirestoreErrorHandler.diagnose(
            throwable = permDenied,
            operation = FirestoreOperation.LIST,
            path = "shared_ledgers/led_abc123/entries",
            expectedUid = "uid_alice",
            appCheckAvailable = true,
            streamName = "ledger_entries",
            currentAuthUidProvider = { "uid_alice" }
        )
        assertEquals("shared_ledgers/{ledgerId}/entries", rulesReport.context.sanitizedPath)
        assertTrue(rulesReport.userMessage.contains("shared ledger entries", ignoreCase = true))
        assertFalse("Raw ledgerId must not leak", rulesReport.safeLogLine.contains("led_abc123"))

        // 4. Token / invite code sanitization
        assertEquals("account_link_tokens/{token}", FirestoreErrorHandler.sanitizePath("account_link_tokens/SecretOpaqueToken1234567890"))
        assertEquals("ledger_invites/{inviteCode}", FirestoreErrorHandler.sanitizePath("ledger_invites/VL-ABC123"))
    }
}
