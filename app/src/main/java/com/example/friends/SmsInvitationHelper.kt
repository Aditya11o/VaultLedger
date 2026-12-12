package com.example.friends

import android.content.Intent
import android.net.Uri
import android.util.Base64
import java.security.SecureRandom

/**
 * Generates non-guessable invitation tokens and constructs zero-permission Android `ACTION_SENDTO`
 * (`smsto:`) intents so the user reviews and sends SMS invitations in their default SMS app.
 *
 * Never requests `SEND_SMS` and never exposes internal Firestore document IDs or UIDs in URLs.
 */
object SmsInvitationHelper {

    const val INVITE_BASE_URL = "https://vaultledger.app/invite/"
    private const val TOKEN_BYTE_LENGTH = 24 // 192 bits of entropy -> 32 URL-safe chars
    const val DEFAULT_TOKEN_TTL_MS = 7L * 24L * 60L * 60L * 1000L // 7 days

    private val secureRandom = SecureRandom()
    private val TOKEN_REGEX = Regex("^[A-Za-z0-9_-]{24,64}$")

    fun generateOpaqueToken(): String {
        val bytes = ByteArray(TOKEN_BYTE_LENGTH)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    fun isValidOpaqueToken(rawInput: String): Boolean =
        TOKEN_REGEX.matches(rawInput.trim())

    fun isValidTokenFormat(rawInput: String): Boolean =
        TOKEN_REGEX.matches(extractTokenFromInput(rawInput))

    /**
     * Extracts the opaque invitation token from either a full invitation link or a pasted token string.
     */
    fun extractTokenFromInput(rawInput: String): String {
        val trimmed = rawInput.trim()
        val afterInvitePath = if (trimmed.contains("/invite/")) {
            trimmed.substringAfterLast("/invite/").substringBefore("?").substringBefore("#")
        } else {
            trimmed
        }
        return afterInvitePath.trim()
    }

    fun extractValidTokenOrNull(rawInput: String): String? =
        extractTokenFromInput(rawInput).takeIf { TOKEN_REGEX.matches(it) }

    fun buildInvitationLink(token: String): String {
        require(TOKEN_REGEX.matches(token)) { "Invalid invitation token format." }
        return "$INVITE_BASE_URL$token"
    }

    fun buildInvitationMessage(token: String): String {
        val link = buildInvitationLink(token)
        return "Hey! I'm using VaultLedger to manage expenses and finances. Join me on VaultLedger: $link"
    }

    /**
     * Constructs an Android `ACTION_SENDTO` intent targeting `smsto:` with prefilled recipient and
     * message body. Does not require `SEND_SMS` permission and never sends SMS silently.
     */
    fun buildSmsIntent(phoneE164: String, token: String): Intent {
        val normalized = PhoneNumberNormalizer.normalizeOrNull(phoneE164)
            ?: throw IllegalArgumentException("A valid E.164 mobile number is required for SMS invitations.")
        val message = buildInvitationMessage(token)
        return Intent(Intent.ACTION_SENDTO).apply {
            data = Uri.parse("smsto:${Uri.encode(normalized)}")
            putExtra("sms_body", message)
        }
    }

    fun buildSmsIntent(draft: SmsInviteDraft): Intent =
        buildSmsIntent(draft.phoneE164, draft.token)
}
