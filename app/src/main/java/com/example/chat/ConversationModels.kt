package com.example.chat

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Deterministic 1:1 conversation ID generator preventing duplicate conversations between any
 * connected friend pair (`conv_{minUid}_{maxUid}`).
 */
object ConversationIdHelper {
    const val PREFIX = "conv_"

    fun sortedPair(uidA: String, uidB: String): Pair<String, String> {
        val a = uidA.trim()
        val b = uidB.trim()
        require(a.isNotBlank() && b.isNotBlank() && a != b) {
            "Two distinct non-blank UIDs are required for a 1:1 conversation."
        }
        return if (a < b) a to b else b to a
    }

    fun deterministicId(uidA: String, uidB: String): String {
        val (first, second) = sortedPair(uidA, uidB)
        return "$PREFIX${first}_$second"
    }

    fun sortedParticipants(uidA: String, uidB: String): List<String> {
        val (first, second) = sortedPair(uidA, uidB)
        return listOf(first, second)
    }

    fun isValidIdForPair(conversationId: String, uidA: String, uidB: String): Boolean {
        if (uidA.isBlank() || uidB.isBlank() || uidA == uidB) return false
        return conversationId == deterministicId(uidA, uidB)
    }
}

/**
 * Public chat identity and presence/privacy metadata stored at `/user_chat_keys/{uid}`.
 * Readable only by signed-in verified users via single-document `get` (listing is prohibited).
 */
data class UserChatPublicKeyProfile(
    val uid: String = "",
    val publicKeyB64: String = "",
    val keyId: String = "",
    val showOnlineStatus: Boolean = true,
    val showLastSeen: Boolean = true,
    val isOnline: Boolean = false,
    val lastActiveAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val savedUpiId: String = ""
) {
    /**
     * Computes realistic Spark-Plan presence display using a 2-minute heartbeat stale window
     * and strict enforcement of the friend's privacy preferences.
     */
    fun toPresenceStatus(nowMs: Long = System.currentTimeMillis()): PresenceDisplayStatus {
        val isFreshlyOnline = showOnlineStatus &&
            isOnline &&
            lastActiveAtMs > 0L &&
            (nowMs - lastActiveAtMs) in 0L..ONLINE_STALE_WINDOW_MS

        if (isFreshlyOnline) {
            return PresenceDisplayStatus.Online
        }
        if (showLastSeen && lastActiveAtMs > 0L) {
            return PresenceDisplayStatus.LastSeen(formatLastSeen(lastActiveAtMs, nowMs))
        }
        return if (!showOnlineStatus && !showLastSeen) {
            PresenceDisplayStatus.Hidden
        } else {
            PresenceDisplayStatus.Offline
        }
    }

    companion object {
        /** Heartbeat TTL: user is considered offline if no heartbeat arrived within 2 minutes. */
        const val ONLINE_STALE_WINDOW_MS = 120_000L

        fun formatLastSeen(lastActiveAtMs: Long, nowMs: Long = System.currentTimeMillis()): String {
            val deltaMs = (nowMs - lastActiveAtMs).coerceAtLeast(0L)
            val minutes = deltaMs / 60_000L
            val hours = deltaMs / 3_600_000L
            return when {
                minutes < 1L -> "Last seen just now"
                minutes < 60L -> "Last seen ${minutes}m ago"
                hours < 24L -> "Last seen ${hours}h ago"
                else -> {
                    val fmt = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())
                    "Last seen ${fmt.format(Date(lastActiveAtMs))}"
                }
            }
        }
    }
}

sealed interface PresenceDisplayStatus {
    data object Online : PresenceDisplayStatus
    data class LastSeen(val label: String) : PresenceDisplayStatus
    data object Offline : PresenceDisplayStatus
    data object Hidden : PresenceDisplayStatus

    val displayLabel: String
        get() = when (this) {
            Online -> "Online"
            is LastSeen -> label
            Offline -> "Offline"
            Hidden -> "Private Chat"
        }

    val isOnlineDotVisible: Boolean
        get() = this is Online
}

/**
 * Per-participant live conversation state stored at
 * `/conversations/{conversationId}/participants/{uid}`.
 * Each participant can ONLY write their own document.
 */
data class ConversationParticipantState(
    val uid: String = "",
    val lastReadAtMs: Long = 0L,
    val lastDeliveredAtMs: Long = 0L,
    val isTyping: Boolean = false,
    val typingUpdatedAtMs: Long = 0L,
    val muted: Boolean = false,
    val updatedAtMs: Long = 0L
) {
    /**
     * Typing indicator expires automatically after 8 seconds if the peer disconnects mid-typing.
     */
    fun isActivelyTyping(nowMs: Long = System.currentTimeMillis()): Boolean =
        isTyping && typingUpdatedAtMs > 0L && (nowMs - typingUpdatedAtMs) in 0L..TYPING_TTL_MS

    companion object {
        const val TYPING_TTL_MS = 8_000L
        const val TYPING_IDLE_DEBOUNCE_MS = 4_000L
    }
}

/**
 * Real-time 1:1 conversation metadata document stored at `/conversations/{conversationId}`.
 * Stores zero plaintext message content — only ECIES-wrapped conversation keys (`wrappedKeys` &
 * `keyHistory`) and an E2EE preview snippet (`lastMessageEncryptedPreview`).
 */
data class ChatConversation(
    val conversationId: String = "",
    val participantUids: List<String> = emptyList(),
    val keyVersion: Int = 1,
    val wrappedKeys: Map<String, String> = emptyMap(),
    val keyHistory: Map<String, Map<String, String>> = emptyMap(),
    val pinnedMessageId: String? = null,
    val lastMessageId: String = "",
    val lastMessageSenderUid: String = "",
    val lastMessageType: ChatMessageType = ChatMessageType.TEXT,
    val lastMessageAtMs: Long = 0L,
    val lastMessageEncryptedPreview: String = "",
    val lastMessagePreviewKeyVersion: Int = 1,
    val createdByUid: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val isFromCache: Boolean = false,
    val hasPendingWrites: Boolean = false
) {
    fun peerUid(viewerUid: String): String =
        participantUids.firstOrNull { it != viewerUid }.orEmpty()

    fun hasWrappedKeyFor(uid: String): Boolean =
        !wrappedKeys[uid].isNullOrBlank()

    fun isKeyReadyForAllParticipants(): Boolean =
        participantUids.size == 2 && participantUids.all { hasWrappedKeyFor(it) }
}

/**
 * UI-friendly summary for Friends Hub badges, friend profile dialog, and conversation list.
 */
data class ChatConversationSummary(
    val conversationId: String,
    val friendUid: String,
    val lastMessagePreview: String,
    val lastMessageAtMs: Long,
    val lastMessageSenderUid: String,
    val unreadCount: Int,
    val isMuted: Boolean,
    val isEncryptedReady: Boolean,
    val peerPresence: PresenceDisplayStatus = PresenceDisplayStatus.Offline
)
