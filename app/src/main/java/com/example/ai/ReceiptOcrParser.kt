package com.example.ai

import com.example.data.LedgerFormatting
import com.example.data.ScannedReceiptResult
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Pure on-device receipt OCR text parser.
 * Converts raw lines returned by ML Kit Text Recognition into a structured [ScannedReceiptResult]
 * with explicit uncertainty warnings so the user can review and correct all fields before saving.
 * Never logs raw receipt text or sensitive financial details.
 */
object ReceiptOcrParser {

    private val BOILERPLATE_HEADER_PATTERNS = listOf(
        Regex("^(tax\\s+)?invoice$", RegexOption.IGNORE_CASE),
        Regex("^(sales\\s+|customer\\s+|store\\s+)?receipt$", RegexOption.IGNORE_CASE),
        Regex("^welcome(\\s+to)?$", RegexOption.IGNORE_CASE),
        Regex("^thank\\s+you.*$", RegexOption.IGNORE_CASE),
        Regex("^tel[:.\\s]?.*$", RegexOption.IGNORE_CASE),
        Regex("^phone[:.\\s]?.*$", RegexOption.IGNORE_CASE),
        Regex("^gst(in)?[:.\\s]?.*$", RegexOption.IGNORE_CASE),
        Regex("^vat[:.\\s]?.*$", RegexOption.IGNORE_CASE),
        Regex("^order\\s*#?\\s*\\d+.*$", RegexOption.IGNORE_CASE),
        Regex("^receipt\\s*#?\\s*\\d+.*$", RegexOption.IGNORE_CASE),
        Regex("^date[:.\\s]?.*$", RegexOption.IGNORE_CASE),
        Regex("^www\\..*$", RegexOption.IGNORE_CASE),
        Regex("^https?://.*$", RegexOption.IGNORE_CASE),
        Regex("^\\d+\\s+[a-z0-9\\s]+\\s+(st|street|ave|avenue|rd|road|blvd|ln|lane|dr|drive|way)\\b.*$", RegexOption.IGNORE_CASE)
    )

    private val TOTAL_PRIORITY_PATTERNS = listOf(
        Regex("\\b(grand\\s+total|total\\s+due|amount\\s+due|balance\\s+due|net\\s+payable|amount\\s+payable|total\\s+amount)\\b", RegexOption.IGNORE_CASE),
        Regex("\\b(total|to\\s+pay|charged)\\b", RegexOption.IGNORE_CASE)
    )

    private val NON_TOTAL_EXCLUSION_REGEX = Regex(
        "\\b(sub\\s*-?\\s*total|subtotal|tax|vat|gst|cgst|sgst|discount|savings|change|cash\\s+tendered|tendered|tip|gratuity|loyalty|points|qty|quantity|item\\s+count|total\\s+items|items\\s+sold)\\b",
        RegexOption.IGNORE_CASE
    )

    private val AMOUNT_TOKEN_REGEX = Regex(
        "(?:[$€£₹¥]|USD|EUR|GBP|INR|CAD|JPY|Rs\\.?)?\\s*(\\d{1,3}(?:,\\d{3})*(?:\\.\\d{1,2})?|\\d+(?:\\.\\d{1,2})?)",
        RegexOption.IGNORE_CASE
    )

    private val DECIMAL_AMOUNT_REGEX = Regex(
        "(?:[$€£₹¥]|USD|EUR|GBP|INR|CAD|JPY|Rs\\.?)?\\s*(\\d{1,3}(?:,\\d{3})*\\.\\d{2}|\\d+\\.\\d{2})(?!\\d)",
        RegexOption.IGNORE_CASE
    )

    private val ISO_DATE_REGEX = Regex("\\b(20\\d{2})[-/](0?[1-9]|1[0-2])[-/](0?[1-9]|[12]\\d|3[01])\\b")
    private val SLASH_DATE_REGEX = Regex("\\b(0?[1-9]|[12]\\d|3[01])[-/](0?[1-9]|[12]\\d|3[01])[-/](20\\d{2}|\\d{2})\\b")
    private val MONTH_NAME_DATE_REGEX = Regex(
        "\\b(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\\.?\\s+(\\d{1,2}),?\\s+(20\\d{2})\\b",
        RegexOption.IGNORE_CASE
    )
    private val DAY_MONTH_NAME_DATE_REGEX = Regex(
        "\\b(\\d{1,2})\\s+(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\\.?,?\\s+(20\\d{2})\\b",
        RegexOption.IGNORE_CASE
    )

