package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.CategoryAnalytics
import com.example.data.DailySpendPoint
import com.example.data.DefaultCategories
import com.example.data.LedgerFormatting
import com.example.data.SpendingCategory
import com.example.data.StatementExportFormat
import com.example.ui.VaultUiState
import com.example.ui.animation.EmptyStateAnimation
import com.example.ui.animation.VaultLottieAsset
import com.example.ui.animation.rememberReducedMotionEnabled
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.ui.input.pointer.pointerInput
import com.example.data.ExpenseItem
import com.example.data.RecurringBill
import com.example.data.RecurringScheduleMath
import com.example.ui.components.AiFinancialCoachCard
import com.example.ui.components.AnalyticsDrillDownSheet
import com.example.ui.components.FittedAmountText
import com.example.ui.components.ResponsiveButtonPair
import com.example.ui.components.SixMonthCashflowTrendCard
import com.example.ui.components.VaultCard
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultScreenLoadingSkeleton
import com.example.ui.components.VaultSectionHeader
import com.example.ui.components.VaultSpacing
import com.example.ui.components.VaultStatusBadge
import com.example.ui.components.categoryIconFor
import com.example.ui.components.parseHexColor
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.VaultTheme
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

@Composable
fun AnalyticsScreen(
    state: VaultUiState,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onExportReport: (StatementExportFormat) -> Unit,
    onAddCategory: () -> Unit,
    onEditCategory: (SpendingCategory) -> Unit,
    onDeleteCategory: (SpendingCategory) -> Unit,
    onAnalyzeWithAi: () -> Unit = {},
    onOpenCsvImport: () -> Unit = {},
    onOpenFxConverter: () -> Unit = {},
    onEditExpense: (ExpenseItem) -> Unit = {},
    onConfirmRecurringBill: (RecurringBill) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (state.isLoading && state.profile == null && state.expenses.isEmpty()) {
        VaultScreenLoadingSkeleton(cardCount = 3, modifier = modifier.fillMaxSize())
        return
    }

    val vaultColors = VaultTheme.colors
    val metrics = VaultTheme.metrics
    val summary = state.monthlyAnalytics
    val currency = state.profile?.currencyCode ?: "USD"
    var showExportDialog by remember { mutableStateOf(false) }
    var drillDownCategoryId by remember(summary.monthKey) { mutableStateOf<String?>(null) }
    var drillDownDayOfMonth by remember(summary.monthKey) { mutableStateOf<Int?>(null) }
    val categoriesById = remember(state.categories) { state.categories.associateBy { it.id } }
    val dueBills = remember(state.recurringBills) {
        state.recurringBills.filter { RecurringScheduleMath.isDueNow(it) && !it.decryptionError }
    }

    val reducedMotion = rememberReducedMotionEnabled()
    var chartAnimTarget by rememberSaveable(summary.monthKey) {
        mutableFloatStateOf(if (reducedMotion) 1f else 0f)
    }
    LaunchedEffect(summary.monthKey, reducedMotion) {
        chartAnimTarget = 1f
    }
    val chartProgress by animateFloatAsState(
        targetValue = if (reducedMotion) 1f else chartAnimTarget,
        animationSpec = tween(
            durationMillis = if (reducedMotion) 0 else 650,
            easing = FastOutSlowInEasing
        ),
        label = "analytics_chart_reveal"
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = metrics.screenHorizontalPadding,
            vertical = metrics.screenVerticalPadding
        ),
        verticalArrangement = Arrangement.spacedBy(metrics.sectionGap)
    ) {
        // Refined Segmented Month Navigator with MoM Delta Pill
        item(key = "analytics_month_selector") {
            VaultCard {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = vaultColors.surfaceElevated,
                            border = BorderStroke(1.dp, vaultColors.borderSubtle)
                        ) {
                            IconButton(
                                onClick = onPreviousMonth,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("analytics_prev_month")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = "Previous month"
                                )
                            }
                        }

                        AnimatedContent(
                            targetState = summary.monthKey,
                            transitionSpec = { fadeIn(tween(200)) togetherWith fadeOut(tween(150)) },
                            label = "analytics_month_header",
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp)
                        ) { animatedMonthKey ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = LedgerFormatting.formatMonthLabel(animatedMonthKey),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val mom = summary.momDeltaPct
                                if (mom != null) {
                                    val rounded = mom.roundToInt()
                                    val isIncrease = rounded > 0
                                    val badgeTint = if (isIncrease) MaterialTheme.colorScheme.error else vaultColors.positive
                                    val sign = if (rounded > 0) "+" else ""
                                    VaultStatusBadge(
                                        label = "$sign$rounded% vs prior month",
                                        tint = badgeTint,
                                        icon = if (isIncrease) Icons.AutoMirrored.Filled.TrendingUp else Icons.AutoMirrored.Filled.TrendingDown
                                    )
                                } else {
                                    VaultStatusBadge(
                                        label = "${summary.transactionCount} transactions",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        containerColor = vaultColors.surfaceElevated
                                    )
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = vaultColors.surfaceElevated,
                            border = BorderStroke(1.dp, vaultColors.borderSubtle)
                        ) {
                            IconButton(
                                onClick = onNextMonth,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("analytics_next_month")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "Next month"
                                )
                            }
                        }
                    }
                    if (state.isLoadingSelectedMonth) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .testTag("analytics_month_loading_bar"),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.Transparent
                        )
                    }
                }
            }
        }

        // Gemini AI Financial Coach Card (auto-runs once when budget threshold is crossed)
        item(key = "analytics_ai_coach") {
            AiFinancialCoachCard(
                isLoading = state.isLoadingAiCoach,
                report = state.aiCoachReport,
                errorMessage = state.aiCoachError,
                onAnalyze = onAnalyzeWithAi,
                isAiAvailable = state.isCloudAiAvailable
            )
        }

        // Due Recurring Bills One-Tap Confirmation Prompt
        if (dueBills.isNotEmpty()) {
            item(key = "analytics_due_recurring_bills") {
                VaultCard(
                    accentBorder = vaultColors.info.copy(alpha = 0.45f),
                    modifier = Modifier.testTag("analytics_due_bills_card")
                ) {
                    Column(
                        modifier = Modifier.padding(VaultSpacing.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = vaultColors.infoContainer,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Autorenew,
                                        contentDescription = "Due recurring bills",
                                        tint = vaultColors.info,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${dueBills.size} Recurring Bill${if (dueBills.size > 1) "s" else ""} Due",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Confirm in one tap to log and update next due date",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        dueBills.forEach { bill ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = vaultColors.surfaceElevated,
                                border = BorderStroke(1.dp, vaultColors.borderSubtle),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = bill.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${LedgerFormatting.formatCents(bill.amountCents, currency)} · ${bill.cadence.label}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    VaultPrimaryButton(
                                        text = "Confirm",
                                        icon = Icons.Filled.Check,
                                        minHeight = 48.dp,
                                        enabled = !state.isMutatingRecurringBill,
                                        onClick = { onConfirmRecurringBill(bill) },
                                        modifier = Modifier.testTag("analytics_confirm_bill_${bill.id}")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Statement Import & Multi-Currency FX Tools
        item(key = "analytics_tools_strip") {
            ResponsiveButtonPair(
                first = { btnModifier ->
                    VaultOutlinedButton(
                        text = "Import CSV",
                        icon = Icons.Filled.UploadFile,
                        onClick = onOpenCsvImport,
                        minHeight = 48.dp,
                        modifier = btnModifier.testTag("analytics_import_csv_button")
                    )
                },
                second = { btnModifier ->
                    VaultOutlinedButton(
                        text = "FX Rates",
                        icon = Icons.Filled.CurrencyExchange,
                        onClick = onOpenFxConverter,
                        minHeight = 48.dp,
                        modifier = btnModifier.testTag("analytics_fx_converter_button")
                    )
                }
            )
        }

        // KPI Metric Strip (adaptive 2-column or stacked on narrow/large-font displays)
        item(key = "analytics_kpi_strip") {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val stackKpis = maxWidth < 308.dp || metrics.fontScale > 1.25f
                if (stackKpis) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(VaultSpacing.ElementGap)
                    ) {
                        MetricTile(
                            label = "Daily Average",
                            value = LedgerFormatting.formatCents(summary.dailyAverageCents, currency),
                            icon = Icons.Filled.CalendarToday,
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.fillMaxWidth()
                        )
                        MetricTile(
                            label = "Month Projection",
                            value = LedgerFormatting.formatCents(summary.projectedMonthCents, currency),
                            icon = Icons.Filled.ShowChart,
                            accent = vaultColors.info,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(VaultSpacing.ElementGap)
                    ) {
                        MetricTile(
                            label = "Daily Average",
                            value = LedgerFormatting.formatCents(summary.dailyAverageCents, currency),
                            icon = Icons.Filled.CalendarToday,
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                        MetricTile(
                            label = "Month Projection",
                            value = LedgerFormatting.formatCents(summary.projectedMonthCents, currency),
                            icon = Icons.Filled.ShowChart,
                            accent = vaultColors.info,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        )
                    }
                }
            }
        }

        // Category Distribution Donut Chart & Export Action
        item(key = "analytics_category_donut") {
            VaultCard {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    VaultSectionHeader(
                        title = "Category Breakdown",
                        subtitle = "${summary.transactionCount} entries · Tap slice or row to inspect",
                        trailing = {
                            VaultOutlinedButton(
                                text = "Export",
                                icon = Icons.Filled.IosShare,
                                onClick = { showExportDialog = true },
                                minHeight = 48.dp,
                                contentColor = MaterialTheme.colorScheme.primary,
                                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                modifier = Modifier.testTag("export_monthly_report_button")
                            )
                        }
                    )

                    val activeSlices = summary.categoryBreakdown.filter { it.spentCents > 0L }.take(5)
                    if (summary.transactionCount == 0 || activeSlices.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            EmptyStateAnimation(
                                asset = VaultLottieAsset.EMPTY_ANALYTICS,
                                size = 86.dp
                            )
                            Text(
                                text = "No Spending Data for ${LedgerFormatting.formatMonthLabel(summary.monthKey)}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = "Log or scan expenses in this month to view category distribution and velocity charts.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    } else {
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val stackChart = maxWidth < 330.dp || metrics.fontScale > 1.2f
                            if (stackChart) {
                                val stackedSize = (maxWidth * 0.52f).coerceIn(136.dp, 164.dp)
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(18.dp)
                                ) {
                                    SpendingDonutChart(
                                        slices = summary.categoryBreakdown,
                                        totalLabel = LedgerFormatting.formatCents(summary.totalSpentCents, currency),
                                        revealProgress = chartProgress,
                                        onSliceClick = { catId ->
                                            drillDownDayOfMonth = null
                                            drillDownCategoryId = catId
                                        },
                                        modifier = Modifier.size(stackedSize)
                                    )
                                    CategoryLegendColumn(
                                        activeSlices = activeSlices,
                                        monthKey = summary.monthKey,
                                        currencyCode = currency,
                                        onCategoryClick = { catId ->
                                            drillDownDayOfMonth = null
                                            drillDownCategoryId = catId
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            } else {
                                val sideSize = (maxWidth * 0.38f).coerceIn(128.dp, 162.dp)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                                ) {
                                    SpendingDonutChart(
                                        slices = summary.categoryBreakdown,
                                        totalLabel = LedgerFormatting.formatCents(summary.totalSpentCents, currency),
                                        revealProgress = chartProgress,
                                        onSliceClick = { catId ->
                                            drillDownDayOfMonth = null
                                            drillDownCategoryId = catId
                                        },
                                        modifier = Modifier.size(sideSize)
                                    )
                                    CategoryLegendColumn(
                                        activeSlices = activeSlices,
                                        monthKey = summary.monthKey,
                                        currencyCode = currency,
                                        onCategoryClick = { catId ->
                                            drillDownDayOfMonth = null
                                            drillDownCategoryId = catId
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Daily Spending Velocity Bar Chart
        item(key = "analytics_daily_velocity") {
            val peakPoint = remember(summary.dailySeries) {
                summary.dailySeries.maxByOrNull { it.amountCents }?.takeIf { it.amountCents > 0L }
            }
            VaultCard {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Daily Spending Velocity",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = peakPoint?.let {
                                    "Peak Day ${it.dayOfMonth} · ${LedgerFormatting.formatCents(it.amountCents, currency)} · Tap any bar"
                                } ?: "Tap any bar to view transactions on that day",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    DailyVelocityBarChart(
                        points = summary.dailySeries,
                        barColor = MaterialTheme.colorScheme.primary,
                        peakBarColor = vaultColors.info,
                        trackColor = vaultColors.surfaceElevated,
                        gridColor = vaultColors.borderSubtle,
                        revealProgress = chartProgress,
                        onDayClick = { day ->
                            drillDownCategoryId = null
                            drillDownDayOfMonth = day
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(132.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Day 1",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = "Day 15",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = "Day ${summary.dailySeries.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        // 6-Month Income vs. Expenses vs. Net Savings Trend Chart
        item(key = "analytics_six_month_trend") {
            SixMonthCashflowTrendCard(
                trends = state.sixMonthTrends,
                currencyCode = currency,
                revealProgress = chartProgress
            )
        }

        // Custom Spending Categories Section
        item(key = "analytics_categories_header") {
            VaultSectionHeader(
                title = "Spending Categories",
                subtitle = "Monthly caps & utilization",
                trailing = {
                    VaultPrimaryButton(
                        text = "New",
                        icon = Icons.Filled.Add,
                        onClick = onAddCategory,
                        minHeight = 48.dp,
                        modifier = Modifier.testTag("add_custom_category_button")
                    )
                }
            )
        }

        items(summary.categoryBreakdown, key = { it.category.id }) { catAnalytics ->
            val cat = catAnalytics.category
            val isUncategorized = cat.id == DefaultCategories.UNCATEGORIZED_ID
            val accent = parseHexColor(cat.colorHex)
            val pct = (catAnalytics.budgetUtilization * 100f).roundToInt()
            val animUtilization by animateFloatAsState(
                targetValue = catAnalytics.budgetUtilization.coerceIn(0f, 1f),
                animationSpec = tween(durationMillis = 550, easing = FastOutSlowInEasing),
                label = "cat_progress_${cat.id}"
            )

            VaultCard(modifier = Modifier.testTag("category_card_${cat.id}")) {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier.size(42.dp),
                            shape = RoundedCornerShape(12.dp),
                            color = accent.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, accent.copy(alpha = 0.28f))
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = categoryIconFor(cat.iconKey),
                                    contentDescription = cat.name,
                                    tint = accent,
                                    modifier = Modifier.size(20.dp)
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
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = cat.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (!isUncategorized) {
                                    VaultStatusBadge(
                                        label = "$pct%",
                                        tint = when {
                                            pct >= 100 -> MaterialTheme.colorScheme.error
                                            pct >= 80 -> vaultColors.warning
                                            else -> accent
                                        }
                                    )
                                }
                            }
                            Text(
                                text = if (isUncategorized) {
                                    "${LedgerFormatting.formatCents(catAnalytics.spentCents, currency)} · Deleted category records"
                                } else {
                                    "${LedgerFormatting.formatCents(catAnalytics.spentCents, currency)} of ${LedgerFormatting.formatCents(cat.monthlyBudgetCents, currency)} · ${catAnalytics.transactionCount} tx"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (!isUncategorized) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { onEditCategory(cat) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = "Edit ${cat.name}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                if (cat.customCategory) {
                                    IconButton(
                                        onClick = { onDeleteCategory(cat) },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = "Delete ${cat.name}",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (!isUncategorized) {
                        LinearProgressIndicator(
                            progress = { animUtilization },
                            color = if (pct >= 100) MaterialTheme.colorScheme.error else accent,
                            trackColor = vaultColors.surfaceElevated,
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(CircleShape)
                        )
                    }
                }
            }
        }

        item { Spacer(modifier = Modifier.height(VaultSpacing.BottomClearance)) }
    }

    if (showExportDialog) {
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.extraLarge,
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Export Statement",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = LedgerFormatting.formatMonthLabel(summary.monthKey),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Generate and share a monthly statement from your private account.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    StatementExportFormat.entries.forEach { format ->
                        val (icon, tint) = when (format) {
                            StatementExportFormat.PDF -> Icons.Filled.PictureAsPdf to MaterialTheme.colorScheme.error
                            StatementExportFormat.CSV -> Icons.Filled.TableChart to MaterialTheme.colorScheme.primary
                            StatementExportFormat.TEXT -> Icons.Filled.Description to vaultColors.info
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = vaultColors.surfaceElevated,
                            border = BorderStroke(1.dp, vaultColors.borderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showExportDialog = false
                                    onExportReport(format)
                                }
                                .testTag("export_format_${format.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    modifier = Modifier.size(40.dp),
                                    shape = RoundedCornerShape(11.dp),
                                    color = tint.copy(alpha = 0.14f)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = format.label,
                                            tint = tint,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = format.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = format.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text("Cancel", maxLines = 1, softWrap = false)
                }
            }
        )
    }

    // Category slice drill-down bottom sheet
    drillDownCategoryId?.let { targetCatId ->
        val monthExpenses = state.expenses.filter { it.monthKey == summary.monthKey }
        val matching = if (targetCatId == DefaultCategories.UNCATEGORIZED_ID) {
            monthExpenses.filter { it.categoryId !in categoriesById.keys }
        } else {
            monthExpenses.filter { it.categoryId == targetCatId }
        }
        val category = categoriesById[targetCatId]
        val accent = parseHexColor(category?.colorHex ?: "#94A3B8")
        AnalyticsDrillDownSheet(
            title = category?.name ?: "Uncategorized",
            subtitle = "${matching.size} transaction${if (matching.size == 1) "" else "s"} in ${LedgerFormatting.formatMonthLabel(summary.monthKey)}",
            expenses = matching,
            categoriesById = categoriesById,
            currencyCode = currency,
            accentColor = accent,
            onEditExpense = { exp ->
                drillDownCategoryId = null
                onEditExpense(exp)
            },
            onDismiss = { drillDownCategoryId = null }
        )
    }

    // Daily Velocity bar drill-down bottom sheet
    drillDownDayOfMonth?.let { targetDay ->
        val matching = state.expenses.filter {
            it.monthKey == summary.monthKey && LedgerFormatting.dayOfMonth(it.occurredAtMs) == targetDay
        }
        AnalyticsDrillDownSheet(
            title = "Day $targetDay · ${LedgerFormatting.formatMonthLabel(summary.monthKey)}",
            subtitle = "${matching.size} transaction${if (matching.size == 1) "" else "s"} recorded",
            expenses = matching,
            categoriesById = categoriesById,
            currencyCode = currency,
            accentColor = MaterialTheme.colorScheme.primary,
            onEditExpense = { exp ->
                drillDownDayOfMonth = null
                onEditExpense(exp)
            },
            onDismiss = { drillDownDayOfMonth = null }
        )
    }
}

@Composable
private fun CategoryLegendColumn(
    activeSlices: List<CategoryAnalytics>,
    monthKey: String,
    currencyCode: String,
    onCategoryClick: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (activeSlices.isEmpty()) {
            Text(
                text = "No expenses logged in ${LedgerFormatting.formatMonthLabel(monthKey)} yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            activeSlices.forEach { item ->
                val sliceColor = parseHexColor(item.category.colorHex)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onCategoryClick(item.category.id) }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(sliceColor)
                        )
                        Column {
                            Text(
                                text = item.category.name,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = LedgerFormatting.formatCents(item.spentCents, currencyCode),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(7.dp),
                        color = sliceColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = "${(item.shareFraction * 100f).roundToInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                            color = sliceColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    modifier: Modifier = Modifier
) {
    VaultCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier.size(28.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = accent.copy(alpha = 0.14f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            FittedAmountText(
                text = value,
                baseFontSize = 20.sp,
                minFontSize = 14.sp
            )
        }
    }
}

@Composable
private fun SpendingDonutChart(
    slices: List<CategoryAnalytics>,
    totalLabel: String,
    revealProgress: Float,
    onSliceClick: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val emptyTrack = VaultTheme.colors.surfaceElevated
    val innerGuide = VaultTheme.colors.borderSubtle
    val active = slices.filter { it.spentCents > 0L }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(active) {
                    detectTapGestures { tapOffset ->
                        if (active.isEmpty() || size.width <= 0 || size.height <= 0) return@detectTapGestures
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx = tapOffset.x - cx
                        val dy = tapOffset.y - cy
                        val radius = hypot(dx, dy)
                        val minDim = minOf(size.width, size.height).toFloat()
                        if (radius < minDim * 0.22f || radius > minDim * 0.56f) return@detectTapGestures
                        var angle = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat() + 90f
                        if (angle < 0f) angle += 360f
                        var cumulative = 0f
                        val hit = active.firstOrNull { slice ->
                            val sweep = slice.shareFraction * 360f
                            val matches = angle >= cumulative && angle < (cumulative + sweep)
                            cumulative += sweep
                            matches
                        } ?: active.lastOrNull()
                        if (hit != null) {
                            onSliceClick(hit.category.id)
                        }
                    }
                }
                .testTag("analytics_donut_canvas")
        ) {
            val diameter = size.minDimension
            val strokeWidth = (diameter * 0.125f).coerceIn(14.dp.toPx(), 20.dp.toPx())
            val inset = strokeWidth / 2f
            val arcDiameter = (diameter - strokeWidth).coerceAtLeast(1f)
            val arcSize = Size(arcDiameter, arcDiameter)
            val topLeft = Offset(
                x = (size.width - arcDiameter) / 2f,
                y = (size.height - arcDiameter) / 2f
            )

            // Subtle inner perimeter ring for institutional gauge precision
            val innerRadius = (diameter / 2f) - strokeWidth - 5.dp.toPx()
            if (innerRadius > 4f) {
                drawCircle(
                    color = innerGuide.copy(alpha = 0.6f),
                    radius = innerRadius,
                    style = Stroke(width = 1.dp.toPx())
                )
            }

            // Background full track
            drawArc(
                color = emptyTrack,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth)
            )

            if (active.isNotEmpty()) {
                var startAngle = -90f
                val gapDeg = if (active.size > 1) 3f else 0f
                active.forEach { slice ->
                    val rawSweep = (slice.shareFraction * 360f * revealProgress).coerceAtLeast(if (revealProgress > 0.05f) 3f else 0f)
                    val sweep = (rawSweep - gapDeg).coerceAtLeast(if (rawSweep > 0f) 1.5f else 0f)
                    if (sweep > 0f) {
                        drawArc(
                            color = parseHexColor(slice.category.colorHex),
                            startAngle = startAngle,
                            sweepAngle = sweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                        )
                    }
                    startAngle += rawSweep
                }
            }
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 24.dp)
        ) {
            Text(
                text = "TOTAL",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 0.8.sp,
                maxLines = 1,
                softWrap = false
            )
            FittedAmountText(
                text = totalLabel,
                baseFontSize = 15.sp,
                minFontSize = 11.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun DailyVelocityBarChart(
    points: List<DailySpendPoint>,
    barColor: Color,
    peakBarColor: Color,
    trackColor: Color,
    gridColor: Color,
    revealProgress: Float,
    onDayClick: (Int) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val maxAmount = (points.maxOfOrNull { it.amountCents } ?: 0L).coerceAtLeast(1L)

    Canvas(
        modifier = modifier
            .pointerInput(points) {
                detectTapGestures { tapOffset ->
                    if (points.isEmpty() || size.width <= 0) return@detectTapGestures
                    val idx = ((tapOffset.x / size.width.toFloat()) * points.size)
                        .toInt()
                        .coerceIn(0, points.lastIndex)
                    onDayClick(points[idx].dayOfMonth)
                }
            }
            .testTag("analytics_daily_velocity_canvas")
    ) {
        if (points.isEmpty() || size.width <= 0f || size.height <= 0f) return@Canvas

        // Subtle horizontal dashed gridlines
        val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
            val y = size.height * frac
            drawLine(
                color = gridColor.copy(alpha = 0.65f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = dashEffect
            )
        }

        val count = points.size
        val slotWidth = size.width / count.toFloat()
        val gap = (slotWidth * 0.28f).coerceIn(1.dp.toPx(), 3.dp.toPx())
        val barWidth = (slotWidth - gap).coerceAtLeast(1.5.dp.toPx())
        val radiusPx = (barWidth / 2f).coerceAtMost(4.dp.toPx())
        val radius = CornerRadius(radiusPx, radiusPx)
        val totalUsedWidth = count * barWidth + (count - 1).coerceAtLeast(0) * gap
        val startX = ((size.width - totalUsedWidth) / 2f).coerceAtLeast(0f)

        points.forEachIndexed { idx, pt ->
            val x = startX + idx * (barWidth + gap)
            drawRoundRect(
                color = trackColor.copy(alpha = 0.55f),
                topLeft = Offset(x, 0f),
                size = Size(barWidth, size.height),
                cornerRadius = radius
            )
            if (pt.amountCents > 0L) {
                val frac = (pt.amountCents.toFloat() / maxAmount.toFloat()).coerceIn(0.08f, 1f)
                val barHeight = size.height * frac * revealProgress
                val isPeak = pt.amountCents == maxAmount && maxAmount > 1L
                val topColor = if (isPeak) peakBarColor else barColor
                if (barHeight > 0f) {
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(topColor, topColor.copy(alpha = 0.62f)),
                            startY = size.height - barHeight,
                            endY = size.height
                        ),
                        topLeft = Offset(x, size.height - barHeight),
                        size = Size(barWidth, barHeight),
                        cornerRadius = radius
                    )
                }
            }
        }
    }
}
