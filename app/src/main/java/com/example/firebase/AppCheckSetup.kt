package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val APP_CHECK_TAG = "VaultAppCheck"
private const val DEFAULT_APP_CHECK_TIMEOUT_MS = 5_000L
private val appCheckConfigured = AtomicBoolean(false)
private val lastAppCheckReadyRef = AtomicReference<Boolean?>(null)
private val lastAppCheckFailureReasonRef = AtomicReference<String?>(null)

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
 * Safely initializes Firebase and installs the debug App Check provider in debug builds.
 * Never references legacy reCAPTCHA site keys, never logs tokens, and never crashes if config is pending.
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

    val intentToken = intent?.getStringExtra("FIREBASE_APPCHECK_DEBUG_TOKEN")
        ?: intent?.getStringExtra("firebase_app_check_debug_token")
    val hasIntentToken = !intentToken.isNullOrBlank()

    if (!intentToken.isNullOrBlank()) {
        val prefsName = "com.google.firebase.appcheck.debug.store.${app.persistenceKey}"
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit()
            .putString(DEBUG_SECRET_KEY, intentToken.trim())
            .commit()
    }

    if (appCheckConfigured.compareAndSet(false, true) || hasIntentToken) {
        if (BuildConfig.DEBUG || hasIntentToken) {
            appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
            runCatching {
                Log.i(
                    APP_CHECK_TAG,
                    "Installed DebugAppCheckProviderFactory (debugBuild=${BuildConfig.DEBUG}, intentTokenSupplied=$hasIntentToken)"
                )
            }
        } else {
            val resId = context.resources.getIdentifier("recaptcha_site_key", "string", context.packageName)
            val siteKey = if (resId != 0) runCatching { context.getString(resId) }.getOrNull().orEmpty() else ""
            if (siteKey.isNotBlank()) {
                appCheck.installAppCheckProviderFactory(RecaptchaAppCheckProviderFactory.getInstance(siteKey))
                runCatching { Log.i(APP_CHECK_TAG, "Installed RecaptchaAppCheckProviderFactory") }
            } else {
                runCatching { Log.w(APP_CHECK_TAG, "recaptcha_site_key resource missing for release build") }
            }
        }
    }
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