    fun parse(
        rawText: String,
        availableCategoryNames: List<String>,
        fallbackCurrencyCode: String = "USD",
        nowMs: Long = System.currentTimeMillis()
    ): ScannedReceiptResult {
        val lines = rawText
            .lines()
            .map { it.trim().replace(Regex("\\s+"), " ") }
            .filter { it.isNotBlank() }

        val warnings = mutableListOf<String>()

        val detectedCurrency = detectCurrency(lines) ?: fallbackCurrencyCode
        if (detectedCurrency != fallbackCurrencyCode) {
            warnings.add(
                "Receipt currency detected as $detectedCurrency (vault default is $fallbackCurrencyCode). Please verify the amount."
            )
        }

        val merchant = extractMerchant(lines)
        val resolvedMerchant = if (merchant.isNullOrBlank()) {
            warnings.add("Merchant name could not be confidently detected. Please enter or verify it.")
            ""
        } else {
            merchant
        }

        val (totalMinorUnits, totalFromLabeledLine) = extractTotalMinorUnits(lines, detectedCurrency)
        if (totalMinorUnits <= 0L) {
            warnings.add("Total amount could not be detected. Please enter the total manually.")
        } else if (!totalFromLabeledLine) {
            warnings.add("Total amount was estimated from the largest receipt figure. Please verify before saving.")
        }

        val parsedDateMs = extractDateMs(lines)
        val resolvedDateMs = if (parsedDateMs != null) {
            parsedDateMs
        } else {
            warnings.add("Receipt date was not detected and defaulted to today.")
            nowMs
        }

        val paymentMethod = detectPaymentMethod(lines)
        val lineItems = extractLineItems(lines)
        val suggestedCategory = suggestCategory(
            merchant = resolvedMerchant,
            lines = lines,
            availableCategoryNames = availableCategoryNames
        )

        val notes = buildString {
            if (lineItems.isNotEmpty()) {
                append("On-device OCR (${lineItems.size} item${if (lineItems.size == 1) "" else "s"} detected)")
            } else {
                append("Scanned on-device via ML Kit OCR")
            }
        }

        return ScannedReceiptResult(
            merchant = resolvedMerchant.take(80),
            totalAmountCents = totalMinorUnits.coerceAtLeast(0L),
            dateMs = resolvedDateMs,
            suggestedCategoryName = suggestedCategory,
            paymentMethod = paymentMethod,
            notes = notes,
            lineItems = lineItems,
            detectedCurrencyCode = detectedCurrency,
            warnings = warnings,
            rawTextLineCount = lines.size
        )
    }

    internal fun detectCurrency(lines: List<String>): String? {
        val joined = lines.joinToString("\n")
        return when {
            joined.contains("₹") || Regex("\\b(INR|Rs\\.?|Rupees)\\b", RegexOption.IGNORE_CASE).containsMatchIn(joined) -> "INR"
            joined.contains("€") || Regex("\\bEUR\\b").containsMatchIn(joined) -> "EUR"
            joined.contains("£") || Regex("\\bGBP\\b").containsMatchIn(joined) -> "GBP"
            joined.contains("¥") || Regex("\\bJPY\\b").containsMatchIn(joined) -> "JPY"
            Regex("\\bCAD\\b|C\\$", RegexOption.IGNORE_CASE).containsMatchIn(joined) -> "CAD"
            joined.contains("$") || Regex("\\bUSD\\b").containsMatchIn(joined) -> "USD"
            else -> null
        }
    }

    internal fun extractMerchant(lines: List<String>): String? {
        val candidateWindow = lines.take(8)
        for (line in candidateWindow) {
            if (line.length < 2 || line.length > 64) continue
            if (!line.any { it.isLetter() }) continue
            val letterCount = line.count { it.isLetter() }
            val digitCount = line.count { it.isDigit() }
            if (letterCount < 2 || digitCount > letterCount) continue
            if (BOILERPLATE_HEADER_PATTERNS.any { it.matches(line) }) continue
            if (ISO_DATE_REGEX.containsMatchIn(line) || SLASH_DATE_REGEX.containsMatchIn(line)) continue
            if (DECIMAL_AMOUNT_REGEX.containsMatchIn(line)) continue
            return line.trim(' ', '-', '*', '=', '#', ':')
        }
        return null
    }

