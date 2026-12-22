package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val APP_CHECK_TAG = "VaultAppCheck"
private const val DEFAULT_APP_CHECK_TIMEOUT_MS = 5_000L
private val appCheckConfigured = AtomicBoolean(false)
private val lastAppCheckReadyRef = AtomicReference<Boolean?>(null)
private val lastAppCheckFailureReasonRef = AtomicReference<String?>(null)

internal enum class AppCheckProviderKind {
    DEBUG,
    PRODUCTION
}

/**
 * Pure policy selector ensuring debug App Check can only ever be chosen in debug builds.
 * Intent-supplied debug tokens are ignored when [isDebugBuild] is false.
 */
internal fun resolveAppCheckProviderKind(
    isDebugBuild: Boolean,
    intentTokenPresent: Boolean
): AppCheckProviderKind = if (isDebugBuild) {
    AppCheckProviderKind.DEBUG
} else {
    AppCheckProviderKind.PRODUCTION
}

data class AppCheckReadiness(
    val available: Boolean,
    val failureReason: String? = null
)

data class AuthAndAppCheckReadiness(
    val authState: SyncAuthState,
    val idTokenValid: Boolean,
    val appCheckAvailable: Boolean,
    val appCheckFailureReason: String? = null
) {
    val isAuthReady: Boolean
        get() = authState == SyncAuthState.AUTHENTICATED && idTokenValid

    val isFullyReady: Boolean
        get() = isAuthReady && appCheckAvailable
}

fun lastKnownAppCheckAvailability(): Boolean? = lastAppCheckReadyRef.get()

fun lastKnownAppCheckFailureReason(): String? = lastAppCheckFailureReasonRef.get()

/**
 * Safely initializes Firebase and delegates App Check provider installation to the build-variant
 * [AppCheckProviderInstaller]:
 * - `src/debug`: installs `DebugAppCheckProviderFactory` (supporting optional debug intent token).
 * - `src/release`: installs only the production provider and ignores any debug intent extras.
 *
 * Never logs tokens, initializes App Check at most once per process, and never crashes if
 * config is pending.
 */
fun configureAppCheck(context: Context, intent: Intent? = null) {
    val app = runCatching {
        FirebaseApp.initializeApp(context) ?: FirebaseApp.getInstance()
    }.getOrNull()
    if (app == null) {
        runCatching { Log.w(APP_CHECK_TAG, "FirebaseApp unavailable during configureAppCheck") }
        return
    }

    val appCheck = runCatching { FirebaseAppCheck.getInstance(app) }.getOrNull()
    if (appCheck == null) {
        runCatching { Log.w(APP_CHECK_TAG, "FirebaseAppCheck instance unavailable during configureAppCheck") }
        return
    }

    if (appCheckConfigured.compareAndSet(false, true)) {
        AppCheckProviderInstaller.install(context, app, appCheck, intent)
    }
}

internal fun isAppCheckConfiguredForTest(): Boolean = appCheckConfigured.get()

internal fun resetAppCheckConfiguredForTest() {
    appCheckConfigured.set(false)
}

/**
 * Maps an App Check exception to a coarse, secret-free diagnostic category (never logs tokens,
 * URLs, API keys, or raw backend bodies).
 */
internal fun classifyAppCheckFailure(throwable: Throwable): String {
    val msg = throwable.message.orEmpty()
    return when {
        msg.contains("No AppCheckProvider installed", ignoreCase = true) -> "NO_PROVIDER_INSTALLED"
        msg.contains("403") || msg.contains("attestation", ignoreCase = true) -> "ATTESTATION_REJECTED_403"
        msg.contains("400") -> "INVALID_REQUEST_400"
        msg.contains("Too many attempts", ignoreCase = true) || msg.contains("backoff", ignoreCase = true) -> "RATE_LIMITED_BACKOFF"
        throwable::class.java.simpleName.contains("Network", ignoreCase = true) -> "NETWORK_ERROR"
        else -> throwable::class.java.simpleName.ifBlank { "UNKNOWN" }
    }
}

/**
 * Checks App Check token availability within a bounded timeout without ever logging tokens.
 */
