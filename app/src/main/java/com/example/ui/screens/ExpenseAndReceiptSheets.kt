package com.example.ui.screens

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.LedgerFormatting
import com.example.data.ScannedReceiptResult
import com.example.data.SpendingCategory
import com.example.ui.components.CategoryColorHexOptions
import com.example.ui.components.CategoryIconOptions
import com.example.ui.components.ResponsiveButtonPair
import com.example.ui.components.SecurityPill
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultSpacing
import com.example.ui.components.categoryIconFor
import com.example.ui.components.parseHexColor
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExpenseEntryBottomSheet(
    categories: List<SpendingCategory>,
    currencyCode: String = "USD",
    isScanningReceipt: Boolean,
    isSubmitting: Boolean = false,
    scannedDraft: ScannedReceiptResult?,
    onDismiss: () -> Unit,
    onCaptureReceiptCamera: () -> Unit,
    onPickReceiptPhoto: () -> Unit,
    onSaveExpense: (
        categoryId: String,
        merchant: String,
        amountCents: Long,
        note: String,
        paymentMethod: String,
        occurredAtMs: Long,
        receiptScanned: Boolean,
        receiptItems: List<String>
    ) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val fractionDigits = LedgerFormatting.fractionDigitsFor(currencyCode)

    var merchant by remember { mutableStateOf("") }
    var amountText by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var paymentMethod by remember { mutableStateOf("Card") }
    var selectedCategoryId by remember(categories) {
        mutableStateOf(categories.firstOrNull()?.id ?: "cat_dining")
    }
    var occurredAtMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var lineItems by remember { mutableStateOf<List<String>>(emptyList()) }
    var fromAiScan by remember { mutableStateOf(false) }
    var hasSubmitted by remember { mutableStateOf(false) }

    LaunchedEffect(scannedDraft) {
        if (scannedDraft != null) {
            merchant = scannedDraft.merchant
            amountText = if (scannedDraft.totalAmountCents > 0L) {
                LedgerFormatting.formatMinorUnitsForInput(scannedDraft.totalAmountCents, currencyCode)
            } else ""
            note = scannedDraft.notes
            paymentMethod = scannedDraft.paymentMethod
            occurredAtMs = scannedDraft.dateMs
            lineItems = scannedDraft.lineItems
            fromAiScan = true
            val matched = categories.firstOrNull { cat ->
                cat.name.equals(scannedDraft.suggestedCategoryName, ignoreCase = true) ||
                    cat.name.contains(scannedDraft.suggestedCategoryName, ignoreCase = true)
            }
            if (matched != null) {
                selectedCategoryId = matched.id
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (fromAiScan) "AI Scanned Expense" else "Log Expense",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                SecurityPill(label = "AES-256", icon = Icons.Filled.Lock)
            }

            // AI Receipt Scan Actions
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (isScanningReceipt) "Analyzing receipt with AI..." else "Scan Receipt Automatically",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isScanningReceipt) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                text = "Extracting merchant, total, category, and line items...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        ResponsiveButtonPair(
                            first = { btnModifier ->
                                VaultOutlinedButton(
                                    text = "Camera",
                                    icon = Icons.Filled.CameraAlt,
                                    onClick = onCaptureReceiptCamera,
                                    modifier = btnModifier.testTag("sheet_camera_scan_button")
                                )
                            },
                            second = { btnModifier ->
                                VaultOutlinedButton(
                                    text = "Photos",
                                    icon = Icons.Filled.PhotoLibrary,
                                    onClick = onPickReceiptPhoto,
                                    modifier = btnModifier.testTag("sheet_gallery_scan_button")
                                )
                            }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = merchant,
                onValueChange = { merchant = it },
                label = { Text("Merchant / Payee") },
                placeholder = { Text("e.g. Trader Joe's, Blue Bottle") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("expense_merchant_input")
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
                    .testTag("expense_amount_input")
            )

            Text(
                text = "Spending Category",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                categories.forEach { cat ->
                    FilterChip(
                        selected = selectedCategoryId == cat.id,
                        onClick = { selectedCategoryId = cat.id },
                        label = { Text(cat.name, maxLines = 1, softWrap = false) },
                        leadingIcon = {
                            Icon(
                                imageVector = categoryIconFor(cat.iconKey),
                                contentDescription = null,
                                tint = parseHexColor(cat.colorHex),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }

            Text(
                text = "Payment Method",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("Card", "Cash", "Google Pay", "Bank Transfer").forEach { method ->
                    FilterChip(
                        selected = paymentMethod.equals(method, ignoreCase = true),
                        onClick = { paymentMethod = method },
                        label = { Text(method, maxLines = 1, softWrap = false) }
                    )
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Notes (Encrypted)") },
                placeholder = { Text("Optional memo or tags") },
                maxLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("expense_note_input")
            )

            if (lineItems.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Extracted Receipt Items (${lineItems.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        lineItems.take(6).forEach { item ->
                            Text(
                                text = "• $item",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            val parsedMinorUnits = LedgerFormatting.parseAmountToMinorUnits(amountText, currencyCode)
            val busy = isScanningReceipt || isSubmitting || hasSubmitted
            val canSave = merchant.isNotBlank() && parsedMinorUnits != null && !busy

            VaultPrimaryButton(
                text = if (isSubmitting || hasSubmitted) "Encrypting & Saving..." else "Encrypt & Save Expense",
                icon = Icons.Filled.Lock,
                onClick = {
                    val minorUnits = parsedMinorUnits ?: return@VaultPrimaryButton
                    if (hasSubmitted || isSubmitting) return@VaultPrimaryButton
                    hasSubmitted = true
                    onSaveExpense(
                        selectedCategoryId,
                        merchant,
                        minorUnits,
                        note,
                        paymentMethod,
                        occurredAtMs,
                        fromAiScan,
                        lineItems
                    )
                },
                enabled = canSave,
                minHeight = VaultSpacing.PrimaryCtaMinHeight,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_expense_button")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BudgetSettingsDialog(
    currentBudgetCents: Long,
    currentThresholdPct: Int,
    currentCurrency: String,
    onDismiss: () -> Unit,
    onSave: (budgetCents: Long, thresholdPct: Int, currency: String) -> Unit
) {
    var budgetText by remember {
        mutableStateOf(
            LedgerFormatting.formatMinorUnitsForInput(
                minorUnits = currentBudgetCents,
                currencyCode = currentCurrency,
                stripZeroDecimals = true
            )
        )
    }
    var threshold by remember { mutableFloatStateOf(currentThresholdPct.toFloat()) }
    var currency by remember { mutableStateOf(currentCurrency) }
    val fractionDigits = LedgerFormatting.fractionDigitsFor(currency)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Monthly Budget & Alerts", style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                OutlinedTextField(
                    value = budgetText,
                    onValueChange = { input ->
                        budgetText = if (fractionDigits == 0) {
                            input.filter { it.isDigit() }
                        } else {
                            input.filter { it.isDigit() || it == '.' }
                        }
                    },
                    label = { Text("Monthly Budget Cap ($currency)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (fractionDigits == 0) KeyboardType.Number else KeyboardType.Decimal
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("monthly_budget_input")
                )

                Column {
                    Text(
                        text = "Warning Alert at ${threshold.roundToInt()}%",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Slider(
                        value = threshold,
                        onValueChange = { threshold = it },
                        valueRange = 50f..100f,
                        steps = 9
                    )
                }

                Text("Display Currency", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("USD", "EUR", "GBP", "INR", "CAD", "JPY").forEach { code ->
                        FilterChip(
                            selected = currency == code,
                            onClick = { currency = code },
                            label = { Text(code, maxLines = 1, softWrap = false) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            val parsedBudget = LedgerFormatting.parseAmountToMinorUnits(
                rawInput = budgetText,
                currencyCode = currency,
                allowZero = true
            )
            VaultPrimaryButton(
                text = "Save",
                onClick = {
                    val cents = parsedBudget ?: return@VaultPrimaryButton
                    onSave(cents, threshold.roundToInt(), currency)
                },
                enabled = parsedBudget != null,
                minHeight = 44.dp,
                modifier = Modifier.testTag("save_budget_settings_button")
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
fun CategoryEditorDialog(
    initial: SpendingCategory?,
    currencyCode: String = "USD",
    onDismiss: () -> Unit,
    onSave: (SpendingCategory) -> Unit
) {
    val fractionDigits = LedgerFormatting.fractionDigitsFor(currencyCode)
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var budgetText by remember {
        mutableStateOf(
            if (initial != null) {
                LedgerFormatting.formatMinorUnitsForInput(
                    minorUnits = initial.monthlyBudgetCents,
                    currencyCode = currencyCode,
                    stripZeroDecimals = true
                )
            } else {
                if (fractionDigits == 0) "30000" else "300"
            }
        )
    }
    var iconKey by remember { mutableStateOf(initial?.iconKey ?: "category") }
    var colorHex by remember { mutableStateOf(initial?.colorHex ?: "#10B981") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (initial == null) "New Category" else "Edit Category",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("Category Name") },
                    placeholder = { Text("e.g. Subscriptions, Gym, Travel") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("category_name_input")
                )

                OutlinedTextField(
                    value = budgetText,
                    onValueChange = { input ->
                        budgetText = if (fractionDigits == 0) {
                            input.filter { it.isDigit() }
                        } else {
                            input.filter { it.isDigit() || it == '.' }
                        }
                    },
                    label = { Text("Monthly Budget Limit ($currencyCode)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (fractionDigits == 0) KeyboardType.Number else KeyboardType.Decimal
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("category_budget_input")
                )

                Text("Accent Color", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CategoryColorHexOptions.forEach { hex ->
                        val c = parseHexColor(hex)
                        val selected = colorHex.equals(hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { colorHex = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(c),
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = "Selected color",
                                        tint = Color.Black,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Text("Icon", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CategoryIconOptions.forEach { (key, vector) ->
                        val selected = iconKey == key
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) parseHexColor(colorHex).copy(alpha = 0.22f)
                            else MaterialTheme.colorScheme.surfaceVariant,
                            border = if (selected) BorderStroke(1.5.dp, parseHexColor(colorHex)) else null,
                            modifier = Modifier
                                .size(48.dp)
                                .clickable { iconKey = key }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = vector,
                                    contentDescription = key,
                                    tint = if (selected) parseHexColor(colorHex) else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val parsedBudget = LedgerFormatting.parseAmountToMinorUnits(
                rawInput = budgetText,
                currencyCode = currencyCode,
                allowZero = true
            )
            VaultPrimaryButton(
                text = "Save",
                onClick = {
                    val cents = parsedBudget ?: 0L
                    onSave(
                        (initial ?: SpendingCategory(customCategory = true)).copy(
                            name = name.trim(),
                            iconKey = iconKey,
                            colorHex = colorHex,
                            monthlyBudgetCents = cents,
                            customCategory = initial?.customCategory ?: true
                        )
                    )
                },
                enabled = name.isNotBlank() && parsedBudget != null,
                minHeight = 44.dp,
                modifier = Modifier.testTag("save_category_button")
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", maxLines = 1, softWrap = false)
            }
        }
    )
}
