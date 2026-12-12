package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.friends.FriendRecord
import com.example.friends.FriendRequest
import com.example.friends.PhoneNumberNormalizer
import com.example.friends.PublicUserProfile
import com.example.friends.RelationshipStatus
import com.example.ui.PhoneVerificationUiState
import com.example.ui.components.ResponsiveButtonPair
import com.example.ui.components.SecurityPill
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultSpacing

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManualContactEditorDialog(
    initial: FriendRecord?,
    defaultDialCode: String,
    isSubmitting: Boolean,
    onDismiss: () -> Unit,
    onSave: (name: String, rawPhone: String, dialCode: String, note: String) -> Unit
) {
    var name by remember(initial?.friendId) { mutableStateOf(initial?.displayName ?: "") }
    var dialCode by remember(initial?.friendId) {
        mutableStateOf(
            PhoneNumberNormalizer.supportedCountries
                .firstOrNull { initial?.phoneE164?.startsWith(it.dialCode) == true }
                ?.dialCode ?: defaultDialCode
        )
    }
    var phone by remember(initial?.friendId) {
        val raw = initial?.phoneE164.orEmpty()
        val stripped = if (raw.startsWith(dialCode)) raw.removePrefix(dialCode) else raw
        mutableStateOf(stripped)
    }
    var note by remember(initial?.friendId) { mutableStateOf(initial?.note ?: "") }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial == null) "Add Private Contact" else "Edit Private Contact",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(VaultSpacing.ElementGap)
            ) {
                SecurityPill(
                    label = "Mobile & notes encrypted with AES-256-GCM",
                    icon = Icons.Filled.Lock,
                    tint = MaterialTheme.colorScheme.primary
                )

                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it.take(80)
                        validationError = null
                    },
                    label = { Text("Full Name *") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_name_input")
                )

                Text(
                    text = "Country Code",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PhoneNumberNormalizer.supportedCountries.take(5).forEach { country ->
                        FilterChip(
                            selected = dialCode == country.dialCode,
                            onClick = { dialCode = country.dialCode },
                            label = {
                                Text(
                                    text = "${country.isoCode} ${country.dialCode}",
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        )
                    }
                }

                OutlinedTextField(
                    value = phone,
                    onValueChange = {
                        phone = it.take(20)
                        validationError = null
                    },
                    label = { Text("Mobile Number *") },
                    placeholder = { Text(if (dialCode == "+91") "98765 43210" else "415 555 2671") },
                    prefix = { Text("$dialCode ") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_phone_input")
                )

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(240) },
                    label = { Text("Private Note (Optional)") },
                    placeholder = { Text("e.g., College roommate, flatmate") },
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("contact_note_input")
                )

                if (!validationError.isNullOrBlank()) {
                    Text(
                        text = validationError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = if (initial == null) "Save Contact" else "Update",
                enabled = !isSubmitting,
                onClick = {
                    val cleanName = name.trim()
                    val normalized = PhoneNumberNormalizer.normalizeToE164(phone, dialCode)
                    when {
                        cleanName.isBlank() -> validationError = "Please enter a contact name."
                        normalized == null -> validationError = "Enter a valid mobile number for $dialCode."
                        else -> onSave(cleanName, phone, dialCode, note.trim())
                    }
                },
                modifier = Modifier.testTag("save_contact_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun PublicProfileDetailDialog(
    profile: PublicUserProfile,
    relationship: RelationshipStatus,
    matchingRequest: FriendRequest?,
    isMutating: Boolean,
    onDismiss: () -> Unit,
    onSendRequest: () -> Unit,
    onAcceptRequest: (FriendRequest) -> Unit,
    onRejectRequest: (FriendRequest) -> Unit,
    onCancelRequest: (FriendRequest) -> Unit,
    onRemoveFriend: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.VerifiedUser,
                    contentDescription = "Registered VaultLedger user",
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = profile.displayName,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SecurityPill(
                    label = if (profile.phoneVerified) "Registered • Verified Mobile" else "Registered VaultLedger Member",
                    icon = Icons.Filled.CheckCircle,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Only public display name and verification status are shared. Email, raw phone number, and financial records remain strictly private.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                when (relationship) {
                    RelationshipStatus.FRIEND -> {
                        Text(
                            text = "Status: Connected Friend",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    RelationshipStatus.OUTGOING_PENDING -> {
                        Text(
                            text = "Status: Friend Request Sent (Pending)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.tertiary,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    RelationshipStatus.INCOMING_PENDING -> {
                        Text(
                            text = "Status: Sent You a Friend Request",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    RelationshipStatus.NONE, RelationshipStatus.SELF -> {
                        Text(
                            text = "Status: Not Connected Yet",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            when (relationship) {
                RelationshipStatus.NONE -> {
                    VaultPrimaryButton(
                        text = "Send Request",
                        icon = Icons.Filled.PersonAdd,
                        enabled = !isMutating,
                        onClick = onSendRequest,
                        modifier = Modifier.testTag("dialog_send_friend_request_button")
                    )
                }

                RelationshipStatus.INCOMING_PENDING -> {
                    if (matchingRequest != null) {
                        ResponsiveButtonPair(
                            first = { mod ->
                                VaultOutlinedButton(
                                    text = "Decline",
                                    enabled = !isMutating,
                                    onClick = { onRejectRequest(matchingRequest) },
                                    modifier = mod
                                )
                            },
                            second = { mod ->
                                VaultPrimaryButton(
                                    text = "Accept",
                                    enabled = !isMutating,
                                    onClick = { onAcceptRequest(matchingRequest) },
                                    modifier = mod
                                )
                            }
                        )
                    }
                }

                RelationshipStatus.OUTGOING_PENDING -> {
                    if (matchingRequest != null) {
                        VaultOutlinedButton(
                            text = "Cancel Request",
                            enabled = !isMutating,
                            onClick = { onCancelRequest(matchingRequest) }
                        )
                    }
                }

                RelationshipStatus.FRIEND -> {
                    VaultOutlinedButton(
                        text = "Remove Friend",
                        enabled = !isMutating,
                        contentColor = MaterialTheme.colorScheme.error,
                        borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.6f),
                        onClick = onRemoveFriend
                    )
                }

                RelationshipStatus.SELF -> Unit
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiscoveryPrivacySettingsDialog(
    myDirectoryProfile: PublicUserProfile?,
    linkedVerifiedPhoneE164: String?,
    phoneVerification: PhoneVerificationUiState,
    isMutating: Boolean,
    onDismiss: () -> Unit,
    onSaveDiscoverySettings: (discoverabilityEnabled: Boolean, phoneDiscoverabilityEnabled: Boolean) -> Unit,
    onStartPhoneVerification: (rawPhone: String, dialCode: String) -> Unit,
    onSubmitOtpCode: (code: String) -> Unit,
    onResetPhoneVerification: () -> Unit
) {
    val isPhoneVerified = !linkedVerifiedPhoneE164.isNullOrBlank() ||
        (myDirectoryProfile?.phoneVerified == true)
    var discoverable by remember(myDirectoryProfile) {
        mutableStateOf(myDirectoryProfile?.discoverabilityEnabled ?: false)
    }
    var phoneDiscoverable by remember(myDirectoryProfile, isPhoneVerified) {
        mutableStateOf(
            isPhoneVerified && (myDirectoryProfile?.phoneDiscoverabilityEnabled ?: false)
        )
    }
    var verifyDialCode by remember { mutableStateOf(PhoneNumberNormalizer.DEFAULT_INDIA_DIAL_CODE) }
    var verifyPhoneInput by remember { mutableStateOf("") }
    var otpCodeInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = {
            onResetPhoneVerification()
            onDismiss()
        },
        title = {
            Text(
                text = "Discovery & Mobile Verification",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Allow Name Discovery",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Let registered VaultLedger users find your display name. Email & ledger data are never exposed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = discoverable,
                        onCheckedChange = { enabled ->
                            discoverable = enabled
                            if (!enabled) phoneDiscoverable = false
                        },
                        modifier = Modifier.testTag("toggle_name_discoverable")
                    )
                }

                HorizontalDivider()

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Allow Verified Mobile Search",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (isPhoneVerified) {
                                "Verified mobile (${linkedVerifiedPhoneE164?.let { PhoneNumberNormalizer.maskForDisplay(it) } ?: "linked"}). Uses server-side HMAC lookup."
                            } else {
                                "Verify and link a mobile number below to enable opt-in phone discovery."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = phoneDiscoverable && isPhoneVerified && discoverable,
                        enabled = isPhoneVerified && discoverable,
                        onCheckedChange = { phoneDiscoverable = it },
                        modifier = Modifier.testTag("toggle_phone_discoverable")
                    )
                }

                HorizontalDivider()

                Text(
                    text = if (isPhoneVerified) "Update Verified Mobile Number" else "Verify & Link Mobile Number",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Links your verified mobile number directly to your existing Google account without creating a separate account.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (!phoneVerification.awaitingOtpCode) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        PhoneNumberNormalizer.supportedCountries.take(4).forEach { country ->
                            FilterChip(
                                selected = verifyDialCode == country.dialCode,
                                onClick = { verifyDialCode = country.dialCode },
                                label = { Text("${country.isoCode} ${country.dialCode}", maxLines = 1) }
                            )
                        }
                    }

                    OutlinedTextField(
                        value = verifyPhoneInput,
                        onValueChange = { verifyPhoneInput = it.take(20) },
                        label = { Text("Mobile Number") },
                        prefix = { Text("$verifyDialCode ") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("verify_phone_input")
                    )

                    VaultOutlinedButton(
                        text = if (phoneVerification.isSendingCode) "Sending SMS..." else "Send OTP Code",
                        icon = Icons.Filled.PhoneAndroid,
                        enabled = !phoneVerification.isSendingCode && verifyPhoneInput.isNotBlank(),
                        onClick = { onStartPhoneVerification(verifyPhoneInput, verifyDialCode) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("send_phone_otp_button")
                    )
                } else {
                    Text(
                        text = "Enter the 6-digit SMS code sent to ${phoneVerification.pendingPhoneE164.orEmpty()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedTextField(
                        value = otpCodeInput,
                        onValueChange = { otpCodeInput = it.filter { ch -> ch.isDigit() }.take(6) },
                        label = { Text("6-Digit OTP Code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("phone_otp_input")
                    )
                    ResponsiveButtonPair(
                        first = { mod ->
                            VaultOutlinedButton(
                                text = "Change #",
                                enabled = !phoneVerification.isVerifyingCode,
                                onClick = {
                                    otpCodeInput = ""
                                    onResetPhoneVerification()
                                },
                                modifier = mod
                            )
                        },
                        second = { mod ->
                            VaultPrimaryButton(
                                text = if (phoneVerification.isVerifyingCode) "Linking..." else "Verify & Link",
                                enabled = !phoneVerification.isVerifyingCode && otpCodeInput.length == 6,
                                onClick = { onSubmitOtpCode(otpCodeInput) },
                                modifier = mod.testTag("confirm_phone_otp_button")
                            )
                        }
                    )
                }

                if (phoneVerification.isSendingCode || phoneVerification.isVerifyingCode) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text(
                            text = "Verifying with Firebase Authentication...",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                if (!phoneVerification.errorMessage.isNullOrBlank()) {
                    Text(
                        text = phoneVerification.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Save Privacy",
                enabled = !isMutating,
                onClick = {
                    onSaveDiscoverySettings(discoverable, phoneDiscoverable)
                    onDismiss()
                },
                modifier = Modifier.testTag("save_discovery_privacy_button")
            )
        },
        dismissButton = {
            TextButton(onClick = {
                onResetPhoneVerification()
                onDismiss()
            }) {
                Text("Close")
            }
        }
    )
}

@Composable
fun RedeemInviteLinkDialog(
    isMutating: Boolean,
    onDismiss: () -> Unit,
    onRedeem: (String) -> Unit
) {
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Redeem VaultLedger Invite", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Paste an invitation link or code sent by a friend. Redeeming sends a friend request for explicit confirmation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.take(180) },
                    label = { Text("Invitation Link or Code") },
                    placeholder = { Text("https://vaultledger.app/invite/...") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("redeem_invite_input")
                )
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Verify Invite",
                icon = Icons.Filled.Link,
                enabled = !isMutating && input.trim().length >= 24,
                onClick = { onRedeem(input.trim()) },
                modifier = Modifier.testTag("confirm_redeem_invite_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun LinkContactToFriendDialog(
    contact: FriendRecord,
    registeredFriends: List<FriendRecord>,
    isMutating: Boolean,
    onDismiss: () -> Unit,
    onConfirmLink: (PublicUserProfile) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Link \"${contact.displayName}\"", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Explicitly link this manual contact to a registered VaultLedger friend. Historical records and encrypted notes are preserved without duplicating entries.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (registeredFriends.isEmpty()) {
                    Text(
                        text = "No registered friends connected yet. Search for their VaultLedger account and connect as friends first.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    registeredFriends.forEach { friend ->
                        val friendUid = friend.linkedUid
                        if (!friendUid.isNullOrBlank()) {
                            VaultOutlinedButton(
                                text = "Link to ${friend.displayName}",
                                icon = Icons.Filled.Link,
                                enabled = !isMutating,
                                onClick = {
                                    onConfirmLink(
                                        PublicUserProfile(
                                            uid = friendUid,
                                            displayName = friend.displayName,
                                            discoverabilityEnabled = true
                                        )
                                    )
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
fun ConfirmDestructiveFriendActionDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            VaultPrimaryButton(
                text = confirmLabel,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                onClick = onConfirm
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
