package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.LedgerFormatting
import com.example.splits.FriendNetBalanceSummary
import com.example.splits.SharedExpenseSplit
import com.example.splits.SplitParticipantShare
import com.example.splits.SplitType
import com.example.splits.UpiPaymentHelper
import com.example.ui.VaultUiState
import com.example.ui.animation.SuccessAnimation
import com.example.ui.animation.VaultLottieAsset
import com.example.ui.theme.VaultTheme

/**
 * Live due-reminder summary banner displayed on OverviewScreen whenever the user owes a friend,
 * friends owe the user, or a friend has tapped "I've Paid" and awaits confirmation.
 */
@Composable
fun OverviewSplitDuesCallout(
    state: VaultUiState,
    onOpenSplits: () -> Unit,
    modifier: Modifier = Modifier
) {
    val currency = state.profile?.currencyCode ?: "USD"
    val iOweCount = state.splitsIOwe.size
    val owedToMePeopleCount = state.splitsOwedToMe.sumOf { it.unpaidFriendShares.size }
    val pendingConfirmations = state.pendingClaimedConfirmationsCount
    if (iOweCount == 0 && owedToMePeopleCount == 0) return

    val vaultColors = VaultTheme.colors
    val accent = when {
        pendingConfirmations > 0 -> vaultColors.info
        iOweCount > 0 -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.primary
    }

    VaultCard(
        accentBorder = accent.copy(alpha = 0.45f),
        modifier = modifier
            .clickable(onClick = onOpenSplits)
            .testTag("overview_split_dues_callout")
    ) {
        Row(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.size(42.dp),
                shape = RoundedCornerShape(12.dp),
                color = accent.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, accent.copy(alpha = 0.25f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (pendingConfirmations > 0) Icons.Filled.HourglassTop else Icons.Filled.NotificationsActive,
                        contentDescription = "Split expense reminder",
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = when {
                        pendingConfirmations > 0 ->
                            "$pendingConfirmations Payment${if (pendingConfirmations > 1) "s" else ""} to Confirm"
                        iOweCount > 0 && owedToMePeopleCount > 0 ->
                            "Split Balances Active"
                        iOweCount > 0 ->
                            "You Owe ${LedgerFormatting.formatCents(state.totalIOweCents, currency)}"
                        else ->
                            "Friends Owe You ${LedgerFormatting.formatCents(state.totalOwedToMeCents, currency)}"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = buildString {
                    if (pendingConfirmations > 0) {
                        append("Tap to confirm friend payment${if (pendingConfirmations > 1) "s" else ""}")
                    }
                    if (iOweCount > 0) {
                        if (isNotEmpty()) append(" · ")
                        append("You owe ${LedgerFormatting.formatCents(state.totalIOweCents, currency)} across $iOweCount split${if (iOweCount > 1) "s" else ""}")
                    }
                    if (owedToMePeopleCount > 0) {
                        if (isNotEmpty()) append(" · ")
                        append("$owedToMePeopleCount unpaid (${LedgerFormatting.formatCents(state.totalOwedToMeCents, currency)})")
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = accent.copy(alpha = 0.14f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "View",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        maxLines = 1,
                        softWrap = false
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

/**
 * Institutional 2-column KPI strip shown at the top of Friends -> Splits.
 */
@Composable
fun SplitSummaryStrip(
    vaultState: VaultUiState,
    modifier: Modifier = Modifier
) {
    val currency = vaultState.profile?.currencyCode ?: "USD"
    val vaultColors = VaultTheme.colors
    val metrics = VaultTheme.metrics

    val owedToMeCard: @Composable (Modifier) -> Unit = { cardMod ->
        VaultCard(
            accentBorder = if (vaultState.totalOwedToMeCents > 0L) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            } else null,
            modifier = cardMod
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(24.dp),
                        shape = RoundedCornerShape(7.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.ArrowDownward,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Text(
                        text = "Friends Owe You",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FittedAmountText(
                    text = LedgerFormatting.formatCents(vaultState.totalOwedToMeCents, currency),
                    color = if (vaultState.totalOwedToMeCents > 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    baseFontSize = 21.sp,
                    minFontSize = 15.sp
                )
            }
        }
    }

    val iOweCard: @Composable (Modifier) -> Unit = { cardMod ->
        VaultCard(
            accentBorder = if (vaultState.totalIOweCents > 0L) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.42f)
            } else null,
            modifier = cardMod
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        modifier = Modifier.size(24.dp),
                        shape = RoundedCornerShape(7.dp),
                        color = if (vaultState.totalIOweCents > 0L) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            vaultColors.surfaceElevated
                        }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.ArrowUpward,
                                contentDescription = null,
                                tint = if (vaultState.totalIOweCents > 0L) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    Text(
                        text = "You Owe",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FittedAmountText(
                    text = LedgerFormatting.formatCents(vaultState.totalIOweCents, currency),
                    color = if (vaultState.totalIOweCents > 0L) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    baseFontSize = 21.sp,
                    minFontSize = 15.sp
                )
            }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val stackStrip = maxWidth < 308.dp || metrics.fontScale > 1.25f
        if (stackStrip) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(VaultSpacing.ElementGap)
            ) {
                owedToMeCard(Modifier.fillMaxWidth())
                iOweCard(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(VaultSpacing.ElementGap)
            ) {
                owedToMeCard(Modifier.weight(1f).fillMaxHeight())
                iOweCard(Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

/**
 * Unified "Net Balance per Friend" section combining all open split bills with each friend
 * with 1-tap Settle All or Pay via UPI / I've Paid All.
 */
@Composable
fun NetBalancesPerFriendSection(
    summaries: List<FriendNetBalanceSummary>,
    isMutating: Boolean,
    onSettleAllForFriend: (FriendNetBalanceSummary) -> Unit,
    onClaimAllForFriend: (summary: FriendNetBalanceSummary, claimNote: String) -> Unit,
    onPayFriendNetViaUpi: (summary: FriendNetBalanceSummary, amountCents: Long, overrideUpiId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (summaries.isEmpty()) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("net_balances_per_friend_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        VaultSectionHeader(
            title = "Net Balance per Friend",
            subtitle = "Combined across open split bills",
            trailing = {
                VaultStatusBadge(
                    label = "${summaries.size} active",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        )
        summaries.forEach { summary ->
            FriendNetBalanceCard(
                summary = summary,
                isMutating = isMutating,
                onSettleAll = { onSettleAllForFriend(summary) },
                onClaimAll = { note -> onClaimAllForFriend(summary, note) },
                onPayNetViaUpi = { amountCents, upiId -> onPayFriendNetViaUpi(summary, amountCents, upiId) }
            )
        }
    }
}

@Composable
private fun FriendNetBalanceCard(
    summary: FriendNetBalanceSummary,
    isMutating: Boolean,
    onSettleAll: () -> Unit,
    onClaimAll: (note: String) -> Unit,
    onPayNetViaUpi: (amountCents: Long, upiId: String) -> Unit
) {
    val currency = summary.currencyCode
    val vaultColors = VaultTheme.colors
    var showConfirmSettleAll by remember(summary.friendUid, summary.currencyCode) { mutableStateOf(false) }
    var showClaimAllDialog by remember(summary.friendUid, summary.currencyCode) { mutableStateOf(false) }
    var showEnterUpiDialog by remember(summary.friendUid, summary.currencyCode) { mutableStateOf(false) }

    val accent = when {
        summary.friendOwesMeNet -> MaterialTheme.colorScheme.primary
        summary.iOweFriendNet -> MaterialTheme.colorScheme.error
        else -> vaultColors.info
    }
    val billWord = if (summary.totalOpenBillCount == 1) "bill" else "bills"
    val statusCaption = when {
        summary.friendOwesMeNet -> "Owes you across ${summary.totalOpenBillCount} $billWord"
        summary.iOweFriendNet -> "You owe across ${summary.totalOpenBillCount} $billWord"
        else -> "Even net balance · ${summary.totalOpenBillCount} $billWord"
    }
    val formattedNet = when {
        summary.friendOwesMeNet -> "+${LedgerFormatting.formatCents(summary.netBalanceCents, currency)}"
        summary.iOweFriendNet -> "-${LedgerFormatting.formatCents(-summary.netBalanceCents, currency)}"
        else -> LedgerFormatting.formatCents(0L, currency)
    }
    val breakdownText = buildString {
        if (summary.friendOwesMeCents > 0L) {
            append("Owed to you ${LedgerFormatting.formatCents(summary.friendOwesMeCents, currency)}")
        }
        if (summary.iOweFriendCents > 0L) {
            if (isNotEmpty()) append(" · ")
            append("You owe ${LedgerFormatting.formatCents(summary.iOweFriendCents, currency)}")
        }
        if (summary.pendingConfirmationCount > 0) {
            if (isNotEmpty()) append(" · ")
            append("${summary.pendingConfirmationCount} marked Paid")
        }
    }

    VaultCard(
        accentBorder = accent.copy(alpha = 0.42f),
        modifier = Modifier.testTag("net_balance_card_${summary.friendUid}")
    ) {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VaultAvatar(
                    name = summary.friendName,
                    size = 42.dp,
                    accentColor = accent
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = summary.friendName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = statusCaption,
                        style = MaterialTheme.typography.bodySmall,
                        color = accent,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (breakdownText.isNotBlank()) {
                        Text(
                            text = breakdownText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                FittedAmountText(
                    text = formattedNet,
                    color = accent,
                    baseFontSize = 18.sp,
                    minFontSize = 13.sp,
                    textAlign = TextAlign.End
                )
            }

            if (summary.settleableByMeSplitIds.isNotEmpty()) {
                val count = summary.settleableByMeSplitIds.size
                VaultPrimaryButton(
                    text = if (count == 1) "Settle Bill" else "Settle All ($count Bills)",
                    icon = Icons.Filled.CheckCircle,
                    enabled = !isMutating,
                    minHeight = 44.dp,
                    onClick = { showConfirmSettleAll = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settle_all_friend_${summary.friendUid}")
                )
            }

            if (summary.claimableByMeSplitIds.isNotEmpty()) {
                val payAmount = if (summary.iOweFriendNet) -summary.netBalanceCents else summary.iOweFriendCents
                val count = summary.claimableByMeSplitIds.size
                ResponsiveButtonPair(
                    first = { btnModifier ->
                        VaultPrimaryButton(
                            text = "Pay ${LedgerFormatting.formatCents(payAmount, currency)} UPI",
                            icon = Icons.Filled.AccountBalanceWallet,
                            enabled = !isMutating,
                            minHeight = 44.dp,
                            onClick = {
                                if (UpiPaymentHelper.isValidUpiId(summary.preferredFriendUpiId)) {
                                    onPayNetViaUpi(payAmount, summary.preferredFriendUpiId)
                                } else {
                                    showEnterUpiDialog = true
                                }
                            },
                            modifier = btnModifier.testTag("pay_net_upi_${summary.friendUid}")
                        )
                    },
                    second = { btnModifier ->
                        VaultOutlinedButton(
                            text = if (count == 1) "I've Paid" else "I've Paid All ($count)",
                            icon = Icons.Filled.Check,
                            enabled = !isMutating,
                            minHeight = 44.dp,
                            onClick = { showClaimAllDialog = true },
                            modifier = btnModifier.testTag("claim_all_paid_${summary.friendUid}")
                        )
                    }
                )
            }
        }
    }

    if (showConfirmSettleAll) {
        val count = summary.settleableByMeSplitIds.size
        AlertDialog(
            onDismissRequest = { showConfirmSettleAll = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.extraLarge,
            title = {
                Text(
                    text = "Settle all with ${summary.friendName}?",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = "Mark ${summary.friendName} as Paid across $count open bill${if (count == 1) "" else "s"} (${LedgerFormatting.formatCents(summary.friendOwesMeCents, currency)}) and stop all reminders immediately?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                VaultPrimaryButton(
                    text = "Settle All",
                    icon = Icons.Filled.CheckCircle,
                    minHeight = 44.dp,
                    onClick = {
                        showConfirmSettleAll = false
                        onSettleAll()
                    },
                    modifier = Modifier.testTag("confirm_settle_all_${summary.friendUid}")
                )
            },
            dismissButton = {
                TextButton(onClick = { showConfirmSettleAll = false }) {
                    Text("Cancel", maxLines = 1, softWrap = false)
                }
            }
        )
    }

    if (showClaimAllDialog) {
        val count = summary.claimableByMeSplitIds.size
        ClaimPaidConfirmationDialog(
            payerName = summary.friendName,
            amountFormatted = "${LedgerFormatting.formatCents(summary.iOweFriendCents, currency)} across $count bill${if (count == 1) "" else "s"}",
            initialNote = "Settled all via UPI",
            onDismiss = { showClaimAllDialog = false },
            onConfirm = { note ->
                showClaimAllDialog = false
                onClaimAll(note)
            }
        )
    }

    if (showEnterUpiDialog) {
        val payAmount = if (summary.iOweFriendNet) -summary.netBalanceCents else summary.iOweFriendCents
        EnterPayerUpiDialog(
            payerName = summary.friendName,
            amountFormatted = LedgerFormatting.formatCents(payAmount, currency),
            onDismiss = { showEnterUpiDialog = false },
            onLaunchUpi = { enteredUpi ->
                showEnterUpiDialog = false
                onPayNetViaUpi(payAmount, enteredUpi)
            }
        )
    }
}

/**
 * Individual shared split expense card supporting equal/custom splits,
 * payer verification controls, and debtor UPI + "I've Paid" flows.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SharedExpenseSplitCard(
    split: SharedExpenseSplit,
    viewerUid: String,
    isMutating: Boolean,
    onMarkPaid: (splitId: String, targetUid: String) -> Unit,
    onSendReminderPing: (splitId: String, targetUid: String) -> Unit,
    onShareNudge: (String) -> Unit,
    onClaimPaid: (splitId: String, claimNote: String) -> Unit = { _, _ -> },
    onDeclineClaim: (splitId: String, targetUid: String) -> Unit = { _, _ -> },
    onPayViaUpi: (split: SharedExpenseSplit, amountCents: Long, overrideUpiId: String) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    val isPayer = split.payerUid == viewerUid
    val myShare = split.shareFor(viewerUid)
    val currency = split.currencyCode

    var showClaimPaidDialog by remember(split.id) { mutableStateOf(false) }
    var showEnterUpiDialog by remember(split.id) { mutableStateOf(false) }

    val statusTint = when {
        split.isSettled -> MaterialTheme.colorScheme.primary
        isPayer && split.claimedFriendShares.isNotEmpty() -> vaultColors.info
        !isPayer && myShare?.isClaimedPaid == true -> vaultColors.info
        !isPayer && myShare?.needsDebtorReminder == true -> MaterialTheme.colorScheme.error
        else -> vaultColors.warning
    }

    VaultCard(
        accentBorder = if (!split.isSettled) statusTint.copy(alpha = 0.42f) else null,
        modifier = modifier.testTag("split_expense_card_${split.id}")
    ) {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = statusTint.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, statusTint.copy(alpha = 0.25f)),
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (split.isSettled) {
                                SuccessAnimation(
                                    size = 24.dp,
                                    tintOverride = statusTint,
                                    contentDescription = "Split settled"
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.ReceiptLong,
                                    contentDescription = "Split expense",
                                    tint = statusTint,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = split.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val splitLabel = if (split.splitType == SplitType.CUSTOM) "Custom split" else "Equal split"
                        Text(
                            text = "Paid by ${if (isPayer) "You" else split.payerName} · $splitLabel (${split.totalParticipantCount}) · ${LedgerFormatting.formatShortDate(split.createdAtMs)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FittedAmountText(
                        text = LedgerFormatting.formatCents(split.totalAmountCents, currency),
                        baseFontSize = 16.sp,
                        minFontSize = 13.sp,
                        textAlign = TextAlign.End
                    )
                    VaultStatusBadge(
                        label = when {
                            split.isSettled -> "Settled"
                            isPayer && split.claimedFriendShares.isNotEmpty() ->
                                "${split.claimedFriendShares.size} to confirm"
                            else -> "${split.unpaidFriendShares.size} pending"
                        },
                        tint = statusTint
                    )
                }
            }

            if (split.note.isNotBlank()) {
                Text(
                    text = split.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isPayer && myShare != null) {
                val containerColor = when {
                    myShare.isPaid -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    myShare.isClaimedPaid -> vaultColors.infoContainer.copy(alpha = 0.6f)
                    else -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                }
                val iconTint = when {
                    myShare.isPaid -> MaterialTheme.colorScheme.primary
                    myShare.isClaimedPaid -> vaultColors.info
                    else -> MaterialTheme.colorScheme.error
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = containerColor,
                    border = BorderStroke(1.dp, iconTint.copy(alpha = 0.36f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (myShare.isPaid) {
                                SuccessAnimation(
                                    size = 22.dp,
                                    tintOverride = iconTint,
                                    contentDescription = "Share paid"
                                )
                            } else {
                                Icon(
                                    imageVector = when {
                                        myShare.isClaimedPaid -> Icons.Filled.HourglassTop
                                        else -> Icons.Filled.NotificationsActive
                                    },
                                    contentDescription = null,
                                    tint = iconTint,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = when {
                                        myShare.isPaid ->
                                            "Paid ${LedgerFormatting.formatCents(myShare.shareCents, currency)}"
                                        myShare.isClaimedPaid ->
                                            "Payment Sent · Waiting for ${split.payerName}"
                                        else ->
                                            "You owe ${split.payerName} ${LedgerFormatting.formatCents(myShare.shareCents, currency)}"
                                    },
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = when {
                                        myShare.isPaid ->
                                            "Confirmed Paid by ${split.payerName}. Reminders stopped."
                                        myShare.isClaimedPaid -> {
                                            val noteStr = if (myShare.claimNote.isNotBlank()) " (${myShare.claimNote})" else ""
                                            "Marked ${LedgerFormatting.formatCents(myShare.shareCents, currency)} as paid$noteStr. Confirmation sent."
                                        }
                                        else -> {
                                            if (UpiPaymentHelper.isValidUpiId(split.payerUpiId)) {
                                                "UPI: ${split.payerUpiId} · Pay directly or tap \"I've Paid\"."
                                            } else {
                                                "Pay via UPI or tap \"I've Paid\" to notify ${split.payerName}."
                                            }
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (myShare.needsDebtorReminder) {
                            ResponsiveButtonPair(
                                first = { btnModifier ->
                                    VaultPrimaryButton(
                                        text = "Pay via UPI",
                                        icon = Icons.Filled.AccountBalanceWallet,
                                        enabled = !isMutating,
                                        minHeight = 44.dp,
                                        onClick = {
                                            if (UpiPaymentHelper.isValidUpiId(split.payerUpiId)) {
                                                onPayViaUpi(split, myShare.shareCents, split.payerUpiId)
                                            } else {
                                                showEnterUpiDialog = true
                                            }
                                        },
                                        modifier = btnModifier.testTag("pay_upi_button_${split.id}")
                                    )
                                },
                                second = { btnModifier ->
                                    VaultOutlinedButton(
                                        text = "I've Paid",
                                        icon = Icons.Filled.Check,
                                        enabled = !isMutating,
                                        minHeight = 44.dp,
                                        onClick = { showClaimPaidDialog = true },
                                        modifier = btnModifier.testTag("ive_paid_button_${split.id}")
                                    )
                                }
                            )
                        } else if (myShare.isClaimedPaid) {
                            VaultOutlinedButton(
                                text = "Resend Confirmation Nudge",
                                icon = Icons.Filled.NotificationsActive,
                                enabled = !isMutating,
                                minHeight = 42.dp,
                                onClick = { showClaimPaidDialog = true },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("resend_claim_button_${split.id}")
                            )
                        }
                    }
                }
            }

            if (split.nonPayerShares.isNotEmpty()) {
                HorizontalDivider(color = vaultColors.borderSubtle)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    split.nonPayerShares.forEach { share ->
                        ParticipantShareRow(
                            share = share,
                            currencyCode = currency,
                            isPayerView = isPayer,
                            isMutating = isMutating,
                            onMarkPaid = { onMarkPaid(split.id, share.uid) },
                            onDeclineClaim = { onDeclineClaim(split.id, share.uid) },
                            onRemind = { onSendReminderPing(split.id, share.uid) },
                            onShare = { onShareNudge(split.formatShareNudgeText(share)) }
                        )
                    }
                }
            }
        }
    }

    if (showClaimPaidDialog && myShare != null) {
        ClaimPaidConfirmationDialog(
            payerName = split.payerName,
            amountFormatted = LedgerFormatting.formatCents(myShare.shareCents, currency),
            initialNote = myShare.claimNote.ifBlank { "Paid via UPI" },
            onDismiss = { showClaimPaidDialog = false },
            onConfirm = { note ->
                showClaimPaidDialog = false
                onClaimPaid(split.id, note)
            }
        )
    }

    if (showEnterUpiDialog && myShare != null) {
        EnterPayerUpiDialog(
            payerName = split.payerName,
            amountFormatted = LedgerFormatting.formatCents(myShare.shareCents, currency),
            onDismiss = { showEnterUpiDialog = false },
            onLaunchUpi = { enteredUpi ->
                showEnterUpiDialog = false
                onPayViaUpi(split, myShare.shareCents, enteredUpi)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ClaimPaidConfirmationDialog(
    payerName: String,
    amountFormatted: String,
    initialNote: String,
    onDismiss: () -> Unit,
    onConfirm: (note: String) -> Unit
) {
    var note by remember { mutableStateOf(initialNote) }
    val presets = listOf("Paid via UPI", "Paid in Cash", "Bank Transfer")

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(
                text = "Notify $payerName?",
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
                Text(
                    text = "Send a live confirmation nudge to $payerName that you paid $amountFormatted. Your reminders will pause until they confirm Paid.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presets.forEach { preset ->
                        VaultFilterChip(
                            selected = note.equals(preset, ignoreCase = true),
                            onClick = { note = preset },
                            label = preset
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(80) },
                    label = { Text("Payment Note (Optional)") },
                    placeholder = { Text("e.g. Paid via GPay") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("claim_paid_note_input")
                )
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Send \"I've Paid\"",
                icon = Icons.Filled.Check,
                minHeight = 44.dp,
                onClick = { onConfirm(note.trim()) },
                modifier = Modifier.testTag("confirm_claim_paid_button")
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
private fun EnterPayerUpiDialog(
    payerName: String,
    amountFormatted: String,
    onDismiss: () -> Unit,
    onLaunchUpi: (upiId: String) -> Unit
) {
    var upiInput by remember { mutableStateOf("") }
    val normalized = UpiPaymentHelper.normalizeUpiId(upiInput)
    val isValid = UpiPaymentHelper.isValidUpiId(normalized)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Text(
                text = "Pay $payerName via UPI",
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
                Text(
                    text = "$payerName didn't attach a UPI ID to this split. Enter their UPI ID to open GPay, PhonePe, or Paytm with $amountFormatted pre-filled.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = upiInput,
                    onValueChange = { upiInput = it.take(80) },
                    label = { Text("${payerName}'s UPI ID") },
                    placeholder = { Text("e.g. friend@okicici or 9876543210@ybl") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    isError = upiInput.isNotBlank() && !isValid,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("enter_payer_upi_input")
                )
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = "Open UPI App",
                icon = Icons.Filled.AccountBalanceWallet,
                enabled = isValid,
                minHeight = 44.dp,
                onClick = { onLaunchUpi(normalized) },
                modifier = Modifier.testTag("launch_upi_dialog_button")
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
private fun ParticipantShareRow(
    share: SplitParticipantShare,
    currencyCode: String,
    isPayerView: Boolean,
    isMutating: Boolean,
    onMarkPaid: () -> Unit,
    onDeclineClaim: () -> Unit,
    onRemind: () -> Unit,
    onShare: () -> Unit
) {
    val vaultColors = VaultTheme.colors
    val rowBg = when {
        share.isClaimedPaid -> vaultColors.infoContainer.copy(alpha = 0.45f)
        else -> vaultColors.surfaceElevated
    }
    val statusColor = when {
        share.isPaid -> MaterialTheme.colorScheme.primary
        share.isClaimedPaid -> vaultColors.info
        else -> MaterialTheme.colorScheme.error
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = rowBg,
        border = BorderStroke(
            width = 1.dp,
            color = if (share.isClaimedPaid) vaultColors.info.copy(alpha = 0.4f) else vaultColors.borderSubtle
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("split_share_row_${share.uid}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    VaultAvatar(
                        name = share.displayName,
                        size = 34.dp,
                        accentColor = statusColor
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = share.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                share.isPaid -> "Paid · Reminders stopped"
                                share.isClaimedPaid -> {
                                    val noteSuffix = if (share.claimNote.isNotBlank()) " · ${share.claimNote}" else ""
                                    "Awaiting confirmation$noteSuffix"
                                }
                                else -> "Unpaid · Live reminder active"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                FittedAmountText(
                    text = LedgerFormatting.formatCents(share.shareCents, currencyCode),
                    baseFontSize = 15.sp,
                    minFontSize = 12.sp,
                    textAlign = TextAlign.End
                )
            }

            if (isPayerView && share.isClaimedPaid) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    VaultPrimaryButton(
                        text = "Confirm Paid",
                        icon = Icons.Filled.Check,
                        enabled = !isMutating,
                        minHeight = 42.dp,
                        onClick = onMarkPaid,
                        modifier = Modifier.testTag("mark_paid_${share.uid}")
                    )
                    VaultOutlinedButton(
                        text = "Not Received",
                        icon = Icons.Filled.Close,
                        enabled = !isMutating,
                        minHeight = 42.dp,
                        onClick = onDeclineClaim,
                        modifier = Modifier.testTag("decline_claim_${share.uid}")
                    )
                }
            } else if (isPayerView && share.needsDebtorReminder) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    VaultPrimaryButton(
                        text = "Mark Paid",
                        icon = Icons.Filled.Check,
                        enabled = !isMutating,
                        minHeight = 42.dp,
                        onClick = onMarkPaid,
                        modifier = Modifier.testTag("mark_paid_${share.uid}")
                    )
                    VaultOutlinedButton(
                        text = "Remind",
                        icon = Icons.Filled.NotificationsActive,
                        enabled = !isMutating,
                        minHeight = 42.dp,
                        onClick = onRemind,
                        modifier = Modifier.testTag("remind_friend_${share.uid}")
                    )
                    IconButton(
                        onClick = onShare,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("share_nudge_${share.uid}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Share,
                            contentDescription = "Share payment reminder with ${share.displayName}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            } else if (share.isClaimedPaid) {
                VaultStatusBadge(
                    label = "Awaiting Confirmation",
                    icon = Icons.Filled.HourglassTop,
                    tint = vaultColors.info
                )
            } else if (share.isPaid) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SuccessAnimation(
                        size = 18.dp,
                        tintOverride = MaterialTheme.colorScheme.primary
                    )
                    VaultStatusBadge(
                        label = "Paid",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
fun EmptySplitsPlaceholder(
    modifier: Modifier = Modifier
) {
    VaultEmptyStateCard(
        icon = Icons.Filled.Group,
        title = "No Split Expenses Yet",
        subtitle = "When you log an expense with friends, split it equally or with custom amounts per person — friends can pay via UPI and tap \"I've Paid\" to notify you.",
        lottieAsset = VaultLottieAsset.EMPTY_LEDGER,
        modifier = modifier
    )
}
