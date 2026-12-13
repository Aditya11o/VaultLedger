package com.example.friends

import java.util.Locale

/**
 * Pure Kotlin username normalization and validation aligned strictly with `firestore.rules`:
 * - Length 3..24 characters
 * - Lowercase ASCII alphanumeric + single interior underscores (`^[a-z0-9](?:[a-z0-9_]{1,22}[a-z0-9])$`)
 * - No leading/trailing underscores, no consecutive underscores (`__`), no reserved system handles
 */
object UsernameValidator {

    const val MIN_LENGTH = 3
    const val MAX_LENGTH = 24

    private val USERNAME_REGEX = Regex("^[a-z0-9](?:[a-z0-9_]{1,22}[a-z0-9])$")

    private val RESERVED_HANDLES: Set<String> = setOf(
        "admin",
        "administrator",
        "root",
        "system",
        "support",
        "help",
        "security",
        "vaultledger",
        "vault_ledger",
        "official",
        "moderator",
        "staff",
        "billing",
        "privacy",
        "terms",
        "null",
        "undefined",
        "anonymous",
        "unknown"
    )

    /**
     * Normalizes user-typed handles (strips whitespace and leading `@`, lowercases via Locale.US).
     */
    fun normalize(raw: String): String =
        raw.trim().removePrefix("@").trim().lowercase(Locale.US)

    /**
     * Returns true iff [raw] normalizes to a valid, non-reserved username matching Firestore rules.
     */
    fun isValid(raw: String): Boolean = validate(raw) == null

    /**
     * Returns a user-facing validation error message if invalid, or `null` if valid.
     */
    fun validate(raw: String): String? {
        val normalized = normalize(raw)
        if (normalized.isEmpty()) {
            return "Username cannot be empty."
        }
        if (normalized.length < MIN_LENGTH || normalized.length > MAX_LENGTH) {
            return "Username must be between $MIN_LENGTH and $MAX_LENGTH characters."
        }
        if (normalized.startsWith("_") || normalized.endsWith("_")) {
            return "Username must start and end with a letter or number."
        }
        if (normalized.contains("__")) {
            return "Username cannot contain consecutive underscores."
        }
        if (!USERNAME_REGEX.matches(normalized)) {
            return "Use only lowercase letters, numbers, and single underscores."
        }
        if (normalized in RESERVED_HANDLES) {
            return "This username is reserved."
        }
        return null
    }
}
