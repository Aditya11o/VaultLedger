package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.PlayCircleOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.DefaultCategories
import com.example.data.LedgerFormatting
import com.example.data.RecurringBill
import com.example.data.RecurringCadence
import com.example.data.RecurringScheduleMath
import com.example.data.SpendingCategory

/**
 * Compact encrypted Recurring Bills card on OverviewScreen for rent, subscriptions,
 * and daily commute with due-now alerts and 1-tap "Log Now" expense creation.
 */
@Composable
fun RecurringBillsSection(
    bills: List<RecurringBill>,
    categories: List<SpendingCategory>,
    currencyCode: String,
    isMutating: Boolean,
    onAddBill: () -> Unit,
    onEditBill: (RecurringBill) -> Unit,
    onLogNow: (RecurringBill) -> Unit,
    onToggleActive: (RecurringBill, Boolean) -> Unit,
    onDeleteBill: (RecurringBill) -> Unit,
    modifier: Modifier = Modifier
) {
    val categoryMap = remember(categories) { categories.associateBy { it.id } }
    val dueCount = remember(bills) { bills.count { RecurringScheduleMath.isDueNow(it) } }
    var expanded by remember(bills.size, dueCount) { mutableStateOf(dueCount > 0 || bills.size <= 3) }

    VaultCard(
        accentBorder = if (dueCount > 0) {
            MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
        } else null,
        modifier = modifier.testTag("recurring_bills_section")
    ) {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(
                                if (dueCount > 0) MaterialTheme.colorScheme.tertiaryContainer
                                else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Autorenew,
                            contentDescription = "Recurring bills",
                            tint = if (dueCount > 0) MaterialTheme.colorScheme.onTertiaryContainer
                            else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (dueCount > 0) {
                                "Recurring Bills ($dueCount due)"
                            } else {
                                "Recurring Bills (${bills.size})"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (bills.isEmpty()) {
                                "Track rent, subscriptions, or daily commute"
                            } else {
                                "AES-256 encrypted • 1-tap Log Now"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onAddBill,
                        modifier = Modifier.testTag("add_recurring_bill_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add", maxLines = 1, softWrap = false)
                    }
                    if (bills.isNotEmpty()) {
                        IconButton(
                            onClick = { expanded = !expanded },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (expanded) "Collapse recurring bills" else "Expand recurring bills"
                            )
                        }
                    }
                }
            }

            if (expanded && bills.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    bills.forEach { bill ->
                        RecurringBillRow(
                            bill = bill,
                            category = categoryMap[bill.categoryId],
                            currencyCode = currencyCode,
                            isMutating = isMutating,
                            onLogNow = { onLogNow(bill) },
                            onEdit = { onEditBill(bill) },
                            onToggleActive = { onToggleActive(bill, !bill.active) },
                            onDelete = { onDeleteBill(bill) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecurringBillRow(
    bill: RecurringBill,
    category: SpendingCategory?,
    currencyCode: String,
    isMutating: Boolean,
    onLogNow: () -> Unit,
    onEdit: () -> Unit,
    onToggleActive: () -> Unit,
    onDelete: () -> Unit
) {
    val isDue = RecurringScheduleMath.isDueNow(bill)
    val badgeText = RecurringScheduleMath.formatDueBadge(bill)
    val accent = parseHexColor(category?.colorHex ?: "#10B981")

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isDue) {
            MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        },
        border = if (isDue) {
            BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f))
        } else null,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("recurring_bill_row_${bill.id}")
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = categoryIconFor(category?.iconKey ?: "home"),
                            contentDescription = category?.name ?: "Recurring bill",
                            tint = accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = bill.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${bill.cadence.label} • $badgeText • ${bill.paymentMethod}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isDue) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (bill.decryptionError) "Locked"
                    else LedgerFormatting.formatCents(bill.amountCents, currencyCode),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                VaultPrimaryButton(
                    text = if (isDue) "Log Due Bill" else "Log Now",
                    icon = Icons.Filled.Check,
                    enabled = !isMutating && !bill.decryptionError,
                    minHeight = 40.dp,
                    onClick = onLogNow,
                    modifier = Modifier.testTag("log_recurring_now_${bill.id}")
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleActive,
                        enabled = !isMutating,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("toggle_recurring_${bill.id}")
                    ) {
                        Icon(
                            imageVector = if (bill.active) Icons.Filled.PauseCircleOutline else Icons.Filled.PlayCircleOutline,
                            contentDescription = if (bill.active) "Pause recurring bill" else "Resume recurring bill",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (!bill.decryptionError) {
                        IconButton(
                            onClick = onEdit,
                            enabled = !isMutating,
                            modifier = Modifier
                                .size(44.dp)
                                .testTag("edit_recurring_${bill.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "Edit recurring bill",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = onDelete,
                        enabled = !isMutating,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("delete_recurring_${bill.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = "Delete recurring bill",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecurringBillEditorDialog(
    initial: RecurringBill?,
    categories: List<SpendingCategory>,
    currencyCode: String,
    onDismiss: () -> Unit,
    onSave: (RecurringBill) -> Unit
) {
    val fractionDigits = LedgerFormatting.fractionDigitsFor(currencyCode)
    var title by remember(initial) { mutableStateOf(initial?.title.orEmpty()) }
    var amountText by remember(initial) {
        mutableStateOf(
            if (initial != null && initial.amountCents > 0L) {
                LedgerFormatting.formatMinorUnitsForInput(initial.amountCents, currencyCode, stripZeroDecimals = true)
            } else ""
        )
    }
    var cadence by remember(initial) { mutableStateOf(initial?.cadence ?: RecurringCadence.MONTHLY) }
    var selectedCategoryId by remember(initial, categories) {
        mutableStateOf(
            initial?.categoryId?.takeIf { id -> categories.any { it.id == id } }
                ?: categories.firstOrNull { it.id == "cat_housing" }?.id
                ?: categories.firstOrNull()?.id
                ?: DefaultCategories.presets.first().id
        )
    }
    var paymentMethod by remember(initial) { mutableStateOf(initial?.paymentMethod ?: "UPI") }
    var note by remember(initial) { mutableStateOf(initial?.note.orEmpty()) }

    val parsedMinorUnits = LedgerFormatting.parseAmountToMinorUnits(amountText, currencyCode)
    val canSave = title.isNotBlank() && parsedMinorUnits != null && parsedMinorUnits > 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (initial == null) "New Recurring Bill" else "Edit Recurring Bill",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                SecurityPill(label = "AES-256", icon = Icons.Filled.Lock)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Bill Name") },
                    placeholder = { Text("e.g. House Rent, Netflix, Metro Pass") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("recurring_title_input")
                )

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { input ->
                        amountText = if (fractionDigits == 0) {
                            input.filter { it.isDigit() }
                        } else {
                            input.filter { it.isDigit() || it == '.' }
                        }
                    },
                    label = { Text("Amount ($currencyCode)") },
                    placeholder = { Text(if (fractionDigits == 0) "0" else "0.00") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (fractionDigits == 0) KeyboardType.Number else KeyboardType.Decimal
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("recurring_amount_input")
                )

                Text(
                    text = "Repeat Frequency",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    RecurringCadence.entries.forEach { option ->
                        FilterChip(
                            selected = cadence == option,
                            onClick = { cadence = option },
                            label = { Text(option.label, maxLines = 1, softWrap = false) },
                            modifier = Modifier.testTag("recurring_cadence_${option.wireValue}")
                        )
                    }
                }

                if (categories.isNotEmpty()) {
                    Text(
                        text = "Category",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        categories.forEach { cat ->
                            FilterChip(
                                selected = selectedCategoryId == cat.id,
                                onClick = { selectedCategoryId = cat.id },
                                label = { Text(cat.name, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                }

                Text(
                    text = "Payment Method",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("UPI", "Card", "Cash", "Bank Transfer").forEach { method ->
                        FilterChip(
                            selected = paymentMethod.equals(method, ignoreCase = true),
                            onClick = { paymentMethod = method },
                            label = { Text(method, maxLines = 1, softWrap = false) }
                        )
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text("Note (Optional)") },
                    placeholder = { Text("e.g. Auto-debit on 1st of month") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("recurring_note_input")
                )
            }
        },
        confirmButton = {
            VaultPrimaryButton(
                text = if (initial == null) "Save Bill" else "Update Bill",
                icon = Icons.Filled.Lock,
                enabled = canSave,
                minHeight = 44.dp,
                onClick = {
                    val cents = parsedMinorUnits ?: return@VaultPrimaryButton
                    val now = System.currentTimeMillis()
                    onSave(
                        RecurringBill(
                            id = initial?.id.orEmpty(),
                            title = title.trim(),
                            amountCents = cents,
                            categoryId = selectedCategoryId,
                            paymentMethod = paymentMethod,
                            note = note.trim(),
                            cadence = cadence,
                            nextDueAtMs = initial?.nextDueAtMs ?: now,
                            active = initial?.active ?: true,
                            createdAtMs = initial?.createdAtMs ?: now,
                            updatedAtMs = now
                        )
                    )
                },
                modifier = Modifier.testTag("save_recurring_bill_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
        }
    )
}
