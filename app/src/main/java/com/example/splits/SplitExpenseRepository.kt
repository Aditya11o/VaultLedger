package com.example.splits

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
import com.example.friends.FriendRecord
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await
import java.util.UUID

interface SplitExpenseDataSource {
    fun observeSplitExpensesWithSync(uid: String): Flow<SyncStreamEvent<List<SharedExpenseSplit>>>

    suspend fun createSplitExpense(
        payerUid: String,
        payerName: String,
        title: String,
        note: String,
        categoryId: String,
        currencyCode: String,
        totalAmountCents: Long,
        selectedFriends: List<FriendRecord>,
        splitType: SplitType = SplitType.EQUAL,
        payerShareCents: Long? = null,
        customFriendSharesCents: Map<String, Long> = emptyMap(),
        payerUpiId: String = ""
    ): Result<SharedExpenseSplit>

    suspend fun markParticipantPaid(
        splitId: String,
        targetUid: String,
        actorUid: String
    ): Result<SharedExpenseSplit>

    suspend fun claimParticipantPaid(
        splitId: String,
        actorUid: String,
        claimNote: String = ""
    ): Result<SharedExpenseSplit> =
        Result.failure(UnsupportedOperationException("Payment claim not configured."))

    suspend fun declinePaymentClaim(
        splitId: String,
        targetUid: String,
        actorUid: String
    ): Result<SharedExpenseSplit> =
        Result.failure(UnsupportedOperationException("Decline claim not configured."))

    suspend fun settleAllForFriend(
        splitIds: List<String>,
        targetUid: String,
        actorUid: String
    ): Result<Int> =
        Result.failure(UnsupportedOperationException("Batch settle not configured."))

    suspend fun claimAllPaidForPayer(
        splitIds: List<String>,
        actorUid: String,
        claimNote: String = ""
    ): Result<Int> =
        Result.failure(UnsupportedOperationException("Batch claim not configured."))

    suspend fun sendReminderPing(
        splitId: String,
        targetUid: String,
        actorUid: String
    ): Result<SharedExpenseSplit>
}

object NoOpSplitExpenseDataSource : SplitExpenseDataSource {
    override fun observeSplitExpensesWithSync(uid: String): Flow<SyncStreamEvent<List<SharedExpenseSplit>>> =
        flowOf(SyncStreamEvent.Data(SyncSnapshot(data = emptyList(), isFromCache = false, hasPendingWrites = false)))

    override suspend fun createSplitExpense(
        payerUid: String,
        payerName: String,
        title: String,
        note: String,
        categoryId: String,
        currencyCode: String,
        totalAmountCents: Long,
        selectedFriends: List<FriendRecord>,
        splitType: SplitType,
        payerShareCents: Long?,
        customFriendSharesCents: Map<String, Long>,
        payerUpiId: String
    ): Result<SharedExpenseSplit> = Result.failure(UnsupportedOperationException("Split expenses not configured."))

    override suspend fun markParticipantPaid(
        splitId: String,
        targetUid: String,
        actorUid: String
    ): Result<SharedExpenseSplit> = Result.failure(UnsupportedOperationException("Split expenses not configured."))

    override suspend fun sendReminderPing(
        splitId: String,
        targetUid: String,
        actorUid: String
    ): Result<SharedExpenseSplit> = Result.failure(UnsupportedOperationException("Split expenses not configured."))
}

/**
 * Firestore-backed real-time repository for `/shared_expenses/{splitId}`.
 * Uses a single-field `whereArrayContains("participantUids", uid)` listener with local sorting
 * so Production Firestore requires ZERO composite indexes and updates live across all devices.
 */
