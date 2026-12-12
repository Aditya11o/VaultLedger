package com.example.friends

import com.example.security.VaultCryptoManager
import org.json.JSONObject

data class DecryptedContactDetails(
    val phoneE164: String = "",
    val note: String = "",
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

/**
 * Encrypts and decrypts private manual-contact fields (mobile number and personal notes) using
 * VaultLedger's existing per-user AES-256-GCM DEK (`VaultCryptoManager`, v1 envelope).
 *
 * Plaintext phone numbers and decrypted contact notes are never logged.
 */
class ContactEncryptionHelper(
    private val cryptoManager: VaultCryptoManager
) {
    companion object {
        const val PAYLOAD_ENCRYPTION_VERSION = 1
    }

    fun encryptContact(uid: String, details: DecryptedContactDetails): String {
        val json = JSONObject().apply {
            put("schemaVersion", details.schemaVersion)
            put("phoneE164", details.phoneE164.trim())
            put("note", details.note.trim())
        }.toString()
        return cryptoManager.encryptUtf8Payload(uid, json)
    }

    fun decryptContact(uid: String, encryptedPayload: String?): DecryptedContactDetails? {
        if (encryptedPayload.isNullOrBlank()) return null
        val plainJson = cryptoManager.decryptUtf8Payload(uid, encryptedPayload) ?: return null
        return runCatching {
            val obj = JSONObject(plainJson)
            DecryptedContactDetails(
                phoneE164 = obj.optString("phoneE164", ""),
                note = obj.optString("note", ""),
                schemaVersion = obj.optInt("schemaVersion", DecryptedContactDetails.CURRENT_SCHEMA_VERSION)
            )
        }.getOrNull()
    }
}
