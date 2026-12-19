package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.AccountType
import com.example.data.FinancialAccount
import com.example.data.IncomeEntry
import com.example.data.IncomeSource
import com.example.data.LedgerFormatting
import com.example.data.SavingsGoal
import com.example.ui.components.VaultInputShape
import com.example.ui.components.vaultTextFieldColors
import java.util.Calendar

private val PERSONAL_ACCENT_HEXES = listOf("#36C98F", "#60A5FA", "#F59E0B", "#A78BFA", "#FB7185")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountEditorDialog(
    initial: FinancialAccount?,
    currencyCode: String,
    onDismiss: () -> Unit,
    onSave: (FinancialAccount) -> Unit,
    onDelete: ((FinancialAccount) -> Unit)? = null
) {
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var selectedType by remember(initial) { mutableStateOf(initial?.type ?: AccountType.BANK) }
    var openingText by remember(initial) {
        mutableStateOf(
            if (initial != null && initial.openingBalanceCents != 0L) {
                LedgerFormatting.formatEditableAmount(initial.openingBalanceCents, currencyCode)
            } else ""
        )
    }
    var institution by remember(initial) { mutableStateOf(initial?.institution.orEmpty()) }
    var colorHex by remember(initial) { mutableStateOf(initial?.colorHex ?: PERSONAL_ACCENT_HEXES.first()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial == null) "Add Account / Wallet" else "Edit Account",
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
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(60); errorMsg = null },
                    label = { Text("Account Name") },
                    placeholder = { Text("e.g. HDFC Savings, Cash Wallet") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("account_name_input")
                )

                Text("Account Type", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AccountType.entries.forEach { type ->
                        FilterChip(
                            selected = selectedType == type,
                            onClick = { selectedType = type },
                            label = { Text(type.label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = openingText,
                    onValueChange = { openingText = it; errorMsg = null },
                    label = { Text("Opening Balance ($currencyCode)") },
                    placeholder = { Text("0.00") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("account_opening_balance_input")
                )

                OutlinedTextField(
                    value = institution,
                    onValueChange = { institution = it.take(60) },
                    label = { Text("Bank / Issuer (optional)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                if (!errorMsg.isNullOrBlank()) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isEmpty()) {
                        errorMsg = "Please enter an account name."
                        return@Button
                    }
                    val openingCents = if (openingText.isBlank()) {
                        0L
                    } else {
                        val parsed = LedgerFormatting.parseAmountToMinorUnits(openingText, currencyCode, allowZero = true)
                        if (parsed == null) {
                            errorMsg = "Enter a valid numeric opening balance."
                            return@Button
                        }
                        parsed
                    }
                    onSave(
                        (initial ?: FinancialAccount()).copy(
                            name = trimmed,
                            type = selectedType,
                            openingBalanceCents = openingCents,
                            institution = institution.trim(),
                            colorHex = colorHex
                        )
                    )
                },
                modifier = Modifier.testTag("save_account_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (initial != null && onDelete != null) {
                    TextButton(onClick = { onDelete(initial) }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun IncomeEditorDialog(
    initial: IncomeEntry?,
    accounts: List<FinancialAccount>,
    currencyCode: String,
    onDismiss: () -> Unit,
    onSave: (IncomeEntry) -> Unit
) {
    var title by remember(initial) { mutableStateOf(initial?.title.orEmpty()) }
    var amountText by remember(initial) {
        mutableStateOf(
            if (initial != null && initial.amountCents > 0L) {
                LedgerFormatting.formatEditableAmount(initial.amountCents, currencyCode)
            } else ""
        )
    }
    var selectedSource by remember(initial) { mutableStateOf(initial?.source ?: IncomeSource.SALARY) }
    var selectedAccountId by remember(initial, accounts) {
        mutableStateOf(initial?.accountId?.ifBlank { accounts.firstOrNull()?.id.orEmpty() } ?: accounts.firstOrNull()?.id.orEmpty())
    }
    var note by remember(initial) { mutableStateOf(initial?.note.orEmpty()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial == null) "Log Income" else "Edit Income",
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
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80); errorMsg = null },
                    label = { Text("Description") },
                    placeholder = { Text("e.g. Monthly Salary, Client Invoice, Refund") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("income_title_input")
                )

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it; errorMsg = null },
                    label = { Text("Amount ($currencyCode)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("income_amount_input")
                )

                Text("Income Source", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IncomeSource.entries.forEach { src ->
                        FilterChip(
                            selected = selectedSource == src,
                            onClick = { selectedSource = src },
                            label = { Text(src.label) }
                        )
                    }
                }

                if (accounts.isNotEmpty()) {
                    Text("Deposit To Account", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        accounts.filter { !it.archived && !it.decryptionError }.forEach { acc ->
                            FilterChip(
                                selected = selectedAccountId == acc.id,
                                onClick = { selectedAccountId = acc.id },
                                label = { Text(acc.name) }
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(240) },
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                if (!errorMsg.isNullOrBlank()) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = title.trim()
                    val parsedCents = LedgerFormatting.parseAmountToMinorUnits(amountText, currencyCode, allowZero = false)
                    if (trimmed.isEmpty()) {
                        errorMsg = "Enter an income description."
                        return@Button
                    }
                    if (parsedCents == null || parsedCents <= 0L) {
                        errorMsg = "Enter a valid amount greater than zero."
                        return@Button
                    }
                    onSave(
                        (initial ?: IncomeEntry(occurredAtMs = System.currentTimeMillis())).copy(
                            title = trimmed,
                            amountCents = parsedCents,
                            source = selectedSource,
                            accountId = selectedAccountId,
                            note = note.trim()
                        )
                    )
                },
                modifier = Modifier.testTag("save_income_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SavingsGoalEditorDialog(
    initial: SavingsGoal?,
    currencyCode: String,
    onDismiss: () -> Unit,
    onSave: (SavingsGoal) -> Unit
) {
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var targetText by remember(initial) {
        mutableStateOf(
            if (initial != null && initial.targetAmountCents > 0L) {
                LedgerFormatting.formatEditableAmount(initial.targetAmountCents, currencyCode)
            } else ""
        )
    }
    var savedText by remember(initial) {
        mutableStateOf(
            if (initial != null && initial.savedAmountCents > 0L) {
                LedgerFormatting.formatEditableAmount(initial.savedAmountCents, currencyCode)
            } else ""
        )
    }
    var targetMonthsAhead by remember(initial) { mutableIntStateOf(6) }
    var note by remember(initial) { mutableStateOf(initial?.note.orEmpty()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial == null) "New Savings Goal" else "Edit Savings Goal",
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
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(64); errorMsg = null },
                    label = { Text("Goal Name") },
                    placeholder = { Text("e.g. Emergency Fund, Goa Trip, New Phone") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("goal_name_input")
                )

                OutlinedTextField(
                    value = targetText,
                    onValueChange = { targetText = it; errorMsg = null },
                    label = { Text("Target Amount ($currencyCode)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("goal_target_input")
                )

                OutlinedTextField(
                    value = savedText,
                    onValueChange = { savedText = it; errorMsg = null },
                    label = { Text("Already Saved ($currencyCode, optional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Target Horizon", style = MaterialTheme.typography.labelMedium)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(3 to "3 Months", 6 to "6 Months", 12 to "1 Year", 24 to "2 Years").forEach { (months, label) ->
                        FilterChip(
                            selected = targetMonthsAhead == months,
                            onClick = { targetMonthsAhead = months },
                            label = { Text(label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text("Note (optional)") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )

                if (!errorMsg.isNullOrBlank()) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    val targetCents = LedgerFormatting.parseAmountToMinorUnits(targetText, currencyCode, allowZero = false)
                    val savedCents = if (savedText.isBlank()) {
                        0L
                    } else {
                        LedgerFormatting.parseAmountToMinorUnits(savedText, currencyCode, allowZero = true) ?: -1L
                    }
                    if (trimmed.isEmpty()) {
                        errorMsg = "Enter a goal name."
                        return@Button
                    }
                    if (targetCents == null || targetCents <= 0L) {
                        errorMsg = "Enter a valid target amount."
                        return@Button
                    }
                    if (savedCents < 0L) {
                        errorMsg = "Enter a valid saved amount."
                        return@Button
                    }
                    val targetCal = Calendar.getInstance().apply {
                        add(Calendar.MONTH, targetMonthsAhead)
                    }
                    onSave(
                        (initial ?: SavingsGoal()).copy(
                            name = trimmed,
                            targetAmountCents = targetCents,
                            savedAmountCents = savedCents,
                            targetDateMs = initial?.targetDateMs?.takeIf { it > System.currentTimeMillis() }
                                ?: targetCal.timeInMillis
                        )
                    )
                },
                modifier = Modifier.testTag("save_goal_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun ContributeToGoalDialog(
    goal: SavingsGoal,
    currencyCode: String,
    onDismiss: () -> Unit,
    onContribute: (Long) -> Unit
) {
    var amountText by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Contribute to ${goal.name}", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Saved so far: ${LedgerFormatting.formatCents(goal.savedAmountCents, currencyCode)} / ${LedgerFormatting.formatCents(goal.targetAmountCents, currencyCode)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it; errorMsg = null },
                    label = { Text("Contribution ($currencyCode)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("goal_contribute_amount_input")
                )
                if (!errorMsg.isNullOrBlank()) {
                    Text(errorMsg!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cents = LedgerFormatting.parseAmountToMinorUnits(amountText, currencyCode, allowZero = false)
                    if (cents == null || cents <= 0L) {
                        errorMsg = "Enter a positive amount."
                        return@Button
                    }
                    onContribute(cents)
                },
                modifier = Modifier.testTag("confirm_contribute_goal_button")
            ) {
                Text("Add Contribution")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
