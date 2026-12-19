package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.AccountBalanceSnapshot
import com.example.data.AccountType
import com.example.data.CashflowSummary
import com.example.data.FinancialAccount
import com.example.data.IncomeEntry
import com.example.data.LedgerFormatting
import com.example.data.SavingsGoal
import com.example.data.SavingsGoalPacing
import com.example.ui.theme.VaultTheme

private fun accountIconFor(type: AccountType): ImageVector = when (type) {
    AccountType.BANK -> Icons.Filled.AccountBalance
    AccountType.CASH -> Icons.Filled.Payments
    AccountType.CREDIT_CARD -> Icons.Filled.CreditCard
    AccountType.UPI_WALLET -> Icons.Filled.AccountBalanceWallet
    AccountType.SAVINGS -> Icons.Filled.Savings
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CashflowSummaryCard(
    summary: CashflowSummary,
    currencyCode: String,
    onLogIncomeClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    val metrics = VaultTheme.metrics
    val isPositiveNet = summary.netCashflowCents >= 0L

    VaultCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("cashflow_summary_card"),
        accentBorder = if (isPositiveNet) vaultColors.positive.copy(alpha = 0.28f) else MaterialTheme.colorScheme.error.copy(alpha = 0.32f)
    ) {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Filled.TrendingUp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = "Monthly Cashflow",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = summary.savingsRatePct?.let { "Savings rate · $it%" }
                                ?: "Log income to track savings rate",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                VaultTonalButton(
                    text = "+ Income",
                    onClick = onLogIncomeClick,
                    minHeight = 40.dp,
                    modifier = Modifier.testTag("log_income_button")
                )
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val stackTiles = maxWidth < 300.dp || metrics.fontScale > 1.25f
                if (stackTiles) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CashflowPillTile(
                            label = "Income",
                            amount = LedgerFormatting.formatCents(summary.monthlyIncomeCents, currencyCode),
                            accent = vaultColors.positive,
                            modifier = Modifier.fillMaxWidth()
                        )
                        CashflowPillTile(
                            label = "Net Cashflow",
                            amount = LedgerFormatting.formatSignedCents(summary.netCashflowCents, currencyCode),
                            accent = if (isPositiveNet) vaultColors.positive else MaterialTheme.colorScheme.error,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CashflowPillTile(
                            label = "Income",
                            amount = LedgerFormatting.formatCents(summary.monthlyIncomeCents, currencyCode),
                            accent = vaultColors.positive,
                            modifier = Modifier.weight(1f)
                        )
                        CashflowPillTile(
                            label = "Net Cashflow",
                            amount = LedgerFormatting.formatSignedCents(summary.netCashflowCents, currencyCode),
                            accent = if (isPositiveNet) vaultColors.positive else MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CashflowPillTile(
    label: String,
    amount: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = VaultTheme.colors.surfaceElevated,
        border = BorderStroke(1.dp, VaultTheme.colors.borderSubtle)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            FittedAmountText(
                text = amount,
                color = accent,
                baseFontSize = 17.sp,
                minFontSize = 13.sp
            )
        }
    }
}

@Composable
fun AccountsWalletStrip(
    balances: List<AccountBalanceSnapshot>,
    totalBalanceCents: Long,
    currencyCode: String,
    onAddAccountClick: () -> Unit,
    onEditAccount: (FinancialAccount) -> Unit,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        VaultSectionHeader(
            title = "Accounts & Wallets",
            subtitle = if (balances.isEmpty()) {
                "Bank, Cash, Credit Card & UPI balances"
            } else {
                "Total balance · ${LedgerFormatting.formatCents(totalBalanceCents, currencyCode)}"
            },
            trailing = {
                TextButton(
                    onClick = onAddAccountClick,
                    modifier = Modifier.testTag("add_account_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Account", fontWeight = FontWeight.SemiBold)
                }
            }
        )

        if (balances.isEmpty()) {
            VaultCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(VaultSpacing.CardPadding),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Track Balances Across Accounts",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Add Bank, UPI Wallet, Cash, or Credit Card accounts to reconcile net worth automatically.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    VaultOutlinedButton(
                        text = "Add",
                        onClick = onAddAccountClick,
                        minHeight = 40.dp
                    )
                }
            }
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(balances, key = { it.account.id }) { snap ->
                    val accent = parseHexColor(snap.account.colorHex)
                    VaultCard(
                        modifier = Modifier
                            .width(184.dp)
                            .clickable { onEditAccount(snap.account) }
                            .testTag("account_card_${snap.account.id}"),
                        accentBorder = accent.copy(alpha = 0.3f)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    modifier = Modifier.size(34.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    color = accent.copy(alpha = 0.14f)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = accountIconFor(snap.account.type),
                                            contentDescription = snap.account.type.label,
                                            tint = accent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = snap.account.type.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = snap.account.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            FittedAmountText(
                                text = LedgerFormatting.formatCents(snap.currentBalanceCents, currencyCode),
                                color = if (snap.currentBalanceCents >= 0L) vaultColors.positive else MaterialTheme.colorScheme.error,
                                baseFontSize = 17.sp,
                                minFontSize = 13.sp
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SavingsGoalsSection(
    pacings: List<SavingsGoalPacing>,
    currencyCode: String,
    onAddGoalClick: () -> Unit,
    onContributeGoal: (SavingsGoal) -> Unit,
    onEditGoal: (SavingsGoal) -> Unit,
    onDeleteGoal: (SavingsGoal) -> Unit,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        VaultSectionHeader(
            title = "Savings Goals & Sinking Funds",
            subtitle = "Target pacing & monthly contributions",
            trailing = {
                TextButton(
                    onClick = onAddGoalClick,
                    modifier = Modifier.testTag("add_savings_goal_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Goal", fontWeight = FontWeight.SemiBold)
                }
            }
        )

        if (pacings.isEmpty()) {
            VaultCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(VaultSpacing.CardPadding),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Set Your First Savings Goal",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Track Emergency Fund, Vacation, or New Phone with monthly pacing targets.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    VaultOutlinedButton(
                        text = "New",
                        onClick = onAddGoalClick,
                        minHeight = 40.dp
                    )
                }
            }
        } else {
            pacings.forEach { pacing ->
                val goal = pacing.goal
                val accent = parseHexColor(goal.colorHex)
                VaultCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("savings_goal_card_${goal.id}"),
                    accentBorder = accent.copy(alpha = 0.28f)
                ) {
                    Column(
                        modifier = Modifier.padding(VaultSpacing.CardPadding),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                modifier = Modifier.size(38.dp),
                                shape = RoundedCornerShape(11.dp),
                                color = accent.copy(alpha = 0.14f)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.Flag,
                                        contentDescription = goal.name,
                                        tint = accent,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = goal.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${LedgerFormatting.formatCents(goal.savedAmountCents, currencyCode)} of ${LedgerFormatting.formatCents(goal.targetAmountCents, currencyCode)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            VaultStatusBadge(
                                label = "${pacing.percentComplete}%",
                                tint = if (pacing.isCompleted) vaultColors.positive else accent
                            )
                        }

                        LinearProgressIndicator(
                            progress = { pacing.progressFraction },
                            color = if (pacing.isCompleted) vaultColors.positive else accent,
                            trackColor = vaultColors.surfaceElevated,
                            strokeCap = StrokeCap.Round,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(7.dp)
                                .clip(CircleShape)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (pacing.isCompleted) {
                                    "Goal reached!"
                                } else {
                                    "Pace: ${LedgerFormatting.formatCents(pacing.requiredMonthlyContributionCents, currencyCode)}/mo · ${pacing.monthsRemaining} mo left"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { onContributeGoal(goal) },
                                    modifier = Modifier.testTag("contribute_goal_${goal.id}")
                                ) {
                                    Text("+ Contribute", fontWeight = FontWeight.SemiBold)
                                }
                                IconButton(
                                    onClick = { onEditGoal(goal) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.Edit,
                                        contentDescription = "Edit goal",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { onDeleteGoal(goal) },
                                    modifier = Modifier.size(48.dp)
                                ) {
                                    Icon(
                                        Icons.Filled.DeleteOutline,
                                        contentDescription = "Delete goal",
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
}

@Composable
fun RecentIncomeSection(
    incomes: List<IncomeEntry>,
    accounts: List<FinancialAccount>,
    currencyCode: String,
    onEditIncome: (IncomeEntry) -> Unit,
    onDeleteIncome: (IncomeEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    if (incomes.isEmpty()) return
    val accountById = accounts.associateBy { it.id }
    val vaultColors = VaultTheme.colors

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        VaultSectionHeader(
            title = "Recent Income",
            subtitle = "Income & refunds",
            trailing = {
                VaultStatusBadge(
                    label = "${incomes.size}",
                    tint = vaultColors.positive
                )
            }
        )
        incomes.take(4).forEach { income ->
            val accountName = accountById[income.accountId]?.name
            VaultCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !income.decryptionError) { onEditIncome(income) }
                    .testTag("income_card_${income.id}")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = income.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = buildString {
                            append(income.source.label)
                            if (!accountName.isNullOrBlank()) append(" · $accountName")
                            append(" · ${LedgerFormatting.formatShortDate(income.occurredAtMs)}")
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (income.decryptionError) "Locked" else "+${LedgerFormatting.formatCents(income.amountCents, currencyCode)}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (income.decryptionError) MaterialTheme.colorScheme.error else vaultColors.positive
                    )
                    IconButton(
                        onClick = { onDeleteIncome(income) },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.Filled.DeleteOutline,
                            contentDescription = "Delete income",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
