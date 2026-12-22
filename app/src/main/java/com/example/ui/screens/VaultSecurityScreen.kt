package com.example.ui.screens

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SettingsBrightness
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.Widgets
import com.example.notifications.VaultPushNotificationManager
import com.example.security.BiometricCapability
import com.example.security.TotpManager
import com.example.security.TotpSecretStatus
import com.example.splits.UpiPaymentHelper
import com.example.ui.VaultUiState
import com.example.ui.animation.SecurityAnimation
import com.example.ui.animation.SuccessAnimation
import com.example.ui.animation.VaultLottieAsset
import com.example.ui.components.AppVersionCard
import com.example.ui.components.ResponsiveButtonPair
import com.example.ui.components.SecurityPill
import com.example.ui.components.VaultAvatar
import com.example.ui.components.VaultCard
import com.example.ui.components.VaultFilterChip
import com.example.ui.components.VaultInputShape
import com.example.ui.components.VaultKeyLockedBanner
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultSectionHeader
import com.example.ui.components.VaultSpacing
import com.example.ui.components.VaultStatusBadge
import com.example.ui.components.VaultTonalButton
import com.example.ui.components.vaultTextFieldColors
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.VaultTheme
import kotlinx.coroutines.delay

private fun copySensitiveToClipboard(context: Context, label: String, value: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    val clip = ClipData.newPlainText(label, value).apply {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
    }
    clipboard.setPrimaryClip(clip)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VaultSecurityScreen(
    state: VaultUiState,
    totpManager: TotpManager,
    biometricCapability: BiometricCapability,
    notificationsEnabled: Boolean,
    onSetThemeMode: (ThemeMode) -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onLockVaultNow: () -> Unit,
    onEnableTwoFactor: (String) -> Boolean,
    onRequestDisableTwoFactor: () -> Unit,
    onBackupKeyWithPassphrase: (String) -> Unit,
    onRestoreKeyWithPassphrase: (String) -> Unit,
    onRequestRevealRecoveryKey: () -> Unit,
    onDismissRecoveryKey: () -> Unit,
    onImportRecoveryKey: (String) -> Unit,
    onRequestNotificationPermission: () -> Unit,
    onToggleBackgroundReminders: (Boolean) -> Unit = {},
    onSetReminderIntervalHours: (Int) -> Unit = {},
    onCheckRemindersNow: () -> Unit = {},
    onSaveDefaultUpiId: (String) -> Unit = {},
    onToggleWidgetShowAmounts: (Boolean) -> Unit = {},
    onCheckForUpdates: () -> Unit = {},
    onOpenUpdateUrl: () -> Unit = {},
    onShowWhatsNew: () -> Unit = {},
    onRequestSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val profile = state.profile
    val context = LocalContext.current
    val vaultColors = VaultTheme.colors
    val metrics = VaultTheme.metrics
    val lockedExpenseCount = state.expenses.count { it.decryptionError }
    val biometricEnabled = profile?.biometricLockEnabled == true
    val twoFaActive = profile?.twoFactorEnabled == true
    val hasCloudBackup = !profile?.wrappedVaultKey.isNullOrBlank()

    var showTotpSetupDialog by remember { mutableStateOf(false) }
    var showBackupPassphraseDialog by remember { mutableStateOf(false) }
    var showRestoreKeyDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = metrics.screenHorizontalPadding,
            vertical = metrics.screenVerticalPadding
        ),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionGap)
    ) {
        if (state.e2eeKeyLocked || lockedExpenseCount > 0) {
            item {
                val reason = state.e2eeKeyLockedReason
                    ?: "$lockedExpenseCount private record${if (lockedExpenseCount > 1) "s" else ""} need your security key to open. Restore access using your backup passphrase or recovery key."
                VaultKeyLockedBanner(
                    reason = reason,
                    actionLabel = "Restore Access",
                    onActionClick = { showRestoreKeyDialog = true }
                )
            }
        }

        // Security Posture Obsidian Hero Dashboard
        item {
            SecurityPostureHeroCard(
                displayName = state.displayName.ifBlank { "Vault Owner" },
                email = state.email.ifBlank { "Verified Google Account" },
                e2eeLocked = state.e2eeKeyLocked,
                biometricEnabled = biometricEnabled,
                twoFaActive = twoFaActive,
                expenseCount = state.expenses.size,
                categoryCount = state.categories.size,
                sharedLedgerCount = state.sharedLedgers.size
            )
        }

        // Appearance Section
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VaultSectionHeader(
                    title = "Appearance",
                    subtitle = "Switch between Obsidian dark and Porcelain light themes"
                )
                VaultCard {
                    Column(
                        modifier = Modifier.padding(metrics.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                Triple(ThemeMode.DARK, "Obsidian Dark", Icons.Filled.DarkMode),
                                Triple(ThemeMode.LIGHT, "Porcelain Light", Icons.Filled.LightMode),
                                Triple(ThemeMode.SYSTEM, "System", Icons.Filled.SettingsBrightness)
                            ).forEach { (mode, label, icon) ->
                                VaultFilterChip(
                                    selected = state.themeMode == mode,
                                    onClick = { onSetThemeMode(mode) },
                                    label = label,
                                    leadingIcon = {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    modifier = Modifier.testTag("theme_chip_${mode.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }
        }

        // Access Control Section (Biometric + 2FA)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VaultSectionHeader(
                    title = "Access Control",
                    subtitle = "Device lock and two-step verification"
                )
                VaultCard {
                    Column(
                        modifier = Modifier.padding(metrics.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Biometric Lock Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp)
                            ) {
                                SecurityIconTile(
                                    icon = Icons.Filled.Fingerprint,
                                    tint = if (biometricEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Biometric Vault Lock",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (biometricEnabled) {
                                            VaultStatusBadge(
                                                label = "Active",
                                                tint = vaultColors.positive
                                            )
                                        }
                                    }
                                    Text(
                                        text = when (biometricCapability) {
                                            BiometricCapability.READY -> "Require fingerprint, face, or device PIN to open VaultLedger."
                                            BiometricCapability.NONE_ENROLLED -> "Enroll biometrics or a screen lock in Android Settings."
                                            BiometricCapability.UNAVAILABLE -> "Biometric hardware unavailable on this device."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = biometricEnabled,
                                onCheckedChange = onToggleBiometric,
                                enabled = biometricCapability == BiometricCapability.READY,
                                colors = vaultSwitchColors(),
                                modifier = Modifier.testTag("biometric_lock_switch")
                            )
                        }

                        if (biometricEnabled) {
                            VaultTonalButton(
                                text = "Lock Vault Now",
                                icon = Icons.Filled.Lock,
                                onClick = onLockVaultNow,
                                minHeight = 44.dp,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        HorizontalDivider(color = vaultColors.borderSubtle)

                        // Two-Factor Verification Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp)
                            ) {
                                SecurityIconTile(
                                    icon = Icons.Filled.VerifiedUser,
                                    tint = if (twoFaActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = "Two-Factor Verification",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (twoFaActive) {
                                            VaultStatusBadge(
                                                label = "Active",
                                                tint = vaultColors.positive
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (twoFaActive) {
                                            "Protects deletions, settlements, exports, key reveal, and sign-out."
                                        } else {
                                            "Add 6-digit verification code protection for sensitive account actions."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = twoFaActive,
                                onCheckedChange = { wantEnabled ->
                                    if (wantEnabled) showTotpSetupDialog = true
                                    else onRequestDisableTwoFactor()
                                },
                                colors = vaultSwitchColors(),
                                modifier = Modifier.testTag("two_factor_switch")
                            )
                        }
                    }
                }
            }
        }

        // Security & Recovery Section
        item {
            var showSecurityDetails by remember { mutableStateOf(false) }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VaultSectionHeader(
                    title = "Security & Recovery",
                    subtitle = "Manage your personal backup passphrase and recovery key",
                    trailing = {
                        SecurityPill(
                            label = if (state.e2eeKeyLocked) "Key Locked" else "Protected",
                            icon = Icons.Filled.Key,
                            tint = if (state.e2eeKeyLocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    }
                )
                VaultCard {
                    Column(
                        modifier = Modifier.padding(metrics.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Device Key Status Box
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = vaultColors.surfaceElevated,
                            border = BorderStroke(
                                1.dp,
                                if (state.e2eeKeyLocked) {
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                                } else {
                                    vaultColors.borderSubtle
                                }
                            ),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = "DEVICE KEY ID",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        if (hasCloudBackup) {
                                            SuccessAnimation(
                                                size = 16.dp,
                                                tintOverride = vaultColors.positive
                                            )
                                        }
                                        VaultStatusBadge(
                                            label = if (hasCloudBackup) "Cloud Backed Up" else "Device Only",
                                            tint = if (hasCloudBackup) vaultColors.positive else vaultColors.warning
                                        )
                                    }
                                }
                                Text(
                                    text = if (state.e2eeKeyLocked) {
                                        "Locked — Restore Required"
                                    } else {
                                        profile?.e2eeKeyFingerprint?.ifBlank { "Setting up..." } ?: "Setting up..."
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = MonoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    color = if (state.e2eeKeyLocked) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                Text(
                                    text = if (hasCloudBackup) {
                                        "Protected with your backup passphrase for secure multi-device restore."
                                    } else {
                                        "Stored securely on this device. Add a backup passphrase to restore on a new phone."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        ResponsiveButtonPair(
                            first = { btnModifier ->
                                VaultPrimaryButton(
                                    text = "Backup Key",
                                    onClick = { showBackupPassphraseDialog = true },
                                    enabled = !state.e2eeKeyLocked,
                                    minHeight = 46.dp,
                                    modifier = btnModifier.testTag("backup_e2ee_key_button")
                                )
                            },
                            second = { btnModifier ->
                                VaultOutlinedButton(
                                    text = "Restore Key",
                                    onClick = { showRestoreKeyDialog = true },
                                    minHeight = 46.dp,
                                    modifier = btnModifier.testTag("restore_e2ee_key_button")
                                )
                            }
                        )

                        VaultOutlinedButton(
                            text = "Reveal Recovery Key",
                            icon = Icons.Filled.Security,
                            onClick = onRequestRevealRecoveryKey,
                            enabled = !state.e2eeKeyLocked,
                            minHeight = 46.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("reveal_recovery_key_button")
                        )

                        Surface(
                            onClick = { showSecurityDetails = !showSecurityDetails },
                            shape = RoundedCornerShape(12.dp),
                            color = vaultColors.surfaceElevated,
                            border = BorderStroke(1.dp, vaultColors.borderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("security_details_toggle")
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Security & Privacy Details",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Icon(
                                        imageVector = if (showSecurityDetails) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                                        contentDescription = if (showSecurityDetails) "Hide security details" else "Show security details",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                AnimatedVisibility(visible = showSecurityDetails) {
                                    Text(
                                        text = "Your personal expenses, income, goals, and chats are protected with keys stored exclusively on your device. If you enable passphrase backup, your key is protected before syncing so only you can restore it.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Reminders & UPI Preferences Section
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VaultSectionHeader(
                    title = "Reminders & UPI Payments",
                    subtitle = "Background settlement alerts and 1-tap UPI ID"
                )
                VaultCard {
                    Column(
                        modifier = Modifier.padding(metrics.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp)
                            ) {
                                SecurityIconTile(
                                    icon = Icons.Filled.Notifications,
                                    tint = if (state.backgroundRemindersEnabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = "Background Payment Reminders",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (state.backgroundRemindersEnabled) {
                                            "Auto-checks unpaid split bills every ${state.backgroundReminderIntervalHours}h even when closed. Stops once marked Paid."
                                        } else {
                                            "Paused. Enable to receive payment due reminders while the app is closed."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = state.backgroundRemindersEnabled,
                                onCheckedChange = onToggleBackgroundReminders,
                                colors = vaultSwitchColors(),
                                modifier = Modifier.testTag("background_reminders_switch")
                            )
                        }

                        if (!notificationsEnabled) {
                            VaultPrimaryButton(
                                text = "Allow Notifications for Reminders",
                                icon = Icons.Filled.Notifications,
                                onClick = onRequestNotificationPermission,
                                minHeight = 46.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("enable_notifications_button")
                            )
                        }

                        if (state.backgroundRemindersEnabled) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "CHECK FREQUENCY",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    listOf(6 to "Every 6h", 12 to "Every 12h", 24 to "Daily (24h)").forEach { (hours, label) ->
                                        VaultFilterChip(
                                            selected = state.backgroundReminderIntervalHours == hours,
                                            onClick = { onSetReminderIntervalHours(hours) },
                                            label = label,
                                            modifier = Modifier.testTag("reminder_interval_${hours}h")
                                        )
                                    }
                                }
                            }

                            VaultOutlinedButton(
                                text = "Check Due Reminders Now",
                                icon = Icons.Filled.Notifications,
                                onClick = onCheckRemindersNow,
                                minHeight = 44.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("check_reminders_now_button")
                            )
                        }

                        HorizontalDivider(color = vaultColors.borderSubtle)

                        var upiDraft by remember(state.defaultUpiId) { mutableStateOf(state.defaultUpiId) }
                        val cleanUpiDraft = UpiPaymentHelper.normalizeUpiId(upiDraft)
                        val isUpiDraftValid = cleanUpiDraft.isEmpty() || UpiPaymentHelper.isValidUpiId(cleanUpiDraft)

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SecurityIconTile(
                                icon = Icons.Filled.AccountBalance,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Default UPI ID",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Pre-filled on split bills for instant GPay, PhonePe, or Paytm settlement.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        OutlinedTextField(
                            value = upiDraft,
                            onValueChange = { upiDraft = it.take(80) },
                            label = { Text("UPI ID (optional)") },
                            placeholder = { Text("e.g. yourname@okicici") },
                            singleLine = true,
                            shape = VaultInputShape,
                            colors = vaultTextFieldColors(),
                            isError = !isUpiDraftValid,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("default_upi_id_input")
                        )
                        VaultTonalButton(
                            text = if (cleanUpiDraft.isEmpty() && state.defaultUpiId.isNotEmpty()) {
                                "Clear Saved UPI ID"
                            } else {
                                "Save Default UPI ID"
                            },
                            enabled = isUpiDraftValid && cleanUpiDraft != state.defaultUpiId,
                            onClick = { onSaveDefaultUpiId(cleanUpiDraft) },
                            minHeight = 44.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("save_default_upi_button")
                        )
                    }
                }
            }
        }

        // Home Screen Widget & Push Readiness Section
        item {
            val pushStatus = remember(notificationsEnabled, state.backgroundRemindersEnabled) {
                VaultPushNotificationManager.inspectStatus(
                    context = context,
                    backgroundRemindersEnabled = state.backgroundRemindersEnabled
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VaultSectionHeader(
                    title = "Home Widget & Alerts",
                    subtitle = "Home screen privacy and notification delivery"
                )
                VaultCard {
                    Column(
                        modifier = Modifier.padding(metrics.cardPadding),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp)
                            ) {
                                SecurityIconTile(
                                    icon = Icons.Filled.Widgets,
                                    tint = if (state.widgetShowAmounts) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = "Show Balances on Home Widget",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = if (state.widgetShowAmounts) {
                                            "Today's spend and remaining budget are visible on the home screen widget."
                                        } else {
                                            "Amounts are masked as •••• on the home screen widget for privacy."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = state.widgetShowAmounts,
                                onCheckedChange = onToggleWidgetShowAmounts,
                                colors = vaultSwitchColors(),
                                modifier = Modifier.testTag("widget_privacy_switch")
                            )
                        }

                        HorizontalDivider(color = vaultColors.borderSubtle)

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = vaultColors.surfaceElevated,
                            border = BorderStroke(1.dp, vaultColors.borderSubtle),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "ALERTS STATUS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = pushStatus.summaryLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "Includes real-time chat and payment alerts plus scheduled due-bill reminders.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // App Version & Remote Update Status
        item(key = "vault_app_version_card") {
            AppVersionCard(
                currentVersionName = com.example.BuildConfig.VERSION_NAME,
                currentVersionCode = com.example.BuildConfig.VERSION_CODE,
                config = state.appReleaseConfig,
                updateStatus = state.appUpdateStatus,
                isChecking = state.isCheckingForUpdate,
                onCheckForUpdates = onCheckForUpdates,
                onOpenUpdateUrl = onOpenUpdateUrl,
                onShowWhatsNew = onShowWhatsNew
            )
        }

        // Account Session / Sign Out
        item {
            VaultCard(accentBorder = MaterialTheme.colorScheme.error.copy(alpha = 0.28f)) {
                Column(
                    modifier = Modifier.padding(metrics.cardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Session",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Signing out locks local session access until you re-authenticate with Google.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    VaultPrimaryButton(
                        text = "Sign Out",
                        icon = Icons.AutoMirrored.Filled.Logout,
                        onClick = onRequestSignOut,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("sign_out_button")
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(VaultSpacing.BottomClearance)) }
    }

    // 2FA Setup Dialog
    if (showTotpSetupDialog) {
        TotpEnrollmentDialog(
            uid = state.uid,
            totpManager = totpManager,
            onCopySecret = { secret ->
                copySensitiveToClipboard(context, "VaultLedger Verification Secret", secret)
            },
            onDismiss = { showTotpSetupDialog = false },
            onVerifyAndEnable = { code ->
                val ok = onEnableTwoFactor(code)
                if (ok) showTotpSetupDialog = false
                ok
            }
        )
    }

    // Cloud Passphrase Backup Dialog
    if (showBackupPassphraseDialog) {
        PassphraseBackupDialog(
            onDismiss = { showBackupPassphraseDialog = false },
            onConfirm = { passphrase ->
                showBackupPassphraseDialog = false
                onBackupKeyWithPassphrase(passphrase)
            }
        )
    }

    // Restore Key Dialog (Passphrase or Hex)
    if (showRestoreKeyDialog) {
        RestoreKeyDialog(
            hasCloudBackup = hasCloudBackup,
            onDismiss = { showRestoreKeyDialog = false },
            onRestorePassphrase = { passphrase ->
                showRestoreKeyDialog = false
                onRestoreKeyWithPassphrase(passphrase)
            },
            onImportHex = { hex ->
                showRestoreKeyDialog = false
                onImportRecoveryKey(hex)
            }
        )
    }

    // Revealed Recovery Key Dialog
    state.revealedRecoveryKey?.let { hex ->
        AlertDialog(
            onDismissRequest = onDismissRecoveryKey,
            containerColor = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.extraLarge,
            icon = {
                Surface(
                    modifier = Modifier.size(48.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        SecurityAnimation(
                            asset = VaultLottieAsset.VAULT_SHIELD,
                            size = 34.dp,
                            tintOverride = MaterialTheme.colorScheme.primary,
                            contentDescription = "Recovery Key"
                        )
                    }
                }
            },
            title = {
                Text(
                    text = "Recovery Key",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .imePadding()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Save this key somewhere safe (like a trusted password manager). Anyone with this key can access your private data, and lost keys cannot be recovered.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = vaultColors.surfaceElevated,
                        border = BorderStroke(1.dp, vaultColors.borderStrong),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = hex.chunked(8).joinToString(" "),
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            },
            confirmButton = {
                VaultPrimaryButton(
                    text = "Copy & Close",
                    icon = Icons.Filled.ContentCopy,
                    minHeight = 44.dp,
                    onClick = {
                        copySensitiveToClipboard(context, "VaultLedger Recovery Key", hex)
                        onDismissRecoveryKey()
                    }
                )
            },
            dismissButton = {
                TextButton(onClick = onDismissRecoveryKey) {
                    Text("Close", maxLines = 1, softWrap = false)
                }
            }
        )
    }
}

@Composable
private fun SecurityPostureHeroCard(
    displayName: String,
    email: String,
    e2eeLocked: Boolean,
    biometricEnabled: Boolean,
    twoFaActive: Boolean,
    expenseCount: Int,
    categoryCount: Int,
    sharedLedgerCount: Int
) {
    val vaultColors = VaultTheme.colors
    val metrics = VaultTheme.metrics
    val ambientColor = if (e2eeLocked) MaterialTheme.colorScheme.error else vaultColors.heroAccent

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = vaultColors.heroStart,
        border = BorderStroke(1.dp, vaultColors.heroBorder)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(vaultColors.heroStart, vaultColors.heroMid, vaultColors.heroEnd),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(ambientColor.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(size.width * 0.90f, size.height * 0.14f),
                        radius = size.width * 0.58f
                    ),
                    radius = size.width * 0.58f,
                    center = Offset(size.width * 0.90f, size.height * 0.14f)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(metrics.heroPadding),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Identity Row (stacks cleanly on narrow screens or large accessibility fonts)
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val stackIdentity = maxWidth < 308.dp || metrics.fontScale > 1.2f
                    if (stackIdentity) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                VaultAvatar(
                                    name = displayName,
                                    size = 44.dp,
                                    accentColor = vaultColors.heroAccent
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = vaultColors.heroTextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = email,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = vaultColors.heroTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            SecurityPill(
                                label = "Cloud Sync",
                                icon = Icons.Filled.CloudDone,
                                tint = vaultColors.heroAccent
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                VaultAvatar(
                                    name = displayName,
                                    size = 46.dp,
                                    accentColor = vaultColors.heroAccent
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = displayName,
                                        style = MaterialTheme.typography.titleLarge,
                                        color = vaultColors.heroTextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = email,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = vaultColors.heroTextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            SecurityPill(
                                label = "Cloud Sync",
                                icon = Icons.Filled.CloudDone,
                                tint = vaultColors.heroAccent
                            )
                        }
                    }
                }

                // Adaptive Security Posture Strip
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val useTwoOverOne = maxWidth < 292.dp || metrics.fontScale > 1.22f
                    if (useTwoOverOne) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PostureStatusTile(
                                    label = "PROTECTION",
                                    value = if (e2eeLocked) "Locked" else "Protected",
                                    active = !e2eeLocked,
                                    isError = e2eeLocked,
                                    modifier = Modifier.weight(1f)
                                )
                                PostureStatusTile(
                                    label = "BIOMETRIC",
                                    value = if (biometricEnabled) "Enabled" else "Off",
                                    active = biometricEnabled,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            PostureStatusTile(
                                label = "2-STEP CODE",
                                value = if (twoFaActive) "Active" else "Off",
                                active = twoFaActive,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PostureStatusTile(
                                label = "PROTECTION",
                                value = if (e2eeLocked) "Locked" else "Protected",
                                active = !e2eeLocked,
                                isError = e2eeLocked,
                                modifier = Modifier.weight(1f)
                            )
                            PostureStatusTile(
                                label = "BIOMETRIC",
                                value = if (biometricEnabled) "Enabled" else "Off",
                                active = biometricEnabled,
                                modifier = Modifier.weight(1f)
                            )
                            PostureStatusTile(
                                label = "2-STEP CODE",
                                value = if (twoFaActive) "Active" else "Off",
                                active = twoFaActive,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Synced Vault Inventory Footnote
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SecurityAnimation(
                        asset = VaultLottieAsset.VAULT_SHIELD,
                        size = 20.dp,
                        isPlaying = !e2eeLocked,
                        tintOverride = ambientColor
                    )
                    Text(
                        text = "$expenseCount expenses · $categoryCount categories · $sharedLedgerCount ledgers",
                        style = MaterialTheme.typography.labelMedium,
                        color = vaultColors.heroTextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun PostureStatusTile(
    label: String,
    value: String,
    active: Boolean,
    isError: Boolean = false,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    val valueColor = when {
        isError -> MaterialTheme.colorScheme.error
        active -> vaultColors.heroAccent
        else -> vaultColors.heroTextSecondary
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = Color.White.copy(alpha = 0.05f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = vaultColors.heroTextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SecurityIconTile(
    icon: ImageVector,
    tint: Color
) {
    Surface(
        modifier = Modifier.size(40.dp),
        shape = RoundedCornerShape(12.dp),
        color = tint.copy(alpha = 0.13f),
        border = BorderStroke(1.dp, tint.copy(alpha = 0.26f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun vaultSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
    checkedTrackColor = MaterialTheme.colorScheme.primary,
    uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
    uncheckedTrackColor = VaultTheme.colors.surfaceElevated,
    uncheckedBorderColor = VaultTheme.colors.borderStrong
)

@Composable
private fun TotpEnrollmentDialog(
    uid: String,
    totpManager: TotpManager,
    onCopySecret: (String) -> Unit,
    onDismiss: () -> Unit,
    onVerifyAndEnable: (String) -> Boolean
) {
    val vaultColors = VaultTheme.colors
    val secretStatus = remember(uid) { totpManager.getOrCreateSecretStatus(uid) }
    val secret = (secretStatus as? TotpSecretStatus.Unlocked)?.base32Secret
    val lockedError = when (secretStatus) {
        is TotpSecretStatus.KeyLocked -> secretStatus.reason
        is TotpSecretStatus.InvalidData -> secretStatus.reason
        is TotpSecretStatus.Error -> secretStatus.reason
        TotpSecretStatus.NotProvisioned -> "Unable to initialize Two-Factor key."
        is TotpSecretStatus.Unlocked -> null
    }
    var liveCode by remember(uid, secret) {
        mutableStateOf(if (secret != null) totpManager.currentCode(uid) else "")
    }
    var secondsLeft by remember { mutableIntStateOf(totpManager.secondsRemaining()) }
    var inputCode by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(uid, secret) {
        if (secret == null) return@LaunchedEffect
        while (true) {
            liveCode = totpManager.currentCode(uid)
            secondsLeft = totpManager.secondsRemaining()
            delay(1000L)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        icon = {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    SecurityAnimation(
                        asset = VaultLottieAsset.VAULT_SHIELD,
                        size = 34.dp,
                        tintOverride = MaterialTheme.colorScheme.primary,
                        contentDescription = "Enable Two-Step Verification"
                    )
                }
            }
        },
        title = {
            Text(
                text = "Enable Two-Step Verification",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Add this setup key to your authenticator app or use the code below, then enter the 6-digit code to confirm.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (lockedError != null || secret == null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = lockedError ?: "Your existing Two-Factor key could not be unlocked.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                } else {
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
                            Text(
                                text = "SECRET KEY",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = secret.chunked(4).joinToString(" "),
                                fontFamily = MonoFontFamily,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            TextButton(onClick = { onCopySecret(secret) }) {
                                Icon(
                                    imageVector = Icons.Filled.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy Secret", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Shield,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Code: ${liveCode.chunked(3).joinToString(" ")}",
                                        fontFamily = MonoFontFamily,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${secondsLeft}s",
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                            LinearProgressIndicator(
                                progress = { (secondsLeft / 30f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(CircleShape),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                strokeCap = StrokeCap.Round
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = inputCode,
                    onValueChange = {
                        inputCode = it.filter { ch -> ch.isDigit() }.take(6)
                        errorMsg = null
                    },
                    label = { Text("Enter 6-Digit Code") },
                    placeholder = { Text("000000") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = errorMsg != null,
                    supportingText = errorMsg?.let { msg -> { Text(msg) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("totp_enroll_code_input")
                )
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Verify",
                onClick = {
                    if (!onVerifyAndEnable(inputCode)) {
                        errorMsg = "Code did not match. Please enter the active 6-digit code."
                    }
                },
                enabled = secret != null && inputCode.length == 6,
                minHeight = 44.dp,
                modifier = Modifier.testTag("totp_enroll_confirm_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
        }
    )
}

@Composable
private fun PassphraseBackupDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val mismatch = confirm.isNotEmpty() && passphrase != confirm

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        icon = {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Key,
                        contentDescription = "Passphrase Backup",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        title = {
            Text(
                text = "Passphrase Backup",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Your security key will be protected by this passphrase so you can safely restore access on another device. Keep it somewhere safe — it cannot be reset if forgotten.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("Vault Passphrase (8+ chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { confirm = it },
                    label = { Text("Confirm Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    isError = mismatch,
                    supportingText = if (mismatch) {
                        { Text("Passphrases do not match.") }
                    } else null,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Backup",
                onClick = { onConfirm(passphrase) },
                enabled = passphrase.length >= 8 && passphrase == confirm,
                minHeight = 44.dp
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RestoreKeyDialog(
    hasCloudBackup: Boolean,
    onDismiss: () -> Unit,
    onRestorePassphrase: (String) -> Unit,
    onImportHex: (String) -> Unit
) {
    var useHex by remember { mutableStateOf(!hasCloudBackup) }
    var input by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        icon = {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = "Restore Access",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        title = {
            Text(
                text = "Restore Access",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Unlock your private data by entering your backup passphrase or recovery key.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (hasCloudBackup) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VaultFilterChip(
                            selected = !useHex,
                            onClick = { useHex = false; input = "" },
                            label = "Passphrase"
                        )
                        VaultFilterChip(
                            selected = useHex,
                            onClick = { useHex = true; input = "" },
                            label = "Recovery Key"
                        )
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(if (useHex) "Recovery Key" else "Backup Passphrase") },
                    visualTransformation = if (useHex) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = !useHex,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Restore",
                onClick = {
                    if (useHex) onImportHex(input) else onRestorePassphrase(input)
                },
                enabled = input.isNotBlank(),
                minHeight = 44.dp
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
        }
    )
}