    internal fun extractTotalMinorUnits(lines: List<String>, currencyCode: String): Pair<Long, Boolean> {
        val fractionDigits = LedgerFormatting.fractionDigitsFor(currencyCode)

        // Pass 1 & 2: Explicit labeled total lines (scan bottom-to-top since receipts end with totals)
        for (pattern in TOTAL_PRIORITY_PATTERNS) {
            for (index in lines.indices.reversed()) {
                val line = lines[index]
                if (!pattern.containsMatchIn(line)) continue
                if (NON_TOTAL_EXCLUSION_REGEX.containsMatchIn(line)) continue

                val onSameLine = extractAmountsFromLine(line, currencyCode, fractionDigits).lastOrNull()
                if (onSameLine != null && onSameLine > 0L) {
                    return onSameLine to true
                }
                // Sometimes OCR splits label and amount onto the next line
                val nextLine = lines.getOrNull(index + 1)
                if (nextLine != null && !NON_TOTAL_EXCLUSION_REGEX.containsMatchIn(nextLine)) {
                    val onNextLine = extractAmountsFromLine(nextLine, currencyCode, fractionDigits).lastOrNull()
                    if (onNextLine != null && onNextLine > 0L) {
                        return onNextLine to true
                    }
                }
            }
        }

        // Fallback: largest plausible monetary amount on receipt
        val allCandidates = lines
            .filterNot { NON_TOTAL_EXCLUSION_REGEX.containsMatchIn(it) }
            .flatMap { line ->
                if (fractionDigits == 0) {
                    extractAmountsFromLine(line, currencyCode, fractionDigits)
                } else {
                    DECIMAL_AMOUNT_REGEX.findAll(line).mapNotNull { m ->
                        parseCleanedAmount(m.groupValues[1], currencyCode)
                    }.toList()
                }
            }
            .filter { it in 1L..100_000_000L }

        val bestFallback = allCandidates.maxOrNull() ?: 0L
        return bestFallback to false
    }

    private fun extractAmountsFromLine(
        line: String,
        currencyCode: String,
        fractionDigits: Int
    ): List<Long> {
        val regex = if (fractionDigits == 0) AMOUNT_TOKEN_REGEX else DECIMAL_AMOUNT_REGEX
        val primary = regex.findAll(line).mapNotNull { match ->
            parseCleanedAmount(match.groupValues[1], currencyCode)
        }.toList()
        if (primary.isNotEmpty()) return primary

        // Allow integer totals on labeled TOTAL lines (e.g. "TOTAL 450")
        return AMOUNT_TOKEN_REGEX.findAll(line).mapNotNull { match ->
            parseCleanedAmount(match.groupValues[1], currencyCode)
        }.toList()
    }

    private fun parseCleanedAmount(rawNumber: String, currencyCode: String): Long? {
        val cleaned = rawNumber.replace(",", "").trim()
        return LedgerFormatting.parseAmountToMinorUnits(cleaned, currencyCode, allowZero = false)
    }

    internal fun extractDateMs(lines: List<String>): Long? {
        for (line in lines) {
            ISO_DATE_REGEX.find(line)?.let { match ->
                val y = match.groupValues[1].toInt()
                val m = match.groupValues[2].toInt()
                val d = match.groupValues[3].toInt()
                parseYmdToMs(y, m, d)?.let { return it }
            }

            MONTH_NAME_DATE_REGEX.find(line)?.let { match ->
                val raw = "${match.groupValues[1].take(3)} ${match.groupValues[2]} ${match.groupValues[3]}"
                parsePattern(raw, "MMM d yyyy")?.let { return it }
            }

            DAY_MONTH_NAME_DATE_REGEX.find(line)?.let { match ->
                val raw = "${match.groupValues[1]} ${match.groupValues[2].take(3)} ${match.groupValues[3]}"
                parsePattern(raw, "d MMM yyyy")?.let { return it }
            }

            SLASH_DATE_REGEX.find(line)?.let { match ->
                val first = match.groupValues[1].toInt()
                val second = match.groupValues[2].toInt()
                val rawYear = match.groupValues[3].toInt()
                val year = if (rawYear < 100) 2000 + rawYear else rawYear
                // Disambiguate DD/MM/YYYY vs MM/DD/YYYY safely
                val (month, day) = when {
                    first > 12 && second in 1..12 -> second to first
                    second > 12 && first in 1..12 -> first to second
                    first in 1..12 && second in 1..31 -> first to second
                    else -> return@let
                }
                parseYmdToMs(year, month, day)?.let { return it }
            }
        }
        return null
    }

