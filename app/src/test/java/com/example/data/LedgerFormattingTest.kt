package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerFormattingTest {

    @Test
    fun `fractionDigitsFor returns zero for JPY and two for USD EUR INR`() {
        assertEquals(0, LedgerFormatting.fractionDigitsFor("JPY"))
        assertEquals(2, LedgerFormatting.fractionDigitsFor("USD"))
        assertEquals(2, LedgerFormatting.fractionDigitsFor("EUR"))
        assertEquals(2, LedgerFormatting.fractionDigitsFor("INR"))
        assertEquals(2, LedgerFormatting.fractionDigitsFor("UNKNOWN_CODE"))
    }

    @Test
    fun `parseAmountToMinorUnits parses exact BigDecimal amounts without float drift`() {
        assertEquals(1999L, LedgerFormatting.parseAmountToMinorUnits("19.99", "USD"))
        assertEquals(1L, LedgerFormatting.parseAmountToMinorUnits("0.01", "USD"))
        assertEquals(123456L, LedgerFormatting.parseAmountToMinorUnits("1,234.56", "USD"))
        assertEquals(1999L, LedgerFormatting.parseAmountToMinorUnits("$19.99", "USD"))
        // Half-up rounding when extra decimals are provided
        assertEquals(1006L, LedgerFormatting.parseAmountToMinorUnits("10.055", "USD"))
        // Zero-decimal currency (JPY): 1500 yen == 1500 minor units, NOT 150000
        assertEquals(1500L, LedgerFormatting.parseAmountToMinorUnits("1500", "JPY"))
        assertEquals(1501L, LedgerFormatting.parseAmountToMinorUnits("1500.5", "JPY"))
    }

    @Test
    fun `parseAmountToMinorUnits rejects invalid negative zero and out-of-bounds values`() {
        assertNull(LedgerFormatting.parseAmountToMinorUnits("", "USD"))
        assertNull(LedgerFormatting.parseAmountToMinorUnits("abc", "USD"))
        assertNull(LedgerFormatting.parseAmountToMinorUnits("-5.00", "USD"))
        assertNull(LedgerFormatting.parseAmountToMinorUnits("0", "USD", allowZero = false))
        assertEquals(0L, LedgerFormatting.parseAmountToMinorUnits("0", "USD", allowZero = true))
        // Exceeds Firestore max bound 1_000_000_000L
        assertNull(LedgerFormatting.parseAmountToMinorUnits("99999999.99", "USD"))
    }

    @Test
    fun `formatCents and formatSignedCents respect currency fraction digits`() {
        val usd = LedgerFormatting.formatCents(1999L, "USD")
        assertTrue("Expected 19.99 in formatted USD: $usd", usd.contains("19.99"))

        val jpy = LedgerFormatting.formatCents(1500L, "JPY")
        assertTrue("Expected 1,500 in formatted JPY: $jpy", jpy.contains("1,500"))
        assertTrue("JPY must not show fractional decimals: $jpy", !jpy.contains("."))

        val signedPos = LedgerFormatting.formatSignedCents(2500L, "USD")
        assertTrue("Expected leading + for positive signed value: $signedPos", signedPos.startsWith("+"))

        val signedNeg = LedgerFormatting.formatSignedCents(-2500L, "USD")
        assertTrue("Expected leading - for negative signed value: $signedNeg", signedNeg.startsWith("-"))

        val signedZero = LedgerFormatting.formatSignedCents(0L, "USD")
        assertTrue("Expected no + or - prefix for zero: $signedZero", !signedZero.startsWith("+") && !signedZero.startsWith("-"))
    }

    @Test
    fun `formatMinorUnitsForInput produces clean editable strings for 2-decimal and 0-decimal currencies`() {
        assertEquals("19.99", LedgerFormatting.formatMinorUnitsForInput(1999L, "USD"))
        assertEquals("2500", LedgerFormatting.formatMinorUnitsForInput(250_000L, "USD", stripZeroDecimals = true))
        assertEquals("2500.50", LedgerFormatting.formatMinorUnitsForInput(250_050L, "USD", stripZeroDecimals = true))
        assertEquals("1500", LedgerFormatting.formatMinorUnitsForInput(1500L, "JPY"))
    }

    @Test
    fun `shiftMonthKey and daysInMonth handle year boundaries and leap years`() {
        assertEquals("2025-12", LedgerFormatting.shiftMonthKey("2026-01", -1))
        assertEquals("2027-01", LedgerFormatting.shiftMonthKey("2026-12", 1))
        assertEquals(29, LedgerFormatting.daysInMonth("2024-02"))
        assertEquals(28, LedgerFormatting.daysInMonth("2026-02"))
        assertEquals(31, LedgerFormatting.daysInMonth("2026-12"))
        assertEquals(30, LedgerFormatting.daysInMonth("2026-04"))
    }
}
