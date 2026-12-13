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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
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
import com.example.security.BiometricCapability
import com.example.security.TotpManager
import com.example.splits.UpiPaymentHelper
import com.example.ui.VaultUiState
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
    onRequestSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    val profile = state.profile
    val context = LocalContext.current
    val vaultColors = VaultTheme.colors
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
            horizontal = VaultSpacing.ScreenHorizontal,
            vertical = VaultSpacing.ScreenVertical
        ),
        verticalArrangement = Arrangement.spacedBy(VaultSpacing.SectionGap)
    ) {
        if (state.e2eeKeyLocked || lockedExpenseCount > 0) {
            item {
                val reason = state.e2eeKeyLockedReason
                    ?: "$lockedExpenseCount encrypted record${if (lockedExpenseCount > 1) "s" else ""} cannot be decrypted with the current local key. Restore your cloud passphrase backup or 64-character hex recovery key."
                VaultKeyLockedBanner(
                    reason = reason,
                    actionLabel = "Restore Vault Key",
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
                        modifier = Modifier.padding(VaultSpacing.CardPadding),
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
                    subtitle = "Device lock and cryptographic 2FA protection"
                )
                VaultCard {
                    Column(
                        modifier = Modifier.padding(VaultSpacing.CardPadding),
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
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Biometric Vault Lock",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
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
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "Two-Factor Verification",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (twoFaActive) {
                                            VaultStatusBadge(
                                                label = "TOTP",
                                                tint = vaultColors.positive
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (twoFaActive) {
                                            "Protects deletions, settlements, exports, key reveal, and sign-out."
                                        } else {
                                            "Add 6-digit TOTP verification for all sensitive account actions."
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

        // End-to-End Encryption & Key Recovery Section
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                VaultSectionHeader(
                    title = "Encryption & Key Vault",
                    subtitle = "Zero-knowledge AES-256-GCM key lifecycle",
                    trailing = {
                        SecurityPill(
                            label = if (state.e2eeKeyLocked) "Key Locked" else "AES-256",
                            icon = Icons.Filled.Key,
                            tint = if (state.e2eeKeyLocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    }
                )
                VaultCard {
                    Column(
                        modifier = Modifier.padding(VaultSpacing.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Key Fingerprint Console Box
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
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "KEY FINGERPRINT (SHA-256)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    VaultStatusBadge(
                                        label = if (hasCloudBackup) "Cloud Backed Up" else "Device Only",
                                        tint = if (hasCloudBackup) vaultColors.positive else vaultColors.warning
                                    )
                                }
                                Text(
                                    text = if (state.e2eeKeyLocked) {
                                        "Locked — Restore Required"
                                    } else {
                                        profile?.e2eeKeyFingerprint?.ifBlank { "Initializing..." } ?: "Initializing..."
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
                                        "Wrapped with PBKDF2-HMAC-SHA256 passphrase backup in Firebase for multi-device restore."
                                    } else {
                                        "Stored in Android Keystore on this device. Create a passphrase backup to unlock on new devices."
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
                        modifier = Modifier.padding(VaultSpacing.CardPadding),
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
                                        maxLines = 1,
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

        // Account Session / Sign Out
        item {
            VaultCard(accentBorder = MaterialTheme.colorScheme.error.copy(alpha = 0.28f)) {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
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
                copySensitiveToClipboard(context, "VaultLedger TOTP Secret", secret)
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
                        Icon(
                            imageVector = Icons.Filled.VpnKey,
                            contentDescription = "256-Bit Recovery Key",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            },
            title = {
                Text(
                    text = "256-Bit Recovery Key",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Store this key offline in a trusted password manager. Anyone with this key can decrypt your cloud expenses.",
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
                    .padding(VaultSpacing.CardPaddingHero),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Identity Row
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

                // 3-Column Security Posture Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PostureStatusTile(
                        label = "ENCRYPTION",
                        value = if (e2eeLocked) "Locked" else "AES-256",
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
                        label = "2FA TOTP",
                        value = if (twoFaActive) "Active" else "Off",
                        active = twoFaActive,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Synced Vault Inventory Footnote
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = vaultColors.heroAccent,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "$expenseCount encrypted expenses · $categoryCount categories · $sharedLedgerCount ledgers",
                        style = MaterialTheme.typography.labelMedium,
                        color = vaultColors.heroTextSecondary,
                        maxLines = 1,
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
        isError -> Color(0xFFF16B70)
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
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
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
    val secret = remember(uid) { totpManager.getOrCreateSecret(uid) }
    var liveCode by remember { mutableStateOf(totpManager.currentCode(uid)) }
    var secondsLeft by remember { mutableIntStateOf(totpManager.secondsRemaining()) }
    var inputCode by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(uid) {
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
                    Icon(
                        imageVector = Icons.Filled.VerifiedUser,
                        contentDescription = "Enable 2FA Verification",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        title = {
            Text(
                text = "Enable 2FA Verification",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Add this Base32 key to Google Authenticator or use the built-in device authenticator below, then enter the 6-digit code to confirm.",
                    style = MaterialTheme.typography.bodySmall,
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
                                    text = "Token: ${liveCode.chunked(3).joinToString(" ")}",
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
                        errorMsg = "Code did not match. Enter the active 6-digit token."
                    }
                },
                enabled = inputCode.length == 6,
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
                        contentDescription = "Cloud Key Backup",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        title = {
            Text(
                text = "Cloud Key Backup",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Your 256-bit vault key will be wrapped with PBKDF2-HMAC-SHA256 using this passphrase before syncing to Firebase.",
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
                        contentDescription = "Restore Vault Key",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        title = {
            Text(
                text = "Restore Vault Key",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Unlock your encrypted cloud expenses by entering your backup passphrase or 64-character hex recovery key.",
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
                            label = "64-Char Hex"
                        )
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(if (useHex) "64-Character Hex Key" else "Vault Passphrase") },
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
