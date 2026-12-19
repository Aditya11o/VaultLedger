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

    val showOnlineStatusFlow: Flow<Boolean> = context.vaultPrefsDataStore.data.map { prefs ->
        prefs[KEY_CHAT_SHOW_ONLINE] ?: true
    }

    val showLastSeenFlow: Flow<Boolean> = context.vaultPrefsDataStore.data.map { prefs ->
        prefs[KEY_CHAT_SHOW_LAST_SEEN] ?: true
    }

    val chatNotificationsEnabledFlow: Flow<Boolean> = context.vaultPrefsDataStore.data.map { prefs ->
        prefs[KEY_CHAT_NOTIFICATIONS_ENABLED] ?: true
    }

    val widgetShowAmountsFlow: Flow<Boolean> = context.vaultPrefsDataStore.data.map { prefs ->
        prefs[KEY_WIDGET_SHOW_AMOUNTS] ?: true
    }

    val customFxRatesRawFlow: Flow<String> = context.vaultPrefsDataStore.data.map { prefs ->
        prefs[KEY_CUSTOM_FX_RATES].orEmpty()
    }

    val keyBackupOnboardingDismissedUidsFlow: Flow<Set<String>> = context.vaultPrefsDataStore.data.map { prefs ->
        prefs[KEY_BACKUP_ONBOARDING_DISMISSED_UIDS]
            .orEmpty()
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
    }

    val lastSeenVersionCodeFlow: Flow<Int> = context.vaultPrefsDataStore.data.map { prefs ->
        prefs[KEY_LAST_SEEN_VERSION_CODE] ?: 0
    }

    val dismissedUpdateVersionCodeFlow: Flow<Int> = context.vaultPrefsDataStore.data.map { prefs ->
        prefs[KEY_DISMISSED_UPDATE_VERSION_CODE] ?: 0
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

    suspend fun setShowOnlineStatus(enabled: Boolean) {
        context.vaultPrefsDataStore.edit { prefs ->
            prefs[KEY_CHAT_SHOW_ONLINE] = enabled
        }
    }

    suspend fun setShowLastSeen(enabled: Boolean) {
        context.vaultPrefsDataStore.edit { prefs ->
            prefs[KEY_CHAT_SHOW_LAST_SEEN] = enabled
        }
    }

    suspend fun setChatNotificationsEnabled(enabled: Boolean) {
        context.vaultPrefsDataStore.edit { prefs ->
            prefs[KEY_CHAT_NOTIFICATIONS_ENABLED] = enabled
        }
    }

    suspend fun setWidgetShowAmounts(showAmounts: Boolean) {
        context.vaultPrefsDataStore.edit { prefs ->
            prefs[KEY_WIDGET_SHOW_AMOUNTS] = showAmounts
        }
    }

    suspend fun setCustomFxRatesRaw(serialized: String) {
        val clean = serialized.trim().take(512)
        context.vaultPrefsDataStore.edit { prefs ->
            if (clean.isEmpty()) {
                prefs.remove(KEY_CUSTOM_FX_RATES)
            } else {
                prefs[KEY_CUSTOM_FX_RATES] = clean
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

    suspend fun markKeyBackupOnboardingDismissed(uid: String) {
        val clean = uid.trim().replace(",", "")
        if (clean.isEmpty()) return
        context.vaultPrefsDataStore.edit { prefs ->
            val current = prefs[KEY_BACKUP_ONBOARDING_DISMISSED_UIDS]
                .orEmpty()
                .split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toMutableSet()
            current.add(clean)
            prefs[KEY_BACKUP_ONBOARDING_DISMISSED_UIDS] = current.take(20).joinToString(",")
        }
    }

    suspend fun setLastSeenVersionCode(versionCode: Int) {
        if (versionCode <= 0) return
        context.vaultPrefsDataStore.edit { prefs ->
            prefs[KEY_LAST_SEEN_VERSION_CODE] = versionCode
        }
    }

    suspend fun setDismissedUpdateVersionCode(versionCode: Int) {
        if (versionCode <= 0) return
        context.vaultPrefsDataStore.edit { prefs ->
            prefs[KEY_DISMISSED_UPDATE_VERSION_CODE] = versionCode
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
        private val KEY_CHAT_SHOW_ONLINE = booleanPreferencesKey("chat_show_online_status")
        private val KEY_CHAT_SHOW_LAST_SEEN = booleanPreferencesKey("chat_show_last_seen")
        private val KEY_CHAT_NOTIFICATIONS_ENABLED = booleanPreferencesKey("chat_notifications_enabled")
        private val KEY_WIDGET_SHOW_AMOUNTS = booleanPreferencesKey("widget_show_amounts")
        private val KEY_CUSTOM_FX_RATES = stringPreferencesKey("custom_fx_rates_raw")
        private val KEY_BACKUP_ONBOARDING_DISMISSED_UIDS = stringPreferencesKey("backup_onboarding_dismissed_uids")
        private val KEY_LAST_SEEN_VERSION_CODE = intPreferencesKey("last_seen_version_code")
        private val KEY_DISMISSED_UPDATE_VERSION_CODE = intPreferencesKey("dismissed_update_version_code")
    }
}
