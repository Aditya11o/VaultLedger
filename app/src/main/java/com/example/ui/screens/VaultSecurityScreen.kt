package com.example.ui.screens

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.security.BiometricCapability
import com.example.security.TotpManager
import com.example.ui.VaultUiState
import com.example.ui.components.ResponsiveButtonPair
import com.example.ui.components.SecurityPill
import com.example.ui.components.VaultCard
import com.example.ui.components.VaultKeyLockedBanner
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultSpacing
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.ThemeMode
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
    val lockedExpenseCount = state.expenses.count { it.decryptionError }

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
        // Account & Cloud Backup Header
        item {
            VaultCard(accentBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)) {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPaddingHero),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = state.displayName.ifBlank { "Vault Owner" },
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = state.email.ifBlank { "Verified Google Account" },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SecurityPill(label = "Cloud Sync", icon = Icons.Filled.CloudDone)
                    }
                    Text(
                        text = "${state.expenses.size} encrypted transactions · ${state.categories.size} categories · ${state.sharedLedgers.size} shared dashboards synced with Firebase.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Dark Mode & Theme Selector
        item {
            VaultCard {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DarkMode,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Appearance & Dark Mode",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(
                            ThemeMode.DARK to "Obsidian Dark",
                            ThemeMode.LIGHT to "Ivory Light",
                            ThemeMode.SYSTEM to "System"
                        ).forEach { (mode, label) ->
                            FilterChip(
                                selected = state.themeMode == mode,
                                onClick = { onSetThemeMode(mode) },
                                label = {
                                    Text(
                                        text = label,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                },
                                modifier = Modifier.testTag("theme_chip_${mode.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        }

        // Biometric Authentication Card
        item {
            VaultCard {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Fingerprint,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Biometric Vault Lock",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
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
                            checked = profile?.biometricLockEnabled == true,
                            onCheckedChange = onToggleBiometric,
                            enabled = biometricCapability == BiometricCapability.READY,
                            modifier = Modifier.testTag("biometric_lock_switch")
                        )
                    }

                    if (profile?.biometricLockEnabled == true) {
                        VaultOutlinedButton(
                            text = "Lock Vault Now",
                            icon = Icons.Filled.Lock,
                            onClick = onLockVaultNow,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Two-Factor Verification (TOTP) Card
        item {
            val twoFaActive = profile?.twoFactorEnabled == true
            VaultCard {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Two-Factor Verification",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (twoFaActive) {
                                        "Active · Protects deletions, debt settlements, exports, key reveal, and sign-out."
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
                            modifier = Modifier.testTag("two_factor_switch")
                        )
                    }
                }
            }
        }

        // End-to-End Encryption (E2EE) Key Management Card
        item {
            VaultCard {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "End-to-End Encryption",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SecurityPill(
                            label = if (state.e2eeKeyLocked) "Key Locked" else "AES-256",
                            tint = if (state.e2eeKeyLocked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "KEY FINGERPRINT (SHA-256)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (state.e2eeKeyLocked) {
                                    "Locked — Restore Required"
                                } else {
                                    profile?.e2eeKeyFingerprint?.ifBlank { "Initializing..." } ?: "Initializing..."
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontFamily = MonoFontFamily,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (!profile?.wrappedVaultKey.isNullOrBlank()) {
                                    "Encrypted passphrase key backup stored in cloud"
                                } else {
                                    "Stored in Android Keystore on this device — create a cloud passphrase backup for multi-device restore."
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
                                modifier = btnModifier.testTag("backup_e2ee_key_button")
                            )
                        },
                        second = { btnModifier ->
                            VaultOutlinedButton(
                                text = "Restore Key",
                                onClick = { showRestoreKeyDialog = true },
                                modifier = btnModifier.testTag("restore_e2ee_key_button")
                            )
                        }
                    )

                    VaultOutlinedButton(
                        text = "Reveal Recovery Key",
                        icon = Icons.Filled.Security,
                        onClick = onRequestRevealRecoveryKey,
                        enabled = !state.e2eeKeyLocked,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reveal_recovery_key_button")
                    )
                }
            }
        }

        // Background Periodic Payment Reminders (WorkManager)
        item {
            VaultCard {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Notifications,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Background Payment Reminders",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (state.backgroundRemindersEnabled) {
                                        "Auto-checks unpaid split bills every ${state.backgroundReminderIntervalHours}h even when app is closed. Stops once marked Paid."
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
                            modifier = Modifier.testTag("background_reminders_switch")
                        )
                    }

                    if (!notificationsEnabled) {
                        VaultPrimaryButton(
                            text = "Allow Notifications for Reminders",
                            icon = Icons.Filled.Notifications,
                            onClick = onRequestNotificationPermission,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("enable_notifications_button")
                        )
                    }

                    if (state.backgroundRemindersEnabled) {
                        Text(
                            text = "Check Frequency",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(6 to "Every 6h", 12 to "Every 12h", 24 to "Daily (24h)").forEach { (hours, label) ->
                                FilterChip(
                                    selected = state.backgroundReminderIntervalHours == hours,
                                    onClick = { onSetReminderIntervalHours(hours) },
                                    label = { Text(label, maxLines = 1, softWrap = false) },
                                    modifier = Modifier.testTag("reminder_interval_${hours}h")
                                )
                            }
                        }

                        VaultOutlinedButton(
                            text = "Check Due Reminders Now",
                            icon = Icons.Filled.Notifications,
                            onClick = onCheckRemindersNow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("check_reminders_now_button")
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    var upiDraft by remember(state.defaultUpiId) { mutableStateOf(state.defaultUpiId) }
                    val cleanUpiDraft = com.example.splits.UpiPaymentHelper.normalizeUpiId(upiDraft)
                    val isUpiDraftValid = cleanUpiDraft.isEmpty() ||
                        com.example.splits.UpiPaymentHelper.isValidUpiId(cleanUpiDraft)

                    Text(
                        text = "Your Default UPI ID (for Split Payments)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Automatically pre-filled when you split an expense so friends can pay your exact share via GPay, PhonePe, or Paytm.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = upiDraft,
                        onValueChange = { upiDraft = it.take(80) },
                        label = { Text("UPI ID (optional)") },
                        placeholder = { Text("e.g. yourname@okicici") },
                        singleLine = true,
                        isError = !isUpiDraftValid,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("default_upi_id_input")
                    )
                    VaultOutlinedButton(
                        text = if (cleanUpiDraft.isEmpty() && state.defaultUpiId.isNotEmpty()) {
                            "Clear Saved UPI ID"
                        } else {
                            "Save Default UPI ID"
                        },
                        enabled = isUpiDraftValid && cleanUpiDraft != state.defaultUpiId,
                        onClick = { onSaveDefaultUpiId(cleanUpiDraft) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_default_upi_button")
                    )
                }
            }
        }

        // Sign Out
        item {
            VaultCard {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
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
            hasCloudBackup = !profile?.wrappedVaultKey.isNullOrBlank(),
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
            title = {
                Text(
                    text = "256-Bit Recovery Key",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Store this key offline in a password manager. Anyone with this key can decrypt your cloud expenses.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = hex.chunked(8).joinToString(" "),
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            },
            confirmButton = {
                VaultPrimaryButton(
                    text = "Copy & Close",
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
private fun TotpEnrollmentDialog(
    uid: String,
    totpManager: TotpManager,
    onCopySecret: (String) -> Unit,
    onDismiss: () -> Unit,
    onVerifyAndEnable: (String) -> Boolean
) {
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
        title = {
            Text(
                text = "Enable 2FA Verification",
                style = MaterialTheme.typography.titleLarge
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
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("SECRET KEY", style = MaterialTheme.typography.labelSmall)
                        Text(
                            text = secret.chunked(4).joinToString(" "),
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        TextButton(onClick = { onCopySecret(secret) }) {
                            Text("Copy Secret", maxLines = 1, softWrap = false)
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Token: ${liveCode.chunked(3).joinToString(" ")}",
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "${secondsLeft}s",
                            fontFamily = MonoFontFamily,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            softWrap = false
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
                    singleLine = true,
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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Cloud Key Backup",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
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
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = confirm,
                    onValueChange = { confirm = it },
                    label = { Text("Confirm Passphrase") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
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
        title = {
            Text(
                text = "Restore Vault Key",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (hasCloudBackup) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FilterChip(
                            selected = !useHex,
                            onClick = { useHex = false; input = "" },
                            label = { Text("Passphrase", maxLines = 1, softWrap = false) }
                        )
                        FilterChip(
                            selected = useHex,
                            onClick = { useHex = true; input = "" },
                            label = { Text("64-Char Hex", maxLines = 1, softWrap = false) }
                        )
                    }
                }
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(if (useHex) "64-Character Hex Key" else "Vault Passphrase") },
                    visualTransformation = if (useHex) VisualTransformation.None else PasswordVisualTransformation(),
                    singleLine = !useHex,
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
