package com.example.chat

/**
 * Supported message types inside VaultLedger real-time friend chat.
 * All message content payloads remain E2EE inside `encryptedPayload`.
 */
enum class ChatMessageType {
    TEXT,
    IMAGE,
    PAYMENT_REQUEST,
    SPLIT_EXPENSE,
    UPI_PAYMENT_INTENT,
    SETTLEMENT_EVENT;

    companion object {
        fun fromRaw(raw: String?): ChatMessageType =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: TEXT
    }
}

val QuickReactionEmojis: List<String> = listOf("👍", "❤️", "😂", "🎉", "🙏", "💸")

/**
 * Visual delivery status for outgoing messages.
 */
enum class ChatDeliveryState {
    SENDING,
    SENT,
    DELIVERED,
    READ
}

/**
 * Decrypted client-side message payload (never stored in plaintext in Firestore).
 */
data class DecryptedChatPayload(
    val text: String = "",
    val replyToMessageId: String = "",
    val replyToSenderUid: String = "",
    val replyPreviewSnippet: String = "",
    val paymentDescription: String = "",
    val amountCents: Long = 0L,
    val currencyCode: String = "",
    val dueAtMs: Long = 0L,
    val upiId: String = "",
    val splitId: String = "",
    val ledgerId: String = "",
    val note: String = "",
    val imageJpegB64: String = "",
    val imageCaption: String = "",
    val imageStoragePath: String = "",
    val imageMediaKeyB64: String = "",
    val imageMediaIvB64: String = "",
    val imageByteSize: Long = 0L
) {
    val hasRemoteEncryptedImage: Boolean
        get() = imageStoragePath.isNotBlank() && imageMediaKeyB64.isNotBlank() && imageMediaIvB64.isNotBlank()

    val hasAnyImage: Boolean
        get() = hasRemoteEncryptedImage || imageJpegB64.isNotBlank()
    /**
     * Generates a compact human-readable preview suitable for encrypted conversation list previews
     * and reply snippets.
     */
    fun toPreviewSnippet(type: ChatMessageType): String = when (type) {
        ChatMessageType.TEXT -> text.trim().ifBlank { "Message" }.take(90)
        ChatMessageType.IMAGE -> {
            val cap = imageCaption.trim()
            if (cap.isNotBlank()) "📷 $cap".take(90) else "📷 Photo / receipt"
        }
        ChatMessageType.PAYMENT_REQUEST -> {
            val desc = paymentDescription.ifBlank { "Payment request" }
            "Payment request · $desc".take(90)
        }
        ChatMessageType.SPLIT_EXPENSE -> {
            val desc = paymentDescription.ifBlank { "Shared split" }
            "Bill split · $desc".take(90)
        }
        ChatMessageType.UPI_PAYMENT_INTENT -> {
            "UPI app opened · Awaiting confirmation".take(90)
        }
        ChatMessageType.SETTLEMENT_EVENT -> {
            val desc = paymentDescription.ifBlank { "Balance settled" }
            "Settled · $desc".take(90)
        }
    }
}

/**
 * Real-time message document stored at `/conversations/{conversationId}/messages/{messageId}`.
 * Only structural metadata and AES-256-GCM ciphertext (`encryptedPayload`) exist in Firestore.
 */
data class ChatMessage(
    val messageId: String = "",
    val conversationId: String = "",
    val participantUids: List<String> = emptyList(),
    val senderUid: String = "",
    val messageType: ChatMessageType = ChatMessageType.TEXT,
    val keyVersion: Int = 1,
    val encryptedPayload: String = "",
    val referenceId: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val isEdited: Boolean = false,
    val editedAtMs: Long = 0L,
    val isDeleted: Boolean = false,
    val deletedAtMs: Long = 0L,
    val isPinned: Boolean = false,
    val pinnedByUid: String = "",
    val requestDeclined: Boolean = false,
    val declinedAtMs: Long = 0L,
    val deliveredAtMs: Long = 0L,
    val readAtMs: Long = 0L,
    val reactions: Map<String, String> = emptyMap(),
    val isFromCache: Boolean = false,
    val hasPendingWrites: Boolean = false,
    val decryptedPayload: DecryptedChatPayload? = null,
    val decryptionError: Boolean = false
) {
    fun isMine(viewerUid: String): Boolean = senderUid == viewerUid

    fun deliveryState(
        viewerUid: String,
        peerParticipantState: ConversationParticipantState?
    ): ChatDeliveryState {
        if (!isMine(viewerUid)) return ChatDeliveryState.READ
        if (hasPendingWrites) return ChatDeliveryState.SENDING
        val peerReadMs = maxOf(readAtMs, peerParticipantState?.lastReadAtMs ?: 0L)
        if (peerReadMs >= createdAtMs && createdAtMs > 0L) return ChatDeliveryState.READ
        val peerDeliveredMs = maxOf(deliveredAtMs, peerParticipantState?.lastDeliveredAtMs ?: 0L)
        if (peerDeliveredMs >= createdAtMs && createdAtMs > 0L) return ChatDeliveryState.DELIVERED
        return ChatDeliveryState.SENT
    }

    /**
     * Local in-memory search matching against decrypted message content (zero plaintext search index).
     */
    fun matchesSearchQuery(query: String): Boolean {
        if (isDeleted || decryptionError) return false
        val q = query.trim().lowercase()
        if (q.isEmpty()) return true
        val payload = decryptedPayload ?: return false
        return payload.text.lowercase().contains(q) ||
            payload.paymentDescription.lowercase().contains(q) ||
            payload.note.lowercase().contains(q) ||
            payload.upiId.lowercase().contains(q) ||
            payload.currencyCode.lowercase().contains(q)
    }
}

