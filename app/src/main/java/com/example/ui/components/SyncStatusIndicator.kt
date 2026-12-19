package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.firebase.VaultSyncPhase
import com.example.firebase.VaultSyncStatus
import com.example.firebase.lastKnownAppCheckAvailability
import com.example.firebase.lastKnownAppCheckFailureReason
import com.example.ui.animation.LoadingAnimation
import com.example.ui.animation.SuccessAnimation
import com.example.ui.animation.VaultLottieAnimation
import com.example.ui.animation.VaultLottieAsset
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.VaultTheme
import kotlinx.coroutines.delay

private data class SyncVisualSpec(
    val shortLabel: String,
    val bannerTitle: String,
    val bannerSubtitle: String,
    val icon: ImageVector,
    val heroTint: Color,
    val shouldPulse: Boolean
)

private fun visualSpecFor(syncStatus: VaultSyncStatus): SyncVisualSpec {
    return when (syncStatus.phase) {
        VaultSyncPhase.ONLINE -> SyncVisualSpec(
            shortLabel = "Live Sync",
            bannerTitle = "Synced",
            bannerSubtitle = "Your finances are up to date.",
            icon = Icons.Filled.CloudDone,
            heroTint = Color(0xFF36C98F),
            shouldPulse = true
        )

        VaultSyncPhase.SYNCING -> SyncVisualSpec(
            shortLabel = "Syncing",
            bannerTitle = if (syncStatus.retryingStreamCount > 0) "Reconnecting..." else "Syncing...",
            bannerSubtitle = syncStatus.errorMessage ?: "Updating your latest activity.",
            icon = Icons.Filled.CloudSync,
            heroTint = Color(0xFF5EA2FF),
            shouldPulse = true
        )

        VaultSyncPhase.OFFLINE_CACHED -> SyncVisualSpec(
            shortLabel = "Offline",
            bannerTitle = "Offline Mode",
            bannerSubtitle = "Showing saved data. Changes will sync when you are back online.",
            icon = Icons.Filled.CloudOff,
            heroTint = Color(0xFFF2B94B),
            shouldPulse = false
        )

        VaultSyncPhase.PENDING_WRITES -> SyncVisualSpec(
            shortLabel = "Saving",
            bannerTitle = "Pending Upload",
            bannerSubtitle = "Saving your latest changes...",
            icon = Icons.Filled.CloudUpload,
            heroTint = Color(0xFFA78BFA),
            shouldPulse = true
        )

        VaultSyncPhase.SYNC_ERROR -> SyncVisualSpec(
            shortLabel = "Sync Issue",
            bannerTitle = if (syncStatus.isPermanentError) "Sync Paused" else "Sync Interrupted",
            bannerSubtitle = syncStatus.errorMessage ?: "Unable to refresh latest updates.",
            icon = Icons.Filled.SyncProblem,
            heroTint = Color(0xFFF16B70),
            shouldPulse = false
        )
    }
}

private fun requiresAuthOrDiagnosticFlow(syncStatus: VaultSyncStatus): Boolean {
    if (syncStatus.phase != VaultSyncPhase.SYNC_ERROR) return false
    if (syncStatus.isPermanentError) return true
    val code = syncStatus.diagnosticCode.orEmpty().uppercase()
    return code.contains("PERMISSION_DENIED") ||
        code.contains("UNAUTHENTICATED") ||
        lastKnownAppCheckAvailability() == false
}

/**
 * Sleek hero card status pill displaying live [VaultSyncStatus] with subtle pulsing indicator.
 */
