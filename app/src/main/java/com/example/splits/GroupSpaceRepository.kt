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
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await
import java.util.UUID

interface GroupSpaceDataSource {
    fun observeGroupSpacesWithSync(uid: String): Flow<SyncStreamEvent<List<GroupSpace>>> = flowOf(
        SyncStreamEvent.Data(SyncSnapshot(emptyList(), isFromCache = false, hasPendingWrites = false))
    )

    fun observeGroupExpensesWithSync(
        groupId: String,
        uid: String
    ): Flow<SyncStreamEvent<List<GroupSpaceExpense>>> = flowOf(
        SyncStreamEvent.Data(SyncSnapshot(emptyList(), isFromCache = false, hasPendingWrites = false))
    )

    suspend fun createGroupSpace(
        creatorUid: String,
        creatorName: String,
        creatorUpiId: String,
        name: String,
        description: String,
        currencyCode: String,
        members: Map<String, String>,
        memberUpiIds: Map<String, String> = emptyMap()
    ): Result<GroupSpace> = Result.failure(UnsupportedOperationException("Group spaces are not configured."))

    suspend fun addGroupExpense(
        group: GroupSpace,
        paidByUid: String,
        paidByName: String,
        title: String,
        amountCents: Long,
        shareByUid: Map<String, Long>,
        isSettlement: Boolean = false,
        note: String = "",
        createdByUid: String = "",
        settlementStatus: String = GroupSettlementStatus.CONFIRMED
    ): Result<GroupSpaceExpense> = Result.failure(UnsupportedOperationException("Group spaces are not configured."))

    suspend fun updateGroupMetadata(
        groupId: String,
        name: String,
        description: String,
        archived: Boolean
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Group spaces are not configured."))

    suspend fun updateGroupMembers(
        groupId: String,
        memberUids: List<String>,
        memberNames: Map<String, String>,
        memberUpiIds: Map<String, String>
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Group spaces are not configured."))

    suspend fun leaveGroupSpace(
        groupId: String,
        memberUid: String
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Group spaces are not configured."))

    suspend fun decideGroupSettlement(
        groupId: String,
        expenseId: String,
        confirmerUid: String,
        accept: Boolean
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Group spaces are not configured."))

    suspend fun reverseGroupExpense(
        group: GroupSpace,
        originalExpense: GroupSpaceExpense,
        reversedByUid: String,
        reversedByName: String,
        note: String = ""
    ): Result<GroupSpaceExpense> = Result.failure(UnsupportedOperationException("Group spaces are not configured."))

    suspend fun deleteGroupSpace(groupId: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("Group spaces are not configured."))
}

object NoOpGroupSpaceDataSource : GroupSpaceDataSource

class FirestoreGroupSpaceRepository(
    context: Context,
    private val retryPolicy: SyncRetryPolicy = SyncRetryPolicy()
) : GroupSpaceDataSource {

    private val db: FirebaseFirestore = FirestoreProvider.getInstance(context)

    private fun groupsCol() = db.collection("group_spaces")
    private fun expensesCol(groupId: String) = groupsCol().document(groupId).collection("expenses")
    private fun reversalsCol(groupId: String) = groupsCol().document(groupId).collection("reversals")

    private suspend fun recoverAuthSessionOnce(expectedUid: String): Boolean {
        val readiness = ensureAuthAndAppCheckReady(
            expectedUid = expectedUid,
            forceRefreshIdToken = true,
            forceRefreshAppCheck = true
        )
        return readiness.isAuthReady
    }

    private inline fun <T> runOp(
        operation: FirestoreOperation,
        path: String,
        block: () -> T
    ): Result<T> = try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: IllegalStateException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(VaultSyncException(FirestoreErrorHandler.handle(e, operation, path), e))
    }

    override fun observeGroupSpacesWithSync(uid: String): Flow<SyncStreamEvent<List<GroupSpace>>> =
        resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST group_spaces",
            onPermissionRecovery = { recoverAuthSessionOnce(uid) },
            formatError = { err ->
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = err,
                    operation = FirestoreOperation.LIST,
                    path = "group_spaces",
                    expectedUid = uid,
                    streamName = "group_spaces"
                ).userMessage
            }
        ) {
            callbackFlow {
                val reg = groupsCol()
                    .whereArrayContains("memberUids", uid)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val groups = snaps.documents
                            .map { it.toGroupSpace() }
                            .sortedByDescending { it.updatedAtMs }
                        trySend(
                            SyncSnapshot(
                                data = groups,
                                isFromCache = snaps.metadata.isFromCache,
                                hasPendingWrites = snaps.metadata.hasPendingWrites()
                            )
                        )
                    }
                awaitClose { reg.remove() }
            }
        }

