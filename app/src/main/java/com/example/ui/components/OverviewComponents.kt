package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.LedgerFormatting
import com.example.ui.theme.VaultTheme

enum class OverviewSection {
    HOME,
    PLAN_AND_TOOLS
}

private data class QuickLauncherItem(
    val id: String,
    val label: String,
    val icon: ImageVector,
    val accent: Color,
    val isActive: Boolean = false,
    val badgeCount: Int = 0,
    val testTag: String,
    val onClick: () -> Unit
)

/**
 * Clean segmented switcher separating daily Home activity from Plan & Tools.
 */
@Composable
fun OverviewSectionSwitcher(
    selectedSection: OverviewSection,
    dueBillsCount: Int,
    onSelectSection: (OverviewSection) -> Unit,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = vaultColors.surfaceElevated,
        border = BorderStroke(1.dp, vaultColors.borderSubtle)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            OverviewSegmentPill(
                label = "Home",
                icon = Icons.Filled.Home,
                selected = selectedSection == OverviewSection.HOME,
                badgeCount = 0,
                onClick = { onSelectSection(OverviewSection.HOME) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("overview_segment_home")
            )
            OverviewSegmentPill(
                label = "Plan & Tools",
                icon = Icons.Filled.AccountBalanceWallet,
                selected = selectedSection == OverviewSection.PLAN_AND_TOOLS,
                badgeCount = dueBillsCount,
                onClick = { onSelectSection(OverviewSection.PLAN_AND_TOOLS) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("overview_segment_plan_tools")
            )
        }
    }
}

@Composable
private fun OverviewSegmentPill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    badgeCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colorScheme = MaterialTheme.colorScheme
    val containerColor = if (selected) colorScheme.surface else Color.Transparent
    val contentColor = if (selected) colorScheme.primary else colorScheme.onSurfaceVariant
    val border = if (selected) BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.28f)) else null

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = border,
        shadowElevation = if (selected && !VaultTheme.colors.isDark) 1.dp else 0.dp,
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(17.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) colorScheme.onSurface else contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (badgeCount > 0) {
                Spacer(modifier = Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(VaultTheme.colors.info.copy(alpha = 0.16f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = badgeCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = VaultTheme.colors.info
                    )
                }
            }
        }
    }
}

/**
 * Compact horizontal row of Quick Action launcher tiles on Home so secondary tools stay one tap away
 * without cluttering the Home scroll feed.
 */
@Composable
fun OverviewQuickActionsRow(
    isAiEntryExpanded: Boolean,
    dueBillsCount: Int,
    onLogIncomeClick: () -> Unit,
    onToggleAiEntry: () -> Unit,
    onOpenCsvImport: () -> Unit,
    onOpenFxConverter: () -> Unit,
    onOpenPlanAndTools: () -> Unit,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    val colorScheme = MaterialTheme.colorScheme
    val items = listOf(
        QuickLauncherItem(
            id = "income",
            label = "Add Income",
            icon = Icons.Filled.TrendingUp,
            accent = vaultColors.positive,
            testTag = "log_income_button",
            onClick = onLogIncomeClick
        ),
        QuickLauncherItem(
            id = "ai_entry",
            label = if (isAiEntryExpanded) "Hide AI" else "AI Entry",
            icon = Icons.Filled.AutoAwesome,
            accent = colorScheme.primary,
            isActive = isAiEntryExpanded,
            testTag = "overview_ai_entry_launcher",
            onClick = onToggleAiEntry
        ),
        QuickLauncherItem(
            id = "csv",
            label = "Import CSV",
            icon = Icons.Filled.UploadFile,
            accent = vaultColors.info,
            testTag = "overview_import_csv_button",
            onClick = onOpenCsvImport
        ),
        QuickLauncherItem(
            id = "fx",
            label = "FX Rates",
            icon = Icons.Filled.CurrencyExchange,
            accent = vaultColors.warning,
            testTag = "overview_fx_converter_button",
            onClick = onOpenFxConverter
        ),
        QuickLauncherItem(
            id = "plan",
            label = "Accounts & Goals",
            icon = Icons.Filled.AccountBalance,
            accent = colorScheme.primary,
            badgeCount = dueBillsCount,
            testTag = "overview_plan_tools_launcher",
            onClick = onOpenPlanAndTools
        )
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("overview_quick_actions"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = "Quick Actions",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = colorScheme.onSurfaceVariant
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(items, key = { it.id }) { item ->
                Surface(
                    onClick = item.onClick,
                    shape = RoundedCornerShape(16.dp),
                    color = if (item.isActive) {
                        item.accent.copy(alpha = 0.14f)
                    } else {
                        colorScheme.surface
                    },
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (item.isActive) item.accent.copy(alpha = 0.45f) else vaultColors.borderSubtle
                    ),
                    modifier = Modifier
                        .heightIn(min = 52.dp)
                        .widthIn(min = 96.dp)
                        .testTag(item.testTag)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(item.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = item.icon,
                                contentDescription = item.label,
                                tint = item.accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (item.badgeCount > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(vaultColors.info.copy(alpha = 0.18f))
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = item.badgeCount.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = vaultColors.info
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact urgent callout shown on Home only when recurring bills are currently due.
 */
@Composable
fun DueRecurringBillsCallout(
    dueCount: Int,
    totalDueCents: Long,
    currencyCode: String,
    onOpenPlanAndTools: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (dueCount <= 0) return
    val vaultColors = VaultTheme.colors

    VaultCard(
        accentBorder = vaultColors.info.copy(alpha = 0.45f),
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenPlanAndTools)
            .testTag("overview_due_bills_callout")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(VaultSpacing.CardPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.size(40.dp),
                shape = RoundedCornerShape(12.dp),
                color = vaultColors.infoContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Filled.Autorenew,
                        contentDescription = "Due recurring bills",
                        tint = vaultColors.info,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "$dueCount Recurring Bill${if (dueCount > 1) "s" else ""} Due",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${LedgerFormatting.formatCents(totalDueCents, currencyCode)} ready to log in Plan & Tools",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = "Open Plan & Tools",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Organized import and currency tools card inside the Plan & Tools sub-view.
 */
@Composable
fun PlanToolsUtilitiesCard(
    onOpenCsvImport: () -> Unit,
    onOpenFxConverter: () -> Unit,
    modifier: Modifier = Modifier
) {
    VaultCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            VaultSectionHeader(
                title = "Import & Currency Tools",
                subtitle = "Bring in bank statements or check FX conversions"
            )
            ResponsiveButtonPair(
                first = { btnModifier ->
                    VaultOutlinedButton(
                        text = "Import CSV",
                        icon = Icons.Filled.UploadFile,
                        onClick = onOpenCsvImport,
                        minHeight = 48.dp,
                        modifier = btnModifier.testTag("plan_import_csv_button")
                    )
                },
                second = { btnModifier ->
                    VaultOutlinedButton(
                        text = "FX Converter",
                        icon = Icons.Filled.CurrencyExchange,
                        onClick = onOpenFxConverter,
                        minHeight = 48.dp,
                        modifier = btnModifier.testTag("plan_fx_converter_button")
                    )
                }
            )
        }
    }
}
