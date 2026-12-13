package com.example.friends

import android.content.Context
import com.example.data.VaultSyncException
import com.example.firebase.FirestoreErrorHandler
import com.example.firebase.FirestoreOperation
import com.example.firebase.FirestoreProvider
import com.example.firebase.SyncRetryPolicy
import com.example.firebase.SyncSnapshot
import com.example.firebase.SyncStreamEvent
import com.example.firebase.ensureAuthAndAppCheckReady
import com.example.firebase.resilientSyncFlow
import com.example.security.VaultCryptoManager
import com.example.security.VaultKeyLockedException
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.tasks.await
import java.util.UUID

private data class RawFriendDocument(
    val friendId: String,
    val contactType: ContactType,
    val linkedUid: String?,
    val displayName: String,
    val encryptedContactPayload: String?,
    val inviteStatus: FriendInviteStatus,
    val activeInviteToken: String?,
    val legacyContactId: String?,
    val createdAtMs: Long,
    val updatedAtMs: Long
) {
    fun decryptWith(uid: String, helper: ContactEncryptionHelper): FriendRecord {
        if (encryptedContactPayload.isNullOrBlank()) {
            return FriendRecord(
                friendId = friendId,
                contactType = contactType,
                linkedUid = linkedUid,
                displayName = displayName,
                phoneE164 = "",
                note = "",
                encryptedOnCloud = false,
                decryptionError = false,
                inviteStatus = inviteStatus,
                activeInviteToken = activeInviteToken,
                legacyContactId = legacyContactId,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs
            )
        }

        val decrypted = helper.decryptContact(uid, encryptedContactPayload)
        return FriendRecord(
            friendId = friendId,
            contactType = contactType,
            linkedUid = linkedUid,
            displayName = displayName,
            phoneE164 = decrypted?.phoneE164 ?: "",
            note = decrypted?.note ?: "",
            encryptedOnCloud = true,
            decryptionError = decrypted == null,
            inviteStatus = inviteStatus,
            activeInviteToken = activeInviteToken,
            legacyContactId = legacyContactId,
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs
        )
    }
}

/**
 * Manages owner-private E2EE manual contacts and registered friends under `/users/{uid}/friends`,
 * opaque SMS invitation tokens under `/account_link_tokens/{token}`, and explicit account linking.
 */
