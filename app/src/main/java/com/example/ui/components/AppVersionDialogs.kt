package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BuildCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.theme.VaultTheme
import com.example.version.AppReleaseConfig
import com.example.version.AppUpdateStatus

/**
 * Full-screen lock shown when Firestore `app_config/android.maintenanceMode` is true.
 */
@Composable
fun MaintenanceLockScreen(
    config: AppReleaseConfig,
    isChecking: Boolean,
    onRetryCheck: () -> Unit
) {
    val vaultColors = VaultTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .testTag("maintenance_lock_screen"),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            VaultCard(
                elevated = true,
                accentBorder = vaultColors.warning.copy(alpha = 0.45f),
                modifier = Modifier.widthIn(max = 460.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = vaultColors.warning.copy(alpha = 0.14f),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.BuildCircle,
                                contentDescription = "Maintenance in progress",
                                tint = vaultColors.warning,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                    Text(
                        text = "Scheduled Maintenance",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = config.maintenanceMessage.ifBlank {
                            "VaultLedger is temporarily undergoing an upgrade to keep your data safe and fast. Please check back shortly."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    VaultPrimaryButton(
                        text = if (isChecking) "Checking..." else "Check Again",
                        icon = if (isChecking) null else Icons.Filled.Refresh,
                        enabled = !isChecking,
                        onClick = onRetryCheck,
                        minHeight = 48.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("maintenance_check_again_button")
                    )
                }
            }
        }
    }
}

/**
 * Non-dismissible gate shown when `currentVersionCode < minSupportedVersionCode`
 * or when `forceUpdate` is enabled for a newer version.
 */
@Composable
fun ForceUpdateScreen(
    currentVersionName: String,
    currentVersionCode: Int,
    config: AppReleaseConfig,
    isChecking: Boolean,
    onOpenUpdateUrl: () -> Unit,
    onRetryCheck: () -> Unit
) {
    val vaultColors = VaultTheme.colors
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding()
            .testTag("force_update_screen"),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp),
            contentAlignment = Alignment.Center
        ) {
            VaultCard(
                elevated = true,
                accentBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                modifier = Modifier.widthIn(max = 460.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.SystemUpdate,
                                contentDescription = "Required app update",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                    Text(
                        text = "Update Required",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "A newer version of VaultLedger is required to stay compatible with the latest security and cloud rules.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = vaultColors.surfaceElevated,
                        border = BorderStroke(1.dp, vaultColors.borderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text(
                                    text = "Installed",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "v$currentVersionName ($currentVersionCode)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Latest",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "v${config.latestVersionName} (${config.latestVersionCode})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }

                    if (config.releaseNotes.isNotEmpty()) {
                        ReleaseNotesBulletBox(
                            title = "What's in v${config.latestVersionName}",
                            notes = config.releaseNotes
                        )
                    }

                    VaultPrimaryButton(
                        text = "Update Now",
                        icon = Icons.Filled.SystemUpdate,
                        onClick = onOpenUpdateUrl,
                        minHeight = 48.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("force_update_now_button")
                    )
                    VaultOutlinedButton(
                        text = if (isChecking) "Checking..." else "Check Again",
                        icon = if (isChecking) null else Icons.Filled.Refresh,
                        enabled = !isChecking,
                        onClick = onRetryCheck,
                        minHeight = 48.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("force_update_recheck_button")
                    )
                }
            }
        }
    }
}

/**
 * Dismissible prompt shown when a newer backward-compatible version is available.
 */
@Composable
fun OptionalUpdateDialog(
    currentVersionName: String,
    config: AppReleaseConfig,
    onUpdateNow: () -> Unit,
    onLater: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onLater,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.testTag("optional_update_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.SystemUpdate,
                            contentDescription = "Update available",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Update Available",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "v$currentVersionName → v${config.latestVersionName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "A new version of VaultLedger is ready with improvements and security updates.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (config.releaseNotes.isNotEmpty()) {
                    ReleaseNotesBulletBox(
                        title = "Release Highlights",
                        notes = config.releaseNotes
                    )
                }
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Update",
                icon = Icons.Filled.SystemUpdate,
                onClick = onUpdateNow,
                minHeight = 48.dp,
                modifier = Modifier.testTag("optional_update_confirm_button")
            )
        },
        dismissButton = {
            TextButton(
                onClick = onLater,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("optional_update_later_button")
            ) {
                Text("Later")
            }
        }
    )
}

