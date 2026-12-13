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
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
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
import androidx.compose.material3.rememberDatePickerState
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
import com.example.data.ExpenseItem
import com.example.data.LedgerFormatting
import com.example.data.ScannedReceiptResult
import com.example.data.SpendingCategory
import com.example.friends.FriendRecord
import com.example.splits.SplitMath
import com.example.splits.SplitType
import com.example.splits.UpiPaymentHelper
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
    editingExpense: ExpenseItem? = null,
    registeredFriends: List<FriendRecord> = emptyList(),
    defaultUpiId: String = "",
    onDismiss: () -> Unit,
    onCaptureReceiptCamera: () -> Unit,
    onPickReceiptPhoto: () -> Unit,
    onUpdateExpense: (
        existing: ExpenseItem,
        categoryId: String,
        merchant: String,
        amountCents: Long,
        note: String,
        paymentMethod: String,
        occurredAtMs: Long
    ) -> Unit = { _, _, _, _, _, _, _ -> },
    onSaveExpense: (
        categoryId: String,
        merchant: String,
        amountCents: Long,
        note: String,
        paymentMethod: String,
        occurredAtMs: Long,
        receiptScanned: Boolean,
        receiptItems: List<String>,
        splitWithFriends: List<FriendRecord>,
        splitType: SplitType,
        payerShareCents: Long?,
        customFriendSharesCents: Map<String, Long>,
        payerUpiId: String
    ) -> Unit
) {
    val isEditMode = editingExpense != null
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val fractionDigits = LedgerFormatting.fractionDigitsFor(currencyCode)

    var merchant by remember(editingExpense?.id) { mutableStateOf(editingExpense?.merchant.orEmpty()) }
    var amountText by remember(editingExpense?.id) {
        mutableStateOf(
            if (editingExpense != null && editingExpense.amountCents > 0L) {
                LedgerFormatting.formatMinorUnitsForInput(editingExpense.amountCents, currencyCode, stripZeroDecimals = true)
            } else ""
        )
    }
    var note by remember(editingExpense?.id) { mutableStateOf(editingExpense?.note.orEmpty()) }
    var paymentMethod by remember(editingExpense?.id) { mutableStateOf(editingExpense?.paymentMethod ?: "UPI") }
    var selectedCategoryId by remember(editingExpense?.id, categories) {
        mutableStateOf(
            editingExpense?.categoryId?.takeIf { id -> categories.any { it.id == id } }
                ?: categories.firstOrNull()?.id
                ?: "cat_dining"
        )
    }
    var occurredAtMs by remember(editingExpense?.id) {
        mutableStateOf(editingExpense?.occurredAtMs ?: System.currentTimeMillis())
    }
    var showDatePicker by remember { mutableStateOf(false) }
    var lineItems by remember(editingExpense?.id) {
        mutableStateOf<List<String>>(editingExpense?.receiptItems.orEmpty())
    }
    var fromAiScan by remember(editingExpense?.id) { mutableStateOf(editingExpense?.receiptScanned ?: false) }
    var hasSubmitted by remember(editingExpense?.id) { mutableStateOf(false) }
    var selectedFriendUids by remember(editingExpense?.id) { mutableStateOf<Set<String>>(emptySet()) }
    var splitType by remember(editingExpense?.id) { mutableStateOf(SplitType.EQUAL) }
    var payerCustomText by remember(editingExpense?.id) { mutableStateOf("") }
    var friendCustomTexts by remember(editingExpense?.id) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var payerUpiIdText by remember(defaultUpiId) { mutableStateOf(defaultUpiId) }

    LaunchedEffect(scannedDraft) {
        if (!isEditMode && scannedDraft != null) {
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
                    text = when {
                        isEditMode -> "Edit Expense"
                        fromAiScan -> "Review Scanned Receipt"
                        else -> "Log Expense"
                    },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                SecurityPill(label = "AES-256", icon = Icons.Filled.Lock)
            }

            // On-Device ML Kit OCR Receipt Scan Actions (hidden when editing an existing entry)
            if (!isEditMode) {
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
                            imageVector = Icons.Filled.DocumentScanner,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (isScanningReceipt) "Scanning receipt on-device..." else "On-Device Receipt OCR",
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
                                text = "Extracting merchant, date, total, and items privately on-device...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        Text(
                            text = "Runs 100% offline with ML Kit. Receipt copies stay encrypted on this device and are never uploaded.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
            }

            if (!isEditMode && scannedDraft != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (scannedDraft.warnings.isEmpty()) {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                    } else {
                        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
                    },
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("ocr_review_banner")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Review & Confirm Before Saving",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Text(
                            text = "Extracted date: ${LedgerFormatting.formatShortDate(occurredAtMs)}" +
                                if (!scannedDraft.encryptedReceiptId.isNullOrBlank()) {
                                    " · Local receipt copy encrypted (AES-256-GCM)"
                                } else {
                                    ""
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        scannedDraft.warnings.forEach { warning ->
                            Text(
                                text = "• $warning",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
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
                listOf("UPI", "Card", "Cash", "Google Pay", "Bank Transfer").forEach { method ->
                    FilterChip(
                        selected = paymentMethod.equals(method, ignoreCase = true),
                        onClick = { paymentMethod = method },
                        label = { Text(method, maxLines = 1, softWrap = false) }
                    )
                }
            }

            // Expense Date Selector (Today / Yesterday / Calendar Picker)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Date: ${LedgerFormatting.formatShortDate(occurredAtMs)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(
                    onClick = { showDatePicker = true },
                    modifier = Modifier.testTag("expense_pick_date_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.CalendarToday,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Change Date", maxLines = 1, softWrap = false)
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
            val eligibleFriends = remember(registeredFriends) {
                registeredFriends.filter { it.isRegistered && !it.linkedUid.isNullOrBlank() }
            }
            val selectedFriends = remember(eligibleFriends, selectedFriendUids) {
                eligibleFriends.filter { it.linkedUid in selectedFriendUids }
            }

            fun seedEqualIntoCustomFields(totalCents: Long, friends: List<FriendRecord>) {
                if (totalCents <= 0L || friends.isEmpty()) return
                val totalPeople = friends.size + 1
                val baseShare = totalCents / totalPeople
                val payerShare = baseShare + (totalCents % totalPeople)
                payerCustomText = LedgerFormatting.formatMinorUnitsForInput(
                    minorUnits = payerShare,
                    currencyCode = currencyCode,
                    stripZeroDecimals = true
                )
                val friendFormatted = LedgerFormatting.formatMinorUnitsForInput(
                    minorUnits = baseShare,
                    currencyCode = currencyCode,
                    stripZeroDecimals = true
                )
                friendCustomTexts = friends.associate { friend ->
                    (friend.linkedUid ?: "") to friendFormatted
                }
            }

            // Parse custom split amounts for live balance validation
            val parsedPayerCustomCents = if (payerCustomText.isBlank()) {
                0L
            } else {
                LedgerFormatting.parseAmountToMinorUnits(
                    rawInput = payerCustomText,
                    currencyCode = currencyCode,
                    allowZero = true
                )
            }
            val parsedFriendCustomCents: Map<String, Long?> = selectedFriends.associate { friend ->
                val fUid = friend.linkedUid.orEmpty()
                val raw = friendCustomTexts[fUid].orEmpty()
                val cents = if (raw.isBlank()) null else LedgerFormatting.parseAmountToMinorUnits(
                    rawInput = raw,
                    currencyCode = currencyCode,
                    allowZero = false
                )
                fUid to cents
            }
            val allFriendCustomValid = selectedFriends.isNotEmpty() &&
                parsedFriendCustomCents.values.all { it != null && it > 0L }
            val resolvedFriendCustomMap: Map<String, Long> = parsedFriendCustomCents.mapValues { (_, v) -> v ?: 0L }
            val customBalance = SplitMath.computeCustomSplitBalance(
                totalAmountCents = parsedMinorUnits ?: 0L,
                payerShareCents = parsedPayerCustomCents ?: 0L,
                friendSharesCents = resolvedFriendCustomMap.values
            )
            val normalizedUpiInput = UpiPaymentHelper.normalizeUpiId(payerUpiIdText)
            val isUpiValidOrBlank = normalizedUpiInput.isEmpty() || UpiPaymentHelper.isValidUpiId(normalizedUpiInput)

            // Optional Group Split & Automatic Due Reminders section (new expenses only)
            if (!isEditMode) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Split with Friends (Auto Reminders)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    if (eligibleFriends.isEmpty()) {
                        Text(
                            text = "Connect registered friends by Name or Email in the Friends tab to split bills and send automatic payment reminders.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        Text(
                            text = "Select friends who shared this expense. Choose equal or custom amounts — they'll get reminders until Paid.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            eligibleFriends.forEach { friend ->
                                val friendUid = friend.linkedUid ?: return@forEach
                                val selected = friendUid in selectedFriendUids
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        val nextSet = if (selected) {
                                            selectedFriendUids - friendUid
                                        } else {
                                            selectedFriendUids + friendUid
                                        }
                                        selectedFriendUids = nextSet
                                        if (splitType == SplitType.CUSTOM) {
                                            val nextFriends = eligibleFriends.filter { it.linkedUid in nextSet }
                                            if (parsedMinorUnits != null && parsedMinorUnits > 0L && nextFriends.isNotEmpty()) {
                                                seedEqualIntoCustomFields(parsedMinorUnits, nextFriends)
                                            }
                                        }
                                    },
                                    label = { Text(friend.displayName, maxLines = 1, softWrap = false) },
                                    leadingIcon = if (selected) {
                                        {
                                            Icon(
                                                imageVector = Icons.Filled.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp)
                                            )
                                        }
                                    } else null,
                                    modifier = Modifier.testTag("split_friend_chip_$friendUid")
                                )
                            }
                        }

                        if (selectedFriends.isNotEmpty()) {
                            // Equal vs Custom Split Mode Selector
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    selected = splitType == SplitType.EQUAL,
                                    onClick = { splitType = SplitType.EQUAL },
                                    label = { Text("Equal Split", maxLines = 1, softWrap = false) },
                                    modifier = Modifier.testTag("split_mode_equal_chip")
                                )
                                FilterChip(
                                    selected = splitType == SplitType.CUSTOM,
                                    onClick = {
                                        splitType = SplitType.CUSTOM
                                        if (parsedMinorUnits != null && parsedMinorUnits > 0L &&
                                            (payerCustomText.isBlank() && friendCustomTexts.isEmpty())
                                        ) {
                                            seedEqualIntoCustomFields(parsedMinorUnits, selectedFriends)
                                        }
                                    },
                                    label = { Text("Custom Amounts", maxLines = 1, softWrap = false) },
                                    modifier = Modifier.testTag("split_mode_custom_chip")
                                )
                            }

                            if (splitType == SplitType.EQUAL && parsedMinorUnits != null && parsedMinorUnits > 0L) {
                                val totalPeople = selectedFriends.size + 1
                                val perFriend = SplitMath.previewPerFriendShareCents(
                                    totalAmountCents = parsedMinorUnits,
                                    selectedFriendCount = selectedFriends.size
                                )
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("split_preview_banner")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "Equal split: $totalPeople people (You + ${selectedFriends.size} friend${if (selectedFriends.size > 1) "s" else ""})",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "Each friend owes ${LedgerFormatting.formatCents(perFriend, currencyCode)} • Auto reminders stop once marked Paid.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            } else if (splitType == SplitType.CUSTOM) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("custom_split_editor")
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "Assign exact share ($currencyCode)",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        if (parsedMinorUnits != null && parsedMinorUnits > 0L) {
                                            TextButton(
                                                onClick = { seedEqualIntoCustomFields(parsedMinorUnits, selectedFriends) },
                                                modifier = Modifier.testTag("custom_split_autofill_equal")
                                            ) {
                                                Text("Auto-fill Equal", maxLines = 1, softWrap = false)
                                            }
                                        }
                                    }

                                    // Payer's own share (may be 0 if payer paid purely for friends)
                                    OutlinedTextField(
                                        value = payerCustomText,
                                        onValueChange = { input ->
                                            payerCustomText = if (fractionDigits == 0) {
                                                input.filter { it.isDigit() }
                                            } else {
                                                input.filter { it.isDigit() || it == '.' }
                                            }
                                        },
                                        label = { Text("Your Share (Paid by You, 0 allowed)") },
                                        placeholder = { Text(if (fractionDigits == 0) "0" else "0.00") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(
                                            keyboardType = if (fractionDigits == 0) KeyboardType.Number else KeyboardType.Decimal
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("custom_split_input_payer")
                                    )

                                    // Each selected friend's custom share
                                    selectedFriends.forEach { friend ->
                                        val fUid = friend.linkedUid ?: return@forEach
                                        val currentVal = friendCustomTexts[fUid].orEmpty()
                                        OutlinedTextField(
                                            value = currentVal,
                                            onValueChange = { input ->
                                                val sanitized = if (fractionDigits == 0) {
                                                    input.filter { it.isDigit() }
                                                } else {
                                                    input.filter { it.isDigit() || it == '.' }
                                                }
                                                friendCustomTexts = friendCustomTexts + (fUid to sanitized)
                                            },
                                            label = { Text("${friend.displayName}'s Share ($currencyCode)") },
                                            placeholder = { Text(if (fractionDigits == 0) "0" else "0.00") },
                                            singleLine = true,
                                            keyboardOptions = KeyboardOptions(
                                                keyboardType = if (fractionDigits == 0) KeyboardType.Number else KeyboardType.Decimal
                                            ),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("custom_split_input_$fUid")
                                        )
                                    }

                                    // Live balance validation banner
                                    if (parsedMinorUnits != null && parsedMinorUnits > 0L) {
                                        val isBalancedAndValid = customBalance.isExactMatch &&
                                            parsedPayerCustomCents != null &&
                                            allFriendCustomValid
                                        val bannerColor = when {
                                            isBalancedAndValid -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                                            customBalance.remainingCents < 0L -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
                                            else -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
                                        }
                                        val bannerText = when {
                                            isBalancedAndValid ->
                                                "Exact match ✓ Total ${LedgerFormatting.formatCents(parsedMinorUnits, currencyCode)}"
                                            customBalance.isExactMatch && !allFriendCustomValid ->
                                                "Each selected friend must have an amount greater than 0."
                                            customBalance.remainingCents > 0L ->
                                                "${LedgerFormatting.formatCents(customBalance.remainingCents, currencyCode)} left to assign (Assigned ${LedgerFormatting.formatCents(customBalance.assignedCents, currencyCode)} of ${LedgerFormatting.formatCents(parsedMinorUnits, currencyCode)})"
                                            else ->
                                                "Over by ${LedgerFormatting.formatCents(-customBalance.remainingCents, currencyCode)} — reduce shares to match total"
                                        }
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = bannerColor,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("custom_split_balance_banner")
                                        ) {
                                            Text(
                                                text = bannerText,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(10.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            // Optional UPI ID for 1-tap Pay via UPI shortcut
                            OutlinedTextField(
                                value = payerUpiIdText,
                                onValueChange = { payerUpiIdText = it.take(80) },
                                label = { Text("Your UPI ID (Optional — for 1-tap UPI Pay)") },
                                placeholder = { Text("e.g. yourname@okicici or 9876543210@ybl") },
                                singleLine = true,
                                isError = !isUpiValidOrBlank,
                                supportingText = {
                                    Text(
                                        text = if (!isUpiValidOrBlank) {
                                            "Enter a valid UPI ID (e.g. name@okhdfcbank) or leave empty."
                                        } else {
                                            "Saved for future splits so friends can tap 'Pay via UPI' with exact amount pre-filled."
                                        }
                                    )
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("split_payer_upi_input")
                            )
                        }
                    }
                }
            }
            }

            val busy = isScanningReceipt || isSubmitting || hasSubmitted
            val splitValid = if (isEditMode || selectedFriends.isEmpty()) {
                true
            } else if (splitType == SplitType.EQUAL) {
                isUpiValidOrBlank
            } else {
                isUpiValidOrBlank &&
                    parsedPayerCustomCents != null &&
                    allFriendCustomValid &&
                    customBalance.isExactMatch
            }
            val canSave = merchant.isNotBlank() && parsedMinorUnits != null && splitValid && !busy

            VaultPrimaryButton(
                text = when {
                    isSubmitting || hasSubmitted -> "Encrypting & Saving..."
                    isEditMode -> "Update & Re-Encrypt Expense"
                    selectedFriends.isNotEmpty() && splitType == SplitType.CUSTOM ->
                        "Save & Custom Split (${selectedFriends.size} Friend${if (selectedFriends.size > 1) "s" else ""})"
                    selectedFriends.isNotEmpty() ->
                        "Save & Split (${selectedFriends.size} Friend${if (selectedFriends.size > 1) "s" else ""})"
                    else -> "Encrypt & Save Expense"
                },
                icon = Icons.Filled.Lock,
                onClick = {
                    val minorUnits = parsedMinorUnits ?: return@VaultPrimaryButton
                    if (hasSubmitted || isSubmitting) return@VaultPrimaryButton
                    hasSubmitted = true
                    if (editingExpense != null) {
                        onUpdateExpense(
                            editingExpense,
                            selectedCategoryId,
                            merchant,
                            minorUnits,
                            note,
                            paymentMethod,
                            occurredAtMs
                        )
                    } else {
                        onSaveExpense(
                            selectedCategoryId,
                            merchant,
                            minorUnits,
                            note,
                            paymentMethod,
                            occurredAtMs,
                            fromAiScan,
                            lineItems,
                            selectedFriends,
                            if (selectedFriends.isEmpty()) SplitType.EQUAL else splitType,
                            if (selectedFriends.isNotEmpty() && splitType == SplitType.CUSTOM) (parsedPayerCustomCents ?: 0L) else null,
                            if (selectedFriends.isNotEmpty() && splitType == SplitType.CUSTOM) resolvedFriendCustomMap else emptyMap(),
                            if (selectedFriends.isNotEmpty()) normalizedUpiInput else ""
                        )
                    }
                },
                enabled = canSave,
                minHeight = VaultSpacing.PrimaryCtaMinHeight,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("save_expense_button")
            )
        }
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState(initialSelectedDateMillis = occurredAtMs)
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { picked ->
                            occurredAtMs = picked
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("Set Date", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel", maxLines = 1, softWrap = false)
                }
            }
        ) {
            DatePicker(state = datePickerState)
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
