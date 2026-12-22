package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CurrencyExchange
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.ai.AiFinancialCoachReport
import com.example.ai.NaturalLanguageEntryDraft
import com.example.ai.VaultAiFeatureConfig
import com.example.data.CsvImportPreview
import com.example.data.CurrencyConverter
import com.example.data.FinancialAccount
import com.example.data.LedgerFormatting
import com.example.data.SpendingCategory
import com.example.ui.theme.VaultTheme
import java.math.BigDecimal
import java.math.RoundingMode

@Composable
fun NaturalLanguageQuickEntryCard(
    isParsing: Boolean,
    parsedDraft: NaturalLanguageEntryDraft?,
    errorMessage: String?,
    homeCurrencyCode: String,
    customFxRates: Map<String, BigDecimal>,
    onParseText: (String) -> Unit,
    onConfirmDraft: (NaturalLanguageEntryDraft) -> Unit,
    onDismissDraft: () -> Unit,
    modifier: Modifier = Modifier,
    isAiAvailable: Boolean = VaultAiFeatureConfig.IS_CLOUD_AI_AVAILABLE
) {
    var inputText by remember { mutableStateOf("") }

    VaultCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ai_nl_quick_entry_card"),
        accentBorder = if (isAiAvailable) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
        } else {
            VaultTheme.colors.borderSubtle
        }
    ) {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = "AI Quick Entry",
                    tint = if (isAiAvailable) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "AI Smart Entry",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (!isAiAvailable) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = "Temporarily Unavailable",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = if (isAiAvailable) {
                            "Type naturally — e.g. \"Spent 450 on Swiggy via UPI\" or \"Received 1200 freelance\""
                        } else {
                            VaultAiFeatureConfig.TEMPORARILY_UNAVAILABLE_MESSAGE
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = inputText,
                    onValueChange = { if (isAiAvailable) inputText = it },
                    enabled = isAiAvailable,
                    placeholder = {
                        Text(if (isAiAvailable) "Spent ₹350 on Uber..." else "Temporarily unavailable")
                    },
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_nl_input")
                )
                Button(
                    onClick = {
                        if (isAiAvailable && inputText.isNotBlank() && !isParsing) {
                            onParseText(inputText)
                        }
                    },
                    enabled = isAiAvailable && inputText.isNotBlank() && !isParsing,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.testTag("ai_nl_parse_button")
                ) {
                    if (isParsing && isAiAvailable) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Text("Parse")
                    }
                }
            }

            if (isAiAvailable && !errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (parsedDraft != null) {
                val origDigits = LedgerFormatting.fractionDigitsFor(parsedDraft.currencyCode)
                val origMinor = BigDecimal.valueOf(parsedDraft.amountDecimal)
                    .movePointRight(origDigits)
                    .setScale(0, RoundingMode.HALF_UP)
                    .longValueExact()
                val homeMinor = CurrencyConverter.convertMinorUnits(
                    amountMinorUnits = origMinor,
                    fromCurrency = parsedDraft.currencyCode,
                    toCurrency = homeCurrencyCode,
                    customOverrides = customFxRates
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "${if (parsedDraft.entryKind == "INCOME") "Income" else "Expense"} · ${parsedDraft.titleOrMerchant}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        val amountLabel = if (parsedDraft.currencyCode != homeCurrencyCode) {
                            "${LedgerFormatting.formatCents(origMinor, parsedDraft.currencyCode)} → ${LedgerFormatting.formatCents(homeMinor, homeCurrencyCode)}"
                        } else {
                            LedgerFormatting.formatCents(homeMinor, homeCurrencyCode)
                        }
                        Text(
                            text = "Amount: $amountLabel",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        val meta = buildString {
                            if (parsedDraft.entryKind == "INCOME") {
                                append("Source: ${parsedDraft.suggestedIncomeSource}")
                            } else if (parsedDraft.suggestedCategoryName.isNotBlank()) {
                                append("Category: ${parsedDraft.suggestedCategoryName}")
                            }
                            if (parsedDraft.suggestedAccountName.isNotBlank()) {
                                append(" · ${parsedDraft.suggestedAccountName}")
                            }
                        }
                        if (meta.isNotBlank()) {
                            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    onConfirmDraft(parsedDraft)
                                    inputText = ""
                                },
                                modifier = Modifier.weight(1f).testTag("ai_nl_confirm_button")
                            ) {
                                Text("Save to Vault")
                            }
                            OutlinedButton(
                                onClick = onDismissDraft,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Dismiss")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AiFinancialCoachCard(
    report: AiFinancialCoachReport?,
    isLoading: Boolean,
    errorMessage: String?,
    onAnalyze: () -> Unit,
    modifier: Modifier = Modifier,
    isAiAvailable: Boolean = VaultAiFeatureConfig.IS_CLOUD_AI_AVAILABLE
) {
    VaultCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("ai_financial_coach_card"),
        accentBorder = if (isAiAvailable) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
        } else {
            VaultTheme.colors.borderSubtle
        },
        elevated = true
    ) {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = "AI Financial Coach",
                        tint = if (isAiAvailable) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "AI Financial Coach",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isAiAvailable) {
                                "Cashflow insights & anomaly detection"
                            } else {
                                "Temporarily Unavailable"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                        if (isAiAvailable && !isLoading) {
                            onAnalyze()
                        }
                    },
                    enabled = isAiAvailable && !isLoading,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("ai_coach_analyze_button")
                ) {
                    if (isLoading && isAiAvailable) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (report == null) "Analyze" else "Refresh")
                    }
                }
            }

            if (!isAiAvailable) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = VaultAiFeatureConfig.TEMPORARILY_UNAVAILABLE_MESSAGE,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            } else if (!errorMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (isAiAvailable && report == null && !isLoading) {
                Text(
                    text = "Tap Analyze to get a personalized financial health score, spending anomaly alerts, and concrete monthly savings tips based on your live cashflow.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (report != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = VaultTheme.colors.positiveContainer
                    ) {
                        Text(
                            text = "Score ${report.healthScore}/100",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = VaultTheme.colors.onPositiveContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                    Text(
                        text = report.headline,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (report.summary.isNotBlank()) {
                    Text(
                        text = report.summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (report.anomalyAlerts.isNotEmpty()) {
                    Text(
                        text = "Watchouts",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = VaultTheme.colors.warning
                    )
                    report.anomalyAlerts.forEach { alert ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                Icons.Filled.Warning,
                                contentDescription = null,
                                tint = VaultTheme.colors.warning,
                                modifier = Modifier.size(15.dp).padding(top = 2.dp)
                            )
                            Text(alert, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                if (report.savingsTips.isNotEmpty()) {
                    Text(
                        text = "Actionable Savings Tips",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = VaultTheme.colors.positive
                    )
                    report.savingsTips.forEach { tip ->
                        Text("• $tip", style = MaterialTheme.typography.bodySmall)
                    }
                }

                if (report.budgetAction.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, VaultTheme.colors.borderSubtle),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Next Step: ${report.budgetAction}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CsvImportPreviewDialog(
    preview: CsvImportPreview,
    categories: List<SpendingCategory>,
    accounts: List<FinancialAccount>,
    currencyCode: String,
    isImporting: Boolean,
    onDismiss: () -> Unit,
    onConfirmImport: (defaultCategoryId: String, defaultAccountId: String) -> Unit
) {
    var selectedCategoryId by remember(categories) { mutableStateOf(categories.firstOrNull()?.id.orEmpty()) }
    var selectedAccountId by remember(accounts) { mutableStateOf(accounts.firstOrNull()?.id.orEmpty()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.UploadFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Import CSV Statement", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Found ${preview.transactions.size} transactions (${preview.expenseCount} expenses, ${preview.incomeCount} credits). Skipped ${preview.skippedRows} rows.",
                    style = MaterialTheme.typography.bodySmall
                )
                preview.warnings.forEach { warning ->
                    Text(warning, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                if (categories.isNotEmpty()) {
                    Text("Default Expense Category", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        categories.take(6).forEach { cat ->
                            FilterChip(
                                selected = selectedCategoryId == cat.id,
                                onClick = { selectedCategoryId = cat.id },
                                label = { Text(cat.name) }
                            )
                        }
                    }
                }
                if (accounts.isNotEmpty()) {
                    Text("Target Account", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        accounts.filter { !it.archived }.forEach { acc ->
                            FilterChip(
                                selected = selectedAccountId == acc.id,
                                onClick = { selectedAccountId = acc.id },
                                label = { Text(acc.name) }
                            )
                        }
                    }
                }
                preview.transactions.take(5).forEach { tx ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = tx.titleOrMerchant,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = (if (tx.isIncome) "+" else "-") + LedgerFormatting.formatCents(tx.amountCents, currencyCode),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (tx.isIncome) VaultTheme.colors.positive else MaterialTheme.colorScheme.error
                        )
                    }
                }
                if (preview.transactions.size > 5) {
                    Text(
                        text = "+ ${preview.transactions.size - 5} more rows...",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirmImport(selectedCategoryId, selectedAccountId) },
                enabled = preview.transactions.isNotEmpty() && !isImporting,
                modifier = Modifier.testTag("confirm_csv_import_button")
            ) {
                Text(if (isImporting) "Importing..." else "Import All")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiCurrencyConverterDialog(
    homeCurrencyCode: String,
    customFxRates: Map<String, BigDecimal>,
    onSaveCustomRate: (currencyCode: String, unitsPerUsd: BigDecimal) -> Unit,
    onDismiss: () -> Unit
) {
    var fromCurrency by remember { mutableStateOf(if (homeCurrencyCode == "USD") "EUR" else "USD") }
    var toCurrency by remember { mutableStateOf(homeCurrencyCode) }
    var amountText by remember { mutableStateOf("100") }
    var overrideRateText by remember(fromCurrency, customFxRates) {
        mutableStateOf(
            CurrencyConverter.effectiveRates(customFxRates)[fromCurrency]
                ?.stripTrailingZeros()?.toPlainString() ?: "1"
        )
    }

    val fromMinor = LedgerFormatting.parseAmountToMinorUnits(amountText, fromCurrency, allowZero = true) ?: 0L
    val convertedMinor = CurrencyConverter.convertMinorUnits(fromMinor, fromCurrency, toCurrency, customFxRates)
    val unitRate = CurrencyConverter.rateBetween(fromCurrency, toCurrency, customFxRates)
        .setScale(4, RoundingMode.HALF_UP)

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.CurrencyExchange, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        title = { Text("Multi-Currency FX Converter", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Amount ($fromCurrency)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    shape = VaultInputShape,
                    colors = vaultTextFieldColors(),
                    modifier = Modifier.fillMaxWidth().testTag("fx_amount_input")
                )

                Text("From Currency", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CurrencyConverter.ALL_FX_CURRENCIES.forEach { code ->
                        FilterChip(
                            selected = fromCurrency == code,
                            onClick = { fromCurrency = code },
                            label = { Text(code) }
                        )
                    }
                }

                Text("To Currency", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CurrencyConverter.ALL_FX_CURRENCIES.forEach { code ->
                        FilterChip(
                            selected = toCurrency == code,
                            onClick = { toCurrency = code },
                            label = { Text(code) }
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = VaultTheme.colors.surfaceElevated,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = LedgerFormatting.formatCents(convertedMinor, toCurrency),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "1 $fromCurrency = $unitRate $toCurrency",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (fromCurrency != "USD") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = overrideRateText,
                            onValueChange = { overrideRateText = it },
                            label = { Text("Custom $fromCurrency per 1 USD") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = VaultInputShape,
                            colors = vaultTextFieldColors(),
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                val parsed = runCatching { BigDecimal(overrideRateText.trim()) }.getOrNull()
                                if (parsed != null && parsed > BigDecimal.ZERO) {
                                    onSaveCustomRate(fromCurrency, parsed)
                                }
                            }
                        ) {
                            Text("Set")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}
