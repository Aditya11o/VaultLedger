package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AlternateEmail
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Handshake
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.chat.PresenceDisplayStatus
import com.example.data.LedgerFormatting
import com.example.data.LendingBalanceEngine
import com.example.data.SharedLendingLedger
import com.example.friends.FriendRecord
import com.example.friends.PublicUserProfile
import com.example.splits.FriendNetBalanceSummary
import com.example.splits.SharedExpenseSplit
import com.example.ui.components.VaultAvatar
import com.example.ui.components.VaultCard
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultSpacing
import com.example.ui.components.VaultStatusBadge
import com.example.ui.theme.VaultTheme
import kotlin.math.abs

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendDetailBottomSheet(
    friend: FriendRecord,
    hydratedProfile: PublicUserProfile?,
    isHydrating: Boolean,
    viewerUid: String,
    presenceStatus: PresenceDisplayStatus?,
    savedUpiId: String?,
    netBalanceSummary: FriendNetBalanceSummary?,
    sharedSplits: List<SharedExpenseSplit>,
    activeLedgers: List<SharedLendingLedger>,
    isMutating: Boolean,
    onDismiss: () -> Unit,
    onOpenChat: () -> Unit,
    onOpenSplitsSection: () -> Unit,
    onOpenLedger: (String) -> Unit,
    onRemoveFriend: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val vaultColors = VaultTheme.colors
    val displayName = hydratedProfile?.displayName?.takeIf { it.isNotBlank() } ?: friend.displayName
    val username = hydratedProfile?.username?.takeIf { it.isNotBlank() }
    val email = hydratedProfile?.email?.takeIf { it.isNotBlank() }
    val cleanUpi = savedUpiId?.trim()?.takeIf { it.isNotBlank() }
    val isOnline = presenceStatus?.isOnlineDotVisible == true

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.testTag("friend_detail_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VaultSpacing.ScreenHorizontal)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Hero Profile Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box {
                    VaultAvatar(
                        name = displayName,
                        size = 56.dp,
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    if (isOnline) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(2.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = displayName,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = "Verified VaultLedger friend",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (username != null) {
                        Text(
                            text = "@$username",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (isHydrating) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.8.dp)
                            Text(
                                text = "Updating profile details...",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            text = "Connected Friend",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (presenceStatus != null) {
                        VaultStatusBadge(
                            label = presenceStatus.displayLabel,
                            tint = if (isOnline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            containerColor = if (isOnline) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            } else {
                                vaultColors.surfaceElevated
                            }
                        )
                    }
                }
            }

            // Prominent Open Chat CTA
            VaultPrimaryButton(
                text = "Open Chat",
                icon = Icons.Filled.Chat,
                onClick = onOpenChat,
                minHeight = VaultSpacing.PrimaryCtaMinHeight,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("friend_detail_open_chat_button")
            )

            // Contact & Payment Status Card
            VaultCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Profile & Payment Details",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )

                    ProfileInfoRow(
                        icon = Icons.Filled.AlternateEmail,
                        label = "Username",
                        value = username?.let { "@$it" } ?: if (isHydrating) "Loading..." else "Not set or private"
                    )
                    HorizontalDivider(color = vaultColors.borderSubtle)
                    ProfileInfoRow(
                        icon = Icons.Filled.Email,
                        label = "Email",
                        value = email ?: if (isHydrating) "Loading..." else "Private or unavailable"
                    )
                    HorizontalDivider(color = vaultColors.borderSubtle)
                    ProfileInfoRow(
                        icon = Icons.Filled.Payments,
                        label = "UPI Status",
                        value = if (cleanUpi != null) cleanUpi else "No UPI ID saved yet",
                        valueTint = if (cleanUpi != null) vaultColors.positive else MaterialTheme.colorScheme.onSurfaceVariant,
                        trailingBadge = if (cleanUpi != null) {
                            {
                                VaultStatusBadge(
                                    label = "Ready",
                                    icon = Icons.Filled.CheckCircle,
                                    tint = vaultColors.positive
                                )
                            }
                        } else null
                    )
                }
            }

            // Overall Net Split Balance
            if (netBalanceSummary != null) {
                val balanceColor = when {
                    netBalanceSummary.isEvenNet -> MaterialTheme.colorScheme.onSurfaceVariant
                    netBalanceSummary.friendOwesMeNet -> vaultColors.positive
                    else -> MaterialTheme.colorScheme.error
                }
                val balanceHeadline = when {
                    netBalanceSummary.isEvenNet -> "All settled up"
                    netBalanceSummary.friendOwesMeNet -> "$displayName owes you ${LedgerFormatting.formatCents(netBalanceSummary.absNetCents, netBalanceSummary.currencyCode)}"
                    else -> "You owe $displayName ${LedgerFormatting.formatCents(netBalanceSummary.absNetCents, netBalanceSummary.currencyCode)}"
                }
                VaultCard(
                    modifier = Modifier.fillMaxWidth(),
                    accentBorder = if (netBalanceSummary.isEvenNet) null else balanceColor.copy(alpha = 0.35f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(VaultSpacing.CardPadding),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(balanceColor.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AccountBalanceWallet,
                                contentDescription = null,
                                tint = balanceColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Net Split Balance",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = balanceHeadline,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = balanceColor
                            )
                        }
                        if (netBalanceSummary.totalOpenBillCount > 0) {
                            VaultStatusBadge(
                                label = "${netBalanceSummary.totalOpenBillCount} open",
                                tint = balanceColor
                            )
                        }
                    }
                }
            }

            // Shared Splits Section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Shared Splits (${sharedSplits.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (sharedSplits.isNotEmpty()) {
                        TextButton(
                            onClick = onOpenSplitsSection,
                            modifier = Modifier.heightIn(min = VaultSpacing.ButtonMinHeight)
                        ) {
                            Text("View Splits")
                        }
                    }
                }
                if (sharedSplits.isEmpty()) {
                    VaultCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "No shared expense splits with $displayName yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(VaultSpacing.CardPadding)
                        )
                    }
                } else {
                    sharedSplits.take(4).forEach { split ->
                        FriendSplitPreviewRow(
                            split = split,
                            viewerUid = viewerUid,
                            friendUid = friend.linkedUid.orEmpty(),
                            onClick = onOpenSplitsSection
                        )
                    }
                }
            }

            // Active Lending Ledgers Section
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Active Lending Ledgers (${activeLedgers.size})",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (activeLedgers.isEmpty()) {
                    VaultCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "No active lending ledgers linked with $displayName.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(VaultSpacing.CardPadding)
                        )
                    }
                } else {
                    activeLedgers.take(4).forEach { ledger ->
                        FriendLedgerPreviewRow(
                            ledger = ledger,
                            viewerUid = viewerUid,
                            onClick = { onOpenLedger(ledger.id) }
                        )
                    }
                }
            }

            Spacer(Modifier.height(4.dp))

            // Secondary Destructive Action
            OutlinedButton(
                onClick = onRemoveFriend,
                enabled = !isMutating,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                shape = RoundedCornerShape(VaultSpacing.ButtonCornerRadius),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = VaultSpacing.ButtonMinHeight)
                    .testTag("friend_detail_remove_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.PersonRemove,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text("Remove Friend", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ProfileInfoRow(
    icon: ImageVector,
    label: String,
    value: String,
    valueTint: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
    trailingBadge: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = valueTint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        trailingBadge?.invoke()
    }
}

