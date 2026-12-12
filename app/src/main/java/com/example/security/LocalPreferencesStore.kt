package com.example.security

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.vaultPrefsDataStore by preferencesDataStore(name = "vaultledger_local_prefs")

class LocalPreferencesStore(private val context: Context) {

    val themeModeFlow: Flow<ThemeMode> = context.vaultPrefsDataStore.data.map { prefs ->
        when (prefs[KEY_THEME_MODE]) {
            ThemeMode.LIGHT.name -> ThemeMode.LIGHT
            ThemeMode.SYSTEM.name -> ThemeMode.SYSTEM
            else -> ThemeMode.DARK
        }
    }

    val localBiometricLockFlow: Flow<Boolean> = context.vaultPrefsDataStore.data.map { prefs ->
        prefs[KEY_BIOMETRIC_LOCAL] ?: false
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.vaultPrefsDataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = mode.name
        }
    }

    suspend fun setLocalBiometricLock(enabled: Boolean) {
        context.vaultPrefsDataStore.edit { prefs ->
            prefs[KEY_BIOMETRIC_LOCAL] = enabled
        }
    }

    suspend fun setLastAlertKey(monthKey: String) {
        context.vaultPrefsDataStore.edit { prefs ->
            prefs[KEY_LAST_ALERT_MONTH] = monthKey
        }
    }

    companion object {
        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_BIOMETRIC_LOCAL = booleanPreferencesKey("biometric_lock_local")
        private val KEY_LAST_ALERT_MONTH = stringPreferencesKey("last_alert_month_key")
    }
}
