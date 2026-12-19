package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.LedgerFormatting
import com.example.friends.FriendRecord
import com.example.splits.DebtSimplificationEngine
import com.example.splits.GroupSettlementStatus
import com.example.splits.GroupSpace
import com.example.splits.GroupSpaceExpense
import com.example.splits.SimplifiedTransfer
import com.example.ui.theme.VaultTheme

@Composable
fun GroupSpacesSection(
    viewerUid: String,
    groups: List<GroupSpace>,
    selectedGroupId: String?,
    selectedGroupExpenses: List<GroupSpaceExpense>,
    registeredFriends: List<FriendRecord>,
    currencyCode: String,
    onSelectGroup: (String?) -> Unit,
    onCreateGroup: (name: String, description: String, members: Map<String, String>) -> Unit,
    onAddGroupExpense: (
        group: GroupSpace,
        paidByUid: String,
        paidByName: String,
        title: String,
        amountCents: Long,
        shareByUid: Map<String, Long>,
        isSettlement: Boolean,
        note: String,
        settlementStatus: String?
    ) -> Unit,
    onLaunchTransferUpi: (group: GroupSpace, transfer: SimplifiedTransfer) -> Unit,
    onUpdateGroupMetadata: (groupId: String, name: String, description: String, archived: Boolean) -> Unit = { _, _, _, _ -> },
    onUpdateGroupMembers: (
        groupId: String,
        memberUids: List<String>,
        memberNames: Map<String, String>,
        memberUpiIds: Map<String, String>
    ) -> Unit = { _, _, _, _ -> },
    onLeaveGroup: (group: GroupSpace) -> Unit = {},
    onDecideSettlement: (group: GroupSpace, expense: GroupSpaceExpense, accept: Boolean) -> Unit = { _, _, _ -> },
    onReverseGroupExpense: (group: GroupSpace, expense: GroupSpaceExpense, note: String) -> Unit = { _, _, _ -> },
    friendUpiIds: Map<String, String> = emptyMap(),
    modifier: Modifier = Modifier
) {
    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var addExpenseForGroup by remember { mutableStateOf<GroupSpace?>(null) }
    var managingGroup by remember { mutableStateOf<GroupSpace?>(null) }
    var reversingExpense by remember { mutableStateOf<Pair<GroupSpace, GroupSpaceExpense>?>(null) }
    var showArchived by remember { mutableStateOf(false) }

    val activeGroups = remember(groups) { groups.filter { !it.archived } }
    val archivedGroups = remember(groups) { groups.filter { it.archived } }
    val visibleGroups = if (showArchived) archivedGroups else activeGroups
    val selectedGroup = visibleGroups.firstOrNull { it.id == selectedGroupId }
        ?: visibleGroups.firstOrNull()
        ?: groups.firstOrNull { it.id == selectedGroupId }
            ?.takeIf { it.archived == showArchived }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Group Spaces",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Trips, flatmates & smart debt simplification",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = { showCreateGroupDialog = true },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .heightIn(min = VaultSpacing.ButtonMinHeight)
                    .testTag("create_group_space_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("New Group")
            }
        }

        if (groups.isEmpty()) {
            VaultCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "No Group Spaces Yet",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Create a group like \"Goa Trip\" or \"Flatmates\" with your VaultLedger friends. Our debt simplification engine automatically minimizes the transfers needed to settle everyone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            if (archivedGroups.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !showArchived,
                        onClick = {
                            showArchived = false
                            activeGroups.firstOrNull()?.let { onSelectGroup(it.id) }
                        },
                        label = { Text("Active (${activeGroups.size})") },
                        modifier = Modifier
                            .heightIn(min = VaultSpacing.ButtonMinHeight)
                            .testTag("groups_filter_active")
                    )
                    FilterChip(
                        selected = showArchived,
                        onClick = {
                            showArchived = true
                            archivedGroups.firstOrNull()?.let { onSelectGroup(it.id) }
                        },
                        leadingIcon = {
                            Icon(Icons.Filled.Archive, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Archived (${archivedGroups.size})") },
                        modifier = Modifier
                            .heightIn(min = VaultSpacing.ButtonMinHeight)
                            .testTag("groups_filter_archived")
                    )
                }
            }

            if (visibleGroups.isEmpty()) {
                VaultCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(VaultSpacing.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (showArchived) "No Archived Groups" else "No Active Groups",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (showArchived) {
                                "Groups you archive will stay here in read-only mode for reference."
                            } else {
                                "All your groups are archived. Switch to Archived or create a new group."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 4.dp)
                ) {
                    items(items = visibleGroups, key = { it.id }) { grp ->
                        FilterChip(
                            selected = selectedGroup?.id == grp.id,
                            onClick = { onSelectGroup(grp.id) },
                            label = {
                                Text(
                                    text = grp.name,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (grp.archived) Icons.Filled.Archive else Icons.Filled.Groups,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            modifier = Modifier
                                .heightIn(min = VaultSpacing.ButtonMinHeight)
                                .testTag("group_chip_${grp.id}")
                        )
                    }
                }
            }

            if (selectedGroup != null) {
                val summary = remember(selectedGroup, selectedGroupExpenses, viewerUid) {
                    DebtSimplificationEngine.summarizeGroup(
                        group = selectedGroup,
                        expenses = selectedGroupExpenses,
                        viewerUid = viewerUid
                    )
                }
                val grpCur = selectedGroup.currencyCode.ifBlank { currencyCode }

                // Group summary header
                VaultCard(modifier = Modifier.fillMaxWidth(), elevated = true) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(VaultSpacing.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = selectedGroup.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (selectedGroup.archived) {
                                        VaultStatusBadge(
                                            label = "Archived",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            icon = Icons.Filled.Archive
                                        )
                                    }
                                }
                                if (selectedGroup.description.isNotBlank()) {
                                    Text(
                                        text = selectedGroup.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "${selectedGroup.memberUids.size} members · ${selectedGroupExpenses.size} entries",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = "Total Spend",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = LedgerFormatting.formatCents(summary.totalExpenseCents, grpCur),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                IconButton(
                                    onClick = { managingGroup = selectedGroup },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("manage_group_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Settings,
                                        contentDescription = "Manage group",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val viewerNet = summary.viewerNetBalanceCents
                            val netLabel = when {
                                viewerNet > 0L -> "You are owed ${LedgerFormatting.formatCents(viewerNet, grpCur)}"
                                viewerNet < 0L -> "You owe ${LedgerFormatting.formatCents(-viewerNet, grpCur)}"
                                else -> "You are all settled up"
                            }
                            Text(
                                text = netLabel,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = when {
                                    viewerNet > 0L -> VaultTheme.colors.positive
                                    viewerNet < 0L -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = { addExpenseForGroup = selectedGroup },
                                enabled = !selectedGroup.archived,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .heightIn(min = VaultSpacing.ButtonMinHeight)
                                    .testTag("add_group_expense_button")
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Add Expense")
                            }
                        }
                    }
                }

                // Smart Debt Simplification Plan
                VaultCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("debt_simplification_card"),
                    accentBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(VaultSpacing.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Smart Settle-Up Plan (${summary.simplifiedTransfers.size} transfer${if (summary.simplifiedTransfers.size == 1) "" else "s"})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            if (summary.pendingSettlementCount > 0) {
                                VaultStatusBadge(
                                    label = "${summary.pendingSettlementCount} pending",
                                    tint = VaultTheme.colors.warning,
                                    icon = Icons.Filled.HourglassTop
                                )
                            }
                        }
                        if (summary.pendingSettlementCount > 0) {
                            Text(
                                text = "Pending settlements are excluded from balances until the recipient confirms receipt.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (summary.simplifiedTransfers.isEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = VaultTheme.colors.positive,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Everyone in ${selectedGroup.name} is completely settled!",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = VaultTheme.colors.positive
                                )
                            }
                        } else {
                            summary.simplifiedTransfers.forEach { transfer ->
                                TransferPlanCard(
                                    group = selectedGroup,
                                    transfer = transfer,
                                    viewerUid = viewerUid,
                                    currencyCode = grpCur,
                                    onLaunchTransferUpi = { onLaunchTransferUpi(selectedGroup, transfer) },
                                    onRecordSettlement = { status ->
                                        onAddGroupExpense(
                                            selectedGroup,
                                            transfer.fromUid,
                                            transfer.fromName,
                                            "Settlement: ${transfer.fromName} → ${transfer.toName}",
                                            transfer.amountCents,
                                            mapOf(transfer.toUid to transfer.amountCents),
                                            true,
                                            if (status == GroupSettlementStatus.PENDING_CONFIRMATION) {
                                                "Marked paid by payer · awaiting confirmation"
                                            } else {
                                                "Confirmed received via Debt Simplification"
                                            },
                                            status
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                // Shared Group Expense Timeline
                Text(
                    text = "Group Expense Timeline",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 4.dp)
                )
                if (selectedGroupExpenses.isEmpty()) {
                    VaultCard(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = "No expenses logged in ${selectedGroup.name} yet. Tap \"Add Expense\" to split bills with the group.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(VaultSpacing.CardPadding)
                        )
                    }
                } else {
                    selectedGroupExpenses.take(30).forEach { exp ->
                        val isReversed = exp.id in summary.reversedExpenseIds
                        val canReverse = !selectedGroup.archived &&
                            !exp.isReversal &&
                            !isReversed &&
                            !exp.isDeclinedSettlement &&
                            (viewerUid == exp.paidByUid ||
                                viewerUid == exp.createdByUid ||
                                viewerUid == selectedGroup.createdByUid)
                        val canDecidePending = !selectedGroup.archived &&
                            exp.isPendingConfirmation &&
                            viewerUid in exp.shareByUid.keys &&
                            viewerUid != exp.paidByUid

                        GroupExpenseTimelineCard(
                            expense = exp,
                            currencyCode = grpCur,
                            isReversed = isReversed,
                            canReverse = canReverse,
                            canDecidePending = canDecidePending,
                            onConfirmPending = { onDecideSettlement(selectedGroup, exp, true) },
                            onDeclinePending = { onDecideSettlement(selectedGroup, exp, false) },
                            onReverse = { reversingExpense = selectedGroup to exp }
                        )
                    }
                }
            }
        }
    }

    if (showCreateGroupDialog) {
        CreateGroupSpaceDialog(
            registeredFriends = registeredFriends,
            onDismiss = { showCreateGroupDialog = false },
            onCreate = { name, desc, members ->
                onCreateGroup(name, desc, members)
                showCreateGroupDialog = false
            }
        )
    }

    addExpenseForGroup?.let { group ->
        AddGroupExpenseDialog(
            group = group,
            viewerUid = viewerUid,
            onDismiss = { addExpenseForGroup = null },
            onSave = { paidByUid, paidByName, title, amountCents, shares, note ->
                onAddGroupExpense(
                    group,
                    paidByUid,
                    paidByName,
                    title,
                    amountCents,
                    shares,
                    false,
                    note,
                    GroupSettlementStatus.CONFIRMED
                )
                addExpenseForGroup = null
            }
        )
    }

    managingGroup?.let { group ->
        ManageGroupSpaceDialog(
            group = group,
            viewerUid = viewerUid,
            registeredFriends = registeredFriends,
            friendUpiIds = friendUpiIds,
            onDismiss = { managingGroup = null },
            onSaveMetadata = { name, desc, archived ->
                onUpdateGroupMetadata(group.id, name, desc, archived)
            },
            onSaveMembers = { uids, names, upis ->
                onUpdateGroupMembers(group.id, uids, names, upis)
            },
            onLeaveGroup = {
                managingGroup = null
                onLeaveGroup(group)
            }
        )
    }

    reversingExpense?.let { (group, expense) ->
        ReverseGroupExpenseDialog(
            expense = expense,
            currencyCode = group.currencyCode.ifBlank { currencyCode },
            onDismiss = { reversingExpense = null },
            onConfirm = { note ->
                onReverseGroupExpense(group, expense, note)
                reversingExpense = null
            }
        )
    }
}

@Composable
private fun TransferPlanCard(
    group: GroupSpace,
    transfer: SimplifiedTransfer,
    viewerUid: String,
    currencyCode: String,
    onLaunchTransferUpi: () -> Unit,
    onRecordSettlement: (settlementStatus: String) -> Unit
) {
    val isPayer = transfer.fromUid == viewerUid
    val isRecipient = transfer.toUid == viewerUid

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, VaultTheme.colors.borderSubtle),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = if (isPayer) "You" else transfer.fromName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        Icons.Filled.ArrowForward,
                        contentDescription = "pays",
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = if (isRecipient) "You" else transfer.toName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = LedgerFormatting.formatCents(transfer.amountCents, currencyCode),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (!group.archived) {
                when {
                    isPayer -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onLaunchTransferUpi,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = VaultSpacing.ButtonMinHeight)
                            ) {
                                Icon(Icons.Filled.Payments, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Pay UPI", style = MaterialTheme.typography.labelMedium)
                            }
                            Button(
                                onClick = { onRecordSettlement(GroupSettlementStatus.PENDING_CONFIRMATION) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = VaultSpacing.ButtonMinHeight)
                            ) {
                                Text("Mark Paid", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    isRecipient -> {
                        Button(
                            onClick = { onRecordSettlement(GroupSettlementStatus.CONFIRMED) },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = VaultSpacing.ButtonMinHeight)
                        ) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Confirm Received", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    else -> {
                        Text(
                            text = "Awaiting settlement between members",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GroupExpenseTimelineCard(
    expense: GroupSpaceExpense,
    currencyCode: String,
    isReversed: Boolean,
    canReverse: Boolean,
    canDecidePending: Boolean,
    onConfirmPending: () -> Unit,
    onDeclinePending: () -> Unit,
    onReverse: () -> Unit
) {
    val iconTint = when {
        expense.isReversal || expense.isDeclinedSettlement -> MaterialTheme.colorScheme.error
        expense.isPendingConfirmation -> VaultTheme.colors.warning
        expense.isSettlement -> VaultTheme.colors.positive
        isReversed -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.primary
    }
    val iconVector = when {
        expense.isReversal -> Icons.Filled.Undo
        expense.isDeclinedSettlement -> Icons.Filled.Cancel
        expense.isPendingConfirmation -> Icons.Filled.HourglassTop
        expense.isSettlement -> Icons.Filled.CheckCircle
        else -> Icons.Filled.ReceiptLong
    }

    VaultCard(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (isReversed || expense.isDeclinedSettlement) 0.72f else 1f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(iconTint.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = iconVector,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = expense.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textDecoration = if (isReversed || expense.isDeclinedSettlement) {
                            TextDecoration.LineThrough
                        } else {
                            TextDecoration.None
                        }
                    )
                    Text(
                        text = "Paid by ${expense.paidByName} · ${LedgerFormatting.formatShortDate(expense.occurredAtMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    when {
                        isReversed -> VaultStatusBadge(
                            label = "Reversed",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        expense.isReversal -> VaultStatusBadge(
                            label = "Reversal",
                            tint = MaterialTheme.colorScheme.error
                        )

                        expense.isPendingConfirmation -> VaultStatusBadge(
                            label = "Pending confirmation",
                            tint = VaultTheme.colors.warning,
                            icon = Icons.Filled.HourglassTop
                        )

                        expense.isDeclinedSettlement -> VaultStatusBadge(
                            label = "Declined",
                            tint = MaterialTheme.colorScheme.error
                        )

                        expense.isConfirmedSettlement -> VaultStatusBadge(
                            label = "Confirmed",
                            tint = VaultTheme.colors.positive,
                            icon = Icons.Filled.CheckCircle
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = LedgerFormatting.formatCents(expense.amountCents, currencyCode),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        textDecoration = if (isReversed || expense.isDeclinedSettlement) {
                            TextDecoration.LineThrough
                        } else {
                            TextDecoration.None
                        }
                    )
                    if (canReverse) {
                        IconButton(
                            onClick = onReverse,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("reverse_group_expense_${expense.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Undo,
                                contentDescription = "Reverse entry",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            if (canDecidePending) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onDeclinePending,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = VaultSpacing.ButtonMinHeight)
                    ) {
                        Text("Decline", style = MaterialTheme.typography.labelMedium)
                    }
                    Button(
                        onClick = onConfirmPending,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = VaultSpacing.ButtonMinHeight)
                    ) {
                        Text("Confirm", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}
