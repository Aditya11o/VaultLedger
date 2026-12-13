package com.example.security

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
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

    val backgroundRemindersEnabledFlow: Flow<Boolean> = context.vaultPrefsDataStore.data.map { prefs ->
        prefs[KEY_BG_REMINDERS_ENABLED] ?: true
    }

    val backgroundReminderIntervalHoursFlow: Flow<Int> = context.vaultPrefsDataStore.data.map { prefs ->
        normalizeReminderIntervalHours(prefs[KEY_BG_REMINDER_INTERVAL_HOURS] ?: DEFAULT_REMINDER_INTERVAL_HOURS)
    }

    val defaultUpiIdFlow: Flow<String> = context.vaultPrefsDataStore.data.map { prefs ->
        prefs[KEY_DEFAULT_UPI_ID].orEmpty()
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

    suspend fun setBackgroundRemindersEnabled(enabled: Boolean) {
        context.vaultPrefsDataStore.edit { prefs ->
            prefs[KEY_BG_REMINDERS_ENABLED] = enabled
        }
    }

    suspend fun setBackgroundReminderIntervalHours(hours: Int) {
        val safeHours = normalizeReminderIntervalHours(hours)
        context.vaultPrefsDataStore.edit { prefs ->
            prefs[KEY_BG_REMINDER_INTERVAL_HOURS] = safeHours
        }
    }

    suspend fun setDefaultUpiId(upiId: String) {
        val clean = upiId.trim().lowercase().take(80)
        context.vaultPrefsDataStore.edit { prefs ->
            if (clean.isEmpty()) {
                prefs.remove(KEY_DEFAULT_UPI_ID)
            } else {
                prefs[KEY_DEFAULT_UPI_ID] = clean
            }
        }
    }

    suspend fun getBackgroundReminderIntervalHours(): Int =
        backgroundReminderIntervalHoursFlow.first()

    suspend fun isBackgroundRemindersEnabled(): Boolean =
        backgroundRemindersEnabledFlow.first()

    suspend fun getSplitReminderNotifiedTimestamps(): Map<String, Long> {
        val raw = context.vaultPrefsDataStore.data.first()[KEY_SPLIT_REMINDER_TIMESTAMPS].orEmpty()
        return parseTimestampMap(raw)
    }

    suspend fun saveSplitReminderNotifiedTimestamps(timestamps: Map<String, Long>) {
        // Keep the latest 100 entries to prevent unbounded DataStore growth
        val trimmed = timestamps.entries
            .sortedByDescending { it.value }
            .take(100)
            .associate { it.key to it.value }
        context.vaultPrefsDataStore.edit { prefs ->
            prefs[KEY_SPLIT_REMINDER_TIMESTAMPS] = serializeTimestampMap(trimmed)
        }
    }

    suspend fun clearSplitReminderHistory() {
        context.vaultPrefsDataStore.edit { prefs ->
            prefs.remove(KEY_SPLIT_REMINDER_TIMESTAMPS)
        }
    }

    suspend fun setLastAlertKey(monthKey: String) {
        context.vaultPrefsDataStore.edit { prefs ->
            prefs[KEY_LAST_ALERT_MONTH] = monthKey
        }
    }

    companion object {
        const val DEFAULT_REMINDER_INTERVAL_HOURS = 6
        val SUPPORTED_REMINDER_INTERVAL_HOURS = listOf(6, 12, 24)

        fun normalizeReminderIntervalHours(hours: Int): Int =
            if (hours in SUPPORTED_REMINDER_INTERVAL_HOURS) hours else DEFAULT_REMINDER_INTERVAL_HOURS

        internal fun parseTimestampMap(raw: String): Map<String, Long> {
            if (raw.isBlank()) return emptyMap()
            val result = LinkedHashMap<String, Long>()
            raw.split(';').forEach { entry ->
                val idx = entry.indexOf('=')
                if (idx > 0 && idx < entry.lastIndex) {
                    val id = entry.substring(0, idx).trim()
                    val ts = entry.substring(idx + 1).trim().toLongOrNull()
                    if (id.isNotBlank() && ts != null && ts > 0L) {
                        result[id] = ts
                    }
                }
            }
            return result
        }

        internal fun serializeTimestampMap(map: Map<String, Long>): String =
            map.entries
                .filter { it.key.isNotBlank() && it.value > 0L }
                .joinToString(";") { (k, v) ->
                    "${k.replace(";", "").replace("=", "")}=$v"
                }

        private val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        private val KEY_BIOMETRIC_LOCAL = booleanPreferencesKey("biometric_lock_local")
        private val KEY_LAST_ALERT_MONTH = stringPreferencesKey("last_alert_month_key")
        private val KEY_BG_REMINDERS_ENABLED = booleanPreferencesKey("bg_reminders_enabled")
        private val KEY_BG_REMINDER_INTERVAL_HOURS = intPreferencesKey("bg_reminder_interval_hours")
        private val KEY_SPLIT_REMINDER_TIMESTAMPS = stringPreferencesKey("split_reminder_notified_timestamps")
        private val KEY_DEFAULT_UPI_ID = stringPreferencesKey("default_upi_id")
    }
}
