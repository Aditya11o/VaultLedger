package com.example.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import com.example.data.LedgerFormatting
import com.example.data.SharedLendingLedger
import com.example.splits.FriendNetBalanceSummary
import com.example.splits.SharedExpenseSplit
import com.example.ui.components.ResponsiveButtonPair
import com.example.ui.components.VaultCard
import com.example.ui.components.VaultEmptyStateCard
import com.example.ui.components.VaultFilterChip
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultSectionHeader
import com.example.ui.components.VaultSpacing
import com.example.ui.components.VaultStatusBadge
import com.example.ui.theme.VaultTheme

private enum class ActivityFilter(val label: String) {
    ALL("All"),
    PENDING("Pending"),
    SETTLED("Settled"),
    LENDING("Lending Boards")
}

/**
 * Dedicated Payment Activity View inside a friend's chat showing live net balance, Settle All,
 * shared expenses, payment requests, completed settlements, and matching SharedLendingLedgers.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationActivityScreen(
    viewerUid: String,
    friendUid: String,
    friendName: String,
    currencyCode: String,
    netBalanceSummary: FriendNetBalanceSummary?,
    friendSplits: List<SharedExpenseSplit>,
    matchingLedgers: List<SharedLendingLedger>,
    onBack: () -> Unit,
    onSettleAll: (FriendNetBalanceSummary) -> Unit,
    onClaimAllPaid: (FriendNetBalanceSummary) -> Unit,
    onPayNetViaUpi: (FriendNetBalanceSummary) -> Unit,
    onConfirmSplitPaid: (splitId: String, debtorUid: String, amountCents: Long, currency: String, title: String) -> Unit,
    onClaimSplitPaid: (splitId: String) -> Unit,
    onPaySplitViaUpi: (split: SharedExpenseSplit, amountCents: Long) -> Unit,
    onOpenLendingLedger: (ledgerId: String) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val vaultColors = VaultTheme.colors
    val metrics = VaultTheme.metrics
    var selectedFilter by remember { mutableStateOf(ActivityFilter.ALL) }

    val pendingSplits = remember(friendSplits) { friendSplits.filter { !it.isSettled } }
    val settledSplits = remember(friendSplits) { friendSplits.filter { it.isSettled } }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("chat_activity_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to chat")
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = "Payment Activity",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Shared with $friendName",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                )
                HorizontalDivider(color = vaultColors.borderSubtle)
            }
        },
        modifier = modifier
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(
                horizontal = metrics.screenHorizontalPadding,
                vertical = 14.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Live Net Balance Hero Card
            item(key = "net_balance_hero") {
                VaultCard(
                    accentBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                    modifier = Modifier.testTag("chat_activity_net_balance_card")
                ) {
                    Column(
                        modifier = Modifier.padding(VaultSpacing.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Net Outstanding Balance",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (netBalanceSummary == null || netBalanceSummary.isEvenNet) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                                Column {
                                    Text(
                                        text = LedgerFormatting.formatCents(0L, currencyCode),
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "All settled up with $friendName",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        } else {
                            val amt = LedgerFormatting.formatCents(
                                netBalanceSummary.absNetCents,
                                netBalanceSummary.currencyCode
                            )
                            val headline = if (netBalanceSummary.friendOwesMeNet) {
                                "$friendName owes you $amt"
                            } else {
                                "You owe $friendName $amt"
                            }
                            Text(
                                text = headline,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (netBalanceSummary.friendOwesMeNet) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                            Text(
                                text = "Across ${netBalanceSummary.totalOpenBillCount} open ${if (netBalanceSummary.totalOpenBillCount == 1) "bill" else "bills"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (netBalanceSummary.settleableByMeSplitIds.isNotEmpty()) {
                                VaultPrimaryButton(
                                    text = "Settle All (${netBalanceSummary.settleableByMeSplitIds.size})",
                                    icon = Icons.Filled.CheckCircle,
                                    minHeight = 44.dp,
                                    onClick = { onSettleAll(netBalanceSummary) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("chat_activity_settle_all")
                                )
                            } else if (netBalanceSummary.claimableByMeSplitIds.isNotEmpty()) {
                                ResponsiveButtonPair(
                                    first = { mod ->
                                        VaultPrimaryButton(
                                            text = "Pay Net UPI",
                                            minHeight = 44.dp,
                                            onClick = { onPayNetViaUpi(netBalanceSummary) },
                                            modifier = mod.testTag("chat_activity_pay_net_upi")
                                        )
                                    },
                                    second = { mod ->
                                        VaultOutlinedButton(
                                            text = "I've Paid All",
                                            minHeight = 44.dp,
                                            onClick = { onClaimAllPaid(netBalanceSummary) },
                                            modifier = mod.testTag("chat_activity_claim_all")
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Filter Chips
            item(key = "activity_filters") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ActivityFilter.entries) { filter ->
                        VaultFilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = when (filter) {
                                ActivityFilter.ALL -> "All (${friendSplits.size + matchingLedgers.size})"
                                ActivityFilter.PENDING -> "Pending (${pendingSplits.size})"
                                ActivityFilter.SETTLED -> "Settled (${settledSplits.size})"
                                ActivityFilter.LENDING -> "Lending (${matchingLedgers.size})"
                            }
                        )
                    }
                }
            }

            val splitsToShow = when (selectedFilter) {
                ActivityFilter.ALL -> friendSplits
                ActivityFilter.PENDING -> pendingSplits
                ActivityFilter.SETTLED -> settledSplits
                ActivityFilter.LENDING -> emptyList()
            }

            if (selectedFilter != ActivityFilter.LENDING) {
                if (splitsToShow.isEmpty()) {
                    item(key = "empty_activity_splits") {
                        VaultEmptyStateCard(
                            icon = Icons.Filled.Payments,
                            title = "No Matching Bills",
                            subtitle = "Payment requests and bill splits created with $friendName appear here automatically."
                        )
                    }
                } else {
                    items(splitsToShow, key = { it.id }) { split ->
                        ActivitySplitRowCard(
                            split = split,
                            viewerUid = viewerUid,
                            friendUid = friendUid,
                            friendName = friendName,
                            onConfirmPaid = onConfirmSplitPaid,
                            onClaimPaid = onClaimSplitPaid,
                            onPayViaUpi = onPaySplitViaUpi
                        )
                    }
                }
            }

            if ((selectedFilter == ActivityFilter.ALL || selectedFilter == ActivityFilter.LENDING) &&
                matchingLedgers.isNotEmpty()
            ) {
                item(key = "lending_section_header") {
                    VaultSectionHeader(
                        title = "Shared Lending Boards",
                        subtitle = "Long-running lend & borrow ledgers with $friendName"
                    )
                }
                items(matchingLedgers, key = { "ledger_${it.id}" }) { ledger ->
                    VaultCard(
                        modifier = Modifier
                            .clickable { onOpenLendingLedger(ledger.id) }
                            .testTag("chat_activity_ledger_${ledger.id}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AccountBalance,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = ledger.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "Net: ${LedgerFormatting.formatSignedCents(ledger.netBalanceCents, ledger.currencyCode)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            VaultStatusBadge(
                                label = "Open",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActivitySplitRowCard(
    split: SharedExpenseSplit,
    viewerUid: String,
    friendUid: String,
    friendName: String,
    onConfirmPaid: (String, String, Long, String, String) -> Unit,
    onClaimPaid: (String) -> Unit,
    onPayViaUpi: (SharedExpenseSplit, Long) -> Unit
) {
    val vaultColors = VaultTheme.colors
    val isPayer = split.payerUid == viewerUid
    val targetShare = if (isPayer) split.shareFor(friendUid) else split.shareFor(viewerUid)
    val shareCents = targetShare?.shareCents ?: split.totalAmountCents

    VaultCard {
        Column(
            modifier = Modifier.padding(14.dp),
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.ReceiptLong,
                        contentDescription = null,
                        tint = if (split.isSettled) MaterialTheme.colorScheme.primary else vaultColors.info,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = split.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (isPayer) "$friendName's share" else "Your share (paid by $friendName)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = LedgerFormatting.formatCents(shareCents, split.currencyCode),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (split.isSettled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                    VaultStatusBadge(
                        label = when {
                            split.isSettled || targetShare?.isPaid == true -> "Paid"
                            targetShare?.isClaimedPaid == true -> "Claimed"
                            else -> "Pending"
                        },
                        tint = when {
                            split.isSettled || targetShare?.isPaid == true -> MaterialTheme.colorScheme.primary
                            targetShare?.isClaimedPaid == true -> vaultColors.warning
                            else -> vaultColors.info
                        }
                    )
                }
            }

            if (!split.isSettled && targetShare != null && !targetShare.isPaid) {
                if (isPayer) {
                    VaultPrimaryButton(
                        text = "Confirm Paid",
                        minHeight = 40.dp,
                        onClick = { onConfirmPaid(split.id, friendUid, shareCents, split.currencyCode, split.title) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else if (!targetShare.isClaimedPaid) {
                    ResponsiveButtonPair(
                        first = { mod ->
                            VaultPrimaryButton(
                                text = "Pay UPI",
                                minHeight = 40.dp,
                                onClick = { onPayViaUpi(split, shareCents) },
                                modifier = mod
                            )
                        },
                        second = { mod ->
                            VaultOutlinedButton(
                                text = "I've Paid",
                                minHeight = 40.dp,
                                onClick = { onClaimPaid(split.id) },
                                modifier = mod
                            )
                        }
                    )
                }
            }
        }
    }
}
