package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.chat.PresenceDisplayStatus
import com.example.data.LedgerFormatting
import com.example.friends.FriendRecord
import com.example.friends.FriendRequest
import com.example.friends.PhoneNumberNormalizer
import com.example.friends.PublicUserProfile
import com.example.friends.RelationshipStatus
import com.example.friends.UsernameValidator
import com.example.splits.FriendNetBalanceSummary
import com.example.ui.components.ResponsiveButtonPair
import com.example.ui.components.SecurityPill
import com.example.ui.components.VaultAvatar
import com.example.ui.components.VaultFilterChip
import com.example.ui.components.VaultInputShape
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultSpacing
import com.example.ui.components.VaultStatusBadge
import com.example.ui.components.vaultTextFieldColors
import com.example.ui.theme.VaultTheme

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
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(
                text = if (initial == null) "Add Private Contact" else "Edit Private Contact",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(VaultSpacing.ElementGap)
            ) {
                SecurityPill(
                    label = "Private to your account",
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
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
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
                        VaultFilterChip(
                            selected = dialCode == country.dialCode,
                            onClick = { dialCode = country.dialCode },
                            label = "${country.isoCode} ${country.dialCode}"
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
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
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
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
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
                minHeight = 44.dp,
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
    onRemoveFriend: () -> Unit,
    presenceStatus: PresenceDisplayStatus? = null,
    netBalanceSummary: FriendNetBalanceSummary? = null,
    onStartChat: (() -> Unit)? = null
) {
    val vaultColors = VaultTheme.colors

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box {
                    VaultAvatar(
                        name = profile.displayName,
                        size = 44.dp,
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    if (relationship == RelationshipStatus.FRIEND && presenceStatus?.isOnlineDotVisible == true) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(2.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
                Column {
                    Text(
                        text = profile.displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitleText = buildString {
                        val handle = profile.username?.takeIf { it.isNotBlank() }?.let { "@$it" }
                            ?: "Registered Member"
                        append(handle)
                        if (relationship == RelationshipStatus.FRIEND && presenceStatus != null) {
                            append(" · ${presenceStatus.displayLabel}")
                        }
                    }
                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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
                    text = if (relationship == RelationshipStatus.FRIEND) {
                        "Connected friend on VaultLedger. Chats stay private and connect directly with your shared bills and UPI payments."
                    } else {
                        "Only public display name and verification status are shared. Email, raw phone number, and financial records remain strictly private."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                when (relationship) {
                    RelationshipStatus.FRIEND -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            VaultStatusBadge(
                                label = "Connected Friend",
                                icon = Icons.Filled.CheckCircle,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            if (presenceStatus != null) {
                                VaultStatusBadge(
                                    label = presenceStatus.displayLabel,
                                    tint = if (presenceStatus.isOnlineDotVisible) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }

                        if (netBalanceSummary != null && !netBalanceSummary.isEvenNet) {
                            val formatted = LedgerFormatting.formatCents(
                                netBalanceSummary.absNetCents,
                                netBalanceSummary.currencyCode
                            )
                            VaultStatusBadge(
                                label = if (netBalanceSummary.friendOwesMeNet) {
                                    "Owes you $formatted (${netBalanceSummary.totalOpenBillCount} open)"
                                } else {
                                    "You owe $formatted (${netBalanceSummary.totalOpenBillCount} open)"
                                },
                                tint = if (netBalanceSummary.friendOwesMeNet) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    vaultColors.warning
                                }
                            )
                        }
                    }

                    RelationshipStatus.OUTGOING_PENDING -> {
                        VaultStatusBadge(
                            label = "Friend Request Sent (Pending)",
                            tint = vaultColors.info
                        )
                    }

                    RelationshipStatus.INCOMING_PENDING -> {
                        VaultStatusBadge(
                            label = "Sent You a Friend Request",
                            tint = vaultColors.warning
                        )
                    }

                    RelationshipStatus.NONE, RelationshipStatus.SELF -> {
                        VaultStatusBadge(
                            label = "Not Connected Yet",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            containerColor = vaultColors.surfaceElevated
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
                        minHeight = 44.dp,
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
                                    minHeight = 44.dp,
                                    onClick = { onRejectRequest(matchingRequest) },
                                    modifier = mod
                                )
                            },
                            second = { mod ->
                                VaultPrimaryButton(
                                    text = "Accept",
                                    enabled = !isMutating,
                                    minHeight = 44.dp,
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
                            minHeight = 44.dp,
                            onClick = { onCancelRequest(matchingRequest) }
                        )
                    }
                }

                RelationshipStatus.FRIEND -> {
                    if (onStartChat != null) {
                        ResponsiveButtonPair(
                            first = { mod ->
                                VaultOutlinedButton(
                                    text = "Remove",
                                    enabled = !isMutating,
                                    minHeight = 44.dp,
                                    contentColor = MaterialTheme.colorScheme.error,
                                    borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.55f),
                                    onClick = onRemoveFriend,
                                    modifier = mod
                                )
                            },
                            second = { mod ->
                                VaultPrimaryButton(
                                    text = "Chat",
                                    icon = Icons.Filled.Chat,
                                    enabled = !isMutating,
                                    minHeight = 44.dp,
                                    onClick = onStartChat,
                                    modifier = mod.testTag("dialog_start_chat_button")
                                )
                            }
                        )
                    } else {
                        VaultOutlinedButton(
                            text = "Remove Friend",
                            enabled = !isMutating,
                            minHeight = 44.dp,
                            contentColor = MaterialTheme.colorScheme.error,
                            borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.55f),
                            onClick = onRemoveFriend
                        )
                    }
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

@Composable
fun DiscoveryPrivacySettingsDialog(
    myDirectoryProfile: PublicUserProfile?,
    isMutating: Boolean,
    onDismiss: () -> Unit,
    onSaveDiscoverySettings: (discoverabilityEnabled: Boolean) -> Unit,
    onClaimUsername: (String) -> Unit,
    onReleaseUsername: () -> Unit
) {
    val vaultColors = VaultTheme.colors
    var discoverable by remember(myDirectoryProfile) {
        mutableStateOf(myDirectoryProfile?.discoverabilityEnabled ?: false)
    }
    var usernameInput by remember(myDirectoryProfile?.username) {
        mutableStateOf(myDirectoryProfile?.username.orEmpty())
    }
    var usernameError by remember { mutableStateOf<String?>(null) }
    val currentUsername = myDirectoryProfile?.username?.takeIf { it.isNotBlank() }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(
                text = "Discovery & @Username",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Allow Name & @Username Discovery",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Let verified VaultLedger users find you by display name or @username. Financial records are never exposed.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Switch(
                        checked = discoverable,
                        onCheckedChange = { discoverable = it },
                        modifier = Modifier.testTag("toggle_name_discoverable")
                    )
                }

                HorizontalDivider(color = vaultColors.borderSubtle)

                Text(
                    text = if (currentUsername != null) "Your @Username (@$currentUsername)" else "Claim a Unique @Username",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "3–24 lowercase letters, digits, or single underscores.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = usernameInput,
                    onValueChange = {
                        usernameInput = it.take(25)
                        usernameError = null
                    },
                    label = { Text("Username Handle") },
                    prefix = { Text("@") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    isError = usernameError != null,
                    supportingText = usernameError?.let { msg -> { Text(msg) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("username_handle_input")
                )

                ResponsiveButtonPair(
                    first = { mod ->
                        VaultPrimaryButton(
                            text = if (currentUsername == null) "Claim Handle" else "Update Handle",
                            enabled = !isMutating && usernameInput.isNotBlank(),
                            minHeight = 44.dp,
                            onClick = {
                                val err = UsernameValidator.validate(usernameInput)
                                if (err != null) {
                                    usernameError = err
                                } else {
                                    onClaimUsername(usernameInput)
                                }
                            },
                            modifier = mod.testTag("claim_username_button")
                        )
                    },
                    second = { mod ->
                        VaultOutlinedButton(
                            text = "Release",
                            enabled = !isMutating && currentUsername != null,
                            minHeight = 44.dp,
                            onClick = onReleaseUsername,
                            modifier = mod.testTag("release_username_button")
                        )
                    }
                )
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Save Privacy",
                enabled = !isMutating,
                minHeight = 44.dp,
                onClick = {
                    onSaveDiscoverySettings(discoverable)
                    onDismiss()
                },
                modifier = Modifier.testTag("save_discovery_privacy_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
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
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(
                text = "Redeem VaultLedger Invite",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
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
                minHeight = 44.dp,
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
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(
                text = "Link \"${contact.displayName}\"",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Link this contact to a registered VaultLedger friend. Existing records and private notes are kept without creating duplicates.",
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
                                minHeight = 44.dp,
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
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = confirmLabel,
                minHeight = 44.dp,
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
