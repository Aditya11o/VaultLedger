package com.example.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.LedgerFormatting
import com.example.friends.FriendRecord
import com.example.splits.SplitType
import com.example.splits.UpiPaymentHelper
import com.example.ui.components.VaultFilterChip
import com.example.ui.components.VaultInputShape
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.vaultTextFieldColors
import com.example.ui.theme.VaultTheme

/**
 * Dialog to launch a real NPCI UPI payment app to a friend from chat.
 * Clearly informs the user that VaultLedger cannot auto-verify external UPI settlement until confirmed.
 */
@Composable
fun ChatSendUpiDialog(
    friendName: String,
    currencyCode: String,
    prefillUpiId: String,
    prefillAmountCents: Long = 0L,
    prefillNote: String = "",
    onDismiss: () -> Unit,
    onLaunchUpi: (amountCents: Long, recipientUpiId: String, note: String) -> Unit
) {
    val vaultColors = VaultTheme.colors
    var amountInput by remember {
        mutableStateOf(
            if (prefillAmountCents > 0L) {
                LedgerFormatting.formatMinorUnitsForInput(prefillAmountCents, currencyCode)
            } else ""
        )
    }
    var upiIdInput by remember { mutableStateOf(prefillUpiId) }
    var noteInput by remember { mutableStateOf(prefillNote.ifBlank { "Payment to $friendName" }) }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Filled.Send, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Pay $friendName via UPI", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = {
                        amountInput = it
                        validationError = null
                    },
                    label = { Text("Amount ($currencyCode)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_upi_amount_input")
                )
                OutlinedTextField(
                    value = upiIdInput,
                    onValueChange = {
                        upiIdInput = it
                        validationError = null
                    },
                    label = { Text("$friendName's UPI ID (e.g. name@okicici)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_upi_vpa_input")
                )
                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it.take(50) },
                    label = { Text("Payment Note") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_upi_note_input")
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = vaultColors.warningContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, vaultColors.warning.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "Opens GPay, PhonePe, Paytm, or BHIM with the amount pre-filled. VaultLedger records the UPI launch transparently as Awaiting Confirmation until you confirm.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                validationError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Open UPI App",
                minHeight = 44.dp,
                onClick = {
                    val minor = LedgerFormatting.parseAmountToMinorUnits(amountInput, currencyCode)
                    val cleanVpa = UpiPaymentHelper.normalizeUpiId(upiIdInput)
                    when {
                        minor == null || minor <= 0L -> validationError = "Enter a valid amount greater than zero."
                        !UpiPaymentHelper.isValidUpiId(cleanVpa) -> validationError = "Enter a valid UPI ID (e.g. friend@oksbi)."
                        else -> {
                            onDismiss()
                            onLaunchUpi(minor, cleanVpa, noteInput.trim())
                        }
                    }
                },
                modifier = Modifier.testTag("chat_upi_launch_confirm")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Dialog to create a real payment request in chat (backed by `/shared_expenses`).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatPaymentRequestDialog(
    friendName: String,
    currencyCode: String,
    defaultUpiId: String,
    onDismiss: () -> Unit,
    onSubmitRequest: (amountCents: Long, description: String, dueAtMs: Long, payerUpiId: String) -> Unit
) {
    var amountInput by remember { mutableStateOf("") }
    var descriptionInput by remember { mutableStateOf("") }
    var upiIdInput by remember { mutableStateOf(defaultUpiId) }
    var selectedDueDays by remember { mutableLongStateOf(0L) }
    var validationError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Filled.Payments, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Request from $friendName", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = {
                        amountInput = it
                        validationError = null
                    },
                    label = { Text("Request Amount ($currencyCode)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_req_amount_input")
                )
                OutlinedTextField(
                    value = descriptionInput,
                    onValueChange = {
                        descriptionInput = it.take(80)
                        validationError = null
                    },
                    label = { Text("What is this for? (e.g. Dinner, Cab fare)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_req_desc_input")
                )
                OutlinedTextField(
                    value = upiIdInput,
                    onValueChange = { upiIdInput = it.take(80) },
                    label = { Text("Your UPI ID (optional, for instant pay)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_req_upi_input")
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Optional Due Date",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(0L to "No due date", 1L to "Tomorrow", 3L to "In 3 days", 7L to "In 7 days")
                            .forEach { (days, label) ->
                                VaultFilterChip(
                                    selected = selectedDueDays == days,
                                    onClick = { selectedDueDays = days },
                                    label = label
                                )
                            }
                    }
                }

                validationError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Send Request",
                minHeight = 44.dp,
                onClick = {
                    val minor = LedgerFormatting.parseAmountToMinorUnits(amountInput, currencyCode)
                    val cleanUpi = UpiPaymentHelper.normalizeUpiId(upiIdInput)
                    when {
                        minor == null || minor <= 0L -> validationError = "Enter a valid amount greater than zero."
                        cleanUpi.isNotEmpty() && !UpiPaymentHelper.isValidUpiId(cleanUpi) ->
                            validationError = "UPI ID format is invalid (or leave blank)."
                        else -> {
                            val dueMs = if (selectedDueDays > 0L) {
                                System.currentTimeMillis() + selectedDueDays * 86_400_000L
                            } else 0L
                            onDismiss()
                            onSubmitRequest(
                                minor,
                                descriptionInput.trim().ifBlank { "Payment Request" },
                                dueMs,
                                cleanUpi
                            )
                        }
                    }
                },
                modifier = Modifier.testTag("chat_req_submit_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Dialog to create an Equal or Custom bill split directly inside a chat conversation,
 * pre-selecting the current chat friend and optionally adding more connected friends.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChatSplitBillDialog(
    chatFriendUid: String,
    chatFriendName: String,
    allRegisteredFriends: List<FriendRecord>,
    currencyCode: String,
    defaultUpiId: String,
    onDismiss: () -> Unit,
    onCreateSplit: (
        title: String,
        note: String,
        totalAmountCents: Long,
        selectedFriends: List<FriendRecord>,
        splitType: SplitType,
        payerShareCents: Long?,
        customFriendShares: Map<String, Long>,
        payerUpiId: String
    ) -> Unit
) {
    val primaryFriend = remember(chatFriendUid, chatFriendName, allRegisteredFriends) {
        allRegisteredFriends.firstOrNull { it.linkedUid == chatFriendUid }
            ?: FriendRecord(
                friendId = "reg_$chatFriendUid",
                linkedUid = chatFriendUid,
                displayName = chatFriendName
            )
    }

    var titleInput by remember { mutableStateOf("") }
    var totalInput by remember { mutableStateOf("") }
    var noteInput by remember { mutableStateOf("") }
    var upiInput by remember { mutableStateOf(defaultUpiId) }
    var splitType by remember { mutableStateOf(SplitType.EQUAL) }
    var selectedFriendUids by remember { mutableStateOf(setOf(chatFriendUid)) }
    var myCustomShareInput by remember { mutableStateOf("") }
    val friendCustomInputs = remember { mutableStateMapOf<String, String>() }
    var validationError by remember { mutableStateOf<String?>(null) }

    val selectedFriends = remember(selectedFriendUids, allRegisteredFriends, primaryFriend) {
        val map = allRegisteredFriends.associateBy { it.linkedUid.orEmpty() }
        selectedFriendUids.mapNotNull { uid ->
            if (uid == chatFriendUid) primaryFriend else map[uid]
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Filled.ReceiptLong, contentDescription = null, tint = VaultTheme.colors.info)
                Text("Split Bill in Chat", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = {
                        titleInput = it.take(80)
                        validationError = null
                    },
                    label = { Text("Bill Title (e.g. Tea & Snacks, Dinner)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_split_title_input")
                )

                OutlinedTextField(
                    value = totalInput,
                    onValueChange = {
                        totalInput = it
                        validationError = null
                    },
                    label = { Text("Total Bill Amount ($currencyCode)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_split_total_input")
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VaultFilterChip(
                        selected = splitType == SplitType.EQUAL,
                        onClick = { splitType = SplitType.EQUAL },
                        label = "Equal Split",
                        modifier = Modifier.testTag("chat_split_type_equal")
                    )
                    VaultFilterChip(
                        selected = splitType == SplitType.CUSTOM,
                        onClick = { splitType = SplitType.CUSTOM },
                        label = "Custom / Unequal",
                        modifier = Modifier.testTag("chat_split_type_custom")
                    )
                }

                // Participant selection (chat friend always included; other connected friends optional)
                val otherFriends = allRegisteredFriends.filter {
                    !it.linkedUid.isNullOrBlank() && it.linkedUid != chatFriendUid
                }
                if (otherFriends.isNotEmpty()) {
                    Text(
                        text = "Include more friends (optional)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        otherFriends.forEach { friend ->
                            val fUid = friend.linkedUid ?: return@forEach
                            val checked = fUid in selectedFriendUids
                            VaultFilterChip(
                                selected = checked,
                                onClick = {
                                    selectedFriendUids = if (checked) {
                                        selectedFriendUids - fUid
                                    } else {
                                        selectedFriendUids + fUid
                                    }
                                },
                                label = friend.displayName
                            )
                        }
                    }
                }

                if (splitType == SplitType.CUSTOM) {
                    HorizontalDivider(color = VaultTheme.colors.borderSubtle)
                    Text(
                        text = "Enter exact share per person (must equal total)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = myCustomShareInput,
                        onValueChange = {
                            myCustomShareInput = it
                            validationError = null
                        },
                        label = { Text("Your share ($currencyCode, 0 if friend owes all)") },
                        singleLine = true,
                        shape = VaultInputShape,
                        colors = vaultTextFieldColors(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                    selectedFriends.forEach { friend ->
                        val fUid = friend.linkedUid ?: return@forEach
                        OutlinedTextField(
                            value = friendCustomInputs[fUid].orEmpty(),
                            onValueChange = {
                                friendCustomInputs[fUid] = it
                                validationError = null
                            },
                            label = { Text("${friend.displayName}'s share ($currencyCode)") },
                            singleLine = true,
                            shape = VaultInputShape,
                            colors = vaultTextFieldColors(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                OutlinedTextField(
                    value = upiInput,
                    onValueChange = { upiInput = it.take(80) },
                    label = { Text("Your UPI ID (optional)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = noteInput,
                    onValueChange = { noteInput = it.take(120) },
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                validationError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Create & Share",
                minHeight = 44.dp,
                onClick = {
                    val totalMinor = LedgerFormatting.parseAmountToMinorUnits(totalInput, currencyCode)
                    val cleanUpi = UpiPaymentHelper.normalizeUpiId(upiInput)
                    if (totalMinor == null || totalMinor <= 0L) {
                        validationError = "Enter a valid total amount."
                        return@VaultPrimaryButton
                    }
                    if (cleanUpi.isNotEmpty() && !UpiPaymentHelper.isValidUpiId(cleanUpi)) {
                        validationError = "Enter a valid UPI ID or leave it empty."
                        return@VaultPrimaryButton
                    }

                    if (splitType == SplitType.CUSTOM) {
                        val myMinor = if (myCustomShareInput.isBlank()) 0L
                        else LedgerFormatting.parseAmountToMinorUnits(myCustomShareInput, currencyCode) ?: -1L
                        if (myMinor < 0L) {
                            validationError = "Enter a valid amount for your share."
                            return@VaultPrimaryButton
                        }
                        val friendShares = LinkedHashMap<String, Long>()
                        var sum = myMinor
                        for (friend in selectedFriends) {
                            val fUid = friend.linkedUid ?: continue
                            val shareMinor = LedgerFormatting.parseAmountToMinorUnits(
                                friendCustomInputs[fUid].orEmpty(),
                                currencyCode
                            ) ?: -1L
                            if (shareMinor < 0L) {
                                validationError = "Enter a valid share for ${friend.displayName}."
                                return@VaultPrimaryButton
                            }
                            friendShares[fUid] = shareMinor
                            sum += shareMinor
                        }
                        if (sum != totalMinor) {
                            val diff = LedgerFormatting.formatCents(kotlin.math.abs(totalMinor - sum), currencyCode)
                            validationError = "Shares must equal total (off by $diff)."
                            return@VaultPrimaryButton
                        }
                        onDismiss()
                        onCreateSplit(
                            titleInput.trim().ifBlank { "Shared Split" },
                            noteInput.trim(),
                            totalMinor,
                            selectedFriends,
                            SplitType.CUSTOM,
                            myMinor,
                            friendShares,
                            cleanUpi
                        )
                    } else {
                        onDismiss()
                        onCreateSplit(
                            titleInput.trim().ifBlank { "Shared Split" },
                            noteInput.trim(),
                            totalMinor,
                            selectedFriends,
                            SplitType.EQUAL,
                            null,
                            emptyMap(),
                            cleanUpi
                        )
                    }
                },
                modifier = Modifier.testTag("chat_split_submit_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/**
 * Privacy & E2EE Security Controls Dialog for Chat.
 */
@Composable
fun ChatPrivacySettingsDialog(
    keyVersion: Int,
    showOnlineStatus: Boolean,
    showLastSeen: Boolean,
    chatNotificationsEnabled: Boolean,
    onToggleOnlineStatus: (Boolean) -> Unit,
    onToggleLastSeen: (Boolean) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onRotateKey: () -> Unit,
    onDismiss: () -> Unit
) {
    val vaultColors = VaultTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Chat Privacy & Security", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                ) {
                    Text(
                        text = "Messages and payment updates stay private between you and your friend (Security Key v$keyVersion).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp)
                    )
                }

                PrivacyToggleRow(
                    title = "Show Online Status",
                    subtitle = "Display when you are actively using VaultLedger",
                    checked = showOnlineStatus,
                    onCheckedChange = onToggleOnlineStatus,
                    testTag = "chat_privacy_online_toggle"
                )
                PrivacyToggleRow(
                    title = "Show Last Seen",
                    subtitle = "Share your last active timestamp with friends",
                    checked = showLastSeen,
                    onCheckedChange = onToggleLastSeen,
                    testTag = "chat_privacy_last_seen_toggle"
                )
                PrivacyToggleRow(
                    title = "Chat & Payment Alerts",
                    subtitle = "Show notifications for new messages and payment requests while app is active",
                    checked = chatNotificationsEnabled,
                    onCheckedChange = onToggleNotifications,
                    testTag = "chat_privacy_notifications_toggle"
                )

                HorizontalDivider(color = vaultColors.borderSubtle)

                VaultOutlinedButton(
                    text = "Refresh Chat Security Key",
                    icon = Icons.Filled.Key,
                    minHeight = 44.dp,
                    onClick = {
                        onRotateKey()
                        onDismiss()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_rotate_key_button")
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun PrivacyToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
