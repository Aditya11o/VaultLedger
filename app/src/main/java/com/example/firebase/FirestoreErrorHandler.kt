package com.example.firebase

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException

enum class FirestoreOperation {
    READ,
    WRITE,
    LIST,
    DELETE
}

enum class SyncAuthState {
    AUTHENTICATED,
    SIGNED_OUT,
    UID_MISMATCH
}

/**
 * Structured, secret-free diagnostic payload describing a Firestore failure.
 * Never stores tokens, API keys, phone numbers, decrypted expense data, passwords, or OTPs.
 */
data class SyncDiagnosticContext(
    val operation: FirestoreOperation,
    val sanitizedPath: String,
    val errorCode: String,
    val authState: SyncAuthState,
    val uidMatchesExpected: Boolean,
    val appCheckAvailable: Boolean?,
    val streamName: String? = null
)

data class SyncDiagnosticReport(
    val userMessage: String,
    val context: SyncDiagnosticContext,
    val safeLogLine: String
)

object FirestoreErrorHandler {

    private const val TAG = "VaultFirestore"

    fun handle(
        throwable: Throwable,
        operation: FirestoreOperation,
        path: String
    ): String = diagnose(
        throwable = throwable,
        operation = operation,
        path = path
    ).userMessage

    fun handleWithDiagnostics(
        throwable: Throwable,
        operation: FirestoreOperation,
        path: String,
        expectedUid: String? = null,
        appCheckAvailable: Boolean? = lastKnownAppCheckAvailability(),
        streamName: String? = null
    ): SyncDiagnosticReport = diagnose(
        throwable = throwable,
        operation = operation,
        path = path,
        expectedUid = expectedUid,
        appCheckAvailable = appCheckAvailable,
        streamName = streamName
    )

    fun diagnose(
        throwable: Throwable,
        operation: FirestoreOperation,
        path: String,
        expectedUid: String? = null,
        appCheckAvailable: Boolean? = lastKnownAppCheckAvailability(),
        streamName: String? = null,
        currentAuthUidProvider: () -> String? = ::safeCurrentAuthUid
    ): SyncDiagnosticReport {
        val firestoreException = findFirestoreException(throwable)
        val code = firestoreException?.code
        val codeName = code?.name ?: throwable::class.java.simpleName
        val currentUid = currentAuthUidProvider()
        val authState = when {
            currentUid.isNullOrBlank() -> SyncAuthState.SIGNED_OUT
            expectedUid != null && currentUid != expectedUid -> SyncAuthState.UID_MISMATCH
            else -> SyncAuthState.AUTHENTICATED
        }
        val uidMatchesExpected = when {
            expectedUid == null -> authState == SyncAuthState.AUTHENTICATED
            else -> currentUid == expectedUid
        }
        val sanitizedPath = sanitizePath(path)

        val diagnosticContext = SyncDiagnosticContext(
            operation = operation,
            sanitizedPath = sanitizedPath,
            errorCode = codeName,
            authState = authState,
            uidMatchesExpected = uidMatchesExpected,
            appCheckAvailable = appCheckAvailable,
            streamName = streamName
        )

        val appCheckReason = if (appCheckAvailable == false) lastKnownAppCheckFailureReason() else null
        val safeLogLine = buildString {
            append("Firestore failure op=").append(operation.name)
            append(" path=").append(sanitizedPath)
            if (!streamName.isNullOrBlank()) {
                append(" stream=").append(streamName)
            }
            append(" code=").append(codeName)
            append(" authState=").append(authState.name)
            append(" uidMatch=").append(uidMatchesExpected)
            append(" appCheckReady=").append(appCheckAvailable?.toString() ?: "UNKNOWN")
            if (!appCheckReason.isNullOrBlank()) {
                append(" appCheckReason=").append(appCheckReason)
            }
        }

        // Safe log: omits tokens, keys, phone numbers, invite secrets, and raw user data
        runCatching { Log.e(TAG, safeLogLine) }

        val targetLabel = describeTarget(sanitizedPath)
        val userMessage = when (code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED -> {
                when {
                    authState == SyncAuthState.SIGNED_OUT || authState == SyncAuthState.UID_MISMATCH ->
                        "Sign-in session could not be verified while syncing $targetLabel. Tap Retry or sign in again."
                    appCheckAvailable == false ->
                        "App verification failed while syncing $targetLabel. Tap Retry to reconnect."
                    else ->
                        "Access denied while syncing $targetLabel. Tap Retry or verify vault permissions."
                }
            }

            FirebaseFirestoreException.Code.UNAUTHENTICATED ->
                "Your sign-in session expired while syncing $targetLabel. Tap Retry to refresh your session."

            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                "Cloud vault is temporarily unreachable. Your changes will sync when reconnected."

            FirebaseFirestoreException.Code.NOT_FOUND ->
                "Requested record could not be found in your vault."

            FirebaseFirestoreException.Code.ALREADY_EXISTS ->
                "This record or invite code already exists. Please try again."

            FirebaseFirestoreException.Code.FAILED_PRECONDITION -> {
                val msg = firestoreException.message.orEmpty()
                if (msg.contains("index", ignoreCase = true)) {
                    "Cloud sync is still configuring for $targetLabel. Please try again shortly."
                } else {
                    "This ledger cannot be updated in its current state."
                }
            }

            else -> "Cloud sync encountered an unexpected error ($codeName) on $targetLabel."
        }

        return SyncDiagnosticReport(
            userMessage = userMessage,
            context = diagnosticContext,
            safeLogLine = safeLogLine
        )
    }

