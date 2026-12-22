package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ai.NaturalLanguageEntryDraft
import com.example.data.ExpenseItem
import com.example.data.ExpenseSearchFilter
import com.example.data.FinancialAccount
import com.example.data.FinancialAnalyticsEngine
import com.example.data.IncomeEntry
import com.example.data.LedgerFormatting
import com.example.data.RecurringBill
import com.example.data.RecurringScheduleMath
import com.example.data.SavingsGoal
import com.example.data.SpendingCategory
import com.example.ui.VaultUiState
import com.example.ui.animation.SuccessAnimation
import com.example.ui.animation.VaultLottieAsset
import com.example.ui.components.AccountsWalletStrip
import com.example.ui.components.BudgetAlertBanner
import com.example.ui.components.CashflowSummaryCard
import com.example.ui.components.DueRecurringBillsCallout
import com.example.ui.components.FittedAmountText
import com.example.ui.components.NaturalLanguageQuickEntryCard
import com.example.ui.components.OverviewQuickActionsRow
import com.example.ui.components.OverviewSection
import com.example.ui.components.OverviewSectionSwitcher
import com.example.ui.components.OverviewSplitDuesCallout
import com.example.ui.components.PlanToolsUtilitiesCard
import com.example.ui.components.RecentIncomeSection
import com.example.ui.components.RecurringBillsSection
import com.example.ui.components.ResponsiveButtonPair
import com.example.ui.components.SavingsGoalsSection
import com.example.ui.components.SecurityPill
import com.example.ui.components.SyncStatusHeroPill
import com.example.ui.components.VaultCard
import com.example.ui.components.VaultEmptyStateCard
import com.example.ui.components.VaultFilterChip
import com.example.ui.components.VaultInputShape
import com.example.ui.components.VaultKeyLockedBanner
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultScreenLoadingSkeleton
import com.example.ui.components.VaultSectionHeader
import com.example.ui.components.VaultSpacing
import com.example.ui.components.VaultStatusBadge
import com.example.ui.components.categoryIconFor
import com.example.ui.components.parseHexColor
import com.example.ui.components.vaultTextFieldColors
import com.example.ui.theme.VaultTheme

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
    onLogIncomeClick: () -> Unit = {},
    onAddAccountClick: () -> Unit = {},
    onEditAccount: (FinancialAccount) -> Unit = {},
    onEditIncome: (IncomeEntry) -> Unit = {},
    onDeleteIncome: (IncomeEntry) -> Unit = {},
    onAddGoalClick: () -> Unit = {},
    onContributeGoal: (SavingsGoal) -> Unit = {},
    onEditGoal: (SavingsGoal) -> Unit = {},
    onDeleteGoal: (SavingsGoal) -> Unit = {},
    onParseNlEntry: (String) -> Unit = {},
    onConfirmNlDraft: (NaturalLanguageEntryDraft) -> Unit = {},
    onDismissNlDraft: () -> Unit = {},
    onOpenCsvImport: () -> Unit = {},
    onOpenFxConverter: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (state.isLoading && state.profile == null && state.expenses.isEmpty()) {
        VaultScreenLoadingSkeleton(cardCount = 4, modifier = modifier.fillMaxSize())
        return
    }

    val vaultColors = VaultTheme.colors
    val metrics = VaultTheme.metrics
    val currency = state.profile?.currencyCode ?: "USD"
    val currentMonthKey = LedgerFormatting.currentMonthKey()
    val monthlyBudgetCents = state.profile?.monthlyBudgetCents ?: 250_000L
    val thresholdPct = state.profile?.budgetAlertThresholdPct ?: 80
    val currentMonthExpenses = state.expenses.filter { it.monthKey == currentMonthKey }
    val totalSpentCents = currentMonthExpenses.filter { !it.decryptionError }.sumOf { it.amountCents }
    val remainingCents = monthlyBudgetCents - totalSpentCents
    val targetProgress = if (monthlyBudgetCents > 0L) {
        (totalSpentCents.toFloat() / monthlyBudgetCents.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "overview_budget_progress"
    )
    val pctUsed = FinancialAnalyticsEngine.percentUsed(totalSpentCents, monthlyBudgetCents)
    val lockedExpenseCount = state.expenses.count { it.decryptionError }

    val dueBills = remember(state.recurringBills) {
        state.recurringBills.filter { RecurringScheduleMath.isDueNow(it) }
    }
    val dueBillsCount = dueBills.size
    val totalDueBillsCents = remember(dueBills) { dueBills.sumOf { it.amountCents } }

    var activeSection by rememberSaveable { mutableStateOf(OverviewSection.HOME) }
    var aiEntryExpanded by rememberSaveable { mutableStateOf(false) }
    val showInlineAiEntry = aiEntryExpanded ||
        state.isParsingNlEntry ||
        state.nlEntryDraft != null ||
        !state.nlEntryError.isNullOrBlank()

    BackHandler(enabled = activeSection == OverviewSection.PLAN_AND_TOOLS) {
        activeSection = OverviewSection.HOME
    }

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

    Column(modifier = modifier.fillMaxSize()) {
        OverviewSectionSwitcher(
            selectedSection = activeSection,
            dueBillsCount = dueBillsCount,
            onSelectSection = { activeSection = it },
            modifier = Modifier.padding(
                start = metrics.screenHorizontalPadding,
                end = metrics.screenHorizontalPadding,
                top = 10.dp,
                bottom = 6.dp
            )
        )

        AnimatedContent(
            targetState = activeSection,
            transitionSpec = {
                fadeIn(tween(180)) togetherWith fadeOut(tween(140))
            },
            label = "overview_section_switch",
            modifier = Modifier.weight(1f)
        ) { section ->
            when (section) {
                OverviewSection.HOME -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            horizontal = metrics.screenHorizontalPadding,
                            vertical = metrics.screenVerticalPadding
                        ),
                        verticalArrangement = Arrangement.spacedBy(metrics.sectionGap)
                    ) {
                        // 1. Institutional Obsidian Financial Summary Hero Card
                        item(key = "overview_hero_card") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(24.dp),
                                color = vaultColors.heroStart,
                                border = BorderStroke(1.dp, vaultColors.heroBorder)
                            ) {
                                Box(modifier = Modifier.fillMaxWidth()) {
                                    Canvas(modifier = Modifier.matchParentSize()) {
                                        drawRect(
                                            brush = Brush.linearGradient(
                                                colors = listOf(
                                                    vaultColors.heroStart,
                                                    vaultColors.heroMid,
                                                    vaultColors.heroEnd
                                                ),
                                                start = Offset.Zero,
                                                end = Offset(size.width, size.height)
                                            )
                                        )
                                        drawCircle(
                                            brush = Brush.radialGradient(
                                                colors = listOf(
                                                    vaultColors.heroAccent.copy(alpha = 0.22f),
                                                    Color.Transparent
                                                ),
                                                center = Offset(size.width * 0.92f, size.height * 0.12f),
                                                radius = size.width * 0.65f
                                            ),
                                            center = Offset(size.width * 0.92f, size.height * 0.12f),
                                            radius = size.width * 0.65f
                                        )
                                    }

                                    Column(
                                        modifier = Modifier.padding(metrics.heroPadding),
                                        verticalArrangement = Arrangement.spacedBy(if (metrics.isShortHeight) 12.dp else 16.dp)
                                    ) {
                                        // Top Status & Budget Controls Row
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
                                                    label = if (state.e2eeKeyLocked) "Key Locked" else "Private & Secure",
                                                    icon = Icons.Filled.Lock,
                                                    tint = if (state.e2eeKeyLocked) Color(0xFFF16B70) else Color(0xFF36C98F)
                                                )
                                                SyncStatusHeroPill(
                                                    syncStatus = state.syncStatus,
                                                    onRetryClick = onRetrySync
                                                )
                                            }
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Surface(
                                                shape = RoundedCornerShape(12.dp),
                                                color = Color.White.copy(alpha = 0.07f),
                                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                                            ) {
                                                IconButton(
                                                    onClick = onEditBudgetClick,
                                                    modifier = Modifier
                                                        .size(48.dp)
                                                        .testTag("edit_budget_button")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.Tune,
                                                        contentDescription = "Edit Monthly Budget",
                                                        tint = vaultColors.heroTextPrimary,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            }
                                        }

                                        // Primary Spend Hierarchy
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            Text(
                                                text = "${LedgerFormatting.formatMonthLabel(currentMonthKey).uppercase()} SPENDING",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = vaultColors.heroTextSecondary,
                                                letterSpacing = 1.0.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            FittedAmountText(
                                                text = LedgerFormatting.formatCents(totalSpentCents, currency),
                                                color = vaultColors.heroTextPrimary,
                                                baseFontSize = 36.sp,
                                                minFontSize = 24.sp
                                            )
                                        }

                                        // Remaining Budget & Monthly Cap Split Panel
                                        Surface(
                                            shape = RoundedCornerShape(16.dp),
                                            color = Color.White.copy(alpha = 0.055f),
                                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f))
                                        ) {
                                            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                                                val stackBudgetSplit = maxWidth < 276.dp || metrics.fontScale > 1.25f
                                                if (stackBudgetSplit) {
                                                    Column(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                                    ) {
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                text = if (remainingCents >= 0) "Remaining Budget" else "Over Budget",
                                                                style = MaterialTheme.typography.labelMedium,
                                                                color = vaultColors.heroTextSecondary,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier
                                                                    .weight(1f)
                                                                    .padding(end = 8.dp)
                                                            )
                                                            FittedAmountText(
                                                                text = LedgerFormatting.formatCents(
                                                                    if (remainingCents >= 0) remainingCents else -remainingCents,
                                                                    currency
                                                                ),
                                                                color = if (remainingCents >= 0) Color(0xFF36C98F) else Color(0xFFF16B70),
                                                                baseFontSize = 18.sp,
                                                                minFontSize = 14.sp,
                                                                textAlign = TextAlign.End
                                                            )
                                                        }
                                                        HorizontalDivider(color = Color.White.copy(alpha = 0.12f))
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                text = "Monthly Cap",
                                                                style = MaterialTheme.typography.labelMedium,
                                                                color = vaultColors.heroTextSecondary,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                                modifier = Modifier
                                                                    .weight(1f)
                                                                    .padding(end = 8.dp)
                                                            )
                                                            FittedAmountText(
                                                                text = LedgerFormatting.formatCents(monthlyBudgetCents, currency),
                                                                color = vaultColors.heroTextPrimary,
                                                                baseFontSize = 18.sp,
                                                                minFontSize = 14.sp,
                                                                textAlign = TextAlign.End
                                                            )
                                                        }
                                                    }
                                                } else {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .height(IntrinsicSize.Min)
                                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Column(
                                                            modifier = Modifier.weight(1f),
                                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                                        ) {
                                                            Text(
                                                                text = if (remainingCents >= 0) "Remaining Budget" else "Over Budget",
                                                                style = MaterialTheme.typography.labelMedium,
                                                                color = vaultColors.heroTextSecondary,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            FittedAmountText(
                                                                text = LedgerFormatting.formatCents(
                                                                    if (remainingCents >= 0) remainingCents else -remainingCents,
                                                                    currency
                                                                ),
                                                                color = if (remainingCents >= 0) Color(0xFF36C98F) else Color(0xFFF16B70),
                                                                baseFontSize = 19.sp,
                                                                minFontSize = 14.sp
                                                            )
                                                        }
                                                        Box(
                                                            modifier = Modifier
                                                                .padding(horizontal = 12.dp)
                                                                .width(1.dp)
                                                                .fillMaxHeight()
                                                                .background(Color.White.copy(alpha = 0.12f))
                                                        )
                                                        Column(
                                                            modifier = Modifier.weight(1f),
                                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                                        ) {
                                                            Text(
                                                                text = "Monthly Cap",
                                                                style = MaterialTheme.typography.labelMedium,
                                                                color = vaultColors.heroTextSecondary,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                            FittedAmountText(
                                                                text = LedgerFormatting.formatCents(monthlyBudgetCents, currency),
                                                                color = vaultColors.heroTextPrimary,
                                                                baseFontSize = 19.sp,
                                                                minFontSize = 14.sp
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }

                                        // Subtle inline Cashflow strip inside hero when income or accounts exist
                                        if (state.cashflowSummary.monthlyIncomeCents > 0L || state.accounts.isNotEmpty()) {
                                            val netCashflow = state.cashflowSummary.netCashflowCents
                                            Surface(
                                                onClick = { activeSection = OverviewSection.PLAN_AND_TOOLS },
                                                shape = RoundedCornerShape(12.dp),
                                                color = Color.White.copy(alpha = 0.05f),
                                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                        modifier = Modifier.weight(1f)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Filled.TrendingUp,
                                                            contentDescription = null,
                                                            tint = Color(0xFF36C98F),
                                                            modifier = Modifier.size(15.dp)
                                                        )
                                                        Text(
                                                            text = if (state.cashflowSummary.monthlyIncomeCents > 0L) {
                                                                "Net Cashflow ${LedgerFormatting.formatSignedCents(netCashflow, currency)}"
                                                            } else {
                                                                "Net Accounts ${LedgerFormatting.formatCents(state.cashflowSummary.totalAccountBalanceCents, currency)}"
                                                            },
                                                            style = MaterialTheme.typography.labelMedium,
                                                            color = vaultColors.heroTextPrimary.copy(alpha = 0.92f),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Text(
                                                        text = "Plan →",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = Color(0xFF36C98F)
                                                    )
                                                }
                                            }
                                        }

                                        // Precision Budget Progress Bar with Alert Threshold Marker
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            val barColor = when {
                                                pctUsed >= 100 -> Color(0xFFF16B70)
                                                pctUsed >= thresholdPct -> Color(0xFFF2B94B)
                                                else -> Color(0xFF36C98F)
                                            }
                                            Canvas(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(10.dp)
                                            ) {
                                                val radius = size.height / 2f
                                                drawRoundRect(
                                                    color = Color.White.copy(alpha = 0.12f),
                                                    size = size,
                                                    cornerRadius = CornerRadius(radius, radius)
                                                )
                                                val fillWidth = (size.width * animatedProgress).coerceAtLeast(
                                                    if (animatedProgress > 0f) size.height else 0f
                                                )
                                                if (fillWidth > 0f) {
                                                    drawRoundRect(
                                                        color = barColor,
                                                        size = Size(fillWidth, size.height),
                                                        cornerRadius = CornerRadius(radius, radius)
                                                    )
                                                }
                                                val markerFrac = (thresholdPct / 100f).coerceIn(0.05f, 0.98f)
                                                val markerX = size.width * markerFrac
                                                drawLine(
                                                    color = Color.White.copy(alpha = 0.55f),
                                                    start = Offset(markerX, 1.dp.toPx()),
                                                    end = Offset(markerX, size.height - 1.dp.toPx()),
                                                    strokeWidth = 2.dp.toPx()
                                                )
                                            }
                                            FlowRow(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    if (totalSpentCents > 0L && pctUsed < thresholdPct) {
                                                        SuccessAnimation(
                                                            size = 16.dp,
                                                            tintOverride = Color(0xFF36C98F)
                                                        )
                                                    }
                                                    Text(
                                                        text = if (totalSpentCents > 0L && pctUsed < thresholdPct) {
                                                            "$pctUsed% used · On track"
                                                        } else {
                                                            "$pctUsed% of budget used"
                                                        },
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = vaultColors.heroTextPrimary.copy(alpha = 0.88f),
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                }
                                                Text(
                                                    text = "Alert threshold · $thresholdPct%",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = vaultColors.heroTextSecondary,
                                                    maxLines = 1,
                                                    softWrap = false
                                                )
                                            }
                                        }

                                        // Hero Primary Action Pair
                                        ResponsiveButtonPair(
                                            first = { btnModifier ->
                                                VaultPrimaryButton(
                                                    text = "Scan Receipt",
                                                    icon = Icons.Filled.DocumentScanner,
                                                    onClick = onScanReceiptClick,
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = Color(0xFF36C98F),
                                                        contentColor = Color(0xFF042619)
                                                    ),
                                                    modifier = btnModifier.testTag("hero_scan_receipt_button")
                                                )
                                            },
                                            second = { btnModifier ->
                                                VaultOutlinedButton(
                                                    text = "Log Expense",
                                                    icon = Icons.Filled.Add,
                                                    onClick = onAddExpenseClick,
                                                    borderColor = Color.White.copy(alpha = 0.24f),
                                                    contentColor = vaultColors.heroTextPrimary,
                                                    modifier = btnModifier.testTag("hero_add_expense_button")
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        // 2. Urgent Alerts (strictly conditional)
                        if (state.e2eeKeyLocked || lockedExpenseCount > 0) {
                            item(key = "overview_key_locked") {
                                val reason = state.e2eeKeyLockedReason
                                    ?: "$lockedExpenseCount locked record${if (lockedExpenseCount > 1) "s" else ""} need your security passphrase or recovery key to unlock."
                                VaultKeyLockedBanner(
                                    reason = reason,
                                    actionLabel = "Restore Vault Key",
                                    onActionClick = onOpenVaultTab
                                )
                            }
                        }

                        if (state.budgetAlerts.isNotEmpty()) {
                            items(state.budgetAlerts.take(3), key = { it.id }) { alert ->
                                BudgetAlertBanner(alert = alert)
                            }
                        }

                        if (state.splitsIOwe.isNotEmpty() || state.splitsOwedToMe.isNotEmpty()) {
                            item(key = "overview_split_dues") {
                                OverviewSplitDuesCallout(
                                    state = state,
                                    onOpenSplits = onOpenSplitsTab
                                )
                            }
                        }

                        if (state.dueSettlementReminders.isNotEmpty()) {
                            item(key = "overview_settlement_reminders") {
                                VaultCard(
                                    accentBorder = vaultColors.warning.copy(alpha = 0.45f),
                                    modifier = Modifier.clickable(onClick = onOpenFriendsTab)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(VaultSpacing.CardPadding),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Surface(
                                            modifier = Modifier.size(40.dp),
                                            shape = RoundedCornerShape(12.dp),
                                            color = vaultColors.warningContainer
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Filled.NotificationsActive,
                                                    contentDescription = "Settlement Reminder",
                                                    tint = vaultColors.warning,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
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

                        if (dueBillsCount > 0) {
                            item(key = "overview_due_bills") {
                                DueRecurringBillsCallout(
                                    dueCount = dueBillsCount,
                                    totalDueCents = totalDueBillsCents,
                                    currencyCode = currency,
                                    onOpenPlanAndTools = { activeSection = OverviewSection.PLAN_AND_TOOLS }
                                )
                            }
                        }

                        // 3. Compact Quick Actions Strip
                        item(key = "overview_quick_actions") {
                            OverviewQuickActionsRow(
                                isAiEntryExpanded = showInlineAiEntry,
                                dueBillsCount = dueBillsCount,
                                onLogIncomeClick = onLogIncomeClick,
                                onToggleAiEntry = { aiEntryExpanded = !aiEntryExpanded },
                                onOpenCsvImport = onOpenCsvImport,
                                onOpenFxConverter = onOpenFxConverter,
                                onOpenPlanAndTools = { activeSection = OverviewSection.PLAN_AND_TOOLS }
                            )
                        }

                        // Optional Expandable AI Quick Entry Card
                        item(key = "overview_ai_nl_entry") {
                            AnimatedVisibility(
                                visible = showInlineAiEntry,
                                enter = fadeIn(tween(180)) + expandVertically(),
                                exit = fadeOut(tween(140)) + shrinkVertically()
                            ) {
                                NaturalLanguageQuickEntryCard(
                                    isParsing = state.isParsingNlEntry,
                                    parsedDraft = state.nlEntryDraft,
                                    errorMessage = state.nlEntryError,
                                    homeCurrencyCode = currency,
                                    customFxRates = state.customFxRates,
                                    onParseText = onParseNlEntry,
                                    onConfirmDraft = { draft ->
                                        onConfirmNlDraft(draft)
                                        aiEntryExpanded = false
                                    },
                                    onDismissDraft = {
                                        onDismissNlDraft()
                                        aiEntryExpanded = false
                                    },
                                    isAiAvailable = state.isCloudAiAvailable
                                )
                            }
                        }

                        // 4. Recent Transactions Header + Search & Category Filter
                        item(key = "transactions_header") {
                            VaultSectionHeader(
                                title = "Recent Transactions",
                                subtitle = "Your private activity",
                                trailing = {
                                    VaultStatusBadge(
                                        label = "${filteredExpenses.size} records",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        containerColor = vaultColors.surfaceElevated
                                    )
                                }
                            )
                        }

                        item(key = "transaction_search_bar") {
                            OutlinedTextField(
                                value = state.transactionSearchQuery,
                                onValueChange = onSearchQueryChange,
                                placeholder = {
                                    Text(
                                        text = "Search merchant, note, date, or amount...",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Filled.Search,
                                        contentDescription = "Search transactions",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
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
                                shape = VaultInputShape,
                                colors = vaultTextFieldColors(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("transaction_search_input")
                            )
                        }

                        if (state.categories.isNotEmpty()) {
                            item(key = "category_filter_row") {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    item {
                                        VaultFilterChip(
                                            selected = state.selectedCategoryFilterId == null,
                                            onClick = { onSelectCategoryFilter(null) },
                                            label = "All (${state.expenses.size})",
                                            modifier = Modifier.testTag("filter_chip_all")
                                        )
                                    }
                                    items(state.categories, key = { it.id }) { category ->
                                        VaultFilterChip(
                                            selected = state.selectedCategoryFilterId == category.id,
                                            onClick = {
                                                onSelectCategoryFilter(
                                                    if (state.selectedCategoryFilterId == category.id) null else category.id
                                                )
                                            },
                                            label = category.name,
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

                        if (filteredExpenses.isEmpty()) {
                            item(key = "empty_transactions") {
                                VaultEmptyStateCard(
                                    icon = Icons.Filled.ReceiptLong,
                                    lottieAsset = VaultLottieAsset.EMPTY_LEDGER,
                                    title = if (state.transactionSearchQuery.isNotBlank()) {
                                        "No Matching Transactions"
                                    } else {
                                        "No Expenses Recorded Yet"
                                    },
                                    subtitle = if (state.transactionSearchQuery.isNotBlank()) {
                                        "No expenses matched \"${state.transactionSearchQuery.trim()}\". Try another merchant, note, category, or date."
                                    } else {
                                        "Scan a receipt or log an expense manually. Every entry stays private to your account."
                                    },
                                    actionLabel = if (state.transactionSearchQuery.isBlank()) "Log First Expense" else null,
                                    onActionClick = if (state.transactionSearchQuery.isBlank()) onAddExpenseClick else null
                                )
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
                                item(key = "load_more_expenses") {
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

                        item { Spacer(modifier = Modifier.height(104.dp)) }
                    }
                }

                OverviewSection.PLAN_AND_TOOLS -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("overview_plan_tools_view"),
                        contentPadding = PaddingValues(
                            horizontal = metrics.screenHorizontalPadding,
                            vertical = metrics.screenVerticalPadding
                        ),
                        verticalArrangement = Arrangement.spacedBy(metrics.sectionGap)
                    ) {
                        // Monthly Cashflow & Savings Rate Card
                        item(key = "plan_cashflow_summary") {
                            CashflowSummaryCard(
                                summary = state.cashflowSummary,
                                currencyCode = currency,
                                onLogIncomeClick = onLogIncomeClick
                            )
                        }

                        // Accounts & Wallets Balance Strip
                        item(key = "plan_accounts_strip") {
                            AccountsWalletStrip(
                                balances = state.cashflowSummary.accountBalances,
                                totalBalanceCents = state.cashflowSummary.totalAccountBalanceCents,
                                currencyCode = currency,
                                onAddAccountClick = onAddAccountClick,
                                onEditAccount = onEditAccount
                            )
                        }

                        // Savings Goals & Sinking Funds
                        item(key = "plan_savings_goals") {
                            SavingsGoalsSection(
                                pacings = state.cashflowSummary.goalPacings,
                                currencyCode = currency,
                                onAddGoalClick = onAddGoalClick,
                                onContributeGoal = onContributeGoal,
                                onEditGoal = onEditGoal,
                                onDeleteGoal = onDeleteGoal
                            )
                        }

                        // Encrypted Recurring Bills (Rent, Subscriptions, Daily Commute)
                        item(key = "plan_recurring_bills") {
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

                        // Recent Income Inflows
                        if (state.incomes.isNotEmpty()) {
                            item(key = "plan_recent_incomes") {
                                RecentIncomeSection(
                                    incomes = state.incomes,
                                    accounts = state.accounts,
                                    currencyCode = currency,
                                    onEditIncome = onEditIncome,
                                    onDeleteIncome = onDeleteIncome
                                )
                            }
                        }

                        // AI Smart Natural-Language Quick Entry
                        item(key = "plan_ai_nl_entry") {
                            NaturalLanguageQuickEntryCard(
                                isParsing = state.isParsingNlEntry,
                                parsedDraft = state.nlEntryDraft,
                                errorMessage = state.nlEntryError,
                                homeCurrencyCode = currency,
                                customFxRates = state.customFxRates,
                                onParseText = onParseNlEntry,
                                onConfirmDraft = onConfirmNlDraft,
                                onDismissDraft = onDismissNlDraft,
                                isAiAvailable = state.isCloudAiAvailable
                            )
                        }

                        // Import & FX Tools
                        item(key = "plan_quick_tools") {
                            PlanToolsUtilitiesCard(
                                onOpenCsvImport = onOpenCsvImport,
                                onOpenFxConverter = onOpenFxConverter
                            )
                        }

                        item { Spacer(modifier = Modifier.height(104.dp)) }
                    }
                }
            }
        }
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
    val accent = parseHexColor(category?.colorHex ?: "#36C98F")
    val vaultColors = VaultTheme.colors
    val metrics = VaultTheme.metrics

    VaultCard(
        modifier = Modifier
            .then(
                if (!expense.decryptionError) Modifier.clickable(onClick = onEdit) else Modifier
            )
            .testTag("expense_card_${expense.id}")
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val inlineActions = maxWidth >= 430.dp && metrics.fontScale <= 1.15f

            if (inlineActions) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        modifier = Modifier.size(44.dp),
                        shape = RoundedCornerShape(13.dp),
                        color = accent.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = categoryIconFor(category?.iconKey ?: "category"),
                                contentDescription = category?.name ?: "Expense",
                                tint = accent,
                                modifier = Modifier.size(21.dp)
                            )
                        }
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
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (expense.receiptScanned) {
                                Icon(
                                    imageVector = Icons.Filled.DocumentScanner,
                                    contentDescription = "Scanned receipt",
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            FittedAmountText(
                                text = if (expense.decryptionError) "Locked" else LedgerFormatting.formatCents(expense.amountCents, currencyCode),
                                color = if (expense.decryptionError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                baseFontSize = 15.sp,
                                minFontSize = 12.sp,
                                textAlign = TextAlign.End
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = vaultColors.surfaceElevated
                            ) {
                                Text(
                                    text = expense.paymentMethod,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        if (!expense.decryptionError) {
                            IconButton(
                                onClick = onEdit,
                                modifier = Modifier
                                    .size(48.dp)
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
                                .size(48.dp)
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
            } else {
                // Clean 2-tier layout on compact/narrow phones so merchant names and amounts never collide or clip
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier.size(42.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = accent.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.25f))
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = categoryIconFor(category?.iconKey ?: "category"),
                                    contentDescription = category?.name ?: "Expense",
                                    tint = accent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(11.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = expense.merchant,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (expense.receiptScanned) {
                                    Icon(
                                        imageVector = Icons.Filled.DocumentScanner,
                                        contentDescription = "Scanned receipt",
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
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            FittedAmountText(
                                text = if (expense.decryptionError) "Locked" else LedgerFormatting.formatCents(expense.amountCents, currencyCode),
                                color = if (expense.decryptionError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                baseFontSize = 15.sp,
                                minFontSize = 12.sp,
                                textAlign = TextAlign.End
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = vaultColors.surfaceElevated
                            ) {
                                Text(
                                    text = expense.paymentMethod,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    HorizontalDivider(
                        color = vaultColors.borderSubtle.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = expense.note.ifBlank { "Tap to inspect or edit entry" },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(
                                alpha = if (expense.note.isNotBlank()) 0.85f else 0.55f
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!expense.decryptionError) {
                                IconButton(
                                    onClick = onEdit,
                                    modifier = Modifier
                                        .size(48.dp)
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
                                    .size(48.dp)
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
        }
    }
}
