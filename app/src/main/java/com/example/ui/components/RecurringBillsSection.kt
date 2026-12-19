package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DefaultCategories
import com.example.data.LedgerFormatting
import com.example.data.RecurringBill
import com.example.data.RecurringCadence
import com.example.data.RecurringScheduleMath
import com.example.data.SpendingCategory
import com.example.ui.animation.SuccessAnimation
import com.example.ui.theme.VaultTheme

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
    val vaultColors = VaultTheme.colors
    val categoryMap = remember(categories) { categories.associateBy { it.id } }
    val dueCount = remember(bills) { bills.count { RecurringScheduleMath.isDueNow(it) } }
    var expanded by remember(bills.size, dueCount) { mutableStateOf(dueCount > 0 || bills.size <= 3) }

    VaultCard(
        accentBorder = if (dueCount > 0) vaultColors.info.copy(alpha = 0.48f) else null,
        modifier = modifier.testTag("recurring_bills_section")
    ) {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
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
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        modifier = Modifier.size(40.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = if (dueCount > 0) vaultColors.infoContainer else MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.Autorenew,
                                contentDescription = "Recurring bills",
                                tint = if (dueCount > 0) vaultColors.info else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Recurring Bills",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (dueCount > 0) {
                                VaultStatusBadge(
                                    label = "$dueCount due",
                                    tint = vaultColors.info,
                                    containerColor = vaultColors.infoContainer
                                )
                            } else if (bills.isNotEmpty()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    SuccessAnimation(
                                        size = 18.dp,
                                        tintOverride = MaterialTheme.colorScheme.primary
                                    )
                                    VaultStatusBadge(
                                        label = "${bills.size} up to date",
                                        tint = MaterialTheme.colorScheme.primary,
                                        containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                    )
                                }
                            }
                        }
                        Text(
                            text = if (bills.isEmpty()) {
                                "Schedule rent, subscriptions, or commute"
                            } else {
                                "Scheduled bills · 1-tap quick log"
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
                        Text("Add", maxLines = 1, softWrap = false, fontWeight = FontWeight.SemiBold)
                    }
                    if (bills.isNotEmpty()) {
                        IconButton(
                            onClick = { expanded = !expanded },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = if (expanded) "Collapse recurring bills" else "Expand recurring bills",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = expanded && bills.isNotEmpty(),
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(color = vaultColors.borderSubtle)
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
    val vaultColors = VaultTheme.colors
    val isDue = RecurringScheduleMath.isDueNow(bill)
    val badgeText = RecurringScheduleMath.formatDueBadge(bill)
    val accent = parseHexColor(category?.colorHex ?: "#36C98F")

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isDue) vaultColors.infoContainer.copy(alpha = 0.42f) else vaultColors.surfaceElevated,
        border = BorderStroke(
            width = 1.dp,
            color = if (isDue) vaultColors.info.copy(alpha = 0.4f) else vaultColors.borderSubtle
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("recurring_bill_row_${bill.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                    Surface(
                        modifier = Modifier.size(36.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = accent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = categoryIconFor(category?.iconKey ?: "home"),
                                contentDescription = category?.name ?: "Recurring bill",
                                tint = accent,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = bill.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${bill.cadence.label} · $badgeText · ${bill.paymentMethod}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isDue) vaultColors.info else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                FittedAmountText(
                    text = if (bill.decryptionError) "Locked" else LedgerFormatting.formatCents(bill.amountCents, currencyCode),
                    color = if (bill.decryptionError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    baseFontSize = 15.sp,
                    minFontSize = 12.sp
                )
            }

            val metrics = VaultTheme.metrics
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val stackActions = maxWidth < 296.dp || metrics.fontScale > 1.2f
                val actionButtons: @Composable () -> Unit = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.End
                    ) {
                        IconButton(
                            onClick = onToggleActive,
                            enabled = !isMutating,
                            modifier = Modifier
                                .size(48.dp)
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
                                    .size(48.dp)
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
                                .size(48.dp)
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

                if (stackActions) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isDue) {
                            VaultPrimaryButton(
                                text = "Log Due Bill",
                                icon = Icons.Filled.Check,
                                enabled = !isMutating && !bill.decryptionError,
                                minHeight = 44.dp,
                                onClick = onLogNow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("log_recurring_now_${bill.id}")
                            )
                        } else {
                            VaultTonalButton(
                                text = "Log Now",
                                icon = Icons.Filled.Check,
                                enabled = !isMutating && !bill.decryptionError,
                                minHeight = 44.dp,
                                onClick = onLogNow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("log_recurring_now_${bill.id}")
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            actionButtons()
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isDue) {
                            VaultPrimaryButton(
                                text = "Log Due Bill",
                                icon = Icons.Filled.Check,
                                enabled = !isMutating && !bill.decryptionError,
                                minHeight = 42.dp,
                                onClick = onLogNow,
                                modifier = Modifier.testTag("log_recurring_now_${bill.id}")
                            )
                        } else {
                            VaultTonalButton(
                                text = "Log Now",
                                icon = Icons.Filled.Check,
                                enabled = !isMutating && !bill.decryptionError,
                                minHeight = 42.dp,
                                onClick = onLogNow,
                                modifier = Modifier.testTag("log_recurring_now_${bill.id}")
                            )
                        }
                        actionButtons()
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
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (initial == null) "New Recurring Bill" else "Edit Recurring Bill",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                SecurityPill(label = "Private", icon = Icons.Filled.Lock)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(80) },
                    label = { Text("Bill Name") },
                    placeholder = { Text("e.g. House Rent, Netflix, Metro Pass") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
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
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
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
                        VaultFilterChip(
                            selected = cadence == option,
                            onClick = { cadence = option },
                            label = option.label,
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
                            VaultFilterChip(
                                selected = selectedCategoryId == cat.id,
                                onClick = { selectedCategoryId = cat.id },
                                label = cat.name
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
                        VaultFilterChip(
                            selected = paymentMethod.equals(method, ignoreCase = true),
                            onClick = { paymentMethod = method },
                            label = method
                        )
                    }
                }

                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text("Note (Optional)") },
                    placeholder = { Text("e.g. Auto-debit on 1st of month") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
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
