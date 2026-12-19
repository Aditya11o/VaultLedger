package com.example.data

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.SimpleDateFormat
import java.util.Locale

data class ImportedCsvTransaction(
    val titleOrMerchant: String,
    val amountCents: Long,
    val isIncome: Boolean,
    val occurredAtMs: Long,
    val categoryHint: String = "",
    val note: String = ""
)

data class CsvImportPreview(
    val transactions: List<ImportedCsvTransaction>,
    val skippedRows: Int,
    val warnings: List<String> = emptyList()
) {
    val expenseCount: Int get() = transactions.count { !it.isIncome }
    val incomeCount: Int get() = transactions.count { it.isIncome }
}

/**
 * Pure-Kotlin RFC-4180 bank/card CSV statement parser supporting standard headers
 * (`Date`, `Description`/`Narration`/`Merchant`, `Amount`, or split `Debit`/`Credit` columns).
 */
object CsvStatementImporter {

    private val DATE_FORMATS = listOf(
        "yyyy-MM-dd",
        "dd/MM/yyyy",
        "MM/dd/yyyy",
        "dd-MM-yyyy",
        "dd MMM yyyy",
        "MMM d, yyyy",
        "yyyy/MM/dd"
    )

    fun parseCsv(
        rawCsv: String,
        currencyCode: String = "INR",
        fallbackTimeMs: Long = System.currentTimeMillis()
    ): CsvImportPreview {
        val lines = rawCsv
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (lines.size < 2) {
            return CsvImportPreview(
                transactions = emptyList(),
                skippedRows = 0,
                warnings = listOf("CSV file needs a header row and at least one transaction row.")
            )
        }

        val delimiter = detectDelimiter(lines.first())
        val headers = parseCsvLine(lines.first(), delimiter).map { it.trim().lowercase(Locale.US) }

        val dateIdx = findColumnIndex(headers, listOf("date", "txn date", "transaction date", "value date", "posted"))
        val descIdx = findColumnIndex(headers, listOf("description", "narration", "merchant", "particulars", "title", "payee", "memo"))
        val amountIdx = findColumnIndex(headers, listOf("amount", "txn amount", "value", "total"))
        val debitIdx = findColumnIndex(headers, listOf("debit", "withdrawal", "dr", "outflow"))
        val creditIdx = findColumnIndex(headers, listOf("credit", "deposit", "cr", "inflow"))
        val typeIdx = findColumnIndex(headers, listOf("type", "dr/cr", "direction", "kind"))
        val categoryIdx = findColumnIndex(headers, listOf("category", "tag"))

        if (descIdx < 0 || (amountIdx < 0 && debitIdx < 0 && creditIdx < 0)) {
            return CsvImportPreview(
                transactions = emptyList(),
                skippedRows = lines.size - 1,
                warnings = listOf("Could not detect Description and Amount (or Debit/Credit) columns.")
            )
        }

        val results = mutableListOf<ImportedCsvTransaction>()
        var skipped = 0

        for (i in 1 until lines.size) {
            val cols = parseCsvLine(lines[i], delimiter)
            val desc = cols.getOrNull(descIdx)?.trim().orEmpty()
            if (desc.isBlank()) {
                skipped++
                continue
            }

            val parsedAmountAndSign = resolveAmountAndIncomeFlag(
                cols = cols,
                amountIdx = amountIdx,
                debitIdx = debitIdx,
                creditIdx = creditIdx,
                typeIdx = typeIdx,
                currencyCode = currencyCode
            )
            if (parsedAmountAndSign == null || parsedAmountAndSign.first <= 0L) {
                skipped++
                continue
            }

            val dateStr = cols.getOrNull(dateIdx)?.trim().orEmpty()
            val occurredAtMs = parseDateMillis(dateStr) ?: fallbackTimeMs
            val categoryHint = cols.getOrNull(categoryIdx)?.trim().orEmpty()

            results.add(
                ImportedCsvTransaction(
                    titleOrMerchant = desc.take(80),
                    amountCents = parsedAmountAndSign.first,
                    isIncome = parsedAmountAndSign.second,
                    occurredAtMs = occurredAtMs,
                    categoryHint = categoryHint,
                    note = "Imported via CSV statement"
                )
            )
        }

        return CsvImportPreview(
            transactions = results,
            skippedRows = skipped
        )
    }

