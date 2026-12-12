package com.example.friends

import android.content.Context
import com.example.R
import com.example.data.VaultSyncException
import com.example.firebase.FirestoreErrorHandler
import com.example.firebase.FirestoreOperation
import com.example.firebase.SyncRetryPolicy
import com.example.firebase.SyncSnapshot
import com.example.firebase.SyncStreamEvent
import com.example.firebase.ensureAuthAndAppCheckReady
import com.example.firebase.resilientSyncFlow
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * Manages deterministic friend requests (`/friend_requests/{minUid_maxUid}`) and atomic
 * reciprocal friendship creation/removal inside Firestore transactions.
 */
class FriendRequestRepository(
    context: Context,
    private val retryPolicy: SyncRetryPolicy = SyncRetryPolicy()
) : FriendRequestDataSource {

    private val databaseId: String = context.getString(R.string.firestore_database_id)
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(databaseId)

    private fun requestsCol() = db.collection("friend_requests")
    private fun friendDoc(ownerUid: String, friendDocId: String) =
        db.collection("users").document(ownerUid).collection("friends").document(friendDocId)

    override fun observeFriendRequestsWithSync(uid: String): Flow<SyncStreamEvent<List<FriendRequest>>> =
        resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST friend_requests",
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
                    path = "friend_requests",
                    expectedUid = uid,
                    streamName = "requests"
                ).userMessage
            }
        ) {
            callbackFlow {
                val reg = requestsCol()
                    .whereArrayContains("participantUids", uid)
                    .orderBy("updatedAtMs", Query.Direction.DESCENDING)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val items = snaps.documents.map { it.toFriendRequest() }
                        trySend(
                            SyncSnapshot(
                                data = items,
                                isFromCache = snaps.metadata.isFromCache,
                                hasPendingWrites = snaps.metadata.hasPendingWrites()
                            )
                        )
                    }
                awaitClose { reg.remove() }
            }
        }

    override suspend fun sendFriendRequest(
        fromUid: String,
        fromDisplayName: String,
        targetProfile: PublicUserProfile
    ): Result<FriendRequest> = runRequestOperation("friend_requests") {
        require(fromUid.isNotBlank() && targetProfile.uid.isNotBlank()) {
            "Valid user identities are required to send a friend request."
        }
        require(fromUid != targetProfile.uid) {
            "You cannot send a friend request to yourself."
        }

        val requestId = FriendRequestIdHelper.deterministicId(fromUid, targetProfile.uid)
        val reqRef = requestsCol().document(requestId)
        val myFriendRef = friendDoc(fromUid, FriendRequestIdHelper.registeredFriendDocId(targetProfile.uid))
        val participants = listOf(fromUid, targetProfile.uid).sorted()
        val cleanFromName = fromDisplayName.trim().ifBlank { "Vault Member" }.take(80)
        val cleanTargetName = targetProfile.displayName.trim().ifBlank { "Vault Member" }.take(80)

        db.runTransaction { tx ->
            val existingFriend = tx.get(myFriendRef)
            if (existingFriend.exists()) {
                throw IllegalStateException("You are already connected as friends with $cleanTargetName.")
            }

            val existingReqSnap = tx.get(reqRef)
            val now = System.currentTimeMillis()
            if (existingReqSnap.exists()) {
                val existingStatus = FriendRequestStatus.fromWire(existingReqSnap.getString("status"))
                when (existingStatus) {
                    FriendRequestStatus.PENDING -> {
                        val existingFrom = existingReqSnap.getString("fromUid").orEmpty()
                        if (existingFrom == fromUid) {
                            throw IllegalStateException("Friend request already sent to $cleanTargetName.")
                        } else {
                            throw IllegalStateException(
                                "$cleanTargetName already sent you a friend request. Check your Requests tab to accept."
                            )
                        }
                    }

                    FriendRequestStatus.ACCEPTED -> {
                        throw IllegalStateException("You are already connected as friends with $cleanTargetName.")
                    }

                    FriendRequestStatus.REJECTED, FriendRequestStatus.CANCELLED -> {
                        val existingCreated = existingReqSnap.getLong("createdAtMs") ?: now
                        val safeUpdated = maxOf(now, (existingReqSnap.getLong("updatedAtMs") ?: now) + 1L)
                        val request = FriendRequest(
                            requestId = requestId,
                            fromUid = fromUid,
                            fromDisplayName = cleanFromName,
                            toUid = targetProfile.uid,
                            toDisplayName = cleanTargetName,
                            participantUids = participants,
                            status = FriendRequestStatus.PENDING,
                            createdAtMs = existingCreated,
                            updatedAtMs = safeUpdated
                        )
                        tx.set(reqRef, request.toFirestoreMap())
                        return@runTransaction request
                    }
                }
            }

            val request = FriendRequest(
                requestId = requestId,
                fromUid = fromUid,
                fromDisplayName = cleanFromName,
                toUid = targetProfile.uid,
                toDisplayName = cleanTargetName,
                participantUids = participants,
                status = FriendRequestStatus.PENDING,
                createdAtMs = now,
                updatedAtMs = now
            )
            tx.set(reqRef, request.toFirestoreMap())
            request
        }.await()
    }

    override suspend fun acceptFriendRequest(
        requestId: String,
        recipientUid: String,
        recipientDisplayName: String
    ): Result<Unit> = runRequestOperation("friend_requests/$requestId") {
        val reqRef = requestsCol().document(requestId)
        val cleanRecipientName = recipientDisplayName.trim().ifBlank { "Vault Member" }.take(80)

        db.runTransaction { tx ->
            val reqSnap = tx.get(reqRef)
            require(reqSnap.exists()) { "Friend request no longer exists." }
            val req = reqSnap.toFriendRequest()
            require(req.toUid == recipientUid) {
                "Only the recipient of a friend request can accept it."
            }
            require(req.status == FriendRequestStatus.PENDING) {
                "This friend request is no longer pending."
            }

            val myFriendRef = friendDoc(recipientUid, FriendRequestIdHelper.registeredFriendDocId(req.fromUid))
            val senderFriendRef = friendDoc(req.fromUid, FriendRequestIdHelper.registeredFriendDocId(recipientUid))

            val myExistingFriend = tx.get(myFriendRef)
            val senderExistingFriend = tx.get(senderFriendRef)

            val now = maxOf(System.currentTimeMillis(), req.updatedAtMs + 1L)

            tx.update(
                reqRef,
                mapOf(
                    "status" to FriendRequestStatus.ACCEPTED.wireValue,
                    "toDisplayName" to cleanRecipientName,
                    "updatedAtMs" to now
                )
            )

            if (!myExistingFriend.exists()) {
                tx.set(
                    myFriendRef,
                    mapOf(
                        "contactType" to ContactType.REGISTERED.wireValue,
                        "linkedUid" to req.fromUid,
                        "displayName" to req.fromDisplayName.ifBlank { "Vault Member" }.take(80),
                        "inviteStatus" to FriendInviteStatus.LINKED.wireValue,
                        "createdAtMs" to now,
                        "updatedAtMs" to now
                    )
                )
            }

            if (!senderExistingFriend.exists()) {
                tx.set(
                    senderFriendRef,
                    mapOf(
                        "contactType" to ContactType.REGISTERED.wireValue,
                        "linkedUid" to recipientUid,
                        "displayName" to cleanRecipientName,
                        "inviteStatus" to FriendInviteStatus.LINKED.wireValue,
                        "createdAtMs" to now,
                        "updatedAtMs" to now
                    )
                )
            }
            null
        }.await()
        Unit
    }

    override suspend fun rejectFriendRequest(
        requestId: String,
        recipientUid: String
    ): Result<Unit> = runRequestOperation("friend_requests/$requestId") {
        val reqRef = requestsCol().document(requestId)
        db.runTransaction { tx ->
            val reqSnap = tx.get(reqRef)
            require(reqSnap.exists()) { "Friend request no longer exists." }
            val req = reqSnap.toFriendRequest()
            require(req.toUid == recipientUid) {
                "Only the recipient can decline this friend request."
            }
            require(req.status == FriendRequestStatus.PENDING) {
                "Only pending requests can be declined."
            }
            val now = maxOf(System.currentTimeMillis(), req.updatedAtMs + 1L)
            tx.update(
                reqRef,
                mapOf(
                    "status" to FriendRequestStatus.REJECTED.wireValue,
                    "updatedAtMs" to now
                )
            )
            null
        }.await()
        Unit
    }

    override suspend fun cancelFriendRequest(
        requestId: String,
        senderUid: String
    ): Result<Unit> = runRequestOperation("friend_requests/$requestId") {
        val reqRef = requestsCol().document(requestId)
        db.runTransaction { tx ->
            val reqSnap = tx.get(reqRef)
            require(reqSnap.exists()) { "Friend request no longer exists." }
            val req = reqSnap.toFriendRequest()
            require(req.fromUid == senderUid) {
                "Only the sender can cancel this outgoing friend request."
            }
            require(req.status == FriendRequestStatus.PENDING) {
                "Only pending requests can be cancelled."
            }
            val now = maxOf(System.currentTimeMillis(), req.updatedAtMs + 1L)
            tx.update(
                reqRef,
                mapOf(
                    "status" to FriendRequestStatus.CANCELLED.wireValue,
                    "updatedAtMs" to now
                )
            )
            null
        }.await()
        Unit
    }

    override suspend fun removeFriend(
        currentUid: String,
        friendUid: String
    ): Result<Unit> = runRequestOperation("users/$currentUid/friends") {
        require(currentUid.isNotBlank() && friendUid.isNotBlank() && currentUid != friendUid) {
            "Invalid friend identifier."
        }
        val requestId = FriendRequestIdHelper.deterministicId(currentUid, friendUid)
        val reqRef = requestsCol().document(requestId)
        val myFriendRef = friendDoc(currentUid, FriendRequestIdHelper.registeredFriendDocId(friendUid))
        val otherFriendRef = friendDoc(friendUid, FriendRequestIdHelper.registeredFriendDocId(currentUid))

        db.runTransaction { tx ->
            val mySnap = tx.get(myFriendRef)
            val otherSnap = tx.get(otherFriendRef)
            val reqSnap = tx.get(reqRef)

            if (mySnap.exists()) {
                tx.delete(myFriendRef)
            }
            if (otherSnap.exists()) {
                tx.delete(otherFriendRef)
            }
            if (reqSnap.exists() &&
                FriendRequestStatus.fromWire(reqSnap.getString("status")) == FriendRequestStatus.ACCEPTED
            ) {
                tx.delete(reqRef)
            }
            null
        }.await()
        Unit
    }

    private inline fun <T> runRequestOperation(path: String, block: () -> T): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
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

private fun FriendRequest.toFirestoreMap(): Map<String, Any> = mapOf(
    "fromUid" to fromUid,
    "fromDisplayName" to fromDisplayName,
    "toUid" to toUid,
    "toDisplayName" to toDisplayName,
    "participantUids" to participantUids,
    "status" to status.wireValue,
    "createdAtMs" to createdAtMs,
    "updatedAtMs" to updatedAtMs
)

private fun DocumentSnapshot.toFriendRequest(): FriendRequest {
    val participantsRaw = get("participantUids") as? List<*>
    val participants = participantsRaw?.mapNotNull { it as? String }.orEmpty()
    return FriendRequest(
        requestId = id,
        fromUid = getString("fromUid") ?: "",
        fromDisplayName = getString("fromDisplayName") ?: "Vault Member",
        toUid = getString("toUid") ?: "",
        toDisplayName = getString("toDisplayName") ?: "Vault Member",
        participantUids = participants,
        status = FriendRequestStatus.fromWire(getString("status")),
        createdAtMs = getLong("createdAtMs") ?: 0L,
        updatedAtMs = getLong("updatedAtMs") ?: 0L
    )
}
