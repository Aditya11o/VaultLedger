package com.example.ui.chat

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Reply
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.chat.ChatMessage
import com.example.chat.ChatMessageType
import com.example.chat.ConversationParticipantState
import com.example.data.LedgerFormatting
import com.example.splits.SharedExpenseSplit
import com.example.splits.SplitShareStatus
import com.example.splits.SplitType
import com.example.ui.components.ResponsiveButtonPair
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultStatusBadge
import com.example.ui.theme.VaultTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Interactive fintech payment card embedded directly inside the chat timeline.
 * Live payment statuses always read from the single-source-of-truth [linkedSplit] in `/shared_expenses`.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PaymentMessageCard(
    message: ChatMessage,
    viewerUid: String,
    friendUid: String,
    friendName: String,
    linkedSplit: SharedExpenseSplit?,
    peerParticipantState: ConversationParticipantState?,
    onPayViaUpi: (amountCents: Long, currencyCode: String, upiId: String, description: String, splitId: String) -> Unit,
    onClaimPaid: (splitId: String) -> Unit,
    onConfirmPaid: (splitId: String, debtorUid: String, amountCents: Long, currencyCode: String, description: String) -> Unit,
    onDeclineClaim: (splitId: String, debtorUid: String) -> Unit,
    onDeclineRequest: (ChatMessage) -> Unit,
    onViewSplitDetails: (splitId: String) -> Unit,
    onReply: (ChatMessage) -> Unit,
    onTogglePin: (ChatMessage) -> Unit,
    isLoggedToLedger: Boolean = false,
    onLogToLedger: ((message: ChatMessage, amountCents: Long, description: String, isIncoming: Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val isMine = message.isMine(viewerUid)
    val vaultColors = VaultTheme.colors
    val payload = message.decryptedPayload
    var showMenu by remember { mutableStateOf(false) }

    if (message.isDeleted || payload == null || message.decryptionError) {
        ChatMessageBubble(
            message = message,
            viewerUid = viewerUid,
            friendName = friendName,
            peerParticipantState = peerParticipantState,
            onReply = onReply,
            onEdit = {},
            onDelete = {},
            onTogglePin = onTogglePin,
            modifier = modifier
        )
        return
    }

    val currency = linkedSplit?.currencyCode?.ifBlank { payload.currencyCode } ?: payload.currencyCode.ifBlank { "INR" }
    val displayAmountCents = when (message.messageType) {
        ChatMessageType.SPLIT_EXPENSE -> linkedSplit?.totalAmountCents ?: payload.amountCents
        else -> payload.amountCents.takeIf { it > 0L } ?: linkedSplit?.totalAmountCents ?: 0L
    }
    val formattedAmount = LedgerFormatting.formatCents(displayAmountCents, currency)

    val (cardTitle, cardIcon, accentTint) = when (message.messageType) {
        ChatMessageType.PAYMENT_REQUEST -> Triple(
            if (isMine) "Payment Request Sent" else "Payment Request",
            Icons.Filled.Payments,
            MaterialTheme.colorScheme.primary
        )
        ChatMessageType.SPLIT_EXPENSE -> Triple(
            if (linkedSplit?.splitType == SplitType.CUSTOM) "Custom Bill Split" else "Equal Bill Split",
            Icons.Filled.ReceiptLong,
            vaultColors.info
        )
        ChatMessageType.UPI_PAYMENT_INTENT -> Triple(
            "UPI Payment Launched",
            Icons.Filled.Send,
            vaultColors.warning
        )
        ChatMessageType.SETTLEMENT_EVENT -> Triple(
            "Payment Settled",
            Icons.Filled.CheckCircle,
            MaterialTheme.colorScheme.primary
        )
        ChatMessageType.IMAGE -> Triple("Shared Photo", Icons.Filled.ReceiptLong, MaterialTheme.colorScheme.primary)
        ChatMessageType.TEXT -> Triple("Message", Icons.Filled.AccountBalanceWallet, MaterialTheme.colorScheme.primary)
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
    ) {
        Box {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, accentTint.copy(alpha = 0.42f)),
                tonalElevation = 1.dp,
                modifier = Modifier
                    .widthIn(min = 248.dp, max = 336.dp)
                    .combinedClickable(
                        onClick = {},
                        onLongClick = { showMenu = true }
                    )
                    .testTag("chat_payment_card_${message.messageId}")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Header strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = accentTint.copy(alpha = 0.14f)
                            ) {
                                Icon(
                                    imageVector = cardIcon,
                                    contentDescription = cardTitle,
                                    tint = accentTint,
                                    modifier = Modifier
                                        .padding(7.dp)
                                        .size(18.dp)
                                )
                            }
                            Text(
                                text = cardTitle,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (message.isPinned) {
                            Icon(
                                imageVector = Icons.Filled.PushPin,
                                contentDescription = "Pinned",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    // Amount + Description + Live Status Badge
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = formattedAmount,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (payload.paymentDescription.isNotBlank()) {
                            Text(
                                text = payload.paymentDescription,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (payload.dueAtMs > 0L) {
                            val dueFmt = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
                            Text(
                                text = "Due ${dueFmt.format(Date(payload.dueAtMs))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = vaultColors.warning
                            )
                        }
                    }

                    // Type-specific live status & interactive actions
                    when (message.messageType) {
                        ChatMessageType.PAYMENT_REQUEST -> {
                            PaymentRequestInteractiveBody(
                                message = message,
                                viewerUid = viewerUid,
                                friendUid = friendUid,
                                linkedSplit = linkedSplit,
                                fallbackAmountCents = payload.amountCents,
                                fallbackCurrency = currency,
                                fallbackUpiId = payload.upiId,
                                description = payload.paymentDescription,
                                onPayViaUpi = onPayViaUpi,
                                onClaimPaid = onClaimPaid,
                                onConfirmPaid = onConfirmPaid,
                                onDeclineClaim = onDeclineClaim,
                                onDeclineRequest = onDeclineRequest
                            )
                        }

                        ChatMessageType.SPLIT_EXPENSE -> {
                            SplitExpenseInteractiveBody(
                                viewerUid = viewerUid,
                                friendUid = friendUid,
                                friendName = friendName,
                                linkedSplit = linkedSplit,
                                fallbackSplitId = message.referenceId.ifBlank { payload.splitId },
                                onPayViaUpi = onPayViaUpi,
                                onClaimPaid = onClaimPaid,
                                onConfirmPaid = onConfirmPaid,
                                onDeclineClaim = onDeclineClaim,
                                onViewSplitDetails = onViewSplitDetails
                            )
                        }

                        ChatMessageType.UPI_PAYMENT_INTENT -> {
                            VaultStatusBadge(
                                label = "Awaiting Confirmation",
                                tint = vaultColors.warning
                            )
                            Text(
                                text = buildString {
                                    append("UPI app was opened externally")
                                    if (payload.upiId.isNotBlank()) append(" (${payload.upiId})")
                                    append(". Confirm once transfer completes.")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            val linkedId = message.referenceId.ifBlank { payload.splitId }
                            if (linkedId.isNotBlank() && isMine && linkedSplit != null) {
                                val myShare = linkedSplit.shareFor(viewerUid)
                                if (myShare != null && myShare.status == SplitShareStatus.UNPAID) {
                                    VaultPrimaryButton(
                                        text = "I've Completed UPI Payment",
                                        minHeight = 42.dp,
                                        onClick = { onClaimPaid(linkedId) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("upi_card_claim_paid_$linkedId")
                                    )
                                }
                            }
                        }

                        ChatMessageType.SETTLEMENT_EVENT -> {
                            VaultStatusBadge(
                                label = "Confirmed & Settled",
                                icon = Icons.Filled.CheckCircle,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            if (payload.note.isNotBlank()) {
                                Text(
                                    text = payload.note,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (onLogToLedger != null && displayAmountCents > 0L) {
                                val desc = payload.paymentDescription.ifBlank { "Chat settlement with $friendName" }
                                if (isLoggedToLedger) {
                                    VaultStatusBadge(
                                        label = "Logged to Personal Ledger",
                                        icon = Icons.Filled.CheckCircle,
                                        tint = VaultTheme.colors.positive
                                    )
                                } else {
                                    VaultOutlinedButton(
                                        text = if (isMine) "Log Income to My Ledger" else "Log Expense to My Ledger",
                                        minHeight = 40.dp,
                                        onClick = { onLogToLedger(message, displayAmountCents, desc, isMine) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("chat_log_to_ledger_${message.messageId}")
                                    )
                                }
                            }
                        }

                        ChatMessageType.IMAGE,
                        ChatMessageType.TEXT -> Unit
                    }

                    HorizontalDivider(color = vaultColors.borderSubtle.copy(alpha = 0.6f))

                    // Timestamp + delivery receipt
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Private & Synced",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = formatMessageTime(message.createdAtMs),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (isMine) {
                                DeliveryIndicatorIcon(
                                    state = message.deliveryState(viewerUid, peerParticipantState)
                                )
                            }
                        }
                    }
                }
            }

            DropdownMenu(
                expanded = showMenu,
                onDismissRequest = { showMenu = false }
            ) {
                DropdownMenuItem(
                    text = { Text("Reply") },
                    leadingIcon = { Icon(Icons.Filled.Reply, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onReply(message)
                    }
                )
                DropdownMenuItem(
                    text = { Text(if (message.isPinned) "Unpin" else "Pin card") },
                    leadingIcon = { Icon(Icons.Filled.PushPin, contentDescription = null) },
                    onClick = {
                        showMenu = false
                        onTogglePin(message)
                    }
                )
            }
        }
    }
}

@Composable
private fun PaymentRequestInteractiveBody(
    message: ChatMessage,
    viewerUid: String,
    friendUid: String,
    linkedSplit: SharedExpenseSplit?,
    fallbackAmountCents: Long,
    fallbackCurrency: String,
    fallbackUpiId: String,
    description: String,
    onPayViaUpi: (Long, String, String, String, String) -> Unit,
    onClaimPaid: (String) -> Unit,
    onConfirmPaid: (String, String, Long, String, String) -> Unit,
    onDeclineClaim: (String, String) -> Unit,
    onDeclineRequest: (ChatMessage) -> Unit
) {
    val vaultColors = VaultTheme.colors
    val isRequester = message.isMine(viewerUid)
    val debtorUid = if (isRequester) friendUid else viewerUid
    val debtorShare = linkedSplit?.shareFor(debtorUid)
    val splitId = linkedSplit?.id ?: message.referenceId
    val upiToPay = linkedSplit?.payerUpiId?.ifBlank { fallbackUpiId } ?: fallbackUpiId
    val dueCents = debtorShare?.shareCents ?: fallbackAmountCents
    val currency = linkedSplit?.currencyCode?.ifBlank { fallbackCurrency } ?: fallbackCurrency

    val isPaid = linkedSplit?.isSettled == true || debtorShare?.isPaid == true
    val isClaimed = !isPaid && debtorShare?.isClaimedPaid == true
    val isDeclined = !isPaid && message.requestDeclined

    when {
        isPaid -> {
            VaultStatusBadge(
                label = "Paid",
                icon = Icons.Filled.CheckCircle,
                tint = MaterialTheme.colorScheme.primary
            )
        }
        isDeclined -> {
            VaultStatusBadge(
                label = "Declined",
                icon = Icons.Filled.Close,
                tint = MaterialTheme.colorScheme.error
            )
        }
        isClaimed -> {
            VaultStatusBadge(
                label = "Payment Claimed · Verify",
                tint = vaultColors.warning
            )
            if (isRequester && splitId.isNotBlank()) {
                ResponsiveButtonPair(
                    first = { mod ->
                        VaultOutlinedButton(
                            text = "Not Received",
                            minHeight = 42.dp,
                            contentColor = MaterialTheme.colorScheme.error,
                            borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                            onClick = { onDeclineClaim(splitId, debtorUid) },
                            modifier = mod.testTag("chat_decline_claim_$splitId")
                        )
                    },
                    second = { mod ->
                        VaultPrimaryButton(
                            text = "Confirm Paid",
                            minHeight = 42.dp,
                            onClick = { onConfirmPaid(splitId, debtorUid, dueCents, currency, description) },
                            modifier = mod.testTag("chat_confirm_paid_$splitId")
                        )
                    }
                )
            } else {
                Text(
                    text = "Awaiting requester's confirmation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        else -> {
            VaultStatusBadge(
                label = "Pending",
                tint = vaultColors.info
            )
            if (!isRequester && splitId.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ResponsiveButtonPair(
                        first = { mod ->
                            VaultPrimaryButton(
                                text = "Pay via UPI",
                                minHeight = 42.dp,
                                onClick = { onPayViaUpi(dueCents, currency, upiToPay, description, splitId) },
                                modifier = mod.testTag("chat_req_pay_upi_$splitId")
                            )
                        },
                        second = { mod ->
                            VaultOutlinedButton(
                                text = "I've Paid",
                                minHeight = 42.dp,
                                onClick = { onClaimPaid(splitId) },
                                modifier = mod.testTag("chat_req_claim_paid_$splitId")
                            )
                        }
                    )
                    TextButton(
                        onClick = { onDeclineRequest(message) },
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("chat_req_decline_${message.messageId}")
                    ) {
                        Text(
                            text = "Decline Request",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            } else if (isRequester && splitId.isNotBlank()) {
                VaultOutlinedButton(
                    text = "Mark Paid Manually",
                    minHeight = 42.dp,
                    onClick = { onConfirmPaid(splitId, debtorUid, dueCents, currency, description) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("chat_req_mark_paid_$splitId")
                )
            }
        }
    }
}

@Composable
private fun SplitExpenseInteractiveBody(
    viewerUid: String,
    friendUid: String,
    friendName: String,
    linkedSplit: SharedExpenseSplit?,
    fallbackSplitId: String,
    onPayViaUpi: (Long, String, String, String, String) -> Unit,
    onClaimPaid: (String) -> Unit,
    onConfirmPaid: (String, String, Long, String, String) -> Unit,
    onDeclineClaim: (String, String) -> Unit,
    onViewSplitDetails: (String) -> Unit
) {
    val vaultColors = VaultTheme.colors
    if (linkedSplit == null) {
        Text(
            text = "Syncing split breakdown...",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }

    val isPayer = linkedSplit.payerUid == viewerUid
    val myShare = linkedSplit.shareFor(viewerUid)
    val friendShare = linkedSplit.shareFor(friendUid)
    val currency = linkedSplit.currencyCode

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isPayer) "You paid · ${linkedSplit.participantUids.size} people"
                else "${linkedSplit.payerName} paid · ${linkedSplit.participantUids.size} people",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            VaultStatusBadge(
                label = if (linkedSplit.isSettled) "Settled" else "Active",
                tint = if (linkedSplit.isSettled) MaterialTheme.colorScheme.primary else vaultColors.info
            )
        }

        if (isPayer && friendShare != null) {
            val friendAmt = LedgerFormatting.formatCents(friendShare.shareCents, currency)
            Text(
                text = "$friendName's share: $friendAmt (${friendShare.status.name.replace('_', ' ').lowercase()})",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (friendShare.isClaimedPaid) {
                ResponsiveButtonPair(
                    first = { mod ->
                        VaultOutlinedButton(
                            text = "Not Received",
                            minHeight = 42.dp,
                            contentColor = MaterialTheme.colorScheme.error,
                            onClick = { onDeclineClaim(linkedSplit.id, friendUid) },
                            modifier = mod
                        )
                    },
                    second = { mod ->
                        VaultPrimaryButton(
                            text = "Confirm Paid",
                            minHeight = 42.dp,
                            onClick = {
                                onConfirmPaid(
                                    linkedSplit.id,
                                    friendUid,
                                    friendShare.shareCents,
                                    currency,
                                    linkedSplit.title
                                )
                            },
                            modifier = mod
                        )
                    }
                )
            } else if (!friendShare.isPaid) {
                VaultOutlinedButton(
                    text = "Mark $friendName Paid",
                    minHeight = 42.dp,
                    onClick = {
                        onConfirmPaid(
                            linkedSplit.id,
                            friendUid,
                            friendShare.shareCents,
                            currency,
                            linkedSplit.title
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        } else if (!isPayer && myShare != null) {
            val myAmt = LedgerFormatting.formatCents(myShare.shareCents, currency)
            Text(
                text = "Your share: $myAmt",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (myShare.isPaid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
            )
            if (myShare.status == SplitShareStatus.UNPAID) {
                ResponsiveButtonPair(
                    first = { mod ->
                        VaultPrimaryButton(
                            text = "Pay via UPI",
                            minHeight = 42.dp,
                            onClick = {
                                onPayViaUpi(
                                    myShare.shareCents,
                                    currency,
                                    linkedSplit.payerUpiId,
                                    linkedSplit.title,
                                    linkedSplit.id
                                )
                            },
                            modifier = mod
                        )
                    },
                    second = { mod ->
                        VaultOutlinedButton(
                            text = "I've Paid",
                            minHeight = 42.dp,
                            onClick = { onClaimPaid(linkedSplit.id) },
                            modifier = mod
                        )
                    }
                )
            } else if (myShare.isClaimedPaid) {
                VaultStatusBadge(
                    label = "Marked Paid · Awaiting Confirmation",
                    tint = vaultColors.warning
                )
            }
        }

        if (fallbackSplitId.isNotBlank()) {
            TextButton(
                onClick = { onViewSplitDetails(fallbackSplitId) },
                modifier = Modifier
                    .align(Alignment.End)
                    .testTag("chat_view_split_$fallbackSplitId")
            ) {
                Text("View Split Details", style = MaterialTheme.typography.labelMedium)
                Icon(
                    imageVector = Icons.Filled.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(14.dp)
                )
            }
        }
    }
}
