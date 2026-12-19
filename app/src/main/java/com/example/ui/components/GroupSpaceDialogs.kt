package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ExitToApp
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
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
import com.example.splits.DebtSimplificationEngine
import com.example.splits.GroupSpace
import com.example.splits.GroupSpaceExpense
import com.example.ui.theme.VaultTheme

@Composable
internal fun CreateGroupSpaceDialog(
    registeredFriends: List<FriendRecord>,
    onDismiss: () -> Unit,
    onCreate: (name: String, description: String, members: Map<String, String>) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    val selectedUids = remember { mutableStateListOf<String>() }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Group Space", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    label = { Text("Group Name") },
                    placeholder = { Text("Goa Trip, Flatmates, Office Lunch") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_name_input")
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description (Optional)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Select Friends", style = MaterialTheme.typography.labelMedium)
                if (registeredFriends.isEmpty()) {
                    Text(
                        text = "Connect with at least one registered VaultLedger friend first to create a shared group.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    registeredFriends.forEach { friend ->
                        val uid = friend.linkedUid ?: return@forEach
                        val checked = uid in selectedUids
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = VaultSpacing.ButtonMinHeight)
                                .clickable {
                                    if (checked) selectedUids.remove(uid) else selectedUids.add(uid)
                                    error = null
                                }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    if (it && uid !in selectedUids) selectedUids.add(uid)
                                    else if (!it) selectedUids.remove(uid)
                                    error = null
                                }
                            )
                            Text(
                                text = friend.displayName,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
                if (error != null) {
                    Text(
                        text = error!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.trim().isBlank()) {
                        error = "Enter a group name."
                        return@Button
                    }
                    if (selectedUids.isEmpty()) {
                        error = "Select at least 1 friend."
                        return@Button
                    }
                    val memberMap = registeredFriends
                        .filter { it.linkedUid != null && it.linkedUid in selectedUids }
                        .associate { it.linkedUid!! to it.displayName }
                    onCreate(name.trim(), description.trim(), memberMap)
                },
                modifier = Modifier
                    .heightIn(min = VaultSpacing.ButtonMinHeight)
                    .testTag("confirm_create_group_button")
            ) {
                Text("Create Group")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = VaultSpacing.ButtonMinHeight)
            ) {
                Text("Cancel")
            }
        }
    )
}

