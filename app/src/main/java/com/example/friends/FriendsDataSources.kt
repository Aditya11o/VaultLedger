package com.example.friends

import com.example.firebase.SyncStreamEvent
import kotlinx.coroutines.flow.Flow

data class DiscoveryUpdateResult(
    val profile: PublicUserProfile,
    val phoneIndexWarning: String? = null
)

data class RedeemInviteResult(
    val ownerUid: String,
    val ownerDisplayName: String,
    val alreadyFriends: Boolean,
    val requestSent: Boolean
)

/**
 * Data source abstraction for opt-in registered user discovery and discovery privacy settings.
 */
interface FriendDiscoveryDataSource {
    fun observeMyDirectoryProfileWithSync(uid: String): Flow<SyncStreamEvent<PublicUserProfile?>>

    suspend fun updateDiscoverySettings(
        uid: String,
        displayName: String,
        discoverabilityEnabled: Boolean,
        phoneDiscoverabilityEnabled: Boolean,
        phoneVerified: Boolean,
        phoneLast4: String?
    ): Result<DiscoveryUpdateResult>

    suspend fun searchByDisplayName(
        query: String,
        excludeUid: String
    ): Result<List<PublicUserProfile>>

    suspend fun searchByEmail(
        rawEmail: String,
        excludeUid: String
    ): Result<List<PublicUserProfile>> = Result.success(emptyList())

    suspend fun ensureDirectoryProfileInitialized(
        uid: String,
        displayName: String,
        email: String
    ): Result<PublicUserProfile?> = Result.success(null)

    suspend fun checkUsernameAvailability(
        rawUsername: String
    ): Result<Boolean> = Result.failure(UnsupportedOperationException("Username lookup not supported by this data source."))

    suspend fun claimOrRenameUsername(
        uid: String,
        displayName: String,
        rawUsername: String,
        discoverabilityEnabled: Boolean
    ): Result<PublicUserProfile> = Result.failure(UnsupportedOperationException("Username management not supported by this data source."))

    suspend fun releaseUsername(
        uid: String
    ): Result<PublicUserProfile> = Result.failure(UnsupportedOperationException("Username release not supported by this data source."))

    suspend fun searchByUsername(
        rawUsername: String,
        excludeUid: String
    ): Result<PublicUserProfile?> = Result.success(null)

    suspend fun getDirectoryProfileByUid(
        uid: String
    ): Result<PublicUserProfile?> = Result.success(null)

    suspend fun cleanupAccountDirectoryAndUsername(
        uid: String
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Directory cleanup not supported by this data source."))
}

/**
 * Data source abstraction for deterministic friend requests and reciprocal friendship management.
 */
interface FriendRequestDataSource {
    fun observeFriendRequestsWithSync(uid: String): Flow<SyncStreamEvent<List<FriendRequest>>>

    suspend fun sendFriendRequest(
        fromUid: String,
        fromDisplayName: String,
        targetProfile: PublicUserProfile
    ): Result<FriendRequest>

    suspend fun acceptFriendRequest(
        requestId: String,
        recipientUid: String,
        recipientDisplayName: String
    ): Result<Unit>

    suspend fun rejectFriendRequest(
        requestId: String,
        recipientUid: String
    ): Result<Unit>

    suspend fun cancelFriendRequest(
        requestId: String,
        senderUid: String
    ): Result<Unit>

    suspend fun removeFriend(
        currentUid: String,
        friendUid: String
    ): Result<Unit>
}

/**
 * Data source abstraction for owner-private E2EE manual contacts, registered friends list,
 * opaque SMS invitation tokens, and explicit account linking.
 */
interface ContactDataSource {
    fun observeFriendsAndContactsWithSync(
        uid: String,
        keyRevision: Flow<Int>
    ): Flow<SyncStreamEvent<List<FriendRecord>>>

    suspend fun addManualContact(
        uid: String,
        displayName: String,
        phoneE164: String,
        note: String
    ): Result<FriendRecord>

    suspend fun editManualContact(
        uid: String,
        contactId: String,
        displayName: String,
        phoneE164: String,
        note: String
    ): Result<FriendRecord>

    suspend fun deleteManualContact(
        uid: String,
        contactId: String
    ): Result<Unit>

    suspend fun createSmsInviteDraft(
        uid: String,
        ownerDisplayName: String,
        contact: FriendRecord
    ): Result<SmsInviteDraft>

    suspend fun redeemInviteToken(
        rawTokenOrLink: String,
        redeemerUid: String,
        redeemerDisplayName: String
    ): Result<RedeemInviteResult>

    suspend fun linkManualContactToRegisteredAccount(
        uid: String,
        contactId: String,
        targetProfile: PublicUserProfile
    ): Result<Unit>
}