    private fun parseYmdToMs(year: Int, month: Int, day: Int): Long? {
        if (year !in 2000..2100 || month !in 1..12 || day !in 1..31) return null
        val formatted = "%04d-%02d-%02d".format(Locale.US, year, month, day)
        return parsePattern(formatted, "yyyy-MM-dd")
    }

    private fun parsePattern(value: String, pattern: String): Long? = runCatching {
        SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }.parse(value)?.time
    }.getOrNull()

    internal fun detectPaymentMethod(lines: List<String>): String {
        val joined = lines.joinToString(" ")
        return when {
            Regex("\\b(google\\s*pay|gpay)\\b", RegexOption.IGNORE_CASE).containsMatchIn(joined) -> "Google Pay"
            Regex("\\b(upi|bhim|phonepe|paytm|bank\\s+transfer|neft|imps)\\b", RegexOption.IGNORE_CASE).containsMatchIn(joined) -> "Bank Transfer"
            Regex("\\b(visa|mastercard|amex|debit|credit|card|tap|contactless|apple\\s*pay)\\b", RegexOption.IGNORE_CASE).containsMatchIn(joined) -> "Card"
            Regex("\\b(cash|change\\s+due|cash\\s+tendered)\\b", RegexOption.IGNORE_CASE).containsMatchIn(joined) -> "Cash"
            else -> "Card"
        }
    }

    internal fun extractLineItems(lines: List<String>): List<String> {
        val items = mutableListOf<String>()
        for (line in lines) {
            if (line.length < 4 || line.length > 80) continue
            if (NON_TOTAL_EXCLUSION_REGEX.containsMatchIn(line)) continue
            if (TOTAL_PRIORITY_PATTERNS.any { it.containsMatchIn(line) }) continue
            if (BOILERPLATE_HEADER_PATTERNS.any { it.matches(line) }) continue
            if (ISO_DATE_REGEX.containsMatchIn(line) || SLASH_DATE_REGEX.containsMatchIn(line)) continue

            val hasLetters = line.count { it.isLetter() } >= 2
            val hasPrice = DECIMAL_AMOUNT_REGEX.containsMatchIn(line)
            if (hasLetters && hasPrice) {
                items.add(line)
                if (items.size >= 12) break
            }
        }
        return items
    }

    internal fun suggestCategory(
        merchant: String,
        lines: List<String>,
        availableCategoryNames: List<String>
    ): String {
        if (availableCategoryNames.isEmpty()) return "Dining & Coffee"
        val haystack = (merchant + " " + lines.take(15).joinToString(" ")).lowercase(Locale.US)

        val keywordBuckets = listOf(
            listOf("coffee", "cafe", "espresso", "latte", "restaurant", "bistro", "kitchen", "grill", "pizza", "burger", "bakery", "diner", "sushi", "starbucks", "blue bottle") to listOf("dining", "coffee", "food", "restaurant"),
            listOf("grocery", "groceries", "market", "supermarket", "mart", "trader joe", "whole foods", "produce", "organic", "fresh", "walmart", "costco") to listOf("grocer", "market", "supermarket"),
            listOf("uber", "lyft", "taxi", "transit", "metro", "shell", "chevron", "exxon", "fuel", "gas station", "parking", "airline", "flight", "hotel") to listOf("transit", "travel", "transport", "commute"),
            listOf("pharmacy", "cvs", "walgreens", "clinic", "hospital", "medical", "dental", "doctor", "health", "wellness", "gym") to listOf("health", "medical", "wellness"),
            listOf("electric", "water", "internet", "broadband", "utility", "telecom", "verizon", "at&t", "comcast", "rent") to listOf("utilit", "bill", "home", "housing"),
            listOf("cinema", "movie", "theater", "concert", "spotify", "netflix", "gaming", "arcade", "ticket") to listOf("entertain", "leisure", "subscription"),
            listOf("target", "amazon", "apple store", "best buy", "apparel", "clothing", "mall", "store", "shop") to listOf("shop", "retail")
        )

        for ((keywords, targetCategoryHints) in keywordBuckets) {
            if (keywords.any { haystack.contains(it) }) {
                val match = availableCategoryNames.firstOrNull { cat ->
                    val lower = cat.lowercase(Locale.US)
                    targetCategoryHints.any { hint -> lower.contains(hint) }
                }
                if (match != null) return match
            }
        }
        return availableCategoryNames.first()
    }
}
