package com.example.version

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import java.net.URI
import java.util.Locale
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
        const val ALLOWED_UPDATE_HOST = "github.com"
        const val ALLOWED_RELEASES_PATH = "/Aditya11o/VaultLedger/releases"
        const val DEFAULT_UPDATE_URL = "https://github.com/Aditya11o/VaultLedger/releases/latest"
        private const val STANDARD_HTTPS_PORT = 443

        fun fromSnapshot(snapshot: DocumentSnapshot): AppReleaseConfig? {
            if (!snapshot.exists()) return null
            return fromFields(exists = true, fields = snapshot.data.orEmpty())
        }

        internal fun fromFields(exists: Boolean, fields: Map<String, Any?>): AppReleaseConfig? {
            if (!exists) return null
            val latestCode = (fields["latestVersionCode"].asLongOrNull() ?: 1L).toInt().coerceAtLeast(1)
            val minCode = (fields["minSupportedVersionCode"].asLongOrNull() ?: 1L).toInt().coerceAtLeast(1)
            val latestName = (fields["latestVersionName"] as? String)?.trim().orEmpty().ifBlank { "1.0" }
            val force = (fields["forceUpdate"] as? Boolean) ?: false
            val maintenance = (fields["maintenanceMode"] as? Boolean) ?: false
            val maintMsg = (fields["maintenanceMessage"] as? String)?.trim().orEmpty().take(300)
            val rawNotes = fields["releaseNotes"]
            val notes = if (rawNotes is List<*>) {
                rawNotes.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() }?.take(140) }
                    .take(10)
            } else {
                emptyList()
            }
            val rawUrl = (fields["updateUrl"] as? String)?.trim().orEmpty()
            val safeUrl = sanitizeUpdateUrl(rawUrl)
            val updatedAtMs = fields["updatedAtMs"].asLongOrNull() ?: 0L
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

        private fun Any?.asLongOrNull(): Long? = when (this) {
            is Long -> this
            is Int -> this.toLong()
            else -> null
        }

        internal fun isAllowedUpdateUrl(raw: String): Boolean {
            if (raw.isEmpty()) return false
            if (raw.any { it <= ' ' || it == '\u007f' || it == '\\' }) return false

            val uri = runCatching { URI(raw) }.getOrNull() ?: return false
            if (uri.isOpaque) return false
            if (!uri.scheme.equals("https", ignoreCase = true)) return false

            val rawAuthority = uri.rawAuthority ?: return false
            if (uri.rawUserInfo != null || rawAuthority.contains('@')) return false
            if (uri.port != -1 && uri.port != STANDARD_HTTPS_PORT) return false

            val host = uri.host ?: return false
            if (!host.equals(ALLOWED_UPDATE_HOST, ignoreCase = true)) return false

            val authorityAllowed = rawAuthority.equals(ALLOWED_UPDATE_HOST, ignoreCase = true) ||
                rawAuthority.equals("$ALLOWED_UPDATE_HOST:$STANDARD_HTTPS_PORT", ignoreCase = true)
            if (!authorityAllowed) return false

            val rawPath = uri.rawPath ?: return false
            if (rawPath != ALLOWED_RELEASES_PATH && !rawPath.startsWith("$ALLOWED_RELEASES_PATH/")) {
                return false
            }
            if (rawPath.contains("//")) return false

            val lowerRawPath = rawPath.lowercase(Locale.ROOT)
            if (lowerRawPath.contains("%2e") || lowerRawPath.contains("%2f") || lowerRawPath.contains("%5c")) {
                return false
            }

            val decodedPath = uri.path ?: return false
            if (decodedPath.any { it < ' ' || it == '\u007f' || it == '\\' }) return false
            if (decodedPath.split('/').any { it == "." || it == ".." }) return false

            return true
        }

        fun sanitizeUpdateUrl(raw: String): String {
            val trimmed = raw.trim()
            return if (isAllowedUpdateUrl(trimmed)) trimmed else DEFAULT_UPDATE_URL
        }
    }
}

enum class AppUpdateStatus {
    UP_TO_DATE,
    OPTIONAL_UPDATE,
    FORCE_UPDATE,
    MAINTENANCE;

    val blocksBackgroundActivity: Boolean
        get() = this == MAINTENANCE || this == FORCE_UPDATE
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
        if (!AppReleaseConfig.isAllowedUpdateUrl(safeUrl)) return false
        val uri = runCatching { Uri.parse(safeUrl) }.getOrNull() ?: return false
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