class SplitExpenseRepository(
    context: Context,
    private val retryPolicy: SyncRetryPolicy = SyncRetryPolicy()
) : SplitExpenseDataSource {

    private val db: FirebaseFirestore = FirestoreProvider.getInstance(context)
    private fun splitsCol() = db.collection("shared_expenses")

    override fun observeSplitExpensesWithSync(uid: String): Flow<SyncStreamEvent<List<SharedExpenseSplit>>> =
        resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST shared_expenses",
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
                    path = "shared_expenses",
                    expectedUid = uid,
                    streamName = "shared_expenses"
                ).userMessage
            }
        ) {
            callbackFlow {
                val reg = splitsCol()
                    .whereArrayContains("participantUids", uid)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val splits = snaps.documents
                            .map { it.toSharedExpenseSplit() }
                            .sortedWith(
                                compareBy<SharedExpenseSplit> { it.isSettled }
                                    .thenByDescending { it.updatedAtMs }
                            )
                        trySend(
                            SyncSnapshot(
                                data = splits,
                                isFromCache = snaps.metadata.isFromCache,
                                hasPendingWrites = snaps.metadata.hasPendingWrites()
                            )
                        )
                    }
                awaitClose { reg.remove() }
            }
        }

    override suspend fun createSplitExpense(
        payerUid: String,
        payerName: String,
        title: String,
        note: String,
        categoryId: String,
        currencyCode: String,
        totalAmountCents: Long,
        selectedFriends: List<FriendRecord>,
        splitType: SplitType,
        payerShareCents: Long?,
        customFriendSharesCents: Map<String, Long>,
        payerUpiId: String
    ): Result<SharedExpenseSplit> = try {
        val cleanTitle = title.trim().take(80)
        require(cleanTitle.isNotBlank()) { "Expense title is required for splitting." }
        val cleanUpi = UpiPaymentHelper.normalizeUpiId(payerUpiId)
        if (cleanUpi.isNotEmpty()) {
            require(UpiPaymentHelper.isValidUpiId(cleanUpi)) {
                "Enter a valid UPI ID (e.g. name@okicici) or leave it blank."
            }
        }
        val now = System.currentTimeMillis()
        val computed = when (splitType) {
            SplitType.EQUAL -> SplitMath.computeEqualSplit(
                totalAmountCents = totalAmountCents,
                payerUid = payerUid,
                payerName = payerName,
                selectedFriends = selectedFriends,
                nowMs = now
            )

            SplitType.CUSTOM -> SplitMath.computeCustomSplit(
                totalAmountCents = totalAmountCents,
                payerUid = payerUid,
                payerName = payerName,
                payerShareCents = payerShareCents ?: 0L,
                selectedFriends = selectedFriends,
                customFriendSharesCents = customFriendSharesCents,
                nowMs = now
            )
        }
        val splitId = "split_${UUID.randomUUID().toString().replace("-", "").take(14)}"
        val split = SharedExpenseSplit(
            id = splitId,
            title = cleanTitle,
            note = note.trim().take(240),
            categoryId = categoryId.trim().ifBlank { "cat_dining" }.take(64),
            currencyCode = currencyCode.trim().ifBlank { "USD" }.take(8),
            totalAmountCents = totalAmountCents,
            payerUid = payerUid,
            payerName = payerName.trim().ifBlank { "Vault Member" }.take(80),
            participantUids = computed.participantUids,
            shares = computed.shares,
            status = SharedExpenseSplit.STATUS_ACTIVE,
            splitType = computed.splitType,
            payerUpiId = cleanUpi,
            createdAtMs = now,
            updatedAtMs = now
        )
        splitsCol().document(splitId).set(split.toFirestoreMap()).await()
        Result.success(split)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = e,
                    operation = FirestoreOperation.WRITE,
                    path = "shared_expenses",
                    expectedUid = payerUid,
                    streamName = "shared_expenses"
                ).userMessage,
                e
            )
        )
    }

    override suspend fun markParticipantPaid(
        splitId: String,
        targetUid: String,
        actorUid: String
    ): Result<SharedExpenseSplit> = try {
        val docRef = splitsCol().document(splitId)
        val updatedSplit = db.runTransaction { tx ->
            val snap = tx.get(docRef)
            require(snap.exists()) { "Split expense record no longer exists." }
            val current = snap.toSharedExpenseSplit()
            require(current.payerUid == actorUid) { "Only the payer can mark a friend's share as paid." }
            val existingShare = current.shares[targetUid]
                ?: throw IllegalArgumentException("Participant not found in this split.")
            if (existingShare.isPaid) {
                return@runTransaction current
            }
            val now = maxOf(System.currentTimeMillis(), current.updatedAtMs + 1L)
            val updatedShares = LinkedHashMap(current.shares)
            updatedShares[targetUid] = existingShare.copy(
                status = SplitShareStatus.PAID,
                paidAtMs = now
            )
            val allPaid = updatedShares.values.all { it.isPaid }
            val nextStatus = if (allPaid) SharedExpenseSplit.STATUS_SETTLED else SharedExpenseSplit.STATUS_ACTIVE
            val next = current.copy(
                shares = updatedShares,
                status = nextStatus,
                updatedAtMs = now
            )
            tx.set(docRef, next.toFirestoreMap())
            next
        }.await()
        Result.success(updatedSplit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = e,
                    operation = FirestoreOperation.WRITE,
                    path = "shared_expenses/$splitId",
                    expectedUid = actorUid,
                    streamName = "shared_expenses"
                ).userMessage,
                e
            )
        )
    }

    override suspend fun claimParticipantPaid(
        splitId: String,
        actorUid: String,
        claimNote: String
    ): Result<SharedExpenseSplit> = try {
        val docRef = splitsCol().document(splitId)
        val cleanNote = claimNote.trim().take(80)
        val updatedSplit = db.runTransaction { tx ->
            val snap = tx.get(docRef)
            require(snap.exists()) { "Split expense record no longer exists." }
            val current = snap.toSharedExpenseSplit()
            require(current.payerUid != actorUid) { "The payer does not need to claim their own payment." }
            val existingShare = current.shares[actorUid]
                ?: throw IllegalArgumentException("You are not listed as a participant on this split.")
            require(!existingShare.isPaid) { "Your share has already been confirmed as Paid." }
            val now = maxOf(System.currentTimeMillis(), current.updatedAtMs + 1L)
            val updatedShares = LinkedHashMap(current.shares)
            updatedShares[actorUid] = existingShare.copy(
                status = SplitShareStatus.PAYMENT_CLAIMED,
                claimedPaidAtMs = now,
                claimNote = cleanNote
            )
            val next = current.copy(
                shares = updatedShares,
                updatedAtMs = now
            )
            tx.set(docRef, next.toFirestoreMap())
            next
        }.await()
        Result.success(updatedSplit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = e,
                    operation = FirestoreOperation.WRITE,
                    path = "shared_expenses/$splitId",
                    expectedUid = actorUid,
                    streamName = "shared_expenses"
                ).userMessage,
                e
            )
        )
    }

    override suspend fun declinePaymentClaim(
        splitId: String,
        targetUid: String,
        actorUid: String
    ): Result<SharedExpenseSplit> = try {
        val docRef = splitsCol().document(splitId)
        val updatedSplit = db.runTransaction { tx ->
            val snap = tx.get(docRef)
            require(snap.exists()) { "Split expense record no longer exists." }
            val current = snap.toSharedExpenseSplit()
            require(current.payerUid == actorUid) { "Only the payer can update a payment claim." }
            val existingShare = current.shares[targetUid]
                ?: throw IllegalArgumentException("Participant not found in this split.")
            require(existingShare.isClaimedPaid) { "${existingShare.displayName} does not have a pending payment claim." }
            val now = maxOf(System.currentTimeMillis(), current.updatedAtMs + 1L)
            val updatedShares = LinkedHashMap(current.shares)
            updatedShares[targetUid] = existingShare.copy(
                status = SplitShareStatus.UNPAID,
                lastRemindedAtMs = now,
                claimedPaidAtMs = 0L,
                claimNote = ""
            )
            val next = current.copy(
                shares = updatedShares,
                status = SharedExpenseSplit.STATUS_ACTIVE,
                updatedAtMs = now
            )
            tx.set(docRef, next.toFirestoreMap())
            next
        }.await()
        Result.success(updatedSplit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = e,
                    operation = FirestoreOperation.WRITE,
                    path = "shared_expenses/$splitId",
                    expectedUid = actorUid,
                    streamName = "shared_expenses"
                ).userMessage,
                e
            )
        )
    }

    override suspend fun settleAllForFriend(
        splitIds: List<String>,
        targetUid: String,
        actorUid: String
    ): Result<Int> = try {
        val uniqueIds = splitIds.distinct().filter { it.isNotBlank() }
        require(uniqueIds.isNotEmpty()) { "No open bills to settle." }
        var settledCount = 0
        // Chunk by 25 to stay well within Firestore transaction limits while remaining atomic per chunk
        uniqueIds.chunked(25).forEach { chunk ->
            val chunkSettled = db.runTransaction { tx ->
                val refs = chunk.map { splitsCol().document(it) }
                // Firestore transactions require all reads before any writes
                val snaps = refs.map { ref -> ref to tx.get(ref) }
                var updatedInChunk = 0
                snaps.forEach { (docRef, snap) ->
                    if (!snap.exists()) return@forEach
                    val current = snap.toSharedExpenseSplit()
                    if (current.payerUid != actorUid) return@forEach
                    val existingShare = current.shares[targetUid] ?: return@forEach
                    if (existingShare.isPaid) return@forEach

                    val now = maxOf(System.currentTimeMillis(), current.updatedAtMs + 1L)
                    val updatedShares = LinkedHashMap(current.shares)
                    updatedShares[targetUid] = existingShare.copy(
                        status = SplitShareStatus.PAID,
                        paidAtMs = now
                    )
                    val allPaid = updatedShares.values.all { it.isPaid }
                    val nextStatus = if (allPaid) SharedExpenseSplit.STATUS_SETTLED else SharedExpenseSplit.STATUS_ACTIVE
                    val next = current.copy(
                        shares = updatedShares,
                        status = nextStatus,
                        updatedAtMs = now
                    )
                    tx.set(docRef, next.toFirestoreMap())
                    updatedInChunk += 1
                }
                updatedInChunk
            }.await()
            settledCount += chunkSettled
        }
        Result.success(settledCount)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = e,
                    operation = FirestoreOperation.WRITE,
                    path = "shared_expenses",
                    expectedUid = actorUid,
                    streamName = "shared_expenses"
                ).userMessage,
                e
            )
        )
    }

    override suspend fun claimAllPaidForPayer(
        splitIds: List<String>,
        actorUid: String,
        claimNote: String
    ): Result<Int> = try {
        val uniqueIds = splitIds.distinct().filter { it.isNotBlank() }
        require(uniqueIds.isNotEmpty()) { "No pending bills to mark as paid." }
        val cleanNote = claimNote.trim().take(80)
        var claimedCount = 0
        uniqueIds.chunked(25).forEach { chunk ->
            val chunkClaimed = db.runTransaction { tx ->
                val refs = chunk.map { splitsCol().document(it) }
                val snaps = refs.map { ref -> ref to tx.get(ref) }
                var updatedInChunk = 0
                snaps.forEach { (docRef, snap) ->
                    if (!snap.exists()) return@forEach
                    val current = snap.toSharedExpenseSplit()
                    if (current.payerUid == actorUid) return@forEach
                    val existingShare = current.shares[actorUid] ?: return@forEach
                    if (existingShare.isPaid) return@forEach

                    val now = maxOf(System.currentTimeMillis(), current.updatedAtMs + 1L)
                    val updatedShares = LinkedHashMap(current.shares)
                    updatedShares[actorUid] = existingShare.copy(
                        status = SplitShareStatus.PAYMENT_CLAIMED,
                        claimedPaidAtMs = now,
                        claimNote = cleanNote
                    )
                    val next = current.copy(
                        shares = updatedShares,
                        updatedAtMs = now
                    )
                    tx.set(docRef, next.toFirestoreMap())
                    updatedInChunk += 1
                }
                updatedInChunk
            }.await()
            claimedCount += chunkClaimed
        }
        Result.success(claimedCount)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = e,
                    operation = FirestoreOperation.WRITE,
                    path = "shared_expenses",
                    expectedUid = actorUid,
                    streamName = "shared_expenses"
                ).userMessage,
                e
            )
        )
    }

    override suspend fun sendReminderPing(
        splitId: String,
        targetUid: String,
        actorUid: String
    ): Result<SharedExpenseSplit> = try {
        val docRef = splitsCol().document(splitId)
        val updatedSplit = db.runTransaction { tx ->
            val snap = tx.get(docRef)
            require(snap.exists()) { "Split expense record no longer exists." }
            val current = snap.toSharedExpenseSplit()
            require(current.payerUid == actorUid) { "Only the payer can send payment reminders." }
            val existingShare = current.shares[targetUid]
                ?: throw IllegalArgumentException("Participant not found in this split.")
            require(existingShare.isUnpaid) { "${existingShare.displayName} has already paid." }
            val now = maxOf(System.currentTimeMillis(), current.updatedAtMs + 1L)
            val updatedShares = LinkedHashMap(current.shares)
            updatedShares[targetUid] = existingShare.copy(lastRemindedAtMs = now)
            val next = current.copy(
                shares = updatedShares,
                updatedAtMs = now
            )
            tx.set(docRef, next.toFirestoreMap())
            next
        }.await()
        Result.success(updatedSplit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(
            VaultSyncException(
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = e,
                    operation = FirestoreOperation.WRITE,
                    path = "shared_expenses/$splitId",
                    expectedUid = actorUid,
                    streamName = "shared_expenses"
                ).userMessage,
                e
            )
        )
    }
}

