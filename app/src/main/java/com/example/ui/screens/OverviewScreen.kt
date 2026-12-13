package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.ExpenseItem
import com.example.data.ExpenseSearchFilter
import com.example.data.FinancialAnalyticsEngine
import com.example.data.LedgerFormatting
import com.example.data.RecurringBill
import com.example.data.SpendingCategory
import com.example.ui.VaultUiState
import com.example.ui.components.BudgetAlertBanner
import com.example.ui.components.FittedAmountText
import com.example.ui.components.OverviewSplitDuesCallout
import com.example.ui.components.RecurringBillsSection
import com.example.ui.components.ResponsiveButtonPair
import com.example.ui.components.SecurityPill
import com.example.ui.components.SyncStatusHeroPill
import com.example.ui.components.VaultCard
import com.example.ui.components.VaultKeyLockedBanner
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultScreenLoadingSkeleton
import com.example.ui.components.VaultSectionHeader
import com.example.ui.components.VaultSpacing
import com.example.ui.components.categoryIconFor
import com.example.ui.components.parseHexColor

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OverviewScreen(
    state: VaultUiState,
    onAddExpenseClick: () -> Unit,
    onScanReceiptClick: () -> Unit,
    onEditBudgetClick: () -> Unit,
    onSelectCategoryFilter: (String?) -> Unit,
    onSearchQueryChange: (String) -> Unit = {},
    onEditExpense: (ExpenseItem) -> Unit = {},
    onDeleteExpense: (ExpenseItem) -> Unit,
    onAddRecurringBill: () -> Unit = {},
    onEditRecurringBill: (RecurringBill) -> Unit = {},
    onLogRecurringBillNow: (RecurringBill) -> Unit = {},
    onToggleRecurringBillActive: (RecurringBill, Boolean) -> Unit = { _, _ -> },
    onDeleteRecurringBill: (RecurringBill) -> Unit = {},
    onOpenFriendsTab: () -> Unit,
    onOpenSplitsTab: () -> Unit = onOpenFriendsTab,
    onOpenVaultTab: () -> Unit = {},
    onRetrySync: () -> Unit = {},
    onLoadMoreExpenses: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (state.isLoading && state.profile == null && state.expenses.isEmpty()) {
        VaultScreenLoadingSkeleton(cardCount = 4, modifier = modifier.fillMaxSize())
        return
    }

    val currency = state.profile?.currencyCode ?: "USD"
    val currentMonthKey = LedgerFormatting.currentMonthKey()
    val monthlyBudgetCents = state.profile?.monthlyBudgetCents ?: 250_000L
    val currentMonthExpenses = state.expenses.filter { it.monthKey == currentMonthKey }
    val totalSpentCents = currentMonthExpenses.filter { !it.decryptionError }.sumOf { it.amountCents }
    val remainingCents = monthlyBudgetCents - totalSpentCents
    val progress = if (monthlyBudgetCents > 0L) {
        (totalSpentCents.toFloat() / monthlyBudgetCents.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val pctUsed = FinancialAnalyticsEngine.percentUsed(totalSpentCents, monthlyBudgetCents)
    val lockedExpenseCount = state.expenses.count { it.decryptionError }

    val categoryMap = state.categories.associateBy { it.id }
    val filteredExpenses = state.expenses.filter { exp ->
        val matchesCategory = state.selectedCategoryFilterId == null ||
            exp.categoryId == state.selectedCategoryFilterId
        val matchesSearch = ExpenseSearchFilter.matches(
            expense = exp,
            categoryName = categoryMap[exp.categoryId]?.name.orEmpty(),
            currencyCode = currency,
            rawQuery = state.transactionSearchQuery
        )
        matchesCategory && matchesSearch
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = VaultSpacing.ScreenHorizontal,
            vertical = VaultSpacing.ScreenVertical
        ),
        verticalArrangement = Arrangement.spacedBy(VaultSpacing.SectionGap)
    ) {
        // Vault Balance & Budget Hero Card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_vault_hero_1797013114847),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize()
                )
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    Color(0xE00B1220),
                                    Color(0xCC111A2E),
                                    Color(0xB80A3A2B)
                                )
                            )
                        )
                )

                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPaddingHero),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FlowRow(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SecurityPill(
                                label = if (state.e2eeKeyLocked) "Key Locked" else "E2EE Active",
                                icon = Icons.Filled.Lock,
                                tint = if (state.e2eeKeyLocked) Color(0xFFFB7185) else Color(0xFF34D399)
                            )
                            SyncStatusHeroPill(
                                syncStatus = state.syncStatus,
                                onRetryClick = onRetrySync
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        IconButton(
                            onClick = onEditBudgetClick,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("edit_budget_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "Edit Monthly Budget",
                                tint = Color.White
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "${LedgerFormatting.formatMonthLabel(currentMonthKey)} Spending",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFFCBD5E1),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        FittedAmountText(
                            text = LedgerFormatting.formatCents(totalSpentCents, currency),
                            color = Color.White,
                            baseFontSize = 32.sp,
                            minFontSize = 22.sp
                        )
                        Text(
                            text = if (remainingCents >= 0) {
                                "${LedgerFormatting.formatCents(remainingCents, currency)} remaining of ${LedgerFormatting.formatCents(monthlyBudgetCents, currency)}"
                            } else {
                                "Over budget by ${LedgerFormatting.formatCents(-remainingCents, currency)}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (remainingCents >= 0) Color(0xFFA7F3D0) else Color(0xFFFDA4AF),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val barColor = when {
                            pctUsed >= 100 -> Color(0xFFFB7185)
                            pctUsed >= (state.profile?.budgetAlertThresholdPct ?: 80) -> Color(0xFFFBBF24)
                            else -> Color(0xFF34D399)
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            color = barColor,
                            trackColor = Color.White.copy(alpha = 0.16f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(CircleShape)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "$pctUsed% of cap used",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFCBD5E1),
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                text = "Alert at ${state.profile?.budgetAlertThresholdPct ?: 80}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFCBD5E1),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }

                    ResponsiveButtonPair(
                        first = { btnModifier ->
                            VaultPrimaryButton(
                                text = "Scan Receipt",
                                icon = Icons.Filled.DocumentScanner,
                                onClick = onScanReceiptClick,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF10B981),
                                    contentColor = Color(0xFF042F22)
                                ),
                                modifier = btnModifier.testTag("hero_scan_receipt_button")
                            )
                        },
                        second = { btnModifier ->
                            VaultOutlinedButton(
                                text = "Log Expense",
                                icon = Icons.Filled.Add,
                                onClick = onAddExpenseClick,
                                borderColor = Color.White.copy(alpha = 0.38f),
                                contentColor = Color.White,
                                modifier = btnModifier.testTag("hero_add_expense_button")
                            )
                        }
                    )
                }
            }
        }

        // Recoverable E2EE Key-Locked Banner
        if (state.e2eeKeyLocked || lockedExpenseCount > 0) {
            item {
                val reason = state.e2eeKeyLockedReason
                    ?: "$lockedExpenseCount encrypted record${if (lockedExpenseCount > 1) "s" else ""} need your E2EE vault passphrase or 64-character recovery key to decrypt."
                VaultKeyLockedBanner(
                    reason = reason,
                    actionLabel = "Restore Vault Key",
                    onActionClick = onOpenVaultTab
                )
            }
        }

        // Real-Time Budget Alerts
        if (state.budgetAlerts.isNotEmpty()) {
            items(state.budgetAlerts.take(3), key = { it.id }) { alert ->
                BudgetAlertBanner(alert = alert)
            }
        }

        // Live Group Split Expense Dues & Reminders Callout
        if (state.splitsIOwe.isNotEmpty() || state.splitsOwedToMe.isNotEmpty()) {
            item(key = "overview_split_dues") {
                OverviewSplitDuesCallout(
                    state = state,
                    onOpenSplits = onOpenSplitsTab
                )
            }
        }

        // Due Friend Settlement Reminders Callout
        if (state.dueSettlementReminders.isNotEmpty()) {
            item {
                VaultCard(
                    accentBorder = MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f),
                    modifier = Modifier.clickable(onClick = onOpenFriendsTab)
                ) {
                    Row(
                        modifier = Modifier.padding(VaultSpacing.CardPadding),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.secondaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.NotificationsActive,
                                contentDescription = "Settlement Reminder",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "${state.dueSettlementReminders.size} Settlement Reminder${if (state.dueSettlementReminders.size > 1) "s" else ""} Due",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Tap to reconcile shared friend lending balances.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Encrypted Recurring Bills (Rent, Subscriptions, Daily Commute)
        item(key = "recurring_bills_section") {
            RecurringBillsSection(
                bills = state.recurringBills,
                categories = state.categories,
                currencyCode = currency,
                isMutating = state.isMutatingRecurringBill || state.isSubmittingExpense,
                onAddBill = onAddRecurringBill,
                onEditBill = onEditRecurringBill,
                onLogNow = onLogRecurringBillNow,
                onToggleActive = onToggleRecurringBillActive,
                onDeleteBill = onDeleteRecurringBill
            )
        }

        // Transaction Search Bar (search by merchant, note, category, method, date, or amount)
        item(key = "transaction_search_bar") {
            OutlinedTextField(
                value = state.transactionSearchQuery,
                onValueChange = onSearchQueryChange,
                placeholder = { Text("Search merchant, note, date, or amount...") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "Search transactions"
                    )
                },
                trailingIcon = if (state.transactionSearchQuery.isNotEmpty()) {
                    {
                        IconButton(
                            onClick = { onSearchQueryChange("") },
                            modifier = Modifier.testTag("clear_transaction_search_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Clear search"
                            )
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("transaction_search_input")
            )
        }

        // Category Filter Row
        if (state.categories.isNotEmpty()) {
            item {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    item {
                        FilterChip(
                            selected = state.selectedCategoryFilterId == null,
                            onClick = { onSelectCategoryFilter(null) },
                            label = { Text("All (${state.expenses.size})", maxLines = 1, softWrap = false) },
                            modifier = Modifier.testTag("filter_chip_all")
                        )
                    }
                    items(state.categories, key = { it.id }) { category ->
                        FilterChip(
                            selected = state.selectedCategoryFilterId == category.id,
                            onClick = {
                                onSelectCategoryFilter(
                                    if (state.selectedCategoryFilterId == category.id) null else category.id
                                )
                            },
                            label = { Text(category.name, maxLines = 1, softWrap = false) },
                            leadingIcon = {
                                Icon(
                                    imageVector = categoryIconFor(category.iconKey),
                                    contentDescription = null,
                                    tint = parseHexColor(category.colorHex),
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            modifier = Modifier.testTag("filter_chip_${category.id}")
                        )
                    }
                }
            }
        }

        // Section Header
        item {
            VaultSectionHeader(
                title = "Encrypted Transactions",
                trailing = {
                    Text(
                        text = "${filteredExpenses.size} records",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            )
        }

        if (filteredExpenses.isEmpty()) {
            item {
                VaultCard {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ReceiptLong,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = if (state.transactionSearchQuery.isNotBlank()) {
                                "No Matching Transactions"
                            } else {
                                "No Expenses Recorded Yet"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = if (state.transactionSearchQuery.isNotBlank()) {
                                "No expenses matched \"${state.transactionSearchQuery.trim()}\". Try another merchant, note, category, or date."
                            } else {
                                "Scan a receipt on-device with ML Kit OCR or log an expense manually. Every entry is AES-256 encrypted before syncing to Firebase."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        } else {
            items(filteredExpenses, key = { it.id }) { expense ->
                val cat = categoryMap[expense.categoryId]
                ExpenseRowCard(
                    expense = expense,
                    category = cat,
                    currencyCode = currency,
                    onEdit = { onEditExpense(expense) },
                    onDelete = { onDeleteExpense(expense) }
                )
            }

            if (state.hasMoreExpenses) {
                item {
                    VaultOutlinedButton(
                        text = if (state.isLoadingMoreExpenses) "Loading Older Records..." else "Load Older Transactions",
                        onClick = onLoadMoreExpenses,
                        enabled = !state.isLoadingMoreExpenses,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("load_more_expenses_button")
                    )
                }
            }
        }

        item { Spacer(modifier = Modifier.height(VaultSpacing.BottomClearance)) }
    }
}

@Composable
private fun ExpenseRowCard(
    expense: ExpenseItem,
    category: SpendingCategory?,
    currencyCode: String,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val accent = parseHexColor(category?.colorHex ?: "#10B981")

    VaultCard(
        modifier = Modifier
            .then(
                if (!expense.decryptionError) Modifier.clickable(onClick = onEdit) else Modifier
            )
            .testTag("expense_card_${expense.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = categoryIconFor(category?.iconKey ?: "category"),
                    contentDescription = category?.name ?: "Expense",
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Text(
                        text = expense.merchant,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (expense.receiptScanned) {
                        Icon(
                            imageVector = Icons.Filled.DocumentScanner,
                            contentDescription = "Receipt Scanned On-Device",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Text(
                    text = "${category?.name ?: "Uncategorized"} · ${LedgerFormatting.formatShortDate(expense.occurredAtMs)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (expense.note.isNotBlank()) {
                    Text(
                        text = expense.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.82f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(horizontalAlignment = Alignment.End) {
                    FittedAmountText(
                        text = if (expense.decryptionError) "Locked" else LedgerFormatting.formatCents(expense.amountCents, currencyCode),
                        color = if (expense.decryptionError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                        baseFontSize = 15.sp,
                        minFontSize = 12.sp,
                        textAlign = TextAlign.End
                    )
                    Text(
                        text = expense.paymentMethod,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                if (!expense.decryptionError) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("edit_expense_${expense.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Edit expense",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("delete_expense_${expense.id}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteOutline,
                        contentDescription = "Delete expense",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
