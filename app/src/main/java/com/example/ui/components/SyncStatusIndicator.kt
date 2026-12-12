package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.firebase.VaultSyncPhase
import com.example.firebase.VaultSyncStatus

private data class SyncVisualSpec(
    val shortLabel: String,
    val bannerTitle: String,
    val bannerSubtitle: String,
    val icon: ImageVector,
    val heroTint: Color
)

private fun visualSpecFor(syncStatus: VaultSyncStatus): SyncVisualSpec {
    return when (syncStatus.phase) {
        VaultSyncPhase.ONLINE -> SyncVisualSpec(
            shortLabel = "Online",
            bannerTitle = "Cloud Synced",
            bannerSubtitle = "All vault records are up to date with the server.",
            icon = Icons.Filled.CloudDone,
            heroTint = Color(0xFF60A5FA)
        )

        VaultSyncPhase.SYNCING -> SyncVisualSpec(
            shortLabel = "Syncing",
            bannerTitle = if (syncStatus.retryingStreamCount > 0) "Reconnecting to Vault..." else "Syncing Vault...",
            bannerSubtitle = syncStatus.errorMessage ?: "Refreshing real-time data from cloud.",
            icon = Icons.Filled.CloudSync,
            heroTint = Color(0xFF38BDF8)
        )

        VaultSyncPhase.OFFLINE_CACHED -> SyncVisualSpec(
            shortLabel = "Offline · Cached",
            bannerTitle = "Offline Mode (Cached Data)",
            bannerSubtitle = "Showing locally cached vault data. Sync will resume automatically when online.",
            icon = Icons.Filled.CloudOff,
            heroTint = Color(0xFFFBBF24)
        )

        VaultSyncPhase.PENDING_WRITES -> SyncVisualSpec(
            shortLabel = "Pending Sync",
            bannerTitle = "Local Changes Pending Upload",
            bannerSubtitle = "Your latest edits are saved on-device and awaiting server confirmation.",
            icon = Icons.Filled.CloudUpload,
            heroTint = Color(0xFFA78BFA)
        )

        VaultSyncPhase.SYNC_ERROR -> SyncVisualSpec(
            shortLabel = "Sync Error",
            bannerTitle = if (syncStatus.isPermanentError) "Sync Paused" else "Cloud Sync Interrupted",
            bannerSubtitle = syncStatus.errorMessage ?: "Unable to refresh real-time cloud updates.",
            icon = Icons.Filled.SyncProblem,
            heroTint = Color(0xFFFB7185)
        )
    }
}

/**
 * Hero card status pill replacing the static "Cloud Synced" pill with live [VaultSyncStatus].
 */
@Composable
fun SyncStatusHeroPill(
    syncStatus: VaultSyncStatus,
    onRetryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spec = visualSpecFor(syncStatus)
    val clickableModifier = if (
        syncStatus.phase == VaultSyncPhase.SYNC_ERROR ||
        syncStatus.phase == VaultSyncPhase.OFFLINE_CACHED
    ) {
        modifier.clickable(onClick = onRetryClick)
    } else {
        modifier
    }
    Box(modifier = clickableModifier.testTag("hero_sync_status_pill")) {
        SecurityPill(
            label = spec.shortLabel,
            icon = spec.icon,
            tint = spec.heroTint
        )
    }
}

/**
 * Compact global sync status strip rendered only when the vault is offline, has pending writes,
 * or encountered a sync error, giving the user clear visibility and a one-tap Retry action.
 */
@Composable
fun SyncStatusBanner(
    syncStatus: VaultSyncStatus,
    onRetryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (syncStatus.phase == VaultSyncPhase.ONLINE || syncStatus.phase == VaultSyncPhase.SYNCING) {
        return
    }
    val spec = visualSpecFor(syncStatus)
    val isError = syncStatus.phase == VaultSyncPhase.SYNC_ERROR
    val containerColor = if (isError) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.92f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.95f)
    }
    val contentColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = if (isError) {
        MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
    } else {
        spec.heroTint.copy(alpha = 0.45f)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VaultSpacing.ScreenHorizontal, vertical = 6.dp)
            .testTag("global_sync_status_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = spec.bannerTitle,
                tint = if (isError) MaterialTheme.colorScheme.error else spec.heroTint,
                modifier = Modifier.size(20.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = spec.bannerTitle,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = spec.bannerSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.88f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onRetryClick,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("sync_retry_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = "Retry cloud sync",
                    tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }
        }
    }
}