@Composable
fun SyncStatusHeroPill(
    syncStatus: VaultSyncStatus,
    onRetryClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spec = visualSpecFor(syncStatus)
    val transition = rememberInfiniteTransition(label = "sync_dot_pulse")
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200),
            repeatMode = RepeatMode.Reverse
        ),
        label = "sync_dot_alpha"
    )
    val clickableModifier = if (
        syncStatus.phase == VaultSyncPhase.SYNC_ERROR ||
        syncStatus.phase == VaultSyncPhase.OFFLINE_CACHED
    ) {
        modifier.clickable(onClick = onRetryClick)
    } else {
        modifier
    }

    Surface(
        modifier = clickableModifier.testTag("hero_sync_status_pill"),
        shape = CircleShape,
        color = spec.heroTint.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, spec.heroTint.copy(alpha = 0.34f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (syncStatus.phase == VaultSyncPhase.SYNCING || syncStatus.phase == VaultSyncPhase.PENDING_WRITES) {
                LoadingAnimation(
                    asset = VaultLottieAsset.CLOUD_SYNC,
                    size = 14.dp,
                    tintOverride = spec.heroTint
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(spec.heroTint.copy(alpha = if (spec.shouldPulse) pulseAlpha else 1f))
                )
            }
            Text(
                text = spec.shortLabel,
                style = MaterialTheme.typography.labelMedium,
                color = spec.heroTint,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Compact global sync status strip rendered when the vault is offline, has pending writes,
 * or encountered a sync error, with direct diagnostic/re-auth recovery for permission or
 * App Check errors instead of a generic Retry button.
 */
@Composable
fun SyncStatusBanner(
    syncStatus: VaultSyncStatus,
    onRetryClick: () -> Unit,
    onRefreshSessionClick: () -> Unit = onRetryClick,
    onSignOutAndReauthClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var previousPhase by remember { mutableStateOf(syncStatus.phase) }
    var showSyncedConfirmation by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }

    LaunchedEffect(syncStatus.phase) {
        val recoveredToOnline = syncStatus.phase == VaultSyncPhase.ONLINE &&
            previousPhase != VaultSyncPhase.ONLINE
        previousPhase = syncStatus.phase
        if (recoveredToOnline) {
            showSyncedConfirmation = true
            showDiagnosticsDialog = false
            delay(2400L)
            showSyncedConfirmation = false
        } else if (syncStatus.phase != VaultSyncPhase.ONLINE) {
            showSyncedConfirmation = false
        }
    }

    val needsDiagnosis = requiresAuthOrDiagnosticFlow(syncStatus)
    val visible = (syncStatus.phase != VaultSyncPhase.ONLINE && syncStatus.phase != VaultSyncPhase.SYNCING) ||
        showSyncedConfirmation
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(),
        exit = shrinkVertically() + fadeOut()
    ) {
        val spec = visualSpecFor(syncStatus)
        val isError = syncStatus.phase == VaultSyncPhase.SYNC_ERROR
        val isOnlineConfirm = syncStatus.phase == VaultSyncPhase.ONLINE
        val vaultColors = VaultTheme.colors
        val containerColor = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            vaultColors.surfaceElevated
        }
        val contentColor = if (isError) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onSurface
        }
        val borderColor = if (isError) {
            MaterialTheme.colorScheme.error.copy(alpha = 0.42f)
        } else {
            spec.heroTint.copy(alpha = 0.42f)
        }

        Surface(
            shape = RoundedCornerShape(14.dp),
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = VaultSpacing.ScreenHorizontal, vertical = 6.dp)
                .then(
                    if (needsDiagnosis) {
                        Modifier.clickable { showDiagnosticsDialog = true }
                    } else {
                        Modifier
                    }
                )
                .testTag("global_sync_status_banner")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = if (isOnlineConfirm) 12.dp else 6.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    modifier = Modifier.size(34.dp),
                    shape = RoundedCornerShape(10.dp),
                    color = spec.heroTint.copy(alpha = 0.14f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        when (syncStatus.phase) {
                            VaultSyncPhase.ONLINE -> SuccessAnimation(
                                size = 24.dp,
                                tintOverride = spec.heroTint,
                                contentDescription = spec.bannerTitle
                            )
                            VaultSyncPhase.SYNCING, VaultSyncPhase.PENDING_WRITES -> LoadingAnimation(
                                asset = VaultLottieAsset.CLOUD_SYNC,
                                size = 24.dp,
                                tintOverride = spec.heroTint,
                                contentDescription = spec.bannerTitle
                            )
                            VaultSyncPhase.OFFLINE_CACHED -> VaultLottieAnimation(
                                asset = VaultLottieAsset.OFFLINE_STATUS,
                                size = 24.dp,
                                tintOverride = spec.heroTint,
                                contentDescription = spec.bannerTitle
                            )
                            VaultSyncPhase.SYNC_ERROR -> VaultLottieAnimation(
                                asset = VaultLottieAsset.ERROR_ALERT,
                                size = 24.dp,
                                tintOverride = MaterialTheme.colorScheme.error,
                                contentDescription = spec.bannerTitle
                            )
                        }
                    }
                }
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
                        text = if (needsDiagnosis) {
                            "Account or app verification needs attention. Tap Fix to inspect & recover."
                        } else {
                            spec.bannerSubtitle
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.82f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!isOnlineConfirm) {
                    TextButton(
                        onClick = {
                            if (needsDiagnosis) showDiagnosticsDialog = true else onRetryClick()
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag(if (needsDiagnosis) "sync_diagnose_button" else "sync_retry_button")
                    ) {
                        Icon(
                            imageVector = if (needsDiagnosis) Icons.Filled.Build else Icons.Filled.Refresh,
                            contentDescription = if (needsDiagnosis) "Diagnose sync issue" else "Retry cloud sync",
                            tint = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (needsDiagnosis) "Fix" else "Retry",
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
    }

    if (showDiagnosticsDialog) {
        SyncDiagnosticsDialog(
            syncStatus = syncStatus,
            onRefreshSession = {
                showDiagnosticsDialog = false
                onRefreshSessionClick()
            },
            onSignOutAndReauth = onSignOutAndReauthClick?.let { callback ->
                {
                    showDiagnosticsDialog = false
                    callback()
                }
            },
            onDismiss = { showDiagnosticsDialog = false }
        )
    }
}

/**
 * Direct diagnostic & recovery modal for Firestore permission, sign-in expiry,
 * or App Check verification failures ("Sync Paused"). Never exposes secrets or tokens.
 */
@Composable
fun SyncDiagnosticsDialog(
    syncStatus: VaultSyncStatus,
    onRefreshSession: () -> Unit,
    onSignOutAndReauth: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val vaultColors = VaultTheme.colors
    val clipboard = LocalClipboardManager.current
    val appCheckReady = lastKnownAppCheckAvailability()
    val appCheckReason = lastKnownAppCheckFailureReason()
    val code = syncStatus.diagnosticCode.orEmpty().ifBlank { "UNKNOWN" }

    val guidance = when {
        code.contains("UNAUTHENTICATED", ignoreCase = true) ->
            "Your sign-in session expired. Refresh your session or sign in again to resume syncing."
        appCheckReady == false ->
            "App verification could not confirm this build (${appCheckReason ?: "temporarily unavailable"}). Refresh your session or check your network connection."
        code.contains("PERMISSION_DENIED", ignoreCase = true) ->
            "Access was denied by cloud rules for ${syncStatus.failedOperation ?: "your account"}. Refreshing your sign-in session or signing back in usually resolves this."
        else ->
            syncStatus.errorMessage ?: "Cloud sync paused while verifying your session."
    }

    val summaryText = remember(syncStatus, appCheckReady, appCheckReason) {
        buildString {
            appendLine("VaultLedger Sync Diagnostics")
            appendLine("Code: $code")
            appendLine("Operation: ${syncStatus.failedOperation ?: "Unknown"}")
            appendLine("Network: ${if (syncStatus.isNetworkAvailable) "Online" else "Offline"}")
            appendLine(
                "App Verification: ${
                    when (appCheckReady) {
                        true -> "Ready"
                        false -> "Unavailable (${appCheckReason ?: "unknown"})"
                        null -> "Checking"
                    }
                }"
            )
        }.trim()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        modifier = Modifier.testTag("sync_diagnostics_dialog"),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.SyncProblem,
                            contentDescription = "Sync paused diagnostics",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Text(
                    text = "Sync Recovery",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = guidance,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = vaultColors.surfaceElevated,
                    border = BorderStroke(1.dp, vaultColors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DiagnosticRow(label = "Status Code", value = code)
                        HorizontalDivider(color = vaultColors.borderSubtle.copy(alpha = 0.6f))
                        DiagnosticRow(
                            label = "Operation",
                            value = syncStatus.failedOperation ?: "Vault sync"
                        )
                        HorizontalDivider(color = vaultColors.borderSubtle.copy(alpha = 0.6f))
                        DiagnosticRow(
                            label = "Network",
                            value = if (syncStatus.isNetworkAvailable) "Connected" else "Offline"
                        )
                        HorizontalDivider(color = vaultColors.borderSubtle.copy(alpha = 0.6f))
                        DiagnosticRow(
                            label = "App Verification",
                            value = when (appCheckReady) {
                                true -> "OK"
                                false -> appCheckReason ?: "Failed"
                                null -> "Pending"
                            }
                        )
                    }
                }

                VaultPrimaryButton(
                    text = "Refresh Session & Retry",
                    icon = Icons.Filled.Refresh,
                    minHeight = 48.dp,
                    onClick = onRefreshSession,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("sync_diag_refresh_session_button")
                )

                if (onSignOutAndReauth != null) {
                    VaultOutlinedButton(
                        text = "Sign Out & Sign In Again",
                        icon = Icons.AutoMirrored.Filled.Logout,
                        minHeight = 48.dp,
                        onClick = onSignOutAndReauth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sync_diag_reauth_button")
                    )
                }

                TextButton(
                    onClick = { clipboard.setText(AnnotatedString(summaryText)) },
                    modifier = Modifier
                        .align(Alignment.End)
                        .heightIn(min = 48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = "Copy Details",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(start = 6.dp)
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = MonoFontFamily,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}

