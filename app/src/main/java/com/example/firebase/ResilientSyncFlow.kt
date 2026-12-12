package com.example.firebase

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.isActive

/**
 * Wraps a raw snapshot [Flow] factory (backed by a Firestore `callbackFlow` that closes on errors)
 * with bounded exponential-backoff retry for transient failures, at most ONE controlled
 * auth/App Check token refresh recovery attempt on permission failures (preventing infinite loops),
 * and immediate non-retrying failure propagation for permanent authorization or configuration errors.
 *
 * Cancellation is respected immediately without leaking underlying listeners.
 */
fun <T> resilientSyncFlow(
    policy: SyncRetryPolicy = SyncRetryPolicy(),
    classifyError: (Throwable) -> SyncFailureKind = SyncErrorClassifier::classify,
    formatError: (Throwable) -> String = { it.localizedMessage ?: "Cloud sync encountered an error." },
    operationLabel: String? = null,
    onPermissionRecovery: (suspend (Throwable) -> Boolean)? = null,
    sourceFactory: () -> Flow<SyncSnapshot<T>>
): Flow<SyncStreamEvent<T>> = flow {
    var attempt = 0
    var permissionRecoveryAttempted = false

    while (currentCoroutineContext().isActive) {
        emit(SyncStreamEvent.Connecting)
        try {
            sourceFactory().collect { snapshot ->
                attempt = 0
                // Only reset one-shot permission recovery after a server-confirmed snapshot so
                // locally cached snapshots cannot trigger repeated permission recovery loops.
                if (!snapshot.isFromCache) {
                    permissionRecoveryAttempted = false
                }
                emit(SyncStreamEvent.Data(snapshot))
            }
            // Normal completion of underlying snapshot stream ends collection cleanly.
            return@flow
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val kind = classifyError(t)
            val codeName = SyncErrorClassifier.extractCodeName(t)

            if (kind == SyncFailureKind.PERMANENT_PERMISSION &&
                !permissionRecoveryAttempted &&
                onPermissionRecovery != null
            ) {
                permissionRecoveryAttempted = true
                emit(
                    SyncStreamEvent.Retrying(
                        attempt = 1,
                        maxAttempts = 1,
                        nextDelayMs = 0L,
                        message = "Verifying sign-in session and reconnecting..."
                    )
                )
                val recovered = try {
                    onPermissionRecovery(t)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    false
                }
                if (recovered) {
                    continue
                }
            }

            val friendlyMessage = formatError(t)
            if (kind != SyncFailureKind.TRANSIENT) {
                emit(
                    SyncStreamEvent.Failed(
                        kind = kind,
                        message = friendlyMessage,
                        cause = t,
                        failedOperation = operationLabel,
                        diagnosticCode = codeName
                    )
                )
                return@flow
            }
            if (attempt >= policy.maxRetries) {
                emit(
                    SyncStreamEvent.Failed(
                        kind = SyncFailureKind.TRANSIENT,
                        message = friendlyMessage,
                        cause = t,
                        failedOperation = operationLabel,
                        diagnosticCode = codeName
                    )
                )
                return@flow
            }
            attempt += 1
            val delayMs = policy.delayForAttempt(attempt)
            emit(
                SyncStreamEvent.Retrying(
                    attempt = attempt,
                    maxAttempts = policy.maxRetries,
                    nextDelayMs = delayMs,
                    message = friendlyMessage
                )
            )
            delay(delayMs)
        }
    }
}
