package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.example.ui.components.FittedAmountText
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
    modifier: Modifier = Modifier
) {
    if (state.isLoading && state.profile == null && state.expenses.isEmpty()) {
        VaultScreenLoadingSkeleton(cardCount = 3, modifier = modifier.fillMaxSize())
        return
    }

    val vaultColors = VaultTheme.colors
    val summary = state.monthlyAnalytics
    val currency = state.profile?.currencyCode ?: "USD"
    var showExportDialog by remember { mutableStateOf(false) }

    var chartAnimTarget by remember(summary.monthKey, summary.totalSpentCents) { mutableFloatStateOf(0f) }
    LaunchedEffect(summary.monthKey, summary.totalSpentCents) {
        chartAnimTarget = 1f
    }
    val chartProgress by animateFloatAsState(
        targetValue = chartAnimTarget,
        animationSpec = tween(durationMillis = 680, easing = FastOutSlowInEasing),
        label = "analytics_chart_reveal"
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = VaultSpacing.ScreenHorizontal,
            vertical = VaultSpacing.ScreenVertical
        ),
        verticalArrangement = Arrangement.spacedBy(VaultSpacing.SectionGap)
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
                                    .size(44.dp)
                                    .testTag("analytics_prev_month")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                    contentDescription = "Previous month"
                                )
                            }
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp)
                        ) {
                            Text(
                                text = LedgerFormatting.formatMonthLabel(summary.monthKey),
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

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = vaultColors.surfaceElevated,
                            border = BorderStroke(1.dp, vaultColors.borderSubtle)
                        ) {
                            IconButton(
                                onClick = onNextMonth,
                                modifier = Modifier
                                    .size(44.dp)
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

        // KPI Metric Strip with equalized height
        item(key = "analytics_kpi_strip") {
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

        // Category Distribution Donut Chart & Export Action
        item(key = "analytics_category_donut") {
            VaultCard {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    VaultSectionHeader(
                        title = "Category Breakdown",
                        subtitle = "${summary.transactionCount} entries in ${LedgerFormatting.formatMonthLabel(summary.monthKey)}",
                        trailing = {
                            VaultOutlinedButton(
                                text = "Export",
                                icon = Icons.Filled.IosShare,
                                onClick = { showExportDialog = true },
                                minHeight = 42.dp,
                                contentColor = MaterialTheme.colorScheme.primary,
                                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                                modifier = Modifier.testTag("export_monthly_report_button")
                            )
                        }
                    )

                    val activeSlices = summary.categoryBreakdown.filter { it.spentCents > 0L }.take(5)
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val stackChart = maxWidth < 316.dp
                        if (stackChart) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(18.dp)
                            ) {
                                SpendingDonutChart(
                                    slices = summary.categoryBreakdown,
                                    totalLabel = LedgerFormatting.formatCents(summary.totalSpentCents, currency),
                                    revealProgress = chartProgress,
                                    modifier = Modifier.size(148.dp)
                                )
                                CategoryLegendColumn(
                                    activeSlices = activeSlices,
                                    monthKey = summary.monthKey,
                                    currencyCode = currency,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(18.dp)
                            ) {
                                SpendingDonutChart(
                                    slices = summary.categoryBreakdown,
                                    totalLabel = LedgerFormatting.formatCents(summary.totalSpentCents, currency),
                                    revealProgress = chartProgress,
                                    modifier = Modifier.size(142.dp)
                                )
                                CategoryLegendColumn(
                                    activeSlices = activeSlices,
                                    monthKey = summary.monthKey,
                                    currencyCode = currency,
                                    modifier = Modifier.weight(1f)
                                )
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
                                    "Peak Day ${it.dayOfMonth} · ${LedgerFormatting.formatCents(it.amountCents, currency)}"
                                } ?: "Daily cashflow intensity across the month",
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
                        minHeight = 42.dp,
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
                                    modifier = Modifier.size(44.dp)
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
                                        modifier = Modifier.size(44.dp)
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
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Generate and share a monthly statement locally from your encrypted device vault.",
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
}

@Composable
private fun CategoryLegendColumn(
    activeSlices: List<CategoryAnalytics>,
    monthKey: String,
    currencyCode: String,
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
                    modifier = Modifier.fillMaxWidth(),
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
    modifier: Modifier = Modifier
) {
    val emptyTrack = VaultTheme.colors.surfaceElevated
    val innerGuide = VaultTheme.colors.borderSubtle
    val active = slices.filter { it.spentCents > 0L }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 18.dp.toPx()
            val inset = strokeWidth / 2f
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            val topLeft = Offset(inset, inset)

            // Subtle inner perimeter ring for institutional gauge precision
            drawCircle(
                color = innerGuide.copy(alpha = 0.6f),
                radius = (size.minDimension / 2f) - strokeWidth - 5.dp.toPx(),
                style = Stroke(width = 1.dp.toPx())
            )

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
    modifier: Modifier = Modifier
) {
    val maxAmount = (points.maxOfOrNull { it.amountCents } ?: 0L).coerceAtLeast(1L)

    Canvas(modifier = modifier) {
        if (points.isEmpty()) return@Canvas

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

        val gap = 3.dp.toPx()
        val barWidth = ((size.width - gap * (points.size - 1)) / points.size).coerceAtLeast(2.5.dp.toPx())
        val radius = CornerRadius(4.dp.toPx(), 4.dp.toPx())

        points.forEachIndexed { idx, pt ->
            val x = idx * (barWidth + gap)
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
