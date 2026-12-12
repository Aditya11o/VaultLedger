package com.example.friends

import java.util.Locale

data class CountryCallingCode(
    val isoCode: String,
    val label: String,
    val dialCode: String
)

sealed interface PhoneNormalizationResult {
    data class Valid(val e164: String) : PhoneNormalizationResult
    data class Invalid(val reason: String) : PhoneNormalizationResult
}

/**
 * Normalizes international mobile numbers into strict ITU-T E.164 format (`+<country><subscriber>`).
 * Supports India (+91) cleanly alongside global country calling codes without hardcoding a single region.
 */
object PhoneNumberNormalizer {

    val supportedCountries: List<CountryCallingCode> = listOf(
        CountryCallingCode("IN", "India (+91)", "+91"),
        CountryCallingCode("US", "United States (+1)", "+1"),
        CountryCallingCode("GB", "United Kingdom (+44)", "+44"),
        CountryCallingCode("CA", "Canada (+1)", "+1"),
        CountryCallingCode("AU", "Australia (+61)", "+61"),
        CountryCallingCode("SG", "Singapore (+65)", "+65"),
        CountryCallingCode("AE", "UAE (+971)", "+971"),
        CountryCallingCode("DE", "Germany (+49)", "+49"),
        CountryCallingCode("JP", "Japan (+81)", "+81")
    )

    private val E164_REGEX = Regex("^\\+[1-9][0-9]{7,14}$")
    private val INDIA_MOBILE_REGEX = Regex("^\\+91[6-9][0-9]{9}$")

    /**
     * Normalizes [rawInput] into E.164 using [defaultDialCode] (e.g. "+91", "+1") when the caller
     * enters a national number without an explicit `+` or `00` international prefix.
     */
    fun normalize(
        rawInput: String,
        defaultDialCode: String = "+91"
    ): PhoneNormalizationResult {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return PhoneNormalizationResult.Invalid("Mobile number is required.")
        }

        // Reject letters or unexpected symbols before stripping formatting characters
        val allowedChars = setOf('+', '-', ' ', '(', ')', '.')
        if (trimmed.any { !it.isDigit() && it !in allowedChars }) {
            return PhoneNormalizationResult.Invalid("Mobile number contains invalid characters.")
        }

        val cleanedDialCode = defaultDialCode.trim().let {
            if (it.startsWith("+")) it else "+$it"
        }
        if (!cleanedDialCode.matches(Regex("^\\+[1-9][0-9]{0,3}$"))) {
            return PhoneNormalizationResult.Invalid("Invalid country calling code.")
        }

        val compact = trimmed.replace(Regex("[\\s\\-().]"), "")
        val candidate = when {
            compact.startsWith("+") -> compact
            compact.startsWith("00") -> "+${compact.removePrefix("00")}"
            else -> {
                val digitsOnly = compact.filter { it.isDigit() }
                val dialDigits = cleanedDialCode.removePrefix("+")
                when {
                    // Handle national leading trunk '0' (e.g., 09876543210 -> +919876543210)
                    digitsOnly.startsWith("0") && digitsOnly.length > 8 ->
                        "$cleanedDialCode${digitsOnly.dropWhile { it == '0' }}"
                    // Handle 12-digit India number entered without '+' (e.g., 919876543210)
                    cleanedDialCode == "+91" && digitsOnly.startsWith("91") && digitsOnly.length == 12 ->
                        "+$digitsOnly"
                    // Handle 11-digit NANP number entered without '+' (e.g., 14155551234)
                    cleanedDialCode == "+1" && digitsOnly.startsWith("1") && digitsOnly.length == 11 ->
                        "+$digitsOnly"
                    // Standard national subscriber number prefixed with selected country code
                    digitsOnly.isNotEmpty() ->
                        if (digitsOnly.startsWith(dialDigits) && digitsOnly.length in 11..15) {
                            "+$digitsOnly"
                        } else {
                            "$cleanedDialCode$digitsOnly"
                        }
                    else -> ""
                }
            }
        }

        if (!E164_REGEX.matches(candidate)) {
            return PhoneNormalizationResult.Invalid(
                "Enter a valid mobile number in international format (e.g. +919876543210 or +14155551234)."
            )
        }

        if (candidate.startsWith("+91") && !INDIA_MOBILE_REGEX.matches(candidate)) {
            return PhoneNormalizationResult.Invalid(
                "Indian mobile numbers must have 10 digits starting with 6, 7, 8, or 9 after +91."
            )
        }

        return PhoneNormalizationResult.Valid(candidate)
    }

    const val DEFAULT_INDIA_DIAL_CODE = "+91"

    fun isValidE164(raw: String): Boolean {
        val trimmed = raw.trim()
        if (!E164_REGEX.matches(trimmed)) return false
        if (trimmed.startsWith("+91") && !INDIA_MOBILE_REGEX.matches(trimmed)) return false
        return true
    }

    fun normalizeOrNull(rawInput: String, defaultDialCode: String = DEFAULT_INDIA_DIAL_CODE): String? =
        (normalize(rawInput, defaultDialCode) as? PhoneNormalizationResult.Valid)?.e164

    fun normalizeToE164(rawInput: String, defaultDialCode: String = DEFAULT_INDIA_DIAL_CODE): String? =
        normalizeOrNull(rawInput, defaultDialCode)

    fun last4(e164: String): String {
        val digits = e164.filter { it.isDigit() }
        return if (digits.length >= 4) digits.takeLast(4) else digits
    }

    fun maskForDisplay(e164: String): String {
        val trimmed = e164.trim()
        if (trimmed.length <= 6) return "••••"
        val prefix = trimmed.take(3)
        val suffix = trimmed.takeLast(4)
        return "$prefix ••••••$suffix"
    }

    fun normalizeDisplayName(displayName: String): String =
        displayName.trim().replace(Regex("\\s+"), " ").lowercase(Locale.US)
}
