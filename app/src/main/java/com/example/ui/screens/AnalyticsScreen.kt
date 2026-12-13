package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material.icons.filled.PictureAsPdf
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import com.example.ui.components.categoryIconFor
import com.example.ui.components.parseHexColor
import com.example.ui.theme.MonoFontFamily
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

    val summary = state.monthlyAnalytics
    val currency = state.profile?.currencyCode ?: "USD"
    var showExportDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            horizontal = VaultSpacing.ScreenHorizontal,
            vertical = VaultSpacing.ScreenVertical
        ),
        verticalArrangement = Arrangement.spacedBy(VaultSpacing.SectionGap)
    ) {
        // Month Selector
        item {
            VaultCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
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
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    ) {
                        Text(
                            text = LedgerFormatting.formatMonthLabel(summary.monthKey),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val deltaText = summary.momDeltaPct?.let { pct ->
                            val sign = if (pct >= 0) "+" else ""
                            "$sign${pct.roundToInt()}% vs prior month"
                        } ?: "${summary.transactionCount} transactions"
                        Text(
                            text = deltaText,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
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
                if (state.isLoadingSelectedMonth) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .testTag("analytics_month_loading_bar")
                    )
                }
            }
        }

        // KPI Metric Strip with equalized height
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(VaultSpacing.ElementGap)
            ) {
                MetricTile(
                    label = "Daily Average",
                    value = LedgerFormatting.formatCents(summary.dailyAverageCents, currency),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
                MetricTile(
                    label = "Month Projection",
                    value = LedgerFormatting.formatCents(summary.projectedMonthCents, currency),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                )
            }
        }

        // Category Distribution Donut Chart
        item {
            VaultCard {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    VaultSectionHeader(
                        title = "Category Breakdown",
                        trailing = {
                            VaultOutlinedButton(
                                text = "Export",
                                icon = Icons.Filled.IosShare,
                                onClick = { showExportDialog = true },
                                minHeight = 42.dp,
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
                                verticalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                SpendingDonutChart(
                                    slices = summary.categoryBreakdown,
                                    totalLabel = LedgerFormatting.formatCents(summary.totalSpentCents, currency),
                                    modifier = Modifier.size(136.dp)
                                )
                                CategoryLegendColumn(
                                    activeSlices = activeSlices,
                                    monthKey = summary.monthKey,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                SpendingDonutChart(
                                    slices = summary.categoryBreakdown,
                                    totalLabel = LedgerFormatting.formatCents(summary.totalSpentCents, currency),
                                    modifier = Modifier.size(132.dp)
                                )
                                CategoryLegendColumn(
                                    activeSlices = activeSlices,
                                    monthKey = summary.monthKey,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Daily Spending Velocity Bar Chart
        item {
            VaultCard {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Daily Spending Velocity",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    DailyVelocityBarChart(
                        points = summary.dailySeries,
                        barColor = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(118.dp)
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
        item {
            VaultSectionHeader(
                title = "Spending Categories",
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

            VaultCard(modifier = Modifier.testTag("category_card_${cat.id}")) {
                Column(
                    modifier = Modifier.padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = categoryIconFor(cat.iconKey),
                                contentDescription = cat.name,
                                tint = accent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = cat.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isUncategorized) {
                                    "${LedgerFormatting.formatCents(catAnalytics.spentCents, currency)} · Deleted category records"
                                } else {
                                    "${LedgerFormatting.formatCents(catAnalytics.spentCents, currency)} / ${LedgerFormatting.formatCents(cat.monthlyBudgetCents, currency)}"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (isUncategorized) {
                                    "${catAnalytics.transactionCount} tx · No budget cap"
                                } else {
                                    "${catAnalytics.transactionCount} tx · $pct% of cap"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (!isUncategorized && pct >= 100) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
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
                            progress = { catAnalytics.budgetUtilization.coerceIn(0f, 1f) },
                            color = if (pct >= 100) MaterialTheme.colorScheme.error else accent,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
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
            title = {
                Text(
                    text = "Export ${LedgerFormatting.formatMonthLabel(summary.monthKey)}",
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Choose a monthly statement format to generate and share privately from your device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    StatementExportFormat.entries.forEach { format ->
                        val icon = when (format) {
                            StatementExportFormat.PDF -> Icons.Filled.PictureAsPdf
                            StatementExportFormat.CSV -> Icons.Filled.TableChart
                            StatementExportFormat.TEXT -> Icons.Filled.Description
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showExportDialog = false
                                    onExportReport(format)
                                }
                                .testTag("export_format_${format.name.lowercase()}")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = format.label,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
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
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (activeSlices.isEmpty()) {
            Text(
                text = "No expenses logged in ${LedgerFormatting.formatMonthLabel(monthKey)} yet.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            activeSlices.forEach { item ->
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
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(parseHexColor(item.category.colorHex))
                        )
                        Text(
                            text = item.category.name,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "${(item.shareFraction * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    VaultCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            FittedAmountText(
                text = value,
                baseFontSize = 19.sp,
                minFontSize = 14.sp
            )
        }
    }
}

@Composable
private fun SpendingDonutChart(
    slices: List<CategoryAnalytics>,
    totalLabel: String,
    modifier: Modifier = Modifier
) {
    val emptyTrack = MaterialTheme.colorScheme.surfaceVariant
    val active = slices.filter { it.spentCents > 0L }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeWidth = 20.dp.toPx()
            val inset = strokeWidth / 2f
            val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
            val topLeft = Offset(inset, inset)

            if (active.isEmpty()) {
                drawArc(
                    color = emptyTrack,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth)
                )
            } else {
                var startAngle = -90f
                active.forEach { slice ->
                    val sweep = (slice.shareFraction * 360f).coerceAtLeast(4f)
                    drawArc(
                        color = parseHexColor(slice.category.colorHex),
                        startAngle = startAngle,
                        sweepAngle = (sweep - 2f).coerceAtLeast(2f),
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                    )
                    startAngle += sweep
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
                maxLines = 1,
                softWrap = false
            )
            FittedAmountText(
                text = totalLabel,
                baseFontSize = 14.sp,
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
    trackColor: Color,
    modifier: Modifier = Modifier
) {
    val maxAmount = (points.maxOfOrNull { it.amountCents } ?: 0L).coerceAtLeast(1L)

    Canvas(modifier = modifier) {
        if (points.isEmpty()) return@Canvas
        val gap = 3.dp.toPx()
        val barWidth = ((size.width - gap * (points.size - 1)) / points.size).coerceAtLeast(2.dp.toPx())
        points.forEachIndexed { idx, pt ->
            val x = idx * (barWidth + gap)
            drawRoundRect(
                color = trackColor,
                topLeft = Offset(x, 0f),
                size = Size(barWidth, size.height),
                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            )
            if (pt.amountCents > 0L) {
                val frac = (pt.amountCents.toFloat() / maxAmount.toFloat()).coerceIn(0.08f, 1f)
                val barHeight = size.height * frac
                drawRoundRect(
                    color = barColor,
                    topLeft = Offset(x, size.height - barHeight),
                    size = Size(barWidth, barHeight),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                )
            }
        }
    }
}
