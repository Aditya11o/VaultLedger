package com.example.firebase

import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.IOException

/**
 * Wraps a Firestore snapshot payload along with its [com.google.firebase.firestore.SnapshotMetadata]
 * flags so the ViewModel and UI can distinguish server-confirmed data from local cache or pending writes.
 */
data class SyncSnapshot<T>(
    val data: T,
    val isFromCache: Boolean = false,
    val hasPendingWrites: Boolean = false,
    val syncedAtMs: Long = System.currentTimeMillis()
) {
    val isServerConfirmed: Boolean
        get() = !isFromCache && !hasPendingWrites

    inline fun <R> map(transform: (T) -> R): SyncSnapshot<R> = SyncSnapshot(
        data = transform(data),
        isFromCache = isFromCache,
        hasPendingWrites = hasPendingWrites,
        syncedAtMs = syncedAtMs
    )
}

/**
 * Classifies listener failures so transient outages retry with exponential backoff while
 * permanent authorization or configuration errors stop immediately and surface to the user.
 */
enum class SyncFailureKind {
    TRANSIENT,
    PERMANENT_PERMISSION,
    PERMANENT_CONFIG
}

/**
 * Events emitted by a resilient Firestore real-time stream.
 */
sealed interface SyncStreamEvent<out T> {
    data object Connecting : SyncStreamEvent<Nothing>

    data class Data<T>(val snapshot: SyncSnapshot<T>) : SyncStreamEvent<T>

    data class Retrying(
        val attempt: Int,
        val maxAttempts: Int,
        val nextDelayMs: Long,
        val message: String
    ) : SyncStreamEvent<Nothing>

    data class Failed(
        val kind: SyncFailureKind,
        val message: String,
        val cause: Throwable? = null,
        val failedOperation: String? = null,
        val diagnosticCode: String? = null
    ) : SyncStreamEvent<Nothing>
}

/**
 * Per-listener synchronization status tracked inside the ViewModel.
 */
sealed interface StreamSyncState {
    data object Syncing : StreamSyncState

    data class Synced(
        val isFromCache: Boolean,
        val hasPendingWrites: Boolean,
        val syncedAtMs: Long
    ) : StreamSyncState

    data class Retrying(
        val attempt: Int,
        val maxAttempts: Int,
        val nextDelayMs: Long,
        val message: String
    ) : StreamSyncState

    data class Error(
        val kind: SyncFailureKind,
        val message: String,
        val recoverableByManualRetry: Boolean = true,
        val failedOperation: String? = null,
        val diagnosticCode: String? = null
    ) : StreamSyncState
}

/**
 * Top-level UI synchronization phase exposed in [com.example.ui.VaultUiState].
 */
enum class VaultSyncPhase {
    ONLINE,
    SYNCING,
    OFFLINE_CACHED,
    PENDING_WRITES,
    SYNC_ERROR
}

/**
 * Aggregated real-time synchronization status across all active Firestore listeners and network state.
 */
data class VaultSyncStatus(
    val phase: VaultSyncPhase = VaultSyncPhase.SYNCING,
    val isNetworkAvailable: Boolean = true,
    val hasPendingWrites: Boolean = false,
    val isFromCache: Boolean = false,
    val errorMessage: String? = null,
    val isPermanentError: Boolean = false,
    val retryingStreamCount: Int = 0,
    val lastServerSyncAtMs: Long? = null,
    val failedOperation: String? = null,
    val diagnosticCode: String? = null
)

/**
 * Configurable bounded exponential backoff policy for transient listener failures.
 */
data class SyncRetryPolicy(
    val maxRetries: Int = 5,
    val initialDelayMs: Long = 1_000L,
    val maxDelayMs: Long = 30_000L,
    val backoffMultiplier: Double = 2.0
) {
    init {
        require(maxRetries >= 0) { "maxRetries must be >= 0" }
        require(initialDelayMs >= 0L) { "initialDelayMs must be >= 0" }
        require(maxDelayMs >= initialDelayMs) { "maxDelayMs must be >= initialDelayMs" }
        require(backoffMultiplier >= 1.0) { "backoffMultiplier must be >= 1.0" }
    }

    /**
     * Computes the bounded delay for 1-based [attempt].
     */
    fun delayForAttempt(attempt: Int): Long {
        if (attempt <= 1) return initialDelayMs.coerceAtMost(maxDelayMs)
        var delay = initialDelayMs.toDouble()
        repeat(attempt - 1) {
            delay = (delay * backoffMultiplier).coerceAtMost(maxDelayMs.toDouble())
        }
        return delay.toLong().coerceIn(initialDelayMs, maxDelayMs)
    }
}

