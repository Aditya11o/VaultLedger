package com.example.firebase

import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory

private const val APP_CHECK_TAG = "VaultAppCheck"

/**
 * Release-only App Check provider installer.
 *
 * Completely ignores any debug Intent extras and never references debug App Check classes,
 * ensuring release builds can only install the production App Check provider.
 */
internal object AppCheckProviderInstaller {

    @Suppress("UNUSED_PARAMETER")
    fun install(
        context: Context,
        app: FirebaseApp,
        appCheck: FirebaseAppCheck,
        intent: Intent?
    ) {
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