@Suppress("UNCHECKED_CAST")
internal fun DocumentSnapshot.toSharedExpenseSplit(): SharedExpenseSplit {
    val participantUids = (get("participantUids") as? List<*>)
        ?.mapNotNull { it as? String }
        ?: emptyList()
    val rawShares = get("shares") as? Map<*, *> ?: emptyMap<Any?, Any?>()
    val parsedShares = LinkedHashMap<String, SplitParticipantShare>()
    rawShares.forEach { (key, value) ->
        val uidKey = key as? String ?: return@forEach
        val map = value as? Map<*, *> ?: return@forEach
        parsedShares[uidKey] = SplitParticipantShare(
            uid = (map["uid"] as? String) ?: uidKey,
            displayName = (map["displayName"] as? String) ?: "Vault Member",
            shareCents = (map["shareCents"] as? Number)?.toLong() ?: 0L,
            status = SplitShareStatus.fromWire(map["status"] as? String),
            paidAtMs = (map["paidAtMs"] as? Number)?.toLong() ?: 0L,
            lastRemindedAtMs = (map["lastRemindedAtMs"] as? Number)?.toLong() ?: 0L,
            claimedPaidAtMs = (map["claimedPaidAtMs"] as? Number)?.toLong() ?: 0L,
            claimNote = (map["claimNote"] as? String) ?: ""
        )
    }
    return SharedExpenseSplit(
        id = getString("id") ?: id,
        title = getString("title") ?: "Split Expense",
        note = getString("note") ?: "",
        categoryId = getString("categoryId") ?: "cat_dining",
        currencyCode = getString("currencyCode") ?: "USD",
        totalAmountCents = getLong("totalAmountCents") ?: 0L,
        payerUid = getString("payerUid") ?: "",
        payerName = getString("payerName") ?: "Vault Member",
        participantUids = participantUids,
        shares = parsedShares,
        status = getString("status") ?: SharedExpenseSplit.STATUS_ACTIVE,
        splitType = SplitType.fromWire(getString("splitType")),
        payerUpiId = getString("payerUpiId") ?: "",
        createdAtMs = getLong("createdAtMs") ?: 0L,
        updatedAtMs = getLong("updatedAtMs") ?: 0L
    )
}