    override fun observeGroupExpensesWithSync(
        groupId: String,
        uid: String
    ): Flow<SyncStreamEvent<List<GroupSpaceExpense>>> =
        resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST group_spaces/{groupId}/expenses",
            onPermissionRecovery = { recoverAuthSessionOnce(uid) },
            formatError = { err ->
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = err,
                    operation = FirestoreOperation.LIST,
                    path = "group_spaces/$groupId/expenses",
                    expectedUid = uid,
                    streamName = "group_expenses"
                ).userMessage
            }
        ) {
            callbackFlow {
                val reg = expensesCol(groupId)
                    .orderBy("occurredAtMs", Query.Direction.DESCENDING)
                    .limit(150)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val list = snaps.documents.map { it.toGroupExpense(groupId) }
                        trySend(
                            SyncSnapshot(
                                data = list,
                                isFromCache = snaps.metadata.isFromCache,
                                hasPendingWrites = snaps.metadata.hasPendingWrites()
                            )
                        )
                    }
                awaitClose { reg.remove() }
            }
        }

    override suspend fun createGroupSpace(
        creatorUid: String,
        creatorName: String,
        creatorUpiId: String,
        name: String,
        description: String,
        currencyCode: String,
        members: Map<String, String>,
        memberUpiIds: Map<String, String>
    ): Result<GroupSpace> = runOp(FirestoreOperation.WRITE, "group_spaces") {
        val cleanName = name.trim().take(60)
        require(cleanName.isNotBlank()) { "Group name is required." }
        val allNames = LinkedHashMap<String, String>()
        allNames[creatorUid] = creatorName.trim().ifBlank { "You" }.take(60)
        members.forEach { (uid, displayName) ->
            if (uid.isNotBlank()) {
                allNames[uid.trim()] = displayName.trim().ifBlank { "Member" }.take(60)
            }
        }
        require(allNames.size in 2..20) { "Select at least 1 friend (max 20 members)." }
        val allUpis = LinkedHashMap<String, String>()
        if (creatorUpiId.isNotBlank()) allUpis[creatorUid] = creatorUpiId.trim().take(80)
        memberUpiIds.forEach { (uid, upi) ->
            if (uid.isNotBlank() && upi.isNotBlank()) allUpis[uid.trim()] = upi.trim().take(80)
        }
        val now = System.currentTimeMillis()
        val id = "grp_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val group = GroupSpace(
            id = id,
            name = cleanName,
            description = description.trim().take(160),
            currencyCode = currencyCode.trim().uppercase().ifBlank { "INR" },
            createdByUid = creatorUid,
            memberUids = allNames.keys.toList(),
            memberNames = allNames,
            memberUpiIds = allUpis,
            totalSpendCents = 0L,
            expenseCount = 0,
            archived = false,
            createdAtMs = now,
            updatedAtMs = now
        )
        val docMap = mapOf(
            "name" to group.name,
            "description" to group.description,
            "currencyCode" to group.currencyCode,
            "createdByUid" to group.createdByUid,
            "memberUids" to group.memberUids,
            "memberNames" to group.memberNames,
            "memberUpiIds" to group.memberUpiIds,
            "totalSpendCents" to 0L,
            "expenseCount" to 0,
            "archived" to false,
            "createdAtMs" to now,
            "updatedAtMs" to now
        )
        groupsCol().document(id).set(docMap).await()
        group
    }

    override suspend fun addGroupExpense(
        group: GroupSpace,
        paidByUid: String,
        paidByName: String,
        title: String,
        amountCents: Long,
        shareByUid: Map<String, Long>,
        isSettlement: Boolean,
        note: String,
        createdByUid: String,
        settlementStatus: String
    ): Result<GroupSpaceExpense> = runOp(FirestoreOperation.WRITE, "group_spaces/${group.id}/expenses") {
        val cleanTitle = title.trim().take(80)
        require(cleanTitle.isNotBlank()) { "Description is required." }
        require(amountCents > 0L) { "Amount must be greater than zero." }
        require(shareByUid.isNotEmpty() && shareByUid.values.sum() == amountCents) {
            "Member shares must sum exactly to the total amount."
        }
        val effectiveStatus = if (!isSettlement) {
            GroupSettlementStatus.CONFIRMED
        } else if (settlementStatus in setOf(
                GroupSettlementStatus.CONFIRMED,
                GroupSettlementStatus.PENDING_CONFIRMATION,
                GroupSettlementStatus.DECLINED
            )
        ) {
            settlementStatus
        } else {
            GroupSettlementStatus.PENDING_CONFIRMATION
        }
        val now = maxOf(System.currentTimeMillis(), group.updatedAtMs)
        val expId = "gexp_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val groupRef = groupsCol().document(group.id)
        val expRef = expensesCol(group.id).document(expId)

        var savedExp = GroupSpaceExpense(
            id = expId,
            groupId = group.id,
            memberUids = group.memberUids,
            title = cleanTitle,
            paidByUid = paidByUid,
            paidByName = paidByName.trim().ifBlank { "Member" }.take(60),
            amountCents = amountCents,
            shareByUid = shareByUid,
            isSettlement = isSettlement,
            settlementStatus = effectiveStatus,
            createdByUid = createdByUid,
            note = note.trim().take(200),
            occurredAtMs = now,
            createdAtMs = now
        )

        db.runTransaction { tx ->
            val snap = tx.get(groupRef)
            require(snap.exists()) { "Group space no longer exists." }
            require(snap.getBoolean("archived") != true) { "Unarchive this group before adding entries." }
            val currentMembers = (snap.get("memberUids") as? List<*>)
                ?.mapNotNull { it as? String }
                ?.takeIf { it.isNotEmpty() }
                ?: group.memberUids
            require(paidByUid in currentMembers) { "Payer is no longer a member of this group." }
            val currentTotal = snap.getLong("totalSpendCents") ?: 0L
            val currentCount = (snap.getLong("expenseCount") ?: 0L).toInt()
            val updatedAt = maxOf(now, snap.getLong("updatedAtMs") ?: 0L)
            val confirmedBy = if (isSettlement && effectiveStatus == GroupSettlementStatus.CONFIRMED && createdByUid.isNotBlank()) {
                createdByUid
            } else {
                ""
            }
            val confirmedAt = if (confirmedBy.isNotBlank()) updatedAt else 0L

            val expMap = mutableMapOf<String, Any>(
                "groupId" to group.id,
                "memberUids" to currentMembers,
                "title" to cleanTitle,
                "paidByUid" to paidByUid,
                "paidByName" to savedExp.paidByName,
                "amountCents" to amountCents,
                "shareByUid" to shareByUid,
                "isSettlement" to isSettlement,
                "settlementStatus" to effectiveStatus,
                "isReversal" to false,
                "note" to savedExp.note,
                "occurredAtMs" to updatedAt,
                "createdAtMs" to updatedAt
            )
            if (createdByUid.isNotBlank()) {
                expMap["createdByUid"] = createdByUid
            }
            if (confirmedBy.isNotBlank()) {
                expMap["confirmedByUid"] = confirmedBy
                expMap["confirmedAtMs"] = confirmedAt
            }

            savedExp = savedExp.copy(
                memberUids = currentMembers,
                confirmedByUid = confirmedBy,
                confirmedAtMs = confirmedAt,
                occurredAtMs = updatedAt,
                createdAtMs = updatedAt
            )

            tx.set(expRef, expMap)
            tx.update(
                groupRef,
                mapOf(
                    "totalSpendCents" to (if (isSettlement) currentTotal else currentTotal + amountCents),
                    "expenseCount" to (currentCount + 1),
                    "updatedAtMs" to updatedAt
                )
            )
            null
        }.await()
        savedExp
    }

    override suspend fun updateGroupMetadata(
        groupId: String,
        name: String,
        description: String,
        archived: Boolean
    ): Result<Unit> = runOp(FirestoreOperation.WRITE, "group_spaces/$groupId") {
        val cleanName = name.trim().take(60)
        require(cleanName.isNotBlank()) { "Group name is required." }
        val cleanDesc = description.trim().take(160)
        val groupRef = groupsCol().document(groupId)
        db.runTransaction { tx ->
            val snap = tx.get(groupRef)
            require(snap.exists()) { "Group space no longer exists." }
            val updatedAt = maxOf(System.currentTimeMillis(), snap.getLong("updatedAtMs") ?: 0L)
            tx.update(
                groupRef,
                mapOf(
                    "name" to cleanName,
                    "description" to cleanDesc,
                    "archived" to archived,
                    "updatedAtMs" to updatedAt
                )
            )
            null
        }.await()
    }

    override suspend fun updateGroupMembers(
        groupId: String,
        memberUids: List<String>,
        memberNames: Map<String, String>,
        memberUpiIds: Map<String, String>
    ): Result<Unit> = runOp(FirestoreOperation.WRITE, "group_spaces/$groupId") {
        val cleanUids = memberUids.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        require(cleanUids.size in 2..20) { "A group must have between 2 and 20 members." }
        val cleanNames = LinkedHashMap<String, String>()
        cleanUids.forEach { uid ->
            cleanNames[uid] = memberNames[uid]?.trim()?.ifBlank { "Member" }?.take(60) ?: "Member"
        }
        val cleanUpis = LinkedHashMap<String, String>()
        cleanUids.forEach { uid ->
            val upi = memberUpiIds[uid]?.trim().orEmpty()
            if (upi.isNotBlank()) cleanUpis[uid] = upi.take(80)
        }
        val groupRef = groupsCol().document(groupId)
        db.runTransaction { tx ->
            val snap = tx.get(groupRef)
            require(snap.exists()) { "Group space no longer exists." }
            val creatorUid = snap.getString("createdByUid").orEmpty()
            require(creatorUid.isBlank() || creatorUid in cleanUids) {
                "The group creator cannot be removed."
            }
            val updatedAt = maxOf(System.currentTimeMillis(), snap.getLong("updatedAtMs") ?: 0L)
            tx.update(
                groupRef,
                mapOf(
                    "memberUids" to cleanUids,
                    "memberNames" to cleanNames,
                    "memberUpiIds" to cleanUpis,
                    "updatedAtMs" to updatedAt
                )
            )
            null
        }.await()
    }

    override suspend fun leaveGroupSpace(
        groupId: String,
        memberUid: String
    ): Result<Unit> = runOp(FirestoreOperation.WRITE, "group_spaces/$groupId") {
        require(memberUid.isNotBlank()) { "Invalid member ID." }
        val groupRef = groupsCol().document(groupId)
        db.runTransaction { tx ->
            val snap = tx.get(groupRef)
            require(snap.exists()) { "Group space no longer exists." }
            val creatorUid = snap.getString("createdByUid").orEmpty()
            require(memberUid != creatorUid) { "The group creator cannot leave. Archive or delete the group instead." }
            val currentUids = (snap.get("memberUids") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
            require(memberUid in currentUids) { "You are no longer a member of this group." }
            require(currentUids.size > 2) { "Groups need at least 2 members. Ask the creator to archive or delete this group." }
            val nextUids = currentUids.filter { it != memberUid }
            val nextNames = ((snap.get("memberNames") as? Map<*, *>) ?: emptyMap<Any, Any>())
                .entries
                .mapNotNull { (k, v) -> if (k is String && v is String && k != memberUid) k to v else null }
                .toMap()
            val nextUpis = ((snap.get("memberUpiIds") as? Map<*, *>) ?: emptyMap<Any, Any>())
                .entries
                .mapNotNull { (k, v) -> if (k is String && v is String && k != memberUid) k to v else null }
                .toMap()
            val updatedAt = maxOf(System.currentTimeMillis(), snap.getLong("updatedAtMs") ?: 0L)
            tx.update(
                groupRef,
                mapOf(
                    "memberUids" to nextUids,
                    "memberNames" to nextNames,
                    "memberUpiIds" to nextUpis,
                    "updatedAtMs" to updatedAt
                )
            )
            null
        }.await()
    }

    override suspend fun decideGroupSettlement(
        groupId: String,
        expenseId: String,
        confirmerUid: String,
        accept: Boolean
    ): Result<Unit> = runOp(FirestoreOperation.WRITE, "group_spaces/$groupId/expenses/$expenseId") {
        require(confirmerUid.isNotBlank()) { "Sign in required." }
        val expRef = expensesCol(groupId).document(expenseId)
        val nextStatus = if (accept) GroupSettlementStatus.CONFIRMED else GroupSettlementStatus.DECLINED
        db.runTransaction { tx ->
            val snap = tx.get(expRef)
            require(snap.exists()) { "Settlement entry no longer exists." }
            val isSettlement = snap.getBoolean("isSettlement") ?: false
            val isReversal = snap.getBoolean("isReversal") ?: false
            val currentStatus = snap.getString("settlementStatus") ?: GroupSettlementStatus.CONFIRMED
            require(isSettlement && !isReversal && currentStatus == GroupSettlementStatus.PENDING_CONFIRMATION) {
                "This settlement has already been decided."
            }
            val now = maxOf(System.currentTimeMillis(), snap.getLong("occurredAtMs") ?: 0L)
            tx.update(
                expRef,
                mapOf(
                    "settlementStatus" to nextStatus,
                    "confirmedByUid" to confirmerUid,
                    "confirmedAtMs" to now
                )
            )
            null
        }.await()
    }

    override suspend fun reverseGroupExpense(
        group: GroupSpace,
        originalExpense: GroupSpaceExpense,
        reversedByUid: String,
        reversedByName: String,
        note: String
    ): Result<GroupSpaceExpense> = runOp(FirestoreOperation.WRITE, "group_spaces/${group.id}/expenses") {
        require(!originalExpense.isReversal) { "A reversal entry cannot be reversed." }
        require(!originalExpense.isDeclinedSettlement) { "Declined settlements do not affect balances." }
        val groupRef = groupsCol().document(group.id)
        val origRef = expensesCol(group.id).document(originalExpense.id)
        val lockRef = reversalsCol(group.id).document(originalExpense.id)
        val revId = "grev_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val revRef = expensesCol(group.id).document(revId)
        val revTitle = "Reversal: ${originalExpense.title}".trim().take(80)
        val revNote = note.trim().ifBlank { "Reversed by ${reversedByName.ifBlank { "Member" }}" }.take(200)

        var savedRev = GroupSpaceExpense(
            id = revId,
            groupId = group.id,
            memberUids = group.memberUids,
            title = revTitle,
            paidByUid = originalExpense.paidByUid,
            paidByName = originalExpense.paidByName.ifBlank { "Member" }.take(60),
            amountCents = originalExpense.amountCents,
            shareByUid = originalExpense.shareByUid,
            isSettlement = originalExpense.isSettlement,
            settlementStatus = GroupSettlementStatus.CONFIRMED,
            isReversal = true,
            reversesExpenseId = originalExpense.id,
            createdByUid = reversedByUid,
            note = revNote
        )

        db.runTransaction { tx ->
            val groupSnap = tx.get(groupRef)
            require(groupSnap.exists()) { "Group space no longer exists." }
            require(groupSnap.getBoolean("archived") != true) { "Unarchive this group before reversing entries." }
            val origSnap = tx.get(origRef)
            require(origSnap.exists()) { "Original entry no longer exists." }
            require(origSnap.getBoolean("isReversal") != true) { "A reversal entry cannot be reversed." }
            val lockSnap = tx.get(lockRef)
            require(!lockSnap.exists()) { "This entry has already been reversed." }

            val currentMembers = (groupSnap.get("memberUids") as? List<*>)
                ?.mapNotNull { it as? String }
                ?.takeIf { it.isNotEmpty() }
                ?: group.memberUids
            val currentTotal = groupSnap.getLong("totalSpendCents") ?: 0L
            val currentCount = (groupSnap.getLong("expenseCount") ?: 0L).toInt()
            val updatedAt = maxOf(System.currentTimeMillis(), groupSnap.getLong("updatedAtMs") ?: 0L)
            val origAmount = origSnap.getLong("amountCents") ?: originalExpense.amountCents
            val origIsSettlement = origSnap.getBoolean("isSettlement") ?: originalExpense.isSettlement
            val origPaidByUid = origSnap.getString("paidByUid") ?: originalExpense.paidByUid
            val origPaidByName = (origSnap.getString("paidByName") ?: originalExpense.paidByName).ifBlank { "Member" }.take(60)
            val origShares = (origSnap.get("shareByUid") as? Map<*, *>)
                ?.entries
                ?.mapNotNull { (k, v) ->
                    val num = (v as? Number)?.toLong()
                    if (k is String && num != null) k to num else null
                }
                ?.toMap()
                ?: originalExpense.shareByUid

            val revMap = mapOf(
                "groupId" to group.id,
                "memberUids" to currentMembers,
                "title" to revTitle,
                "paidByUid" to origPaidByUid,
                "paidByName" to origPaidByName,
                "amountCents" to origAmount,
                "shareByUid" to origShares,
                "isSettlement" to origIsSettlement,
                "settlementStatus" to GroupSettlementStatus.CONFIRMED,
                "isReversal" to true,
                "reversesExpenseId" to originalExpense.id,
                "createdByUid" to reversedByUid,
                "note" to revNote,
                "occurredAtMs" to updatedAt,
                "createdAtMs" to updatedAt
            )
            val lockMap = mapOf(
                "groupId" to group.id,
                "originalExpenseId" to originalExpense.id,
                "reversalExpenseId" to revId,
                "reversedByUid" to reversedByUid,
                "createdAtMs" to updatedAt
            )
            val nextTotal = if (origIsSettlement) currentTotal else (currentTotal - origAmount).coerceAtLeast(0L)

            savedRev = savedRev.copy(
                memberUids = currentMembers,
                paidByUid = origPaidByUid,
                paidByName = origPaidByName,
                amountCents = origAmount,
                shareByUid = origShares,
                isSettlement = origIsSettlement,
                occurredAtMs = updatedAt,
                createdAtMs = updatedAt
            )

            tx.set(revRef, revMap)
            tx.set(lockRef, lockMap)
            tx.update(
                groupRef,
                mapOf(
                    "totalSpendCents" to nextTotal,
                    "expenseCount" to (currentCount + 1),
                    "updatedAtMs" to updatedAt
                )
            )
            null
        }.await()
        savedRev
    }

    override suspend fun deleteGroupSpace(groupId: String): Result<Unit> =
        runOp(FirestoreOperation.DELETE, "group_spaces/$groupId") {
            groupsCol().document(groupId).delete().await()
        }

    private fun DocumentSnapshot.toGroupSpace(): GroupSpace {
        val rawMembers = (get("memberUids") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
        val rawNames = (get("memberNames") as? Map<*, *>)
            ?.entries
            ?.mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }
            ?.toMap()
            .orEmpty()
        val rawUpis = (get("memberUpiIds") as? Map<*, *>)
            ?.entries
            ?.mapNotNull { (k, v) -> if (k is String && v is String) k to v else null }
            ?.toMap()
            .orEmpty()
        return GroupSpace(
            id = id,
            name = getString("name").orEmpty(),
            description = getString("description").orEmpty(),
            currencyCode = getString("currencyCode") ?: "INR",
            createdByUid = getString("createdByUid").orEmpty(),
            memberUids = rawMembers,
            memberNames = rawNames,
            memberUpiIds = rawUpis,
            totalSpendCents = getLong("totalSpendCents") ?: 0L,
            expenseCount = (getLong("expenseCount") ?: 0L).toInt(),
            archived = getBoolean("archived") ?: false,
            createdAtMs = getLong("createdAtMs") ?: 0L,
            updatedAtMs = getLong("updatedAtMs") ?: 0L
        )
    }

    private fun DocumentSnapshot.toGroupExpense(groupId: String): GroupSpaceExpense {
        val rawMembers = (get("memberUids") as? List<*>)?.mapNotNull { it as? String }.orEmpty()
        val rawShares = (get("shareByUid") as? Map<*, *>)
            ?.entries
            ?.mapNotNull { (k, v) ->
                val num = (v as? Number)?.toLong()
                if (k is String && num != null) k to num else null
            }
            ?.toMap()
            .orEmpty()
        return GroupSpaceExpense(
            id = id,
            groupId = getString("groupId") ?: groupId,
            memberUids = rawMembers,
            title = getString("title").orEmpty(),
            paidByUid = getString("paidByUid").orEmpty(),
            paidByName = getString("paidByName").orEmpty(),
            amountCents = getLong("amountCents") ?: 0L,
            shareByUid = rawShares,
            isSettlement = getBoolean("isSettlement") ?: false,
            settlementStatus = getString("settlementStatus") ?: GroupSettlementStatus.CONFIRMED,
            isReversal = getBoolean("isReversal") ?: false,
            reversesExpenseId = getString("reversesExpenseId").orEmpty(),
            createdByUid = getString("createdByUid").orEmpty(),
            confirmedByUid = getString("confirmedByUid").orEmpty(),
            confirmedAtMs = getLong("confirmedAtMs") ?: 0L,
            note = getString("note").orEmpty(),
            occurredAtMs = getLong("occurredAtMs") ?: 0L,
            createdAtMs = getLong("createdAtMs") ?: 0L
        )
    }
}