@Composable
private fun FriendSplitPreviewRow(
    split: SharedExpenseSplit,
    viewerUid: String,
    friendUid: String,
    onClick: () -> Unit
) {
    val vaultColors = VaultTheme.colors
    val directionText: String
    val tintColor: androidx.compose.ui.graphics.Color
    when {
        split.isSettled -> {
            directionText = "Settled · ${LedgerFormatting.formatCents(split.totalAmountCents, split.currencyCode)}"
            tintColor = MaterialTheme.colorScheme.onSurfaceVariant
        }

        split.payerUid == viewerUid -> {
            val friendShare = split.shares[friendUid]
            val amt = friendShare?.shareCents ?: 0L
            directionText = if (friendShare?.isPaid == true) {
                "Their share paid"
            } else {
                "Owes you ${LedgerFormatting.formatCents(amt, split.currencyCode)}"
            }
            tintColor = if (friendShare?.isPaid == true) MaterialTheme.colorScheme.onSurfaceVariant else vaultColors.positive
        }

        split.payerUid == friendUid -> {
            val myShare = split.shares[viewerUid]
            val amt = myShare?.shareCents ?: 0L
            directionText = if (myShare?.isPaid == true) {
                "You paid"
            } else {
                "You owe ${LedgerFormatting.formatCents(amt, split.currencyCode)}"
            }
            tintColor = if (myShare?.isPaid == true) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error
        }

        else -> {
            directionText = "Total ${LedgerFormatting.formatCents(split.totalAmountCents, split.currencyCode)}"
            tintColor = MaterialTheme.colorScheme.onSurfaceVariant
        }
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = vaultColors.surfaceElevated,
        border = BorderStroke(1.dp, vaultColors.borderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.ReceiptLong,
                contentDescription = null,
                tint = tintColor,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = split.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$directionText · ${LedgerFormatting.formatShortDate(split.createdAtMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tintColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Filled.ArrowForward,
                contentDescription = "Open splits",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun FriendLedgerPreviewRow(
    ledger: SharedLendingLedger,
    viewerUid: String,
    onClick: () -> Unit
) {
    val vaultColors = VaultTheme.colors
    val perspective = LendingBalanceEngine.viewerPerspective(ledger, viewerUid)
    val net = perspective.viewerNetBalanceCents
    val tintColor = when {
        net > 0L -> vaultColors.positive
        net < 0L -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = vaultColors.surfaceElevated,
        border = BorderStroke(1.dp, vaultColors.borderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Handshake,
                contentDescription = null,
                tint = tintColor,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = ledger.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (net == 0L) {
                        "All settled up"
                    } else {
                        "${perspective.directionLabel} · ${LedgerFormatting.formatCents(abs(net), ledger.currencyCode)}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = tintColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Filled.ArrowForward,
                contentDescription = "Open lending ledger",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
