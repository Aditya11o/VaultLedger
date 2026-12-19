package com.example.version

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.tasks.await

/**
 * Remote app release & maintenance configuration read from Firestore `app_config/android`.
 * Client writes are forbidden in `firestore.rules`; update via Firebase Console / Admin SDK.
 */
data class AppReleaseConfig(
    val latestVersionCode: Int = 1,
    val latestVersionName: String = "1.0",
    val minSupportedVersionCode: Int = 1,
    val forceUpdate: Boolean = false,
    val maintenanceMode: Boolean = false,
    val maintenanceMessage: String = "",
    val releaseNotes: List<String> = emptyList(),
    val updateUrl: String = DEFAULT_UPDATE_URL,
    val updatedAtMs: Long = 0L
) {
    companion object {
        const val COLLECTION_PATH = "app_config"
        const val ANDROID_DOC_ID = "android"
        const val DEFAULT_UPDATE_URL = "https://github.com/Aditya11o/VaultLedger/releases/latest"

        fun fromSnapshot(snapshot: DocumentSnapshot): AppReleaseConfig? {
            if (!snapshot.exists()) return null
            val latestCode = (snapshot.getLong("latestVersionCode") ?: 1L).toInt().coerceAtLeast(1)
            val minCode = (snapshot.getLong("minSupportedVersionCode") ?: 1L).toInt().coerceAtLeast(1)
            val latestName = snapshot.getString("latestVersionName")?.trim().orEmpty().ifBlank { "1.0" }
            val force = snapshot.getBoolean("forceUpdate") ?: false
            val maintenance = snapshot.getBoolean("maintenanceMode") ?: false
            val maintMsg = snapshot.getString("maintenanceMessage")?.trim().orEmpty().take(300)
            val rawNotes = snapshot.get("releaseNotes")
            val notes = if (rawNotes is List<*>) {
                rawNotes.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() }?.take(140) }
                    .take(10)
            } else {
                emptyList()
            }
            val rawUrl = snapshot.getString("updateUrl")?.trim().orEmpty()
            val safeUrl = sanitizeUpdateUrl(rawUrl)
            val updatedAtMs = snapshot.getLong("updatedAtMs") ?: 0L
            return AppReleaseConfig(
                latestVersionCode = latestCode,
                latestVersionName = latestName,
                minSupportedVersionCode = minCode,
                forceUpdate = force,
                maintenanceMode = maintenance,
                maintenanceMessage = maintMsg,
                releaseNotes = notes,
                updateUrl = safeUrl,
                updatedAtMs = updatedAtMs
            )
        }

        fun sanitizeUpdateUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return DEFAULT_UPDATE_URL
            val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return DEFAULT_UPDATE_URL
            val scheme = uri.scheme?.lowercase().orEmpty()
            return if (scheme == "https" && !uri.host.isNullOrBlank()) {
                trimmed
            } else {
                DEFAULT_UPDATE_URL
            }
        }
    }
}

enum class AppUpdateStatus {
    UP_TO_DATE,
    OPTIONAL_UPDATE,
    FORCE_UPDATE,
    MAINTENANCE
}

object AppVersionEvaluator {
    fun evaluate(currentVersionCode: Int, config: AppReleaseConfig?): AppUpdateStatus {
        if (config == null) return AppUpdateStatus.UP_TO_DATE
        if (config.maintenanceMode) return AppUpdateStatus.MAINTENANCE
        if (currentVersionCode < config.minSupportedVersionCode) return AppUpdateStatus.FORCE_UPDATE
        if (config.forceUpdate && currentVersionCode < config.latestVersionCode) return AppUpdateStatus.FORCE_UPDATE
        if (currentVersionCode < config.latestVersionCode) return AppUpdateStatus.OPTIONAL_UPDATE
        return AppUpdateStatus.UP_TO_DATE
    }
}

/**
 * Curated local release highlights displayed in "What's New" after an app upgrade
 * or when tapped in Vault & Security -> App Version.
 */
object AppReleaseNotesCatalog {
    fun highlightsFor(versionName: String): List<String> = listOf(
        "Cleaner Home view with a dedicated Plan & Tools switcher for accounts, goals, bills, CSV import, and FX rates.",
        "Group Spaces upgrades: scrolling group switcher, rename/archive, member management, expense reversals, and counterparty settlement confirmation.",
        "Encrypted HD chat photos with pinch-to-zoom viewer, one-tap receipt scanning, unread divider, jump-to-bottom button, and emoji picker.",
        "Interactive Analytics charts with drill-down sheets, 6-month cashflow trend, automatic overrun checks, and due recurring bill reminders.",
        "Post-login backup passphrase onboarding, sync recovery diagnostics, and remote app version control."
    )

    fun launchUpdateUrl(context: Context, rawUrl: String): Boolean {
        val safeUrl = AppReleaseConfig.sanitizeUpdateUrl(rawUrl)
        val uri = runCatching { Uri.parse(safeUrl) }.getOrNull() ?: return false
        if (uri.scheme?.lowercase() != "https" || uri.host.isNullOrBlank()) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }
}

interface AppConfigDataSource {
    fun observeAndroidConfig(): Flow<AppReleaseConfig?>
    suspend fun fetchAndroidConfigOnce(): Result<AppReleaseConfig?>
}

object NoOpAppConfigDataSource : AppConfigDataSource {
    override fun observeAndroidConfig(): Flow<AppReleaseConfig?> = emptyFlow()
    override suspend fun fetchAndroidConfigOnce(): Result<AppReleaseConfig?> = Result.success(null)
}

class FirestoreAppConfigRepository(
    private val firestore: FirebaseFirestore
) : AppConfigDataSource {

    private fun configDoc() = firestore
        .collection(AppReleaseConfig.COLLECTION_PATH)
        .document(AppReleaseConfig.ANDROID_DOC_ID)

    override fun observeAndroidConfig(): Flow<AppReleaseConfig?> = callbackFlow {
        val registration = configDoc().addSnapshotListener { snapshot, error ->
            if (error != null) {
                // Config document is optional; swallow missing/permission errors quietly
                // so normal app operation is never disrupted.
                return@addSnapshotListener
            }
            if (snapshot != null) {
                trySend(AppReleaseConfig.fromSnapshot(snapshot))
            }
        }
        awaitClose { registration.remove() }
    }

    override suspend fun fetchAndroidConfigOnce(): Result<AppReleaseConfig?> = runCatching {
        val snapshot = configDoc().get().await()
        AppReleaseConfig.fromSnapshot(snapshot)
    }
}
