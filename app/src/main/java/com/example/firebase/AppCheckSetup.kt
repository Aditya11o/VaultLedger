package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.example.R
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
private val appCheckConfigured = AtomicBoolean(false)
private val lastAppCheckReadyRef = AtomicReference<Boolean?>(null)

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

fun configureAppCheck(context: Context, intent: Intent? = null) {
    val app = FirebaseApp.initializeApp(context) ?: FirebaseApp.getInstance()
    val appCheck = FirebaseAppCheck.getInstance(app)

    val intentToken = intent?.getStringExtra("FIREBASE_APPCHECK_DEBUG_TOKEN")
        ?: intent?.getStringExtra("firebase_app_check_debug_token")

    if (!intentToken.isNullOrBlank()) {
        val prefsName = "com.google.firebase.appcheck.debug.store.${app.persistenceKey}"
        context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit()
            .putString(DEBUG_SECRET_KEY, intentToken.trim())
            .commit()
    }

    if (appCheckConfigured.compareAndSet(false, true) || !intentToken.isNullOrBlank()) {
        if (BuildConfig.DEBUG || !intentToken.isNullOrBlank()) {
            appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
        } else {
            val siteKey = context.getString(R.string.recaptcha_site_key)
            appCheck.installAppCheckProviderFactory(
                RecaptchaAppCheckProviderFactory.getInstance(siteKey)
            )
        }
    }
}

/**
 * Checks App Check token availability within a bounded timeout without ever logging tokens.
 */
suspend fun checkAppCheckReady(
    timeoutMs: Long = 2_500L,
    forceRefresh: Boolean = false
): AppCheckReadiness {
    val result = withTimeoutOrNull(timeoutMs) {
        runCatching {
            val app = FirebaseApp.getInstance()
            FirebaseAppCheck.getInstance(app).getAppCheckToken(forceRefresh).await()
            AppCheckReadiness(available = true)
        }.getOrElse { err ->
            val reason = err::class.java.simpleName
            runCatching {
                Log.w(APP_CHECK_TAG, "App Check token unavailable (reason=$reason)")
            }
            AppCheckReadiness(available = false, failureReason = reason)
        }
    } ?: AppCheckReadiness(available = false, failureReason = "Timeout")

    lastAppCheckReadyRef.set(result.available)
    return result
}

/**
 * Awaits initial App Check token availability with a bounded timeout so cold-start Firestore
 * listeners do not race App Check installation while offline startups still proceed to cache.
 */
suspend fun awaitAppCheckReady(timeoutMs: Long = 2_500L): Boolean =
    checkAppCheckReady(timeoutMs = timeoutMs, forceRefresh = false).available

/**
 * Verifies the active Firebase Auth user matches [expectedUid], obtains (or force-refreshes)
 * a fresh ID token, and checks App Check token availability without logging any tokens or secrets.
 */
suspend fun ensureAuthAndAppCheckReady(
    expectedUid: String,
    forceRefreshIdToken: Boolean = false,
    forceRefreshAppCheck: Boolean = false,
    timeoutMs: Long = 2_500L
): AuthAndAppCheckReadiness {
    val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
    if (currentUser == null) {
        return AuthAndAppCheckReadiness(
            authState = SyncAuthState.SIGNED_OUT,
            idTokenValid = false,
            appCheckAvailable = lastKnownAppCheckAvailability() ?: false
        )
    }
    if (currentUser.uid != expectedUid) {
        return AuthAndAppCheckReadiness(
            authState = SyncAuthState.UID_MISMATCH,
            idTokenValid = false,
            appCheckAvailable = lastKnownAppCheckAvailability() ?: false
        )
    }

    val tokenValid = withTimeoutOrNull(timeoutMs) {
        runCatching {
            currentUser.getIdToken(forceRefreshIdToken).await()
            true
        }.getOrElse { err ->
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