@Composable
internal fun ManageGroupSpaceDialog(
    group: GroupSpace,
    viewerUid: String,
    registeredFriends: List<FriendRecord>,
    friendUpiIds: Map<String, String>,
    onDismiss: () -> Unit,
    onSaveMetadata: (name: String, description: String, archived: Boolean) -> Unit,
    onSaveMembers: (
        memberUids: List<String>,
        memberNames: Map<String, String>,
        memberUpiIds: Map<String, String>
    ) -> Unit,
    onLeaveGroup: () -> Unit
) {
    val isCreator = viewerUid == group.createdByUid
    var name by remember(group.id, group.name) { mutableStateOf(group.name) }
    var description by remember(group.id, group.description) { mutableStateOf(group.description) }
    var archived by remember(group.id, group.archived) { mutableStateOf(group.archived) }
    val selectedUids = remember(group.id, group.memberUids) {
        mutableStateListOf<String>().apply { addAll(group.memberUids) }
    }
    var confirmLeave by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val candidateMembers = remember(group.memberUids, group.memberNames, registeredFriends) {
        val map = LinkedHashMap<String, String>()
        group.memberUids.forEach { uid ->
            map[uid] = group.memberNames[uid] ?: if (uid == viewerUid) "You" else "Member"
        }
        registeredFriends.forEach { friend ->
            val fUid = friend.linkedUid
            if (!fUid.isNullOrBlank() && fUid !in map) {
                map[fUid] = friend.displayName
            }
        }
        map.entries.map { it.key to it.value }
    }

    if (confirmLeave) {
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Leave \"${group.name}\"?", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    text = "You will no longer see new expenses or balances for this group. Make sure your balance is settled first.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmLeave = false
                        onLeaveGroup()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.heightIn(min = VaultSpacing.ButtonMinHeight)
                ) {
                    Text("Leave Group")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { confirmLeave = false },
                    modifier = Modifier.heightIn(min = VaultSpacing.ButtonMinHeight)
                ) {
                    Text("Cancel")
                }
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isCreator) "Manage Group" else "Group Details", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isCreator) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it; error = null },
                        label = { Text("Group Name") },
                        singleLine = true,
                        shape = VaultInputShape,
                        colors = vaultTextFieldColors(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("manage_group_name_input")
                    )
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Description (Optional)") },
                        singleLine = true,
                        shape = VaultInputShape,
                        colors = vaultTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedButton(
                        onClick = { archived = !archived },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = VaultSpacing.ButtonMinHeight)
                    ) {
                        Icon(
                            imageVector = if (archived) Icons.Filled.Unarchive else Icons.Filled.Archive,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(if (archived) "Unarchive Group" else "Archive Group")
                    }

                    HorizontalDivider(color = VaultTheme.colors.borderSubtle)

                    Text(
                        text = "Members (${selectedUids.size}/20)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    candidateMembers.forEach { (uid, displayName) ->
                        val isGroupCreator = uid == group.createdByUid
                        val checked = uid in selectedUids
                        val label = when {
                            isGroupCreator && uid == viewerUid -> "$displayName (You · Creator)"
                            isGroupCreator -> "$displayName (Creator)"
                            uid == viewerUid -> "$displayName (You)"
                            else -> displayName
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = VaultSpacing.ButtonMinHeight)
                                .clickable(enabled = !isGroupCreator) {
                                    if (checked) {
                                        if (selectedUids.size > 2) {
                                            selectedUids.remove(uid)
                                            error = null
                                        } else {
                                            error = "A group needs at least 2 members."
                                        }
                                    } else if (selectedUids.size < 20) {
                                        selectedUids.add(uid)
                                        error = null
                                    } else {
                                        error = "Maximum 20 members allowed."
                                    }
                                },
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = checked,
                                enabled = !isGroupCreator,
                                onCheckedChange = { wantChecked ->
                                    if (isGroupCreator) return@Checkbox
                                    if (wantChecked && uid !in selectedUids) {
                                        if (selectedUids.size < 20) {
                                            selectedUids.add(uid)
                                            error = null
                                        } else {
                                            error = "Maximum 20 members allowed."
                                        }
                                    } else if (!wantChecked) {
                                        if (selectedUids.size > 2) {
                                            selectedUids.remove(uid)
                                            error = null
                                        } else {
                                            error = "A group needs at least 2 members."
                                        }
                                    }
                                }
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isGroupCreator) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                        }
                    }
                } else {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (group.description.isNotBlank()) {
                        Text(
                            text = group.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider(color = VaultTheme.colors.borderSubtle)
                    Text(
                        text = "Members (${group.memberUids.size})",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    group.memberUids.forEach { uid ->
                        val base = group.memberNames[uid] ?: "Member"
                        val suffix = when {
                            uid == group.createdByUid -> " (Creator)"
                            uid == viewerUid -> " (You)"
                            else -> ""
                        }
                        Text(
                            text = "• $base$suffix",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    HorizontalDivider(color = VaultTheme.colors.borderSubtle)
                    if (group.memberUids.size > 2) {
                        OutlinedButton(
                            onClick = { confirmLeave = true },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = VaultSpacing.ButtonMinHeight)
                        ) {
                            Icon(Icons.Filled.ExitToApp, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Leave Group")
                        }
                    } else {
                        Text(
                            text = "This group has the minimum 2 members. Ask the creator to archive or delete it if you are done.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (error != null) {
                    Text(
                        text = error!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            if (isCreator) {
                Button(
                    onClick = {
                        val cleanName = name.trim()
                        if (cleanName.isBlank()) {
                            error = "Group name cannot be empty."
                            return@Button
                        }
                        if (selectedUids.size !in 2..20) {
                            error = "A group must have between 2 and 20 members."
                            return@Button
                        }
                        val metaChanged = cleanName != group.name ||
                            description.trim() != group.description ||
                            archived != group.archived
                        val membersChanged = selectedUids.toSet() != group.memberUids.toSet()

                        if (metaChanged) {
                            onSaveMetadata(cleanName, description.trim(), archived)
                        }
                        if (membersChanged) {
                            val nameMap = candidateMembers.toMap()
                            val nextNames = selectedUids.associateWith { uid ->
                                group.memberNames[uid] ?: nameMap[uid] ?: "Member"
                            }
                            val nextUpis = selectedUids.mapNotNull { uid ->
                                val upi = group.memberUpiIds[uid] ?: friendUpiIds[uid]
                                if (!upi.isNullOrBlank()) uid to upi else null
                            }.toMap()
                            onSaveMembers(selectedUids.toList(), nextNames, nextUpis)
                        }
                        onDismiss()
                    },
                    modifier = Modifier
                        .heightIn(min = VaultSpacing.ButtonMinHeight)
                        .testTag("save_manage_group_button")
                ) {
                    Text("Save Changes")
                }
            } else {
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = VaultSpacing.ButtonMinHeight)
                ) {
                    Text("Done")
                }
            }
        },
        dismissButton = {
            if (isCreator) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = VaultSpacing.ButtonMinHeight)
                ) {
                    Text("Cancel")
                }
            }
        }
    )
}

@Composable
internal fun ReverseGroupExpenseDialog(
    expense: GroupSpaceExpense,
    currencyCode: String,
    onDismiss: () -> Unit,
    onConfirm: (note: String) -> Unit
) {
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Reverse Entry?", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "This records an offsetting reversal for \"${expense.title}\" (${LedgerFormatting.formatCents(expense.amountCents, currencyCode)}) while preserving the full audit history.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Reason (Optional)") },
                    placeholder = { Text("Duplicate entry, wrong amount, etc.") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(note.trim()) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier
                    .heightIn(min = VaultSpacing.ButtonMinHeight)
                    .testTag("confirm_reverse_group_expense_button")
            ) {
                Text("Reverse Entry")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = VaultSpacing.ButtonMinHeight)
            ) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AddGroupExpenseDialog(
    group: GroupSpace,
    viewerUid: String,
    onDismiss: () -> Unit,
    onSave: (
        paidByUid: String,
        paidByName: String,
        title: String,
        amountCents: Long,
        shares: Map<String, Long>,
        note: String
    ) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var paidByUid by remember { mutableStateOf(viewerUid) }
    val splitAmong = remember { mutableStateListOf<String>().apply { addAll(group.memberUids) } }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Group Expense", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it; error = null },
                    label = { Text("Description") },
                    placeholder = { Text("Hotel stay, Cab, Groceries") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it; error = null },
                    label = { Text("Total Amount (${group.currencyCode})") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Paid By", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    group.memberUids.forEach { uid ->
                        val label = if (uid == viewerUid) "You" else group.memberNames[uid] ?: "Member"
                        FilterChip(
                            selected = paidByUid == uid,
                            onClick = { paidByUid = uid },
                            label = { Text(label) },
                            modifier = Modifier.heightIn(min = VaultSpacing.ButtonMinHeight)
                        )
                    }
                }
                Text("Split Equally Among", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    group.memberUids.forEach { uid ->
                        val label = if (uid == viewerUid) "You" else group.memberNames[uid] ?: "Member"
                        val selected = uid in splitAmong
                        FilterChip(
                            selected = selected,
                            onClick = {
                                if (selected && splitAmong.size > 1) splitAmong.remove(uid)
                                else if (!selected) splitAmong.add(uid)
                            },
                            label = { Text(label) },
                            modifier = Modifier.heightIn(min = VaultSpacing.ButtonMinHeight)
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Note (Optional)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(
                        text = error!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanTitle = title.trim()
                    if (cleanTitle.isBlank()) {
                        error = "Enter a description."
                        return@Button
                    }
                    val cents = LedgerFormatting.parseAmountToMinorUnits(amountText, group.currencyCode)
                    if (cents == null || cents <= 0L) {
                        error = "Enter a valid positive amount."
                        return@Button
                    }
                    val shares = DebtSimplificationEngine.computeEqualShares(cents, splitAmong.toList())
                    val payerName = group.memberNames[paidByUid] ?: "Member"
                    onSave(paidByUid, payerName, cleanTitle, cents, shares, note.trim())
                },
                modifier = Modifier.heightIn(min = VaultSpacing.ButtonMinHeight)
            ) {
                Text("Split & Save")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = VaultSpacing.ButtonMinHeight)
            ) {
                Text("Cancel")
            }
        }
    )
}
