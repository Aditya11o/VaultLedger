package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class CsvAndCurrencyTest {

    @Test
    fun parseCsv_handlesQuotedNarrationAndDebitCreditColumns() {
        val csv = """
            Date,Narration,Debit,Credit,Category
            2026-05-01,"Swiggy, Bangalore",450.50,,Food
            2026-05-02,"Acme Corp Salary",,85000.00,Income
            2026-05-03,"Blank Row",,,
        """.trimIndent()

        val preview = CsvStatementImporter.parseCsv(csv, currencyCode = "INR")
        assertEquals(2, preview.transactions.size)
        assertEquals(1, preview.skippedRows)
        assertEquals(1, preview.expenseCount)
        assertEquals(1, preview.incomeCount)

        val exp = preview.transactions[0]
        assertEquals("Swiggy, Bangalore", exp.titleOrMerchant)
        assertEquals(45_050L, exp.amountCents)
        assertFalse(exp.isIncome)

        val inc = preview.transactions[1]
        assertEquals("Acme Corp Salary", inc.titleOrMerchant)
        assertEquals(8_500_000L, inc.amountCents)
        assertTrue(inc.isIncome)
    }

    @Test
    fun currencyConverter_convertsMinorUnitsAndPersistsCustomRates() {
        val overrides = mapOf("INR" to BigDecimal("85.00"))
        val serialized = CurrencyConverter.serializeCustomRates(overrides)
        assertEquals("INR=85", serialized)
        val parsed = CurrencyConverter.parseCustomRates(serialized)
        assertEquals(BigDecimal("85"), parsed["INR"])

        // $10.00 USD -> ₹850.00 INR (85000 paise)
        val inrPaise = CurrencyConverter.convertMinorUnits(
            amountMinorUnits = 1_000L,
            fromCurrency = "USD",
            toCurrency = "INR",
            customOverrides = parsed
        )
        assertEquals(85_000L, inrPaise)

        // Same currency is identity
        assertEquals(1234L, CurrencyConverter.convertMinorUnits(1234L, "INR", "INR"))
    }
}
