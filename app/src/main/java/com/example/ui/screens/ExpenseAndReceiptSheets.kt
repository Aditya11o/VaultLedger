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
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.text.style.TextAlign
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
import com.example.ui.animation.ReceiptScanMotionState
import com.example.ui.animation.ReceiptScanningAnimation
import com.example.ui.components.CategoryColorHexOptions
import com.example.ui.components.CategoryIconOptions
import com.example.ui.components.ResponsiveButtonPair
import com.example.ui.components.SecurityPill
import com.example.ui.components.VaultFilterChip
import com.example.ui.components.VaultInputShape
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultSpacing
import com.example.ui.components.VaultStatusBadge
import com.example.ui.components.VaultTonalButton
import com.example.ui.components.categoryIconFor
import com.example.ui.components.parseHexColor
import com.example.ui.components.vaultTextFieldColors
import com.example.ui.theme.VaultTheme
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
    val vaultColors = VaultTheme.colors
    val metrics = VaultTheme.metrics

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
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = vaultColors.borderStrong)
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = if (metrics.isSmallWidth) 16.dp else 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Sheet Title & Security Pill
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
                SecurityPill(label = "Private", icon = Icons.Filled.Lock)
            }

            // On-Device ML Kit OCR Receipt Scan Actions (hidden when editing an existing entry)
            if (!isEditMode) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = vaultColors.surfaceElevated,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(34.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.DocumentScanner,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (isScanningReceipt) "Scanning receipt..." else "Smart Receipt Scan",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Scanned privately on your device",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (isScanningReceipt) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.padding(vertical = 2.dp)
                            ) {
                                ReceiptScanningAnimation(
                                    state = ReceiptScanMotionState.SCANNING,
                                    size = 40.dp
                                )
                                Text(
                                    text = "Reading merchant, date, total, and items...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        } else {
                            ResponsiveButtonPair(
                                first = { btnModifier ->
                                    VaultTonalButton(
                                        text = "Camera",
                                        icon = Icons.Filled.CameraAlt,
                                        minHeight = 44.dp,
                                        onClick = onCaptureReceiptCamera,
                                        modifier = btnModifier.testTag("sheet_camera_scan_button")
                                    )
                                },
                                second = { btnModifier ->
                                    VaultOutlinedButton(
                                        text = "Photos",
                                        icon = Icons.Filled.PhotoLibrary,
                                        minHeight = 44.dp,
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
                val hasWarnings = scannedDraft.warnings.isNotEmpty()
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (hasWarnings) vaultColors.warningContainer else vaultColors.infoContainer,
                    border = BorderStroke(
                        1.dp,
                        (if (hasWarnings) vaultColors.warning else vaultColors.info).copy(alpha = 0.35f)
                    ),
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
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ReceiptScanningAnimation(
                                state = if (hasWarnings) {
                                    ReceiptScanMotionState.WARNING_OR_ERROR
                                } else {
                                    ReceiptScanMotionState.SUCCESS
                                },
                                size = 24.dp
                            )
                            Text(
                                text = "Review & Confirm Before Saving",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (hasWarnings) vaultColors.onWarningContainer else vaultColors.onInfoContainer
                            )
                        }
                        Text(
                            text = "Extracted date: ${LedgerFormatting.formatShortDate(occurredAtMs)}" +
                                if (!scannedDraft.encryptedReceiptId.isNullOrBlank()) {
                                    " · Receipt copy saved privately"
                                } else {
                                    ""
                                },
                            style = MaterialTheme.typography.bodySmall,
                            color = (if (hasWarnings) vaultColors.onWarningContainer else vaultColors.onInfoContainer).copy(alpha = 0.85f)
                        )
                        scannedDraft.warnings.forEach { warning ->
                            Text(
                                text = "• $warning",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (hasWarnings) vaultColors.onWarningContainer else vaultColors.onInfoContainer
                            )
                        }
                    }
                }
            }

            // Primary Fields
            OutlinedTextField(
                value = merchant,
                onValueChange = { merchant = it },
                label = { Text("Merchant / Payee") },
                placeholder = { Text("e.g. Trader Joe's, Blue Bottle") },
                singleLine = true,
                shape = VaultInputShape,
                colors = vaultTextFieldColors(),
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
                shape = VaultInputShape,
                colors = vaultTextFieldColors(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (fractionDigits == 0) KeyboardType.Number else KeyboardType.Decimal
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("expense_amount_input")
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "SPENDING CATEGORY",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    categories.forEach { cat ->
                        VaultFilterChip(
                            selected = selectedCategoryId == cat.id,
                            onClick = { selectedCategoryId = cat.id },
                            label = cat.name,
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
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "PAYMENT METHOD",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("UPI", "Card", "Cash", "Google Pay", "Bank Transfer").forEach { method ->
                        VaultFilterChip(
                            selected = paymentMethod.equals(method, ignoreCase = true),
                            onClick = { paymentMethod = method },
                            label = method
                        )
                    }
                }
            }

            // Styled Expense Date Selector Row
            Surface(
                shape = VaultInputShape,
                color = vaultColors.surfaceElevated,
                border = BorderStroke(1.dp, vaultColors.borderSubtle),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CalendarToday,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Column {
                            Text(
                                text = "TRANSACTION DATE",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = LedgerFormatting.formatShortDate(occurredAtMs),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    TextButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.testTag("expense_pick_date_button")
                    ) {
                        Text("Change Date", maxLines = 1, softWrap = false, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text("Notes (Optional)") },
                placeholder = { Text("Add a memo or tags") },
                maxLines = 2,
                shape = VaultInputShape,
                colors = vaultTextFieldColors(),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("expense_note_input")
            )

            if (lineItems.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = vaultColors.surfaceElevated,
                    border = BorderStroke(1.dp, vaultColors.borderSubtle),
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
                    shape = RoundedCornerShape(18.dp),
                    color = vaultColors.surfaceElevated,
                    border = BorderStroke(1.dp, vaultColors.borderSubtle),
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
                                imageVector = Icons.Filled.Group,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Split with Friends (Auto Reminders)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        if (eligibleFriends.isEmpty()) {
                            Text(
                                text = "Connect registered friends by Name or Email in the Friends tab to split bills and send automatic payment reminders.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = "Select friends who shared this expense. Choose equal or custom amounts — reminders stop automatically once Paid.",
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
                                    VaultFilterChip(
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
                                        label = friend.displayName,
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
                                    VaultFilterChip(
                                        selected = splitType == SplitType.EQUAL,
                                        onClick = { splitType = SplitType.EQUAL },
                                        label = "Equal Split",
                                        modifier = Modifier.testTag("split_mode_equal_chip")
                                    )
                                    VaultFilterChip(
                                        selected = splitType == SplitType.CUSTOM,
                                        onClick = {
                                            splitType = SplitType.CUSTOM
                                            if (parsedMinorUnits != null && parsedMinorUnits > 0L &&
                                                (payerCustomText.isBlank() && friendCustomTexts.isEmpty())
                                            ) {
                                                seedEqualIntoCustomFields(parsedMinorUnits, selectedFriends)
                                            }
                                        },
                                        label = "Custom Amounts",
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
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .testTag("split_preview_banner")
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Text(
                                                text = "Equal split: $totalPeople people (You + ${selectedFriends.size} friend${if (selectedFriends.size > 1) "s" else ""})",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer
                                            )
                                            Text(
                                                text = "Each friend owes ${LedgerFormatting.formatCents(perFriend, currencyCode)} • Auto reminders stop once marked Paid.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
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
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(end = 8.dp)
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
                                            shape = VaultInputShape,
                                            colors = vaultTextFieldColors(),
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
                                                shape = VaultInputShape,
                                                colors = vaultTextFieldColors(),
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
                                                isBalancedAndValid -> vaultColors.positiveContainer
                                                customBalance.remainingCents < 0L -> MaterialTheme.colorScheme.errorContainer
                                                else -> vaultColors.warningContainer
                                            }
                                            val bannerContentColor = when {
                                                isBalancedAndValid -> vaultColors.onPositiveContainer
                                                customBalance.remainingCents < 0L -> MaterialTheme.colorScheme.onErrorContainer
                                                else -> vaultColors.onWarningContainer
                                            }
                                            val bannerBorderColor = when {
                                                isBalancedAndValid -> vaultColors.positive
                                                customBalance.remainingCents < 0L -> MaterialTheme.colorScheme.error
                                                else -> vaultColors.warning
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
                                                shape = RoundedCornerShape(12.dp),
                                                color = bannerColor,
                                                border = BorderStroke(1.dp, bannerBorderColor.copy(alpha = 0.35f)),
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .testTag("custom_split_balance_banner")
                                            ) {
                                                Text(
                                                    text = bannerText,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = bannerContentColor,
                                                    modifier = Modifier.padding(12.dp)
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
                                    shape = VaultInputShape,
                                    colors = vaultTextFieldColors(),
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
                    isSubmitting || hasSubmitted -> "Saving..."
                    isEditMode -> "Update Expense"
                    selectedFriends.isNotEmpty() && splitType == SplitType.CUSTOM ->
                        "Save & Custom Split (${selectedFriends.size} Friend${if (selectedFriends.size > 1) "s" else ""})"
                    selectedFriends.isNotEmpty() ->
                        "Save & Split (${selectedFriends.size} Friend${if (selectedFriends.size > 1) "s" else ""})"
                    else -> "Save Expense"
                },
                icon = Icons.Filled.Check,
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
            shape = MaterialTheme.shapes.extraLarge,
            colors = DatePickerDefaults.colors(
                containerColor = MaterialTheme.colorScheme.surface
            ),
            confirmButton = {
                TextButton(
                    onClick = {
                        datePickerState.selectedDateMillis?.let { picked ->
                            occurredAtMs = picked
                        }
                        showDatePicker = false
                    }
                ) {
                    Text("Set Date", maxLines = 1, softWrap = false, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text("Cancel", maxLines = 1, softWrap = false)
                }
            }
        ) {
            DatePicker(
                state = datePickerState,
                colors = DatePickerDefaults.colors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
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
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        icon = {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.AccountBalanceWallet,
                        contentDescription = "Monthly Budget & Alerts",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        title = {
            Text(
                text = "Monthly Budget & Alerts",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .imePadding()
                    .verticalScroll(rememberScrollState()),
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
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (fractionDigits == 0) KeyboardType.Number else KeyboardType.Decimal
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("monthly_budget_input")
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = VaultTheme.colors.surfaceElevated,
                    border = BorderStroke(1.dp, VaultTheme.colors.borderSubtle),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Warning Alert Threshold",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp)
                            )
                            VaultStatusBadge(
                                label = "${threshold.roundToInt()}%",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = threshold,
                            onValueChange = { threshold = it },
                            valueRange = 50f..100f,
                            steps = 9,
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = VaultTheme.colors.borderStrong
                            )
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "DISPLAY CURRENCY",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("USD", "EUR", "GBP", "INR", "CAD", "JPY").forEach { code ->
                            VaultFilterChip(
                                selected = currency == code,
                                onClick = { currency = code },
                                label = code
                            )
                        }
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
    val vaultColors = VaultTheme.colors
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
    var colorHex by remember { mutableStateOf(initial?.colorHex ?: "#36C98F") }
    val previewColor = parseHexColor(colorHex)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.extraLarge,
        icon = {
            Surface(
                modifier = Modifier.size(50.dp),
                shape = RoundedCornerShape(15.dp),
                color = previewColor.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, previewColor.copy(alpha = 0.42f))
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = categoryIconFor(iconKey),
                        contentDescription = null,
                        tint = previewColor,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        title = {
            Text(
                text = if (initial == null) "New Category" else "Edit Category",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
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
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    label = { Text("Category Name") },
                    placeholder = { Text("e.g. Subscriptions, Gym, Travel") },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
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
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = if (fractionDigits == 0) KeyboardType.Number else KeyboardType.Decimal
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("category_budget_input")
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "ACCENT COLOR",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                                Surface(
                                    modifier = Modifier.size(38.dp),
                                    shape = CircleShape,
                                    color = if (selected) c.copy(alpha = 0.22f) else Color.Transparent,
                                    border = if (selected) BorderStroke(1.5.dp, c) else null
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(CircleShape)
                                                .background(c),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Filled.Check,
                                                    contentDescription = "Selected color",
                                                    tint = Color.Black,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "ICON",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CategoryIconOptions.forEach { (key, vector) ->
                            val selected = iconKey == key
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) previewColor.copy(alpha = 0.18f)
                                else vaultColors.surfaceElevated,
                                border = BorderStroke(
                                    width = if (selected) 1.5.dp else 1.dp,
                                    color = if (selected) previewColor else vaultColors.borderSubtle
                                ),
                                modifier = Modifier
                                    .size(48.dp)
                                    .clickable { iconKey = key }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = vector,
                                        contentDescription = key,
                                        tint = if (selected) previewColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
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
