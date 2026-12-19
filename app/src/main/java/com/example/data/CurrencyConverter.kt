package com.example.data

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode
import java.util.Locale

/**
 * Deterministic BigDecimal Multi-Currency FX Engine.
 * Stores reference units per 1 USD and supports user-editable rate overrides persisted in DataStore.
 */
object CurrencyConverter {

    val ALL_FX_CURRENCIES: List<String> = listOf(
        "INR", "USD", "EUR", "GBP", "CAD", "JPY", "AUD", "SGD", "AED"
    )

    // Reference mid-market units per 1 USD (user-overridable anytime)
    val DEFAULT_RATES_PER_USD: Map<String, BigDecimal> = mapOf(
        "USD" to BigDecimal("1.00"),
        "INR" to BigDecimal("84.50"),
        "EUR" to BigDecimal("0.92"),
        "GBP" to BigDecimal("0.79"),
        "CAD" to BigDecimal("1.38"),
        "JPY" to BigDecimal("153.00"),
        "AUD" to BigDecimal("1.52"),
        "SGD" to BigDecimal("1.34"),
        "AED" to BigDecimal("3.67")
    )

    fun parseCustomRates(raw: String): Map<String, BigDecimal> {
        if (raw.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, BigDecimal>()
        raw.split(';').forEach { entry ->
            val parts = entry.split('=')
            if (parts.size == 2) {
                val code = parts[0].trim().uppercase(Locale.US)
                val value = runCatching { BigDecimal(parts[1].trim()) }.getOrNull()
                if (code.length == 3 && value != null && value > BigDecimal.ZERO) {
                    result[code] = value
                }
            }
        }
        return result
    }

    fun serializeCustomRates(rates: Map<String, BigDecimal>): String {
        return rates.entries
            .filter { it.key.length == 3 && it.value > BigDecimal.ZERO }
            .joinToString(";") { (k, v) -> "${k.uppercase(Locale.US)}=${v.stripTrailingZeros().toPlainString()}" }
    }

    fun effectiveRates(customOverrides: Map<String, BigDecimal> = emptyMap()): Map<String, BigDecimal> {
        val merged = LinkedHashMap(DEFAULT_RATES_PER_USD)
        customOverrides.forEach { (k, v) ->
            if (v > BigDecimal.ZERO) merged[k.uppercase(Locale.US)] = v
        }
        return merged
    }

    /**
     * Computes exchange rate for 1 unit of [fromCurrency] in [toCurrency].
     */
    fun rateBetween(
        fromCurrency: String,
        toCurrency: String,
        customOverrides: Map<String, BigDecimal> = emptyMap()
    ): BigDecimal {
        val from = fromCurrency.trim().uppercase(Locale.US)
        val to = toCurrency.trim().uppercase(Locale.US)
        if (from == to) return BigDecimal.ONE
        val rates = effectiveRates(customOverrides)
        val fromPerUsd = rates[from] ?: BigDecimal.ONE
        val toPerUsd = rates[to] ?: BigDecimal.ONE
        return toPerUsd.divide(fromPerUsd, MathContext.DECIMAL64)
    }

    /**
     * Converts integer minor units from [fromCurrency] to [toCurrency] respecting ISO 4217 fraction digits.
     */
    fun convertMinorUnits(
        amountMinorUnits: Long,
        fromCurrency: String,
        toCurrency: String,
        customOverrides: Map<String, BigDecimal> = emptyMap()
    ): Long {
        if (amountMinorUnits == 0L) return 0L
        val from = fromCurrency.trim().uppercase(Locale.US)
        val to = toCurrency.trim().uppercase(Locale.US)
        if (from == to) return amountMinorUnits

        val fromDigits = LedgerFormatting.fractionDigitsFor(from)
        val toDigits = LedgerFormatting.fractionDigitsFor(to)
        val fromMajor = BigDecimal.valueOf(amountMinorUnits, fromDigits)
        val rate = rateBetween(from, to, customOverrides)
        val toMajor = fromMajor.multiply(rate, MathContext.DECIMAL64)
        return toMajor.movePointRight(toDigits)
            .setScale(0, RoundingMode.HALF_UP)
            .longValueExact()
            .coerceIn(-LedgerFormatting.MAX_MINOR_UNITS, LedgerFormatting.MAX_MINOR_UNITS)
    }
}
