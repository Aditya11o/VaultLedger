package com.example.ui.animation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VaultLottieAssetsTest {

    private val expectedRawFiles = listOf(
        "lottie_success_check.json",
        "lottie_vault_shield.json",
        "lottie_biometric_fingerprint.json",
        "lottie_receipt_scan.json",
        "lottie_cloud_sync.json",
        "lottie_offline_status.json",
        "lottie_empty_ledger.json",
        "lottie_empty_analytics.json",
        "lottie_error_alert.json"
    )

    private fun resolveRawDir(): File {
        val candidates = listOf(
            File("src/main/res/raw"),
            File("app/src/main/res/raw")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate res/raw directory from ${File(".").absolutePath}")
    }

    @Test
    fun allBundledLottieAssetsAreValidLightweightOfflineCompositions() {
        val rawDir = resolveRawDir()

        expectedRawFiles.forEach { fileName ->
            val file = File(rawDir, fileName)
            assertTrue("Missing Lottie asset: $fileName", file.exists())
            assertTrue(
                "Lottie asset too large (>10KB): $fileName (${file.length()} bytes)",
                file.length() in 100L..10_240L
            )

            val rawJson = file.readText()
            assertFalse(
                "Asset $fileName must not reference remote URLs",
                rawJson.contains("http://") || rawJson.contains("https://")
            )

            @Suppress("UNCHECKED_CAST")
            val root = SimpleJsonParser(rawJson).parse() as? Map<String, Any?>
                ?: error("Asset $fileName root must be a JSON object")

            val version = root["v"] as? String ?: ""
            val frameRate = (root["fr"] as? Number)?.toDouble() ?: 0.0
            val inPoint = (root["ip"] as? Number)?.toDouble() ?: 0.0
            val outPoint = (root["op"] as? Number)?.toDouble() ?: 0.0
            val width = (root["w"] as? Number)?.toInt() ?: 0
            val height = (root["h"] as? Number)?.toInt() ?: 0
            val layers = root["layers"] as? List<*>

            assertTrue("Asset $fileName missing Bodymovin version", version.isNotBlank())
            assertTrue("Asset $fileName frame rate must be positive", frameRate > 0.0)
            assertTrue("Asset $fileName outPoint ($outPoint) must exceed inPoint ($inPoint)", outPoint > inPoint)
            assertTrue("Asset $fileName dimensions must be positive (${width}x${height})", width > 0 && height > 0)
            assertTrue("Asset $fileName must declare at least one vector layer", (layers?.size ?: 0) > 0)
        }
    }

    @Test
    fun vaultLottieAssetEnumCoversAllBundledAssetsWithSafeReducedMotionProgress() {
        assertEquals(expectedRawFiles.size, VaultLottieAsset.entries.size)
        VaultLottieAsset.entries.forEach { asset ->
            assertTrue("Resource id must be non-zero for $asset", asset.resId != 0)
            assertTrue("Speed must be positive for $asset", asset.defaultSpeed > 0f)
            assertTrue(
                "reducedMotionProgress must be within [0f, 1f] for $asset",
                asset.reducedMotionProgress in 0f..1f
            )
        }
    }

    @Test
    fun motionClassifierIdentifiesSuccessErrorAndNeutralVaultMessages() {
        assertEquals(VaultFeedbackTone.SUCCESS, VaultMotionClassifier.classifyMessage("Expense saved and encrypted."))
        assertEquals(VaultFeedbackTone.SUCCESS, VaultMotionClassifier.classifyMessage("Friend request accepted."))
        assertEquals(VaultFeedbackTone.SUCCESS, VaultMotionClassifier.classifyMessage("All splits settled with Rahul."))
        assertEquals(VaultFeedbackTone.SUCCESS, VaultMotionClassifier.classifyMessage("Recovery key backed up to cloud."))

        assertEquals(VaultFeedbackTone.ERROR, VaultMotionClassifier.classifyMessage("Sign-in failed. Please try again."))
        assertEquals(VaultFeedbackTone.ERROR, VaultMotionClassifier.classifyMessage("Vault key is locked — restore required."))
        assertEquals(VaultFeedbackTone.ERROR, VaultMotionClassifier.classifyMessage("Unable to decrypt receipt image."))

        assertEquals(VaultFeedbackTone.NEUTRAL, VaultMotionClassifier.classifyMessage("Checking due reminders..."))
    }

    /**
     * Strict zero-dependency RFC-8259 JSON parser for pure-JVM verification of bundled res/raw Lottie assets.
     */
    private class SimpleJsonParser(private val input: String) {
        private var pos = 0

        fun parse(): Any? {
            skipWhitespace()
            val value = parseValue()
            skipWhitespace()
            if (pos != input.length) error("Unexpected trailing characters at index $pos")
            return value
        }

        private fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= input.length) error("Unexpected end of JSON")
            return when (input[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> expectLiteral("true", true)
                'f' -> expectLiteral("false", false)
                'n' -> expectLiteral("null", null)
                '-', in '0'..'9' -> parseNumber()
                else -> error("Unexpected character '${input[pos]}' at index $pos")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < input.length && input[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                if (pos >= input.length || input[pos] != ':') error("Expected ':' at index $pos")
                pos++
                map[key] = parseValue()
                skipWhitespace()
                if (pos >= input.length) error("Unterminated object")
                when (input[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return map
                    }
                    else -> error("Expected ',' or '}' at index $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (pos < input.length && input[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                if (pos >= input.length) error("Unterminated array")
                when (input[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return list
                    }
                    else -> error("Expected ',' or ']' at index $pos")
                }
            }
        }

        private fun parseString(): String {
            if (input[pos] != '"') error("Expected '\"' at index $pos")
            pos++
            val sb = StringBuilder()
            while (pos < input.length) {
                val c = input[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= input.length) error("Unterminated escape")
                        when (val esc = input[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = input.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> error("Invalid escape '\\$esc'")
                        }
                    }
                    else -> sb.append(c)
                }
            }
            error("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (input[pos] == '-') pos++
            while (pos < input.length && input[pos] in '0'..'9') pos++
            var isFloat = false
            if (pos < input.length && input[pos] == '.') {
                isFloat = true
                pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            if (pos < input.length && (input[pos] == 'e' || input[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < input.length && (input[pos] == '+' || input[pos] == '-')) pos++
                while (pos < input.length && input[pos] in '0'..'9') pos++
            }
            val token = input.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLong()
        }

        private fun <T> expectLiteral(literal: String, value: T): T {
            if (!input.startsWith(literal, pos)) error("Expected '$literal' at index $pos")
            pos += literal.length
            return value
        }

        private fun skipWhitespace() {
            while (pos < input.length && input[pos] in charArrayOf(' ', '\t', '\r', '\n')) {
                pos++
            }
        }
    }
}