    private fun resolveAmountAndIncomeFlag(
        cols: List<String>,
        amountIdx: Int,
        debitIdx: Int,
        creditIdx: Int,
        typeIdx: Int,
        currencyCode: String
    ): Pair<Long, Boolean>? {
        val digits = LedgerFormatting.fractionDigitsFor(currencyCode)
        if (debitIdx >= 0 || creditIdx >= 0) {
            val debitVal = parseSignedDecimal(cols.getOrNull(debitIdx))
            val creditVal = parseSignedDecimal(cols.getOrNull(creditIdx))
            if (creditVal != null && creditVal.abs() > BigDecimal.ZERO) {
                return toMinorUnits(creditVal.abs(), digits) to true
            }
            if (debitVal != null && debitVal.abs() > BigDecimal.ZERO) {
                return toMinorUnits(debitVal.abs(), digits) to false
            }
        }
        val rawAmt = parseSignedDecimal(cols.getOrNull(amountIdx)) ?: return null
        val typeText = cols.getOrNull(typeIdx)?.trim()?.lowercase(Locale.US).orEmpty()
        val isIncome = when {
            typeText.contains("cr") || typeText.contains("credit") || typeText.contains("income") || typeText.contains("deposit") -> true
            typeText.contains("dr") || typeText.contains("debit") || typeText.contains("expense") || typeText.contains("withdrawal") -> false
            else -> rawAmt > BigDecimal.ZERO && cols.getOrNull(amountIdx)?.trim()?.startsWith("+") == true
        }
        val cents = toMinorUnits(rawAmt.abs(), digits)
        return cents to isIncome
    }

    private fun toMinorUnits(decimal: BigDecimal, fractionDigits: Int): Long {
        return decimal.movePointRight(fractionDigits)
            .setScale(0, RoundingMode.HALF_UP)
            .longValueExact()
            .coerceAtMost(LedgerFormatting.MAX_MINOR_UNITS)
    }

    private fun parseSignedDecimal(raw: String?): BigDecimal? {
        if (raw.isNullOrBlank()) return null
        val cleaned = raw.trim()
            .replace("$", "")
            .replace("₹", "")
            .replace("€", "")
            .replace("£", "")
            .replace("¥", "")
            .replace(",", "")
            .replace(" ", "")
        if (cleaned.isEmpty()) return null
        return runCatching { BigDecimal(cleaned) }.getOrNull()
    }

    private fun parseDateMillis(raw: String): Long? {
        if (raw.isBlank()) return null
        for (pattern in DATE_FORMATS) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }.parse(raw)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun findColumnIndex(headers: List<String>, candidates: List<String>): Int {
        candidates.forEach { cand ->
            val exact = headers.indexOfFirst { it == cand }
            if (exact >= 0) return exact
        }
        candidates.forEach { cand ->
            val partial = headers.indexOfFirst { it.contains(cand) }
            if (partial >= 0) return partial
        }
        return -1
    }

    private fun detectDelimiter(headerLine: String): Char {
        val commaCount = headerLine.count { it == ',' }
        val semiCount = headerLine.count { it == ';' }
        val tabCount = headerLine.count { it == '\t' }
        return when {
            tabCount > commaCount && tabCount > semiCount -> '\t'
            semiCount > commaCount -> ';'
            else -> ','
        }
    }

    internal fun parseCsvLine(line: String, delimiter: Char = ','): List<String> {
        val result = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    result.add(sb.toString())
                    sb.clear()
                }
                else -> sb.append(ch)
            }
            i++
        }
        result.add(sb.toString())
        return result
    }
}
