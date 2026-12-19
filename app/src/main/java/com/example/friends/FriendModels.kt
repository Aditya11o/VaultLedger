package com.example.friends

enum class ContactType(val wireValue: String) {
    REGISTERED("REGISTERED"),
    MANUAL_CONTACT("MANUAL_CONTACT");

    companion object {
        fun fromWire(value: String?): ContactType =
            entries.firstOrNull { it.wireValue == value } ?: MANUAL_CONTACT
    }
}

enum class FriendInviteStatus(val wireValue: String) {
    NONE("NONE"),
    INVITE_DRAFTED("INVITE_DRAFTED"),
    LINKED("LINKED");

    companion object {
        fun fromWire(value: String?): FriendInviteStatus =
            entries.firstOrNull { it.wireValue == value } ?: NONE
    }
}

enum class FriendRequestStatus(val wireValue: String) {
    PENDING("PENDING"),
    ACCEPTED("ACCEPTED"),
    REJECTED("REJECTED"),
    CANCELLED("CANCELLED");

    companion object {
        fun fromWire(value: String?): FriendRequestStatus =
            entries.firstOrNull { it.wireValue == value } ?: PENDING
    }
}

enum class InviteTokenStatus(val wireValue: String) {
    ACTIVE("ACTIVE"),
    REDEEMED("REDEEMED"),
    EXPIRED("EXPIRED"),
    REVOKED("REVOKED");

    companion object {
        fun fromWire(value: String?): InviteTokenStatus =
            entries.firstOrNull { it.wireValue == value } ?: ACTIVE
    }
}

enum class RelationshipStatus {
    SELF,
    FRIEND,
    OUTGOING_PENDING,
    INCOMING_PENDING,
    NONE
}

enum class FriendsHubSection {
    FRIENDS,
    SPLITS,
    GROUPS,
    REQUESTS,
    CONTACTS,
    LENDING
}

/**
 * Helper for normalizing and validating email queries used for registered user search.
 */
object EmailSearchHelper {
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun normalizeEmail(raw: String?): String =
        raw?.trim()?.lowercase(java.util.Locale.US).orEmpty()

    fun isValidEmail(raw: String?): Boolean {
        val normalized = normalizeEmail(raw)
        return normalized.length in 5..120 && EMAIL_REGEX.matches(normalized)
    }
}

/**
 * Opt-in public discovery profile stored in `/user_directory/{uid}`.
 * Supports searching registered VaultLedger users by Display Name, Email ID, or @Username
 * while containing zero raw phone numbers and zero financial records.
 */
data class PublicUserProfile(
    val uid: String = "",
    val displayName: String = "",
    val normalizedDisplayName: String = "",
    val discoverabilityEnabled: Boolean = false,
    val phoneDiscoverabilityEnabled: Boolean = false,
    val phoneVerified: Boolean = false,
    val updatedAtMs: Long = 0L,
    val username: String? = null,
    val email: String = "",
    val normalizedEmail: String = ""
)

/**
 * Owner-private friend or manual contact stored under `/users/{uid}/friends/{friendId}`.
 * Sensitive phone numbers and notes live exclusively inside the AES-256-GCM `encryptedContactPayload`.
 */
data class FriendRecord(
    val friendId: String = "",
    val contactType: ContactType = ContactType.MANUAL_CONTACT,
    val linkedUid: String? = null,
    val displayName: String = "",
    val phoneE164: String = "",
    val note: String = "",
    val encryptedOnCloud: Boolean = false,
    val decryptionError: Boolean = false,
    val inviteStatus: FriendInviteStatus = FriendInviteStatus.NONE,
    val activeInviteToken: String? = null,
    val legacyContactId: String? = null,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
) {
    val isRegistered: Boolean get() = contactType == ContactType.REGISTERED
    val isManualContact: Boolean get() = contactType == ContactType.MANUAL_CONTACT
    val isLinked: Boolean get() = !linkedUid.isNullOrBlank()
}

/**
 * Deterministic friend request stored in `/friend_requests/{requestId}` where
 * `requestId = FriendRequestIdHelper.deterministicId(fromUid, toUid)`.
 */
data class FriendRequest(
    val requestId: String = "",
    val fromUid: String = "",
    val fromDisplayName: String = "",
    val toUid: String = "",
    val toDisplayName: String = "",
    val participantUids: List<String> = emptyList(),
    val status: FriendRequestStatus = FriendRequestStatus.PENDING,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

/**
 * Opaque invitation token stored in `/account_link_tokens/{tokenId}`.
 */
data class AccountLinkToken(
    val tokenId: String = "",
    val ownerUid: String = "",
    val ownerDisplayName: String = "",
    val contactId: String = "",
    val status: InviteTokenStatus = InviteTokenStatus.ACTIVE,
    val expiresAtMs: Long = 0L,
    val redeemedByUid: String? = null,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
) {
    fun isExpiredAt(nowMs: Long): Boolean = status == InviteTokenStatus.EXPIRED || nowMs >= expiresAtMs
}

data class SmsInviteDraft(
    val contactId: String,
    val contactName: String,
    val phoneE164: String,
    val token: String,
    val invitationLink: String,
    val message: String
)

object FriendRequestIdHelper {
    /**
     * Produces a deterministic, order-independent request ID from two distinct Firebase UIDs
     * to prevent duplicate concurrent friend requests in either direction.
     */
    fun deterministicId(uidA: String, uidB: String): String {
        val a = uidA.trim()
        val b = uidB.trim()
        require(a.isNotBlank() && b.isNotBlank()) { "Both user IDs must be non-blank." }
        require(a != b) { "Cannot create a friend request to yourself." }
        return if (a < b) "${a}_${b}" else "${b}_${a}"
    }

    fun registeredFriendDocId(otherUid: String): String {
        val clean = otherUid.trim()
        require(clean.isNotBlank()) { "Friend UID cannot be blank." }
        return "reg_$clean"
    }

    /**
     * Resolves the current relationship status between [viewerUid] and [targetUid] from live state.
     */
    fun resolveRelationship(
        viewerUid: String,
        targetUid: String,
        friends: List<FriendRecord>,
        requests: List<FriendRequest>
    ): RelationshipStatus {
        if (viewerUid == targetUid) return RelationshipStatus.SELF
        if (friends.any { it.isRegistered && it.linkedUid == targetUid }) {
            return RelationshipStatus.FRIEND
        }
        val activeRequest = requests.firstOrNull { req ->
            req.status == FriendRequestStatus.PENDING &&
                ((req.fromUid == viewerUid && req.toUid == targetUid) ||
                    (req.fromUid == targetUid && req.toUid == viewerUid))
        }
        return when {
            activeRequest == null -> RelationshipStatus.NONE
            activeRequest.fromUid == viewerUid -> RelationshipStatus.OUTGOING_PENDING
            else -> RelationshipStatus.INCOMING_PENDING
        }
    }
}
