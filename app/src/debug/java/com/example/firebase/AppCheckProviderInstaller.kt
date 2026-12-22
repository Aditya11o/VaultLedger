package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val APP_CHECK_TAG = "VaultAppCheck"

/**
 * Debug-only App Check provider installer.
 *
 * Lives strictly in `src/debug` so `DebugAppCheckProviderFactory` is never compiled into
 * or packaged inside release builds.
 */
internal object AppCheckProviderInstaller {

    fun install(
        context: Context,
        app: FirebaseApp,
        appCheck: FirebaseAppCheck,
        intent: Intent?
    ) {
        val intentToken = extractDebugTokenFromIntent(intent)
        val hasIntentToken = !intentToken.isNullOrBlank()

        if (hasIntentToken) {
            val prefsName = "com.google.firebase.appcheck.debug.store.${app.persistenceKey}"
            context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .edit()
                .putString(DEBUG_SECRET_KEY, intentToken!!.trim())
                .commit()
        }

        appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
        runCatching {
            Log.i(
                APP_CHECK_TAG,
                "Installed DebugAppCheckProviderFactory (debugBuild=true, intentTokenSupplied=$hasIntentToken)"
            )
        }
    }

    internal fun extractDebugTokenFromIntent(intent: Intent?): String? {
        return intent?.getStringExtra("FIREBASE_APPCHECK_DEBUG_TOKEN")
            ?: intent?.getStringExtra("firebase_app_check_debug_token")
    }
}