suspend fun checkAppCheckReady(
    timeoutMs: Long = DEFAULT_APP_CHECK_TIMEOUT_MS,
    forceRefresh: Boolean = false
): AppCheckReadiness {
    val result = withTimeoutOrNull(timeoutMs) {
        try {
            val app = FirebaseApp.getInstance()
            FirebaseAppCheck.getInstance(app).getAppCheckToken(forceRefresh).await()
            runCatching {
                Log.i(APP_CHECK_TAG, "App Check token ready (forceRefresh=$forceRefresh)")
            }
            AppCheckReadiness(available = true)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (err: Throwable) {
            val reason = classifyAppCheckFailure(err)
            runCatching {
                Log.w(APP_CHECK_TAG, "App Check token unavailable (forceRefresh=$forceRefresh, reason=$reason)")
            }
            AppCheckReadiness(available = false, failureReason = reason)
        }
    } ?: run {
        runCatching {
            Log.w(APP_CHECK_TAG, "App Check token unavailable (forceRefresh=$forceRefresh, reason=TIMEOUT_${timeoutMs}ms)")
        }
        AppCheckReadiness(available = false, failureReason = "Timeout")
    }

    lastAppCheckReadyRef.set(result.available)
    lastAppCheckFailureReasonRef.set(result.failureReason)
    return result
}

/**
 * Awaits initial App Check token availability with a bounded timeout so cold-start Firestore
 * listeners do not race App Check installation while offline startups still proceed to cache.
 */
suspend fun awaitAppCheckReady(timeoutMs: Long = DEFAULT_APP_CHECK_TIMEOUT_MS): Boolean =
    checkAppCheckReady(timeoutMs = timeoutMs, forceRefresh = false).available

/**
 * Verifies the active Firebase Auth user matches [expectedUid], has a verified email address,
 * obtains (or force-refreshes) a fresh ID token, and checks App Check token availability
 * without logging any tokens, emails, or secrets.
 */
suspend fun ensureAuthAndAppCheckReady(
    expectedUid: String,
    forceRefreshIdToken: Boolean = false,
    forceRefreshAppCheck: Boolean = false,
    timeoutMs: Long = DEFAULT_APP_CHECK_TIMEOUT_MS
): AuthAndAppCheckReadiness {
    val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
    if (currentUser == null) {
        return AuthAndAppCheckReadiness(
            authState = SyncAuthState.SIGNED_OUT,
            idTokenValid = false,
            appCheckAvailable = lastKnownAppCheckAvailability() ?: false,
            appCheckFailureReason = lastKnownAppCheckFailureReason()
        )
    }
    if (currentUser.uid != expectedUid) {
        return AuthAndAppCheckReadiness(
            authState = SyncAuthState.UID_MISMATCH,
            idTokenValid = false,
            appCheckAvailable = lastKnownAppCheckAvailability() ?: false,
            appCheckFailureReason = lastKnownAppCheckFailureReason()
        )
    }
    if (!currentUser.isEmailVerified) {
        return AuthAndAppCheckReadiness(
            authState = SyncAuthState.SIGNED_OUT,
            idTokenValid = false,
            appCheckAvailable = lastKnownAppCheckAvailability() ?: false,
            appCheckFailureReason = lastKnownAppCheckFailureReason()
        )
    }

    val tokenValid = withTimeoutOrNull(timeoutMs) {
        try {
            currentUser.getIdToken(forceRefreshIdToken).await()
            true
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (err: Throwable) {
            runCatching {
                Log.w(
                    APP_CHECK_TAG,
                    "Auth ID token check failed (forceRefresh=$forceRefreshIdToken, reason=${err::class.java.simpleName})"
                )
            }
            false
        }
    } ?: false

    val appCheck = checkAppCheckReady(
        timeoutMs = timeoutMs,
        forceRefresh = forceRefreshAppCheck
    )

    return AuthAndAppCheckReadiness(
        authState = SyncAuthState.AUTHENTICATED,
        idTokenValid = tokenValid,
        appCheckAvailable = appCheck.available,
        appCheckFailureReason = appCheck.failureReason
    )
}
