package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.ExpenseItem
import com.example.data.LedgerFormatting
import com.example.data.MonthlyTrendPoint
import com.example.data.SpendingCategory
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.VaultTheme
import kotlin.math.abs

/**
 * Interactive 6-month Income vs. Expenses vs. Net Savings trend chart.
 * Users can tap any month column to inspect its exact cashflow and savings rate.
 */
@Composable
fun SixMonthCashflowTrendCard(
    trends: List<MonthlyTrendPoint>,
    currencyCode: String,
    revealProgress: Float,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    var selectedIndex by remember(trends.map { it.monthKey }) {
        mutableIntStateOf((trends.lastIndex).coerceAtLeast(0))
    }
    val safeIndex = selectedIndex.coerceIn(0, (trends.lastIndex).coerceAtLeast(0))
    val activePoint = trends.getOrNull(safeIndex)

    val incomeColor = vaultColors.positive
    val expenseColor = MaterialTheme.colorScheme.error
    val savingsLineColor = vaultColors.info
    val gridColor = vaultColors.borderSubtle
    val selectionFill = MaterialTheme.colorScheme.primary.copy(alpha = 0.09f)

    VaultCard(modifier = modifier.testTag("analytics_six_month_trend_card")) {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VaultSectionHeader(
                title = "6-Month Cashflow Trend",
                subtitle = "Tap any month to compare income, spending & savings"
            )

            // Compact inline legend
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TrendLegendItem(label = "Income", color = incomeColor)
                TrendLegendItem(label = "Expenses", color = expenseColor)
                TrendLegendItem(label = "Net Savings", color = savingsLineColor, isLine = true)
            }

            if (trends.isEmpty() || trends.all { it.incomeCents == 0L && it.expenseCents == 0L }) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = vaultColors.surfaceElevated,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Log income and expenses over time to track your 6-month cashflow and savings rate.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 20.dp)
                    )
                }
            } else {
                val maxMag = remember(trends) {
                    trends.maxOf {
                        maxOf(it.incomeCents, it.expenseCents, abs(it.netSavingsCents))
                    }.coerceAtLeast(1L)
                }

                // Selected month summary strip
                if (activePoint != null) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = vaultColors.surfaceElevated,
                        border = BorderStroke(1.dp, vaultColors.borderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = LedgerFormatting.formatMonthLabel(activePoint.monthKey),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold
                                )
                                activePoint.savingsRatePct?.let { rate ->
                                    VaultStatusBadge(
                                        label = "${if (rate >= 0) "+" else ""}$rate% saved",
                                        tint = if (rate >= 0) incomeColor else expenseColor
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TrendMiniStat(
                                    label = "Income",
                                    value = LedgerFormatting.formatCents(activePoint.incomeCents, currencyCode),
                                    tint = incomeColor,
                                    modifier = Modifier.weight(1f)
                                )
                                TrendMiniStat(
                                    label = "Spent",
                                    value = LedgerFormatting.formatCents(activePoint.expenseCents, currencyCode),
                                    tint = expenseColor,
                                    modifier = Modifier.weight(1f)
                                )
                                TrendMiniStat(
                                    label = "Net",
                                    value = LedgerFormatting.formatSignedCents(activePoint.netSavingsCents, currencyCode),
                                    tint = if (activePoint.netSavingsCents >= 0L) savingsLineColor else expenseColor,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                // Grouped bar + savings line Canvas with tap hit-testing
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(156.dp)
                        .pointerInput(trends.size) {
                            detectTapGestures { offset ->
                                if (trends.isNotEmpty() && size.width > 0) {
                                    val idx = ((offset.x / size.width.toFloat()) * trends.size)
                                        .toInt()
                                        .coerceIn(0, trends.lastIndex)
                                    selectedIndex = idx
                                }
                            }
                        }
                        .testTag("six_month_trend_canvas")
                ) {
                    if (size.width <= 0f || size.height <= 0f || trends.isEmpty()) return@Canvas
                    val chartBottom = size.height - 6.dp.toPx()
                    val chartTop = 10.dp.toPx()
                    val usableHeight = (chartBottom - chartTop).coerceAtLeast(1f)
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)

                    listOf(0.25f, 0.5f, 0.75f).forEach { frac ->
                        val y = chartTop + usableHeight * frac
                        drawLine(
                            color = gridColor.copy(alpha = 0.6f),
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = dashEffect
                        )
                    }

                    val slotWidth = size.width / trends.size.toFloat()
                    val barGap = 4.dp.toPx()
                    val barWidth = ((slotWidth * 0.62f) - barGap).div(2f).coerceIn(6.dp.toPx(), 16.dp.toPx())
                    val linePoints = mutableListOf<Offset>()

                    trends.forEachIndexed { idx, pt ->
                        val slotStart = idx * slotWidth
                        val centerX = slotStart + slotWidth / 2f

                        if (idx == safeIndex) {
                            drawRoundRect(
                                color = selectionFill,
                                topLeft = Offset(slotStart + 2.dp.toPx(), 2.dp.toPx()),
                                size = Size(slotWidth - 4.dp.toPx(), size.height - 4.dp.toPx()),
                                cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx())
                            )
                        }

                        // Income bar
                        val incFrac = (pt.incomeCents.toFloat() / maxMag.toFloat()).coerceIn(0f, 1f)
                        val incH = usableHeight * incFrac * revealProgress
                        if (incH > 1f) {
                            drawRoundRect(
                                color = incomeColor.copy(alpha = if (idx == safeIndex) 0.96f else 0.7f),
                                topLeft = Offset(centerX - barGap / 2f - barWidth, chartBottom - incH),
                                size = Size(barWidth, incH),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )
                        }

                        // Expense bar
                        val expFrac = (pt.expenseCents.toFloat() / maxMag.toFloat()).coerceIn(0f, 1f)
                        val expH = usableHeight * expFrac * revealProgress
                        if (expH > 1f) {
                            drawRoundRect(
                                color = expenseColor.copy(alpha = if (idx == safeIndex) 0.96f else 0.68f),
                                topLeft = Offset(centerX + barGap / 2f, chartBottom - expH),
                                size = Size(barWidth, expH),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )
                        }

                        // Net savings overlay point (clamped cleanly inside plot bounds)
                        val netClamped = pt.netSavingsCents.coerceAtLeast(0L)
                        val netFrac = (netClamped.toFloat() / maxMag.toFloat()).coerceIn(0f, 1f)
                        val netY = chartBottom - (usableHeight * netFrac * revealProgress)
                        linePoints.add(Offset(centerX, netY))
                    }

                    // Smooth polyline for Net Savings
                    if (linePoints.size >= 2) {
                        val path = Path().apply {
                            moveTo(linePoints.first().x, linePoints.first().y)
                            for (i in 1 until linePoints.size) {
                                lineTo(linePoints[i].x, linePoints[i].y)
                            }
                        }
                        drawPath(
                            path = path,
                            color = savingsLineColor,
                            style = Stroke(
                                width = 2.5.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }
                    linePoints.forEachIndexed { idx, pt ->
                        drawCircle(
                            color = if (idx == safeIndex) savingsLineColor else savingsLineColor.copy(alpha = 0.85f),
                            radius = if (idx == safeIndex) 5.dp.toPx() else 3.5.dp.toPx(),
                            center = pt
                        )
                        drawCircle(
                            color = Color.White,
                            radius = if (idx == safeIndex) 2.2.dp.toPx() else 1.4.dp.toPx(),
                            center = pt
                        )
                    }
                }

                // Tappable month labels row with 48.dp touch target height
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    trends.forEachIndexed { idx, pt ->
                        val isSelected = idx == safeIndex
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { selectedIndex = idx }
                        ) {
                            Text(
                                text = pt.shortLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrendLegendItem(
    label: String,
    color: Color,
    isLine: Boolean = false
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (isLine) {
            Box(
                modifier = Modifier
                    .width(14.dp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(color)
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TrendMiniStat(
    label: String,
    value: String,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            fontFamily = MonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Interactive drill-down bottom sheet displayed when tapping a Donut category slice
 * or a Daily Velocity bar in AnalyticsScreen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsDrillDownSheet(
    title: String,
    subtitle: String,
    expenses: List<ExpenseItem>,
    categoriesById: Map<String, SpendingCategory>,
    currencyCode: String,
    accentColor: Color,
    onEditExpense: ((ExpenseItem) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val vaultColors = VaultTheme.colors
    val totalCents = remember(expenses) { expenses.filter { !it.decryptionError }.sumOf { it.amountCents } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        modifier = Modifier.testTag("analytics_drilldown_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = accentColor.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = LedgerFormatting.formatCents(totalCents, currencyCode),
                        style = MaterialTheme.typography.titleSmall,
                        fontFamily = MonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }

            HorizontalDivider(color = vaultColors.borderSubtle)

            if (expenses.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.ReceiptLong,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        text = "No matching transactions found",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(expenses.sortedByDescending { it.occurredAtMs }, key = { it.id }) { item ->
                        val cat = categoriesById[item.categoryId]
                        val catColor = parseHexColor(cat?.colorHex ?: "#94A3B8")
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = vaultColors.surfaceElevated,
                            border = BorderStroke(1.dp, vaultColors.borderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (onEditExpense != null && !item.decryptionError) {
                                        Modifier.clickable { onEditExpense(item) }
                                    } else {
                                        Modifier
                                    }
                                )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = catColor.copy(alpha = 0.14f),
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = categoryIconFor(cat?.iconKey ?: "category"),
                                            contentDescription = cat?.name ?: "Expense",
                                            tint = catColor,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = if (item.decryptionError) "Locked entry" else item.merchant.ifBlank { cat?.name ?: "Expense" },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = buildString {
                                            append(LedgerFormatting.formatShortDate(item.occurredAtMs))
                                            if (item.paymentMethod.isNotBlank()) append(" · ${item.paymentMethod}")
                                            if (cat != null) append(" · ${cat.name}")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                FittedAmountText(
                                    text = if (item.decryptionError) "Locked" else LedgerFormatting.formatCents(item.amountCents, currencyCode),
                                    color = if (item.decryptionError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                    baseFontSize = 14.sp,
                                    minFontSize = 11.sp
                                )
                                if (onEditExpense != null && !item.decryptionError) {
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = "Edit transaction",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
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
}