class ContactRepository(
    context: Context,
    cryptoManager: VaultCryptoManager,
    private val retryPolicy: SyncRetryPolicy = SyncRetryPolicy()
) : ContactDataSource {

    private val db: FirebaseFirestore = FirestoreProvider.getInstance(context)
    private val contactEncryption = ContactEncryptionHelper(cryptoManager)

    private fun friendsCol(uid: String) = db.collection("users").document(uid).collection("friends")
    private fun inviteTokensCol() = db.collection("account_link_tokens")
    private fun requestsCol() = db.collection("friend_requests")

    override fun observeFriendsAndContactsWithSync(
        uid: String,
        keyRevision: Flow<Int>
    ): Flow<SyncStreamEvent<List<FriendRecord>>> {
        val rawStream = resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST users/{uid}/friends",
            onPermissionRecovery = {
                ensureAuthAndAppCheckReady(
                    expectedUid = uid,
                    forceRefreshIdToken = true,
                    forceRefreshAppCheck = true
                ).isAuthReady
            },
            formatError = { err ->
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = err,
                    operation = FirestoreOperation.LIST,
                    path = "users/$uid/friends",
                    expectedUid = uid,
                    streamName = "friends"
                ).userMessage
            }
        ) {
            callbackFlow {
                val reg = friendsCol(uid)
                    .orderBy("updatedAtMs", Query.Direction.DESCENDING)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val rawItems = snaps.documents.map { it.toRawFriendDocument() }
                        trySend(
                            SyncSnapshot(
                                data = rawItems,
                                isFromCache = snaps.metadata.isFromCache,
                                hasPendingWrites = snaps.metadata.hasPendingWrites()
                            )
                        )
                    }
                awaitClose { reg.remove() }
            }
        }

        // Re-decrypts every encrypted manual contact immediately whenever E2EE keyRevision increments
        return combine(rawStream, keyRevision) { event, _ ->
            when (event) {
                is SyncStreamEvent.Data -> SyncStreamEvent.Data(
                    event.snapshot.map { rawList ->
                        rawList.map { it.decryptWith(uid, contactEncryption) }
                    }
                )
                SyncStreamEvent.Connecting -> SyncStreamEvent.Connecting
                is SyncStreamEvent.Retrying -> event
                is SyncStreamEvent.Failed -> event
            }
        }
    }

    override suspend fun addManualContact(
        uid: String,
        displayName: String,
        phoneE164: String,
        note: String
    ): Result<FriendRecord> = runContactOperation("users/$uid/friends") {
        val cleanName = displayName.trim().take(80)
        require(cleanName.isNotBlank()) { "Contact name is required." }
        require(PhoneNumberNormalizer.isValidE164(phoneE164)) {
            "Enter a valid mobile number with country code."
        }
        val cleanNote = note.trim().take(240)
        val encryptedPayload = contactEncryption.encryptContact(
            uid = uid,
            details = DecryptedContactDetails(
                phoneE164 = phoneE164,
                note = cleanNote,
                schemaVersion = DecryptedContactDetails.CURRENT_SCHEMA_VERSION
            )
        )

        val now = System.currentTimeMillis()
        val contactId = "cnt_${UUID.randomUUID().toString().replace("-", "").take(16)}"

        val data = mapOf(
            "contactType" to ContactType.MANUAL_CONTACT.wireValue,
            "displayName" to cleanName,
            "encryptedContactPayload" to encryptedPayload,
            "encryptionVersion" to ContactEncryptionHelper.PAYLOAD_ENCRYPTION_VERSION,
            "inviteStatus" to FriendInviteStatus.NONE.wireValue,
            "createdAtMs" to now,
            "updatedAtMs" to now
        )
        friendsCol(uid).document(contactId).set(data).await()

        FriendRecord(
            friendId = contactId,
            contactType = ContactType.MANUAL_CONTACT,
            linkedUid = null,
            displayName = cleanName,
            phoneE164 = phoneE164,
            note = cleanNote,
            encryptedOnCloud = true,
            decryptionError = false,
            inviteStatus = FriendInviteStatus.NONE,
            activeInviteToken = null,
            legacyContactId = null,
            createdAtMs = now,
            updatedAtMs = now
        )
    }

    override suspend fun editManualContact(
        uid: String,
        contactId: String,
        displayName: String,
        phoneE164: String,
        note: String
    ): Result<FriendRecord> = runContactOperation("users/$uid/friends/$contactId") {
        val cleanName = displayName.trim().take(80)
        require(cleanName.isNotBlank()) { "Contact name is required." }
        require(PhoneNumberNormalizer.isValidE164(phoneE164)) {
            "Enter a valid mobile number with country code."
        }
        val cleanNote = note.trim().take(240)
        val encryptedPayload = contactEncryption.encryptContact(
            uid = uid,
            details = DecryptedContactDetails(
                phoneE164 = phoneE164,
                note = cleanNote,
                schemaVersion = DecryptedContactDetails.CURRENT_SCHEMA_VERSION
            )
        )

        val docRef = friendsCol(uid).document(contactId)
        db.runTransaction { tx ->
            val snap = tx.get(docRef)
            require(snap.exists()) { "Contact no longer exists." }
            val existing = snap.toRawFriendDocument()
            require(existing.contactType == ContactType.MANUAL_CONTACT) {
                "Only manual contacts can be edited."
            }
            val now = maxOf(System.currentTimeMillis(), existing.updatedAtMs + 1L)
            tx.update(
                docRef,
                mapOf(
                    "displayName" to cleanName,
                    "encryptedContactPayload" to encryptedPayload,
                    "encryptionVersion" to ContactEncryptionHelper.PAYLOAD_ENCRYPTION_VERSION,
                    "updatedAtMs" to now
                )
            )
            FriendRecord(
                friendId = contactId,
                contactType = ContactType.MANUAL_CONTACT,
                linkedUid = existing.linkedUid,
                displayName = cleanName,
                phoneE164 = phoneE164,
                note = cleanNote,
                encryptedOnCloud = true,
                decryptionError = false,
                inviteStatus = existing.inviteStatus,
                activeInviteToken = existing.activeInviteToken,
                legacyContactId = existing.legacyContactId,
                createdAtMs = existing.createdAtMs,
                updatedAtMs = now
            )
        }.await()
    }

    override suspend fun deleteManualContact(
        uid: String,
        contactId: String
    ): Result<Unit> = runContactOperation("users/$uid/friends/$contactId") {
        val docRef = friendsCol(uid).document(contactId)
        db.runTransaction { tx ->
            val snap = tx.get(docRef)
            if (!snap.exists()) return@runTransaction null
            val existing = snap.toRawFriendDocument()
            require(existing.contactType == ContactType.MANUAL_CONTACT) {
                "Use Remove Friend to remove a registered friend connection."
            }

            val token = existing.activeInviteToken?.takeIf { SmsInvitationHelper.isValidOpaqueToken(it) }
            val tokenRef = token?.let { inviteTokensCol().document(it) }
            val tokenSnap = tokenRef?.let { tx.get(it) }

            if (tokenRef != null && tokenSnap != null && tokenSnap.exists()) {
                val tokenOwner = tokenSnap.getString("ownerUid")
                val tokenStatus = InviteTokenStatus.fromWire(tokenSnap.getString("status"))
                if (tokenOwner == uid && tokenStatus == InviteTokenStatus.ACTIVE) {
                    val now = System.currentTimeMillis()
                    val prevUpdated = tokenSnap.getLong("updatedAtMs") ?: now
                    tx.update(
                        tokenRef,
                        mapOf(
                            "status" to InviteTokenStatus.REVOKED.wireValue,
                            "updatedAtMs" to maxOf(now, prevUpdated + 1L)
                        )
                    )
                }
            }

            tx.delete(docRef)
            null
        }.await()
        Unit
    }

    override suspend fun createSmsInviteDraft(
        uid: String,
        ownerDisplayName: String,
        contact: FriendRecord
    ): Result<SmsInviteDraft> = runContactOperation("account_link_tokens") {
        require(contact.isManualContact) { "SMS invitations are only for non-registered contacts." }
        require(!contact.decryptionError && PhoneNumberNormalizer.isValidE164(contact.phoneE164)) {
            "Unlock your E2EE vault key to access this contact's mobile number before inviting."
        }

        val token = SmsInvitationHelper.generateOpaqueToken()
        val cleanOwnerName = ownerDisplayName.trim().ifBlank { "Vault Member" }.take(80)
        val contactRef = friendsCol(uid).document(contact.friendId)
        val newTokenRef = inviteTokensCol().document(token)

        // Atomically read the contact + any prior activeInviteToken, revoke the prior ACTIVE token
        // (preserving audit history), create the new ACTIVE token, and update the contact pointer.
        // Concurrent re-invitations serialize via Firestore transaction retry so only the latest token remains ACTIVE.
        db.runTransaction { tx ->
            val contactSnap = tx.get(contactRef)
            require(contactSnap.exists()) { "Manual contact no longer exists." }
            val existingContact = contactSnap.toRawFriendDocument()
            require(existingContact.contactType == ContactType.MANUAL_CONTACT) {
                "SMS invitations are only for non-registered contacts."
            }

            val previousToken = existingContact.activeInviteToken
                ?.takeIf { SmsInvitationHelper.isValidOpaqueToken(it) && it != token }
            val oldTokenRef = previousToken?.let { inviteTokensCol().document(it) }
            val oldTokenSnap = oldTokenRef?.let { tx.get(it) }

            val now = System.currentTimeMillis()
            val expiresAtMs = now + SmsInvitationHelper.DEFAULT_TOKEN_TTL_MS

            if (oldTokenRef != null && oldTokenSnap != null && oldTokenSnap.exists()) {
                val oldOwnerUid = oldTokenSnap.getString("ownerUid")
                val oldStatus = InviteTokenStatus.fromWire(oldTokenSnap.getString("status"))
                if (oldOwnerUid == uid && oldStatus == InviteTokenStatus.ACTIVE) {
                    val oldUpdatedAt = oldTokenSnap.getLong("updatedAtMs") ?: now
                    tx.update(
                        oldTokenRef,
                        mapOf(
                            "status" to InviteTokenStatus.REVOKED.wireValue,
                            "updatedAtMs" to maxOf(now, oldUpdatedAt + 1L)
                        )
                    )
                }
            }

            val tokenDoc = mapOf(
                "ownerUid" to uid,
                "ownerDisplayName" to cleanOwnerName,
                "contactId" to contact.friendId,
                "status" to InviteTokenStatus.ACTIVE.wireValue,
                "expiresAtMs" to expiresAtMs,
                "createdAtMs" to now,
                "updatedAtMs" to now
            )

            tx.set(newTokenRef, tokenDoc)
            tx.update(
                contactRef,
                mapOf(
                    "inviteStatus" to FriendInviteStatus.INVITE_DRAFTED.wireValue,
                    "activeInviteToken" to token,
                    "updatedAtMs" to maxOf(now, existingContact.updatedAtMs + 1L)
                )
            )
            null
        }.await()

        val link = SmsInvitationHelper.buildInvitationLink(token)
        val message = SmsInvitationHelper.buildInvitationMessage(token)

        SmsInviteDraft(
            contactId = contact.friendId,
            contactName = contact.displayName,
            phoneE164 = contact.phoneE164,
            token = token,
            invitationLink = link,
            message = message
        )
    }

    override suspend fun redeemInviteToken(
        rawTokenOrLink: String,
        redeemerUid: String,
        redeemerDisplayName: String
    ): Result<RedeemInviteResult> = runContactOperation("account_link_tokens") {
        val token = SmsInvitationHelper.extractValidTokenOrNull(rawTokenOrLink)
            ?: throw IllegalArgumentException("Invalid VaultLedger invitation link or code.")

        val tokenRef = inviteTokensCol().document(token)
        val cleanRedeemerName = redeemerDisplayName.trim().ifBlank { "Vault Member" }.take(80)

        val tokenSnap = tokenRef.get().await()
        require(tokenSnap.exists()) { "This invitation link is invalid or no longer exists." }
        val ownerUid = tokenSnap.getString("ownerUid").orEmpty()
        val ownerName = tokenSnap.getString("ownerDisplayName")?.ifBlank { "Vault Member" } ?: "Vault Member"
        require(ownerUid.isNotBlank()) { "Invitation metadata is incomplete." }
        require(ownerUid != redeemerUid) { "You cannot redeem your own invitation link." }

        val requestId = FriendRequestIdHelper.deterministicId(redeemerUid, ownerUid)
        val reqRef = requestsCol().document(requestId)
        val myFriendRef = friendsCol(redeemerUid).document(FriendRequestIdHelper.registeredFriendDocId(ownerUid))

        db.runTransaction { tx ->
            val freshToken = tx.get(tokenRef)
            require(freshToken.exists()) { "This invitation link no longer exists." }
            val status = InviteTokenStatus.fromWire(freshToken.getString("status"))
            val expiresAtMs = freshToken.getLong("expiresAtMs") ?: 0L
            val now = System.currentTimeMillis()

            require(status == InviteTokenStatus.ACTIVE) {
                when (status) {
                    InviteTokenStatus.REDEEMED -> "This invitation link has already been redeemed."
                    InviteTokenStatus.REVOKED -> "This invitation link was revoked by the sender."
                    InviteTokenStatus.EXPIRED -> "This invitation link has expired."
                    InviteTokenStatus.ACTIVE -> "Invitation is unavailable."
                }
            }
            require(now < expiresAtMs) { "This invitation link has expired." }

            val existingFriendSnap = tx.get(myFriendRef)
            val existingReqSnap = tx.get(reqRef)

            val tokenUpdatedAt = maxOf(now, (freshToken.getLong("updatedAtMs") ?: now) + 1L)
            tx.update(
                tokenRef,
                mapOf(
                    "status" to InviteTokenStatus.REDEEMED.wireValue,
                    "redeemedByUid" to redeemerUid,
                    "updatedAtMs" to tokenUpdatedAt
                )
            )

            if (existingFriendSnap.exists()) {
                return@runTransaction RedeemInviteResult(
                    ownerUid = ownerUid,
                    ownerDisplayName = ownerName,
                    alreadyFriends = true,
                    requestSent = false
                )
            }

            val existingStatus = if (existingReqSnap.exists()) {
                FriendRequestStatus.fromWire(existingReqSnap.getString("status"))
            } else null

            if (existingStatus == FriendRequestStatus.PENDING) {
                return@runTransaction RedeemInviteResult(
                    ownerUid = ownerUid,
                    ownerDisplayName = ownerName,
                    alreadyFriends = false,
                    requestSent = false
                )
            }

            // Create a PENDING friend request so explicit user confirmation is required (never auto-merge)
            val participants = listOf(redeemerUid, ownerUid).sorted()
            val reqCreatedAt = existingReqSnap.getLong("createdAtMs") ?: now
            val reqUpdatedAt = maxOf(now, (existingReqSnap.getLong("updatedAtMs") ?: now) + 1L)
            tx.set(
                reqRef,
                mapOf(
                    "fromUid" to redeemerUid,
                    "fromDisplayName" to cleanRedeemerName,
                    "toUid" to ownerUid,
                    "toDisplayName" to ownerName,
                    "participantUids" to participants,
                    "status" to FriendRequestStatus.PENDING.wireValue,
                    "createdAtMs" to reqCreatedAt,
                    "updatedAtMs" to reqUpdatedAt
                )
            )

            RedeemInviteResult(
                ownerUid = ownerUid,
                ownerDisplayName = ownerName,
                alreadyFriends = false,
                requestSent = true
            )
        }.await()
    }

    override suspend fun linkManualContactToRegisteredAccount(
        uid: String,
        contactId: String,
        targetProfile: PublicUserProfile
    ): Result<Unit> = runContactOperation("users/$uid/friends/$contactId") {
        require(targetProfile.uid.isNotBlank() && targetProfile.uid != uid) {
            "Select a valid registered VaultLedger user to link."
        }

        val contactRef = friendsCol(uid).document(contactId)
        val registeredRef = friendsCol(uid).document(FriendRequestIdHelper.registeredFriendDocId(targetProfile.uid))

        db.runTransaction { tx ->
            val contactSnap = tx.get(contactRef)
            require(contactSnap.exists()) { "Manual contact no longer exists." }
            val existingContact = contactSnap.toRawFriendDocument()
            require(existingContact.contactType == ContactType.MANUAL_CONTACT) {
                "Only manual contacts can be linked to a registered account."
            }

            val registeredSnap = tx.get(registeredRef)
            val now = maxOf(System.currentTimeMillis(), existingContact.updatedAtMs + 1L)

            // Preserve manual contact record & encrypted phone/notes while recording the verified account link
            tx.update(
                contactRef,
                mapOf(
                    "linkedUid" to targetProfile.uid,
                    "inviteStatus" to FriendInviteStatus.LINKED.wireValue,
                    "updatedAtMs" to now
                )
            )

            // If already connected as a registered friend, attach legacyContactId without creating duplicates
            if (registeredSnap.exists()) {
                val regUpdatedAt = maxOf(now, (registeredSnap.getLong("updatedAtMs") ?: now) + 1L)
                tx.update(
                    registeredRef,
                    mapOf(
                        "legacyContactId" to contactId,
                        "updatedAtMs" to regUpdatedAt
                    )
                )
            }
            null
        }.await()
        Unit
    }

    private inline fun <T> runContactOperation(path: String, block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: VaultKeyLockedException) {
        Result.failure(e)
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: IllegalStateException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handle(e, FirestoreOperation.WRITE, path),
                e
            )
        )
    }
}

private fun DocumentSnapshot.toRawFriendDocument(): RawFriendDocument = RawFriendDocument(
    friendId = id,
    contactType = ContactType.fromWire(getString("contactType")),
    linkedUid = getString("linkedUid"),
    displayName = getString("displayName") ?: "Contact",
    encryptedContactPayload = getString("encryptedContactPayload"),
    inviteStatus = FriendInviteStatus.fromWire(getString("inviteStatus")),
    activeInviteToken = getString("activeInviteToken"),
    legacyContactId = getString("legacyContactId"),
    createdAtMs = getLong("createdAtMs") ?: 0L,
    updatedAtMs = getLong("updatedAtMs") ?: 0L
)