    /**
     * Strips sensitive identifiers (UIDs, invite tokens, ledger invite codes, query values)
     * from Firestore paths before logging or surfacing diagnostics.
     */
    fun sanitizePath(rawPath: String): String {
        val basePath = rawPath.substringBefore('?')
        val hasMonthQuery = rawPath.contains("monthKey=")
        val segments = basePath.split('/').filter { it.isNotBlank() }
        if (segments.isEmpty()) return "vault"

        val normalized = buildList {
            var i = 0
            while (i < segments.size) {
                val seg = segments[i]
                add(seg)
                val nextIndex = i + 1
                if (nextIndex < segments.size) {
                    when (seg) {
                        "users", "user_directory" -> {
                            add("{uid}")
                            i += 2
                            continue
                        }
                        "shared_ledgers" -> {
                            add("{ledgerId}")
                            i += 2
                            continue
                        }
                        "ledger_invites" -> {
                            add("{inviteCode}")
                            i += 2
                            continue
                        }
                        "account_link_tokens" -> {
                            add("{token}")
                            i += 2
                            continue
                        }
                        "friend_requests" -> {
                            add("{requestId}")
                            i += 2
                            continue
                        }
                        "expenses", "categories", "friends", "entries" -> {
                            add("{docId}")
                            i += 2
                            continue
                        }
                    }
                }
                i += 1
            }
        }.joinToString("/")

        return if (hasMonthQuery) "$normalized?monthKey={yyyy-MM}" else normalized
    }

    fun describeTarget(sanitizedPath: String): String = when {
        sanitizedPath.startsWith("users/{uid}/expenses") -> "expenses"
        sanitizedPath.startsWith("users/{uid}/categories") -> "categories"
        sanitizedPath.startsWith("users/{uid}/friends") -> "friends & contacts"
        sanitizedPath == "users/{uid}" -> "vault profile"
        sanitizedPath.startsWith("user_directory") -> "discovery directory"
        sanitizedPath.startsWith("friend_requests") -> "friend requests"
        sanitizedPath.startsWith("account_link_tokens") -> "SMS invitations"
        sanitizedPath.startsWith("shared_ledgers/{ledgerId}/entries") -> "shared ledger entries"
        sanitizedPath.startsWith("shared_ledgers") -> "shared ledgers"
        sanitizedPath.startsWith("ledger_invites") -> "ledger invitations"
        else -> "vault data"
    }

    private fun safeCurrentAuthUid(): String? = runCatching {
        FirebaseAuth.getInstance().currentUser?.uid
    }.getOrNull()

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