object SyncErrorClassifier {

    fun classify(throwable: Throwable): SyncFailureKind {
        if (throwable is IOException) return SyncFailureKind.TRANSIENT
        val firestoreException = findFirestoreException(throwable)
            ?: return SyncFailureKind.TRANSIENT
        return classifyCode(firestoreException.code)
    }

    fun classifyCode(code: FirebaseFirestoreException.Code): SyncFailureKind {
        return when (code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                SyncFailureKind.PERMANENT_PERMISSION

            FirebaseFirestoreException.Code.FAILED_PRECONDITION,
            FirebaseFirestoreException.Code.INVALID_ARGUMENT,
            FirebaseFirestoreException.Code.UNIMPLEMENTED,
            FirebaseFirestoreException.Code.OUT_OF_RANGE,
            FirebaseFirestoreException.Code.DATA_LOSS ->
                SyncFailureKind.PERMANENT_CONFIG

            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED,
            FirebaseFirestoreException.Code.ABORTED,
            FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED,
            FirebaseFirestoreException.Code.INTERNAL,
            FirebaseFirestoreException.Code.UNKNOWN,
            FirebaseFirestoreException.Code.UNAUTHENTICATED,
            FirebaseFirestoreException.Code.CANCELLED,
            FirebaseFirestoreException.Code.NOT_FOUND,
            FirebaseFirestoreException.Code.ALREADY_EXISTS,
            FirebaseFirestoreException.Code.OK ->
                SyncFailureKind.TRANSIENT
        }
    }

    fun extractCodeName(throwable: Throwable): String {
        val firestoreException = findFirestoreException(throwable)
        return firestoreException?.code?.name ?: throwable::class.java.simpleName
    }

    private fun findFirestoreException(throwable: Throwable): FirebaseFirestoreException? {
        var current: Throwable? = throwable
        var depth = 0
        while (current != null && depth < 8) {
            if (current is FirebaseFirestoreException) return current
            current = current.cause
            depth++
        }
        return null
    }
}

object SyncStatusAggregator {

    fun aggregate(
        streams: Map<String, StreamSyncState>,
        isNetworkAvailable: Boolean
    ): VaultSyncStatus {
        if (streams.isEmpty()) {
            return VaultSyncStatus(
                phase = if (isNetworkAvailable) VaultSyncPhase.SYNCING else VaultSyncPhase.OFFLINE_CACHED,
                isNetworkAvailable = isNetworkAvailable
            )
        }

        val values = streams.values
        val errorState = values.filterIsInstance<StreamSyncState.Error>()
            .sortedByDescending {
                when (it.kind) {
                    SyncFailureKind.PERMANENT_PERMISSION -> 3
                    SyncFailureKind.PERMANENT_CONFIG -> 2
                    SyncFailureKind.TRANSIENT -> 1
                }
            }
            .firstOrNull()

        val syncedStates = values.filterIsInstance<StreamSyncState.Synced>()
        val retryingStates = values.filterIsInstance<StreamSyncState.Retrying>()
        val syncingCount = values.count { it is StreamSyncState.Syncing }

        val anyPendingWrites = syncedStates.any { it.hasPendingWrites }
        val anyFromCache = syncedStates.any { it.isFromCache }
        val lastServerSync = syncedStates
            .filter { !it.isFromCache && !it.hasPendingWrites }
            .maxOfOrNull { it.syncedAtMs }

        val phase = when {
            errorState != null -> VaultSyncPhase.SYNC_ERROR
            anyPendingWrites -> VaultSyncPhase.PENDING_WRITES
            !isNetworkAvailable -> VaultSyncPhase.OFFLINE_CACHED
            retryingStates.isNotEmpty() || syncingCount > 0 -> VaultSyncPhase.SYNCING
            anyFromCache -> VaultSyncPhase.OFFLINE_CACHED
            else -> VaultSyncPhase.ONLINE
        }

        val isPermanent = errorState != null && (
            errorState.kind == SyncFailureKind.PERMANENT_PERMISSION ||
                errorState.kind == SyncFailureKind.PERMANENT_CONFIG
            )

        return VaultSyncStatus(
            phase = phase,
            isNetworkAvailable = isNetworkAvailable,
            hasPendingWrites = anyPendingWrites,
            isFromCache = anyFromCache || !isNetworkAvailable,
            errorMessage = errorState?.message ?: retryingStates.firstOrNull()?.message,
            isPermanentError = isPermanent,
            retryingStreamCount = retryingStates.size,
            lastServerSyncAtMs = lastServerSync,
            failedOperation = errorState?.failedOperation,
            diagnosticCode = errorState?.diagnosticCode
        )
    }
}