/**
 * Calm modal displaying highlights for the currently installed app version.
 * Shown automatically once after an upgrade, or manually from Vault & Security -> App Version.
 */
@Composable
fun WhatsNewDialog(
    versionName: String,
    versionCode: Int,
    notes: List<String>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.testTag("whats_new_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    modifier = Modifier.size(42.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.NewReleases,
                            contentDescription = "What's new in this update",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "What's New",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "VaultLedger v$versionName (Build $versionCode)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                ReleaseNotesBulletBox(
                    title = "Included in this release",
                    notes = notes
                )
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Got it",
                onClick = onDismiss,
                minHeight = 48.dp,
                modifier = Modifier.testTag("whats_new_dismiss_button")
            )
        }
    )
}

/**
 * Compact App Version & Update Status card displayed inside Vault & Security.
 */
@Composable
fun AppVersionCard(
    currentVersionName: String,
    currentVersionCode: Int,
    config: AppReleaseConfig?,
    updateStatus: AppUpdateStatus,
    isChecking: Boolean,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateUrl: () -> Unit,
    onShowWhatsNew: () -> Unit,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    val hasUpdate = updateStatus == AppUpdateStatus.OPTIONAL_UPDATE || updateStatus == AppUpdateStatus.FORCE_UPDATE
    val badgeLabel = when (updateStatus) {
        AppUpdateStatus.UP_TO_DATE -> "Up to date"
        AppUpdateStatus.OPTIONAL_UPDATE -> "v${config?.latestVersionName.orEmpty()} ready"
        AppUpdateStatus.FORCE_UPDATE -> "Required"
        AppUpdateStatus.MAINTENANCE -> "Maintenance"
    }
    val badgeTint = when (updateStatus) {
        AppUpdateStatus.UP_TO_DATE -> vaultColors.positive
        AppUpdateStatus.OPTIONAL_UPDATE -> MaterialTheme.colorScheme.primary
        AppUpdateStatus.FORCE_UPDATE -> MaterialTheme.colorScheme.error
        AppUpdateStatus.MAINTENANCE -> vaultColors.warning
    }
    val badgeIcon = when (updateStatus) {
        AppUpdateStatus.UP_TO_DATE -> Icons.Filled.Verified
        AppUpdateStatus.OPTIONAL_UPDATE, AppUpdateStatus.FORCE_UPDATE -> Icons.Filled.SystemUpdate
        AppUpdateStatus.MAINTENANCE -> Icons.Filled.BuildCircle
    }

    VaultCard(modifier = modifier.testTag("app_version_card")) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(VaultTheme.metrics.cardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "App Version & Updates",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "VaultLedger v$currentVersionName (Build $currentVersionCode)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                VaultStatusBadge(
                    label = badgeLabel,
                    tint = badgeTint,
                    icon = badgeIcon
                )
            }

            if (hasUpdate && config != null) {
                VaultPrimaryButton(
                    text = "Update to v${config.latestVersionName}",
                    icon = Icons.Filled.SystemUpdate,
                    onClick = onOpenUpdateUrl,
                    minHeight = 48.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vault_update_now_button")
                )
            }

            ResponsiveButtonPair(
                first = { btnModifier ->
                    VaultOutlinedButton(
                        text = if (isChecking) "Checking..." else "Check Updates",
                        icon = if (isChecking) null else Icons.Filled.Refresh,
                        enabled = !isChecking,
                        onClick = onCheckForUpdates,
                        minHeight = 48.dp,
                        modifier = btnModifier.testTag("check_app_updates_button")
                    )
                },
                second = { btnModifier ->
                    VaultOutlinedButton(
                        text = "What's New",
                        icon = Icons.Filled.NewReleases,
                        onClick = onShowWhatsNew,
                        minHeight = 48.dp,
                        modifier = btnModifier.testTag("open_whats_new_button")
                    )
                }
            )

            if (isChecking) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Checking remote release status...",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ReleaseNotesBulletBox(
    title: String,
    notes: List<String>
) {
    val vaultColors = VaultTheme.colors
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = vaultColors.surfaceElevated,
        border = BorderStroke(1.dp, vaultColors.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            notes.forEach { note ->
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 6.dp)
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
