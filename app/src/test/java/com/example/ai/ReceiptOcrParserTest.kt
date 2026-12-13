package com.example.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ReceiptOcrParserTest {

    private val defaultCategories = listOf(
        "Dining & Coffee",
        "Groceries",
        "Transit & Travel",
        "Health & Wellness",
        "Utilities & Bills",
        "Shopping"
    )

    @Test
    fun `parses US cafe receipt prioritizing grand total over subtotal, tax, tip, and change`() {
        val rawReceipt = """
            TAX INVOICE
            RECEIPT #98421
            Blue Bottle Coffee Roasters
            300 Webster St, Oakland CA
            Date: 2025-11-14
            Cappuccino Oat 6.50
            Almond Croissant 5.25
            Subtotal 11.75
            Sales Tax 1.06
            Tip 2.00
            GRAND TOTAL $14.81
            Visa Contactless **** 4421
            Cash Tendered 20.00
            Change 5.19
        """.trimIndent()

        val result = ReceiptOcrParser.parse(
            rawText = rawReceipt,
            availableCategoryNames = defaultCategories,
            fallbackCurrencyCode = "USD",
            nowMs = 1_700_000_000_000L
        )

        assertEquals("Blue Bottle Coffee Roasters", result.merchant)
        assertEquals(1481L, result.totalAmountCents)
        assertEquals("USD", result.detectedCurrencyCode)
        assertEquals("Dining & Coffee", result.suggestedCategoryName)
        assertEquals("Card", result.paymentMethod)
        assertEquals("2025-11-14", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(result.dateMs)))
        assertTrue(result.lineItems.any { it.contains("Cappuccino") })
        assertTrue(result.lineItems.any { it.contains("Croissant") })
        assertTrue(result.warnings.isEmpty())
    }

    @Test
    fun `parses Indian grocery receipt with INR symbol, DD-MM-YYYY date, and UPI payment`() {
        val rawReceipt = """
            WELCOME
            Fresh Basket Supermarket
            GSTIN: 29ABCDE1234F1Z5
            24/03/2026
            Organic Tomatoes 120.00
            Basmati Rice 5kg 645.50
            CGST 19.14
            SGST 19.14
            Net Payable ₹803.78
            Paid via UPI PhonePe
        """.trimIndent()

        val result = ReceiptOcrParser.parse(
            rawText = rawReceipt,
            availableCategoryNames = defaultCategories,
            fallbackCurrencyCode = "INR",
            nowMs = 1_700_000_000_000L
        )

        assertEquals("Fresh Basket Supermarket", result.merchant)
        assertEquals(80378L, result.totalAmountCents)
        assertEquals("INR", result.detectedCurrencyCode)
        assertEquals("Groceries", result.suggestedCategoryName)
        assertEquals("Bank Transfer", result.paymentMethod)
        assertEquals("2026-03-24", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(result.dateMs)))
        assertTrue(result.warnings.isEmpty())
    }

    @Test
    fun `parses split-line total label and JPY zero-decimal currency with currency mismatch warning`() {
        val rawReceipt = """
            Tokyo Metro Station Cafe
            Nov 8, 2025
            Matcha Latte 650
            TOTAL
            ¥1,250
            Cash
        """.trimIndent()

        val result = ReceiptOcrParser.parse(
            rawText = rawReceipt,
            availableCategoryNames = defaultCategories,
            fallbackCurrencyCode = "USD",
            nowMs = 1_700_000_000_000L
        )

        assertEquals("Tokyo Metro Station Cafe", result.merchant)
        assertEquals(1250L, result.totalAmountCents)
        assertEquals("JPY", result.detectedCurrencyCode)
        assertEquals("Cash", result.paymentMethod)
        assertEquals("2025-11-08", SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(result.dateMs)))
        assertTrue(result.warnings.any { it.contains("JPY") && it.contains("USD") })
    }

    @Test
    fun `surfaces explicit uncertainty warnings when receipt text is incomplete or unlabeled`() {
        val unclearReceipt = """
            123456789
            Item A 9.99
            Item B 24.50
        """.trimIndent()

        val result = ReceiptOcrParser.parse(
            rawText = unclearReceipt,
            availableCategoryNames = defaultCategories,
            fallbackCurrencyCode = "USD",
            nowMs = 1_700_000_000_000L
        )

        assertEquals(2450L, result.totalAmountCents)
        assertEquals(1_700_000_000_000L, result.dateMs)
        assertTrue(result.warnings.any { it.contains("estimated", ignoreCase = true) })
        assertTrue(result.warnings.any { it.contains("date", ignoreCase = true) })
    }

    @Test
    fun `handles completely empty OCR text gracefully with manual entry warnings`() {
        val result = ReceiptOcrParser.parse(
            rawText = "   \n\n  ",
            availableCategoryNames = defaultCategories,
            fallbackCurrencyCode = "USD",
            nowMs = 1_700_000_000_000L
        )

        assertEquals("", result.merchant)
        assertEquals(0L, result.totalAmountCents)
        assertEquals(0, result.rawTextLineCount)
        assertTrue(result.warnings.size >= 3)
    }
}