/**
 * Pure-Kotlin RFC 8259 JSON encoder/decoder for [DecryptedChatPayload].
 * Zero Android SDK or reflection dependencies, ensuring 100% deterministic execution across
 * Android runtime and offline pure-JVM unit tests.
 */
object ChatPayloadCodec {

    fun encode(payload: DecryptedChatPayload): String {
        val fields = mutableListOf<String>()
        fun addStr(key: String, value: String) {
            if (value.isNotEmpty()) {
                fields.add("\"$key\":\"${escapeJson(value)}\"")
            }
        }
        fun addLong(key: String, value: Long) {
            if (value != 0L) {
                fields.add("\"$key\":$value")
            }
        }

        addStr("t", payload.text)
        addStr("rid", payload.replyToMessageId)
        addStr("rsu", payload.replyToSenderUid)
        addStr("rps", payload.replyPreviewSnippet)
        addStr("pd", payload.paymentDescription)
        addLong("amt", payload.amountCents)
        addStr("cur", payload.currencyCode)
        addLong("due", payload.dueAtMs)
        addStr("upi", payload.upiId)
        addStr("sid", payload.splitId)
        addStr("lid", payload.ledgerId)
        addStr("n", payload.note)
        addStr("img", payload.imageJpegB64)
        addStr("cap", payload.imageCaption)
        addStr("st", payload.imageStoragePath)
        addStr("mk", payload.imageMediaKeyB64)
        addStr("miv", payload.imageMediaIvB64)
        addLong("sz", payload.imageByteSize)

        return "{${fields.joinToString(",")}}"
    }

    fun decode(json: String): DecryptedChatPayload {
        val map = parseFlatJsonObject(json)
        return DecryptedChatPayload(
            text = map["t"].orEmpty(),
            replyToMessageId = map["rid"].orEmpty(),
            replyToSenderUid = map["rsu"].orEmpty(),
            replyPreviewSnippet = map["rps"].orEmpty(),
            paymentDescription = map["pd"].orEmpty(),
            amountCents = map["amt"]?.toLongOrNull() ?: 0L,
            currencyCode = map["cur"].orEmpty(),
            dueAtMs = map["due"]?.toLongOrNull() ?: 0L,
            upiId = map["upi"].orEmpty(),
            splitId = map["sid"].orEmpty(),
            ledgerId = map["lid"].orEmpty(),
            note = map["n"].orEmpty(),
            imageJpegB64 = map["img"].orEmpty(),
            imageCaption = map["cap"].orEmpty(),
            imageStoragePath = map["st"].orEmpty(),
            imageMediaKeyB64 = map["mk"].orEmpty(),
            imageMediaIvB64 = map["miv"].orEmpty(),
            imageByteSize = map["sz"]?.toLongOrNull() ?: 0L
        )
    }

    private fun escapeJson(value: String): String {
        val sb = StringBuilder(value.length + 8)
        for (ch in value) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '"' -> sb.append("\\\"")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append("\\u%04x".format(ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        return sb.toString()
    }

    private fun parseFlatJsonObject(raw: String): Map<String, String> {
        val s = raw.trim()
        require(s.startsWith("{") && s.endsWith("}")) { "Invalid JSON object." }
        val result = LinkedHashMap<String, String>()
        var idx = 1
        val end = s.length - 1

        fun skipWs() {
            while (idx < end && s[idx].isWhitespace()) idx++
        }

        fun readString(): String {
            require(idx < end && s[idx] == '"') { "Expected JSON string quote." }
            idx++
            val sb = StringBuilder()
            while (idx < end) {
                val ch = s[idx++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(idx < end) { "Unterminated JSON escape." }
                        when (val esc = s[idx++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> {
                                require(idx + 4 <= end) { "Incomplete unicode escape." }
                                val hex = s.substring(idx, idx + 4)
                                sb.append(hex.toInt(16).toChar())
                                idx += 4
                            }
                            else -> sb.append(esc)
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            error("Unterminated JSON string.")
        }

        fun readPrimitive(): String {
            val start = idx
            while (idx < end && s[idx] != ',' && !s[idx].isWhitespace()) {
                idx++
            }
            return s.substring(start, idx)
        }

        skipWs()
        while (idx < end) {
            val key = readString()
            skipWs()
            require(idx < end && s[idx] == ':') { "Expected ':' after JSON key." }
            idx++
            skipWs()
            val value = if (idx < end && s[idx] == '"') {
                readString()
            } else {
                readPrimitive()
            }
            result[key] = value
            skipWs()
            if (idx < end && s[idx] == ',') {
                idx++
                skipWs()
            }
        }
        return result
    }
}
