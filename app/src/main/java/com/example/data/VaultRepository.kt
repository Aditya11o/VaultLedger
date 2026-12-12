package com.example.data

import android.content.Context
import com.example.R
import com.example.firebase.AuthAndAppCheckReadiness
import com.example.firebase.FirestoreErrorHandler
import com.example.firebase.FirestoreOperation
import com.example.firebase.SyncRetryPolicy
import com.example.firebase.SyncSnapshot
import com.example.firebase.SyncStreamEvent
import com.example.firebase.ensureAuthAndAppCheckReady
import com.example.firebase.resilientSyncFlow
import com.example.security.DecryptedExpensePayload
import com.example.security.VaultCryptoManager
import com.example.security.VaultKeyLockedException
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class VaultSyncException(message: String, cause: Throwable? = null) : Exception(message, cause)

private data class RawEncryptedExpense(
    val id: String,
    val categoryId: String,
    val monthKey: String,
    val occurredAtMs: Long,
    val encryptedPayload: String,
    val receiptScanned: Boolean,
    val createdAtMs: Long,
    val updatedAtMs: Long
) {
    fun decryptWith(uid: String, cryptoManager: VaultCryptoManager): ExpenseItem {
        val decrypted = cryptoManager.decryptExpense(uid, encryptedPayload)
        return ExpenseItem(
            id = id,
            categoryId = categoryId,
            monthKey = monthKey,
            occurredAtMs = occurredAtMs,
            merchant = decrypted?.merchant ?: "Encrypted Record (Restore Key)",
            amountCents = decrypted?.amountCents ?: 0L,
            note = decrypted?.note
                ?: if (decrypted == null) "Unlock with your E2EE vault passphrase or recovery key." else "",
            paymentMethod = decrypted?.paymentMethod ?: "Card",
            receiptItems = decrypted?.receiptItems.orEmpty(),
            receiptScanned = receiptScanned,
            encryptedOnCloud = true,
            decryptionError = decrypted == null,
            createdAtMs = createdAtMs,
            updatedAtMs = updatedAtMs
        )
    }
}

private data class RawExpensePageSnapshot(
    val rawItems: List<RawEncryptedExpense>,
    val nextCursor: ExpensePageCursor?,
    val hasMore: Boolean
)

class VaultRepository(
    context: Context,
    private val cryptoManager: VaultCryptoManager,
    private val retryPolicy: SyncRetryPolicy = SyncRetryPolicy()
) : VaultSyncDataSource {
    private val databaseId: String = context.getString(R.string.firestore_database_id)
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(databaseId)
    private val random = SecureRandom()

    /**
     * Retains raw encrypted payloads for cursor-paginated older pages so E2EE key restoration
     * can re-decrypt every loaded historical page immediately without extra Firestore reads.
     */
    private val cachedPaginatedRawByUid = ConcurrentHashMap<String, LinkedHashMap<String, RawEncryptedExpense>>()

    private fun userDoc(uid: String) = db.collection("users").document(uid)
    private fun categoriesCol(uid: String) = userDoc(uid).collection("categories")
    private fun expensesCol(uid: String) = userDoc(uid).collection("expenses")
    private fun sharedLedgersCol() = db.collection("shared_ledgers")
    private fun ledgerEntriesCol(ledgerId: String) = sharedLedgersCol().document(ledgerId).collection("entries")
    private fun ledgerInvitesCol() = db.collection("ledger_invites")

    private inline fun <T> runVaultOperation(
        operation: FirestoreOperation,
        path: String,
        block: () -> T
    ): Result<T> = try {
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
        val friendly = FirestoreErrorHandler.handle(e, operation, path)
        Result.failure(VaultSyncException(friendly, e))
    }

    override suspend fun awaitAuthAndAppCheckReady(expectedUid: String): Boolean =
        checkAuthAndAppCheckReadiness(expectedUid = expectedUid, forceRefreshToken = false).isFullyReady

    override suspend fun checkAuthAndAppCheckReadiness(
        expectedUid: String,
        forceRefreshToken: Boolean
    ): AuthAndAppCheckReadiness = ensureAuthAndAppCheckReady(
        expectedUid = expectedUid,
        forceRefreshIdToken = forceRefreshToken,
        forceRefreshAppCheck = forceRefreshToken,
        timeoutMs = 2_500L
    )

    private suspend fun recoverAuthSessionOnce(expectedUid: String): Boolean {
        val readiness = checkAuthAndAppCheckReadiness(
            expectedUid = expectedUid,
            forceRefreshToken = true
        )
        return readiness.isAuthReady
    }

    override suspend fun ensureUserInitialized(
        uid: String,
        displayName: String,
        email: String
    ): Result<UserProfile> = runVaultOperation(FirestoreOperation.WRITE, "users/$uid") {
        val docRef = userDoc(uid)
        val snap = docRef.get().await()
        val now = System.currentTimeMillis()

        val profile = if (snap.exists()) {
            snap.toUserProfile(uid)
        } else {
            val fingerprint = cryptoManager.getKeyFingerprint(uid)
            val fresh = UserProfile(
                uid = uid,
                displayName = displayName.ifBlank { "Vault Member" },
                email = email,
                currencyCode = "USD",
                monthlyBudgetCents = 250_000L,
                budgetAlertThresholdPct = 80,
                e2eeEnabled = true,
                e2eeKeyFingerprint = fingerprint,
                biometricLockEnabled = false,
                twoFactorEnabled = false,
                createdAtMs = now,
                updatedAtMs = now
            )
            docRef.set(fresh.toFirestoreMap()).await()
            fresh
        }

        val existingCategories = categoriesCol(uid).get().await()
        if (existingCategories.isEmpty) {
            val batch = db.batch()
            DefaultCategories.presets.forEach { preset ->
                val cat = preset.copy(createdAtMs = now, updatedAtMs = now)
                batch.set(categoriesCol(uid).document(cat.id), cat.toFirestoreMap())
            }
            batch.commit().await()
        }

        profile
    }

    override fun observeUserProfileWithSync(uid: String): Flow<SyncStreamEvent<UserProfile?>> =
        resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "READ users/{uid}",
            onPermissionRecovery = { recoverAuthSessionOnce(uid) },
            formatError = { err ->
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = err,
                    operation = FirestoreOperation.READ,
                    path = "users/$uid",
                    expectedUid = uid,
                    streamName = "profile"
                ).userMessage
            }
        ) {
            callbackFlow {
                val reg = userDoc(uid).addSnapshotListener(MetadataChanges.INCLUDE) { snap, error ->
                    if (error != null) {
                        close(error)
                        return@addSnapshotListener
                    }
                    if (snap == null) return@addSnapshotListener
                    val data = if (snap.exists()) snap.toUserProfile(uid) else null
                    trySend(
                        SyncSnapshot(
                            data = data,
                            isFromCache = snap.metadata.isFromCache,
                            hasPendingWrites = snap.metadata.hasPendingWrites()
                        )
                    )
                }
                awaitClose { reg.remove() }
            }
        }

    fun observeUserProfile(uid: String): Flow<UserProfile?> =
        observeUserProfileWithSync(uid)
            .filterIsInstance<SyncStreamEvent.Data<UserProfile?>>()
            .map { it.snapshot.data }

    override fun observeCategoriesWithSync(uid: String): Flow<SyncStreamEvent<List<SpendingCategory>>> =
        resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST users/{uid}/categories",
            onPermissionRecovery = { recoverAuthSessionOnce(uid) },
            formatError = { err ->
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = err,
                    operation = FirestoreOperation.LIST,
                    path = "users/$uid/categories",
                    expectedUid = uid,
                    streamName = "categories"
                ).userMessage
            }
        ) {
            callbackFlow {
                val reg = categoriesCol(uid)
                    .orderBy("createdAtMs", Query.Direction.ASCENDING)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val items = snaps.documents.map { it.toSpendingCategory() }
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

    fun observeCategories(uid: String): Flow<List<SpendingCategory>> =
        observeCategoriesWithSync(uid)
            .filterIsInstance<SyncStreamEvent.Data<List<SpendingCategory>>>()
            .map { it.snapshot.data }

    /**
     * Observes the live real-time head page of encrypted expenses with [MetadataChanges.INCLUDE]
     * and combines it with [keyRevision] so restoring an E2EE passphrase or hex recovery key
     * immediately re-decrypts all records without extra Firestore reads.
     */
    override fun observeRecentExpensesWithSync(
        uid: String,
        pageSize: Int,
        keyRevision: Flow<Int>
    ): Flow<SyncStreamEvent<ExpensePageWindow>> {
        val safePageSize = pageSize.coerceIn(10, 200)
        val rawEvents = resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST users/{uid}/expenses",
            onPermissionRecovery = { recoverAuthSessionOnce(uid) },
            formatError = { err ->
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = err,
                    operation = FirestoreOperation.LIST,
                    path = "users/$uid/expenses",
                    expectedUid = uid,
                    streamName = "recent_expenses"
                ).userMessage
            }
        ) {
            callbackFlow {
                val reg = expensesCol(uid)
                    .orderBy("occurredAtMs", Query.Direction.DESCENDING)
                    .limit(safePageSize.toLong())
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val docs = snaps.documents
                        val rawItems = docs.map { it.toRawEncryptedExpense() }
                        val lastDoc = docs.lastOrNull()
                        val cursor = lastDoc?.let { doc ->
                            ExpensePageCursor(
                                occurredAtMs = doc.getLong("occurredAtMs") ?: 0L,
                                documentId = doc.id,
                                anchor = doc
                            )
                        }
                        trySend(
                            SyncSnapshot(
                                data = RawExpensePageSnapshot(
                                    rawItems = rawItems,
                                    nextCursor = cursor,
                                    hasMore = docs.size >= safePageSize
                                ),
                                isFromCache = snaps.metadata.isFromCache,
                                hasPendingWrites = snaps.metadata.hasPendingWrites()
                            )
                        )
                    }
                awaitClose { reg.remove() }
            }
        }

        return rawEvents.combine(keyRevision) { event, _ ->
            when (event) {
                SyncStreamEvent.Connecting -> SyncStreamEvent.Connecting
                is SyncStreamEvent.Retrying -> event
                is SyncStreamEvent.Failed -> event
                is SyncStreamEvent.Data -> {
                    SyncStreamEvent.Data(
                        event.snapshot.map { rawPage ->
                            ExpensePageWindow(
                                items = rawPage.rawItems.map { it.decryptWith(uid, cryptoManager) },
                                nextCursor = rawPage.nextCursor,
                                hasMore = rawPage.hasMore
                            )
                        }
                    )
                }
            }
        }
    }

    /**
     * Observes ALL expenses belonging to [monthKey] in real time without arbitrary document limits.
     * Uses a single-field equality query on `monthKey` (auto-indexed by Firestore) and sorts by
     * `occurredAtMs` descending locally so historical analytics remain complete and work before
     * composite indexes are deployed.
     */
    override fun observeMonthExpensesWithSync(
        uid: String,
        monthKey: String,
        keyRevision: Flow<Int>
    ): Flow<SyncStreamEvent<List<ExpenseItem>>> {
        val rawEvents = resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST users/{uid}/expenses?monthKey={yyyy-MM}",
            onPermissionRecovery = { recoverAuthSessionOnce(uid) },
            formatError = { err ->
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = err,
                    operation = FirestoreOperation.LIST,
                    path = "users/$uid/expenses?monthKey=$monthKey",
                    expectedUid = uid,
                    streamName = "month_expenses"
                ).userMessage
            }
        ) {
            callbackFlow {
                val reg = expensesCol(uid)
                    .whereEqualTo("monthKey", monthKey)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val rawItems = snaps.documents
                            .map { it.toRawEncryptedExpense() }
                            .sortedWith(
                                compareByDescending<RawEncryptedExpense> { it.occurredAtMs }
                                    .thenByDescending { it.createdAtMs }
                            )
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

        return rawEvents.combine(keyRevision) { event, _ ->
            when (event) {
                SyncStreamEvent.Connecting -> SyncStreamEvent.Connecting
                is SyncStreamEvent.Retrying -> event
                is SyncStreamEvent.Failed -> event
                is SyncStreamEvent.Data -> {
                    SyncStreamEvent.Data(
                        event.snapshot.map { rawItems ->
                            rawItems.map { it.decryptWith(uid, cryptoManager) }
                        }
                    )
                }
            }
        }
    }

    override suspend fun loadMoreExpenses(
        uid: String,
        cursor: ExpensePageCursor,
        pageSize: Int
    ): Result<ExpensePageWindow> = runVaultOperation(FirestoreOperation.LIST, "users/$uid/expenses") {
        val safePageSize = pageSize.coerceIn(10, 200)
        val baseQuery = expensesCol(uid)
            .orderBy("occurredAtMs", Query.Direction.DESCENDING)
        val pagedQuery = when (val anchor = cursor.anchor) {
            is DocumentSnapshot -> baseQuery.startAfter(anchor)
            else -> baseQuery.startAfter(cursor.occurredAtMs)
        }.limit(safePageSize.toLong())

        val snaps = pagedQuery.get().await()
        val docs = snaps.documents
        val rawItems = docs.map { it.toRawEncryptedExpense() }

        val cacheForUid = cachedPaginatedRawByUid.computeIfAbsent(uid) { LinkedHashMap() }
        synchronized(cacheForUid) {
            rawItems.forEach { cacheForUid[it.id] = it }
        }

        val lastDoc = docs.lastOrNull()
        val nextCursor = lastDoc?.let { doc ->
            ExpensePageCursor(
                occurredAtMs = doc.getLong("occurredAtMs") ?: 0L,
                documentId = doc.id,
                anchor = doc
            )
        }
        ExpensePageWindow(
            items = rawItems.map { it.decryptWith(uid, cryptoManager) },
            nextCursor = nextCursor,
            hasMore = docs.size >= safePageSize
        )
    }

    override fun redecryptCachedPaginatedExpenses(uid: String): List<ExpenseItem> {
        val cacheForUid = cachedPaginatedRawByUid[uid] ?: return emptyList()
        val snapshot = synchronized(cacheForUid) { cacheForUid.values.toList() }
        return snapshot.map { it.decryptWith(uid, cryptoManager) }
    }

    override fun clearCachedPaginatedExpenses(uid: String) {
        cachedPaginatedRawByUid.remove(uid)
    }

    /**
     * Backward-compatible stream of recent encrypted expenses backed by the resilient sync engine.
     */
    fun observeExpenses(
        uid: String,
        keyRevision: Flow<Int> = flowOf(0)
    ): Flow<List<ExpenseItem>> =
        observeRecentExpensesWithSync(
            uid = uid,
            pageSize = VaultSyncDataSource.DEFAULT_EXPENSE_PAGE_SIZE,
            keyRevision = keyRevision
        )
            .filterIsInstance<SyncStreamEvent.Data<ExpensePageWindow>>()
            .map { it.snapshot.data.items }

    override fun observeSharedLedgersWithSync(uid: String): Flow<SyncStreamEvent<List<SharedLendingLedger>>> =
        resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST shared_ledgers",
            onPermissionRecovery = { recoverAuthSessionOnce(uid) },
            formatError = { err ->
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = err,
                    operation = FirestoreOperation.LIST,
                    path = "shared_ledgers",
                    expectedUid = uid,
                    streamName = "shared_ledgers"
                ).userMessage
            }
        ) {
            callbackFlow {
                val reg = sharedLedgersCol()
                    .whereArrayContains("memberUids", uid)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val items = snaps.documents
                            .map { it.toSharedLendingLedger() }
                            .sortedByDescending { it.effectiveLastActivityMs }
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

    fun observeSharedLedgers(uid: String): Flow<List<SharedLendingLedger>> =
        observeSharedLedgersWithSync(uid)
            .filterIsInstance<SyncStreamEvent.Data<List<SharedLendingLedger>>>()
            .map { it.snapshot.data }

    /**
     * Observes all historical and current entries for [ledgerId] with resilient error propagation
     * and [MetadataChanges.INCLUDE]. Authorization is enforced by Firestore security rules checking
     * membership on the parent `shared_ledgers/{ledgerId}` document.
     */
    override fun observeLedgerEntriesWithSync(
        ledgerId: String,
        uid: String
    ): Flow<SyncStreamEvent<List<LendingEntry>>> =
        resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST shared_ledgers/{ledgerId}/entries",
            onPermissionRecovery = { recoverAuthSessionOnce(uid) },
            formatError = { err ->
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = err,
                    operation = FirestoreOperation.LIST,
                    path = "shared_ledgers/$ledgerId/entries",
                    expectedUid = uid,
                    streamName = "ledger_entries"
                ).userMessage
            }
        ) {
            callbackFlow {
                val reg = ledgerEntriesCol(ledgerId)
                    .orderBy("occurredAtMs", Query.Direction.DESCENDING)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val entries = snaps.documents.map { it.toLendingEntry() }
                        trySend(
                            SyncSnapshot(
                                data = entries,
                                isFromCache = snaps.metadata.isFromCache,
                                hasPendingWrites = snaps.metadata.hasPendingWrites()
                            )
                        )
                    }
                awaitClose { reg.remove() }
            }
        }

    fun observeLedgerEntries(ledgerId: String, uid: String): Flow<List<LendingEntry>> =
        observeLedgerEntriesWithSync(ledgerId, uid)
            .filterIsInstance<SyncStreamEvent.Data<List<LendingEntry>>>()
            .map { it.snapshot.data }

    override suspend fun updateUserProfile(profile: UserProfile): Result<Unit> =
        runVaultOperation(FirestoreOperation.WRITE, "users/${profile.uid}") {
            val now = System.currentTimeMillis()
            val localFingerprint = cryptoManager.getKeyFingerprint(profile.uid)
            val updated = profile.copy(
                updatedAtMs = maxOf(now, profile.createdAtMs),
                e2eeKeyFingerprint = localFingerprint.ifBlank { profile.e2eeKeyFingerprint }
            )
            userDoc(profile.uid).set(updated.toFirestoreMap()).await()
        }

    override suspend fun saveCategory(uid: String, category: SpendingCategory): Result<Unit> =
        runVaultOperation(FirestoreOperation.WRITE, "users/$uid/categories") {
            val now = System.currentTimeMillis()
            val id = category.id.ifBlank { "cat_${UUID.randomUUID().toString().take(10)}" }
            val created = if (category.createdAtMs > 0L) category.createdAtMs else now
            val doc = category.copy(
                id = id,
                createdAtMs = created,
                updatedAtMs = maxOf(now, created)
            )
            categoriesCol(uid).document(id).set(doc.toFirestoreMap()).await()
        }

    override suspend fun deleteCategory(uid: String, categoryId: String): Result<Unit> =
        runVaultOperation(FirestoreOperation.DELETE, "users/$uid/categories/$categoryId") {
            categoriesCol(uid).document(categoryId).delete().await()
        }

    override suspend fun addExpense(
        uid: String,
        categoryId: String,
        merchant: String,
        amountCents: Long,
        note: String,
        paymentMethod: String,
        occurredAtMs: Long,
        receiptScanned: Boolean,
        receiptItems: List<String>
    ): Result<String> = runVaultOperation(FirestoreOperation.WRITE, "users/$uid/expenses") {
        require(merchant.isNotBlank()) { "Merchant name is required." }
        require(amountCents > 0L) { "Amount must be greater than zero." }
        val now = System.currentTimeMillis()
        val id = "exp_${UUID.randomUUID().toString().take(12)}"
        val monthKey = LedgerFormatting.monthKeyFromMillis(occurredAtMs)
        val encrypted = cryptoManager.encryptExpense(
            uid = uid,
            payload = DecryptedExpensePayload(
                merchant = merchant.trim(),
                amountCents = amountCents,
                note = note.trim(),
                paymentMethod = paymentMethod.trim().ifBlank { "Card" },
                receiptItems = receiptItems
            )
        )
        val payloadMap = mapOf(
            "categoryId" to categoryId,
            "monthKey" to monthKey,
            "occurredAtMs" to occurredAtMs,
            "encryptedPayload" to encrypted,
            "encryptionVersion" to 1,
            "receiptScanned" to receiptScanned,
            "createdAtMs" to now,
            "updatedAtMs" to now
        )
        expensesCol(uid).document(id).set(payloadMap).await()
        id
    }

    override suspend fun deleteExpense(uid: String, expenseId: String): Result<Unit> =
        runVaultOperation(FirestoreOperation.DELETE, "users/$uid/expenses/$expenseId") {
            expensesCol(uid).document(expenseId).delete().await()
            cachedPaginatedRawByUid[uid]?.let { cache ->
                synchronized(cache) { cache.remove(expenseId) }
            }
        }

    override suspend fun createSharedLedger(
        ownerUid: String,
        ownerName: String,
        title: String,
        friendName: String,
        currencyCode: String,
        reminderIntervalDays: Int
    ): Result<SharedLendingLedger> = runVaultOperation(FirestoreOperation.WRITE, "shared_ledgers") {
        val now = System.currentTimeMillis()
        val ledgerId = "led_${UUID.randomUUID().toString().take(12)}"
        val inviteCode = generateInviteCode()
        val safeInterval = reminderIntervalDays.coerceIn(1, 90)
        val nextReminder = now + safeInterval * 86_400_000L

        val ledger = SharedLendingLedger(
            id = ledgerId,
            ownerUid = ownerUid,
            title = title.trim().take(80),
            friendName = friendName.trim().take(80),
            inviteCode = inviteCode,
            currencyCode = currencyCode,
            memberUids = listOf(ownerUid),
            memberNames = mapOf(ownerUid to ownerName.ifBlank { "Vault Owner" }.take(60)),
            lendCount = 0,
            borrowCount = 0,
            settledCount = 0,
            totalLentCents = 0L,
            totalBorrowedCents = 0L,
            netBalanceCents = 0L,
            reminderIntervalDays = safeInterval,
            nextReminderAtMs = nextReminder,
            status = "active",
            createdAtMs = now,
            updatedAtMs = now
        )

        val inviteMap = mapOf(
            "ledgerId" to ledgerId,
            "ownerUid" to ownerUid,
            "title" to ledger.title,
            "createdAtMs" to now
        )

        val batch = db.batch()
        batch.set(sharedLedgersCol().document(ledgerId), ledger.toFirestoreMap())
        batch.set(ledgerInvitesCol().document(inviteCode), inviteMap)
        batch.commit().await()
        ledger
    }

    override suspend fun joinLedgerByInviteCode(
        uid: String,
        displayName: String,
        rawCode: String
    ): Result<String> = joinLedgerByInviteCodeDetailed(uid, displayName, rawCode).map { it.title }

    /**
     * Joins a shared ledger using a server-authoritative `FieldValue.serverTimestamp()` on
     * `lastJoinedAt` so device clock skew can never trigger `PERMISSION_DENIED` against
     * `existing().updatedAtMs`.
     */
    override suspend fun joinLedgerByInviteCodeDetailed(
        uid: String,
        displayName: String,
        rawCode: String
    ): Result<JoinedLedgerResult> = runVaultOperation(FirestoreOperation.WRITE, "ledger_invites/$rawCode") {
        val code = rawCode.trim().uppercase()
        require(code.matches(Regex("^VL-[A-Z0-9]{6}$"))) {
            "Invite code must follow the VL-XXXXXX format."
        }
        val inviteSnap = ledgerInvitesCol().document(code).get().await()
        require(inviteSnap.exists()) { "Invite code not found. Double-check the VL-XXXXXX code." }
        val ledgerId = inviteSnap.getString("ledgerId")
            ?: error("Invite document is missing ledger reference.")
        val inviteTitle = inviteSnap.getString("title") ?: "Shared Ledger"

        val ledgerRef = sharedLedgersCol().document(ledgerId)
        // Non-members are denied `get` by Firestore rules until they join, so only check
        // membership opportunistically to handle idempotent re-joins cleanly.
        val existingLedger = runCatching { ledgerRef.get().await() }
            .getOrNull()
            ?.takeIf { it.exists() }
            ?.toSharedLendingLedger()

        if (existingLedger != null && uid in existingLedger.memberUids) {
            return@runVaultOperation JoinedLedgerResult(ledgerId = ledgerId, title = existingLedger.title)
        }

        val safeName = displayName.ifBlank { "Friend" }.take(60)
        ledgerRef.update(
            FieldPath.of("memberUids"), FieldValue.arrayUnion(uid),
            FieldPath.of("memberNames", uid), safeName,
            FieldPath.of("lastJoinedAt"), FieldValue.serverTimestamp()
        ).await()

        val joinedTitle = runCatching { ledgerRef.get().await().getString("title") }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
        JoinedLedgerResult(ledgerId = ledgerId, title = joinedTitle ?: inviteTitle)
    }

    /**
     * Atomically appends a lending entry and reconciles parent ledger counters and net balance
     * inside a Firestore transaction to prevent concurrent update clobbering.
     * Uses `tx.update` to preserve optional server-managed metadata such as `lastJoinedAt`.
     */
    override suspend fun recordLendingActivity(
        ledger: SharedLendingLedger,
        actorUid: String,
        actorName: String,
        entryType: String,
        amountCents: Long,
        note: String
    ): Result<Unit> = runVaultOperation(FirestoreOperation.WRITE, "shared_ledgers/${ledger.id}") {
        require(amountCents > 0L) { "Amount must be greater than zero." }
        val ledgerRef = sharedLedgersCol().document(ledger.id)
        val entryId = "ent_${UUID.randomUUID().toString().take(12)}"
        val entryRef = ledgerEntriesCol(ledger.id).document(entryId)
        val safeActorName = actorName.ifBlank { "Member" }.take(80)
        val safeNote = note.trim().take(240)

        db.runTransaction { tx ->
            val currentSnap = tx.get(ledgerRef)
            require(currentSnap.exists()) { "Shared lending dashboard no longer exists." }
            val currentLedger = currentSnap.toSharedLendingLedger()
            require(actorUid in currentLedger.memberUids) {
                "You are not an authorized member of this shared ledger."
            }
            val now = maxOf(System.currentTimeMillis(), currentLedger.updatedAtMs)
            val updatedLedger = LendingBalanceEngine.applyActivity(
                ledger = currentLedger,
                actorUid = actorUid,
                entryType = entryType,
                amountCents = amountCents,
                nowMs = now
            )

            val entryMap = mapOf(
                "ledgerId" to currentLedger.id,
                "memberUids" to currentLedger.memberUids,
                "createdByUid" to actorUid,
                "createdByName" to safeActorName,
                "entryType" to entryType,
                "amountCents" to amountCents,
                "note" to safeNote,
                "occurredAtMs" to updatedLedger.updatedAtMs,
                "createdAtMs" to updatedLedger.updatedAtMs
            )

            tx.set(entryRef, entryMap)
            tx.update(ledgerRef, updatedLedger.toActivityUpdateMap())
            null
        }.await()
    }

    override suspend fun updateReminderSchedule(
        ledger: SharedLendingLedger,
        intervalDays: Int
    ): Result<Unit> = runVaultOperation(FirestoreOperation.WRITE, "shared_ledgers/${ledger.id}") {
        val safeDays = intervalDays.coerceIn(1, 90)
        val ledgerRef = sharedLedgersCol().document(ledger.id)
        db.runTransaction { tx ->
            val currentSnap = tx.get(ledgerRef)
            require(currentSnap.exists()) { "Shared lending dashboard no longer exists." }
            val currentLedger = currentSnap.toSharedLendingLedger()
            require(!currentLedger.isArchived) { "Cannot edit reminders on an archived dashboard." }
            val now = maxOf(System.currentTimeMillis(), currentLedger.updatedAtMs)
            val nextReminder = if (currentLedger.netBalanceCents == 0L) 0L else now + safeDays * 86_400_000L
            tx.update(
                ledgerRef,
                mapOf(
                    "reminderIntervalDays" to safeDays,
                    "nextReminderAtMs" to nextReminder,
                    "updatedAtMs" to now
                )
            )
            null
        }.await()
    }

    override suspend fun archiveLedger(ledger: SharedLendingLedger): Result<Unit> =
        runVaultOperation(FirestoreOperation.WRITE, "shared_ledgers/${ledger.id}") {
            val ledgerRef = sharedLedgersCol().document(ledger.id)
            db.runTransaction { tx ->
                val currentSnap = tx.get(ledgerRef)
                require(currentSnap.exists()) { "Shared lending dashboard no longer exists." }
                val currentLedger = currentSnap.toSharedLendingLedger()
                val now = maxOf(System.currentTimeMillis(), currentLedger.updatedAtMs)
                tx.update(
                    ledgerRef,
                    mapOf(
                        "status" to "archived",
                        "updatedAtMs" to now
                    )
                )
                null
            }.await()
        }

    private fun generateInviteCode(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val chars = CharArray(6) { alphabet[random.nextInt(alphabet.length)] }
        return "VL-${String(chars)}"
    }
}

private fun UserProfile.toFirestoreMap(): Map<String, Any> = buildMap {
    put("uid", uid)
    put("displayName", displayName)
    if (email.isNotBlank()) put("email", email)
    put("currencyCode", currencyCode)
    put("monthlyBudgetCents", monthlyBudgetCents)
    put("budgetAlertThresholdPct", budgetAlertThresholdPct)
    put("e2eeEnabled", e2eeEnabled)
    put("e2eeKeyFingerprint", e2eeKeyFingerprint)
    if (!wrappedVaultKey.isNullOrBlank()) put("wrappedVaultKey", wrappedVaultKey)
    if (!vaultKeySalt.isNullOrBlank()) put("vaultKeySalt", vaultKeySalt)
    put("biometricLockEnabled", biometricLockEnabled)
    put("twoFactorEnabled", twoFactorEnabled)
    put("discoverabilityEnabled", discoverabilityEnabled)
    put("phoneDiscoverabilityEnabled", phoneDiscoverabilityEnabled)
    put("phoneVerified", phoneVerified)
    if (!phoneLast4.isNullOrBlank()) put("phoneLast4", phoneLast4)
    put("createdAtMs", createdAtMs)
    put("updatedAtMs", updatedAtMs)
}

private fun DocumentSnapshot.toUserProfile(fallbackUid: String): UserProfile = UserProfile(
    uid = getString("uid") ?: fallbackUid,
    displayName = getString("displayName") ?: "Vault Member",
    email = getString("email") ?: "",
    currencyCode = getString("currencyCode") ?: "USD",
    monthlyBudgetCents = getLong("monthlyBudgetCents") ?: 250_000L,
    budgetAlertThresholdPct = (getLong("budgetAlertThresholdPct") ?: 80L).toInt(),
    e2eeEnabled = getBoolean("e2eeEnabled") ?: true,
    e2eeKeyFingerprint = getString("e2eeKeyFingerprint") ?: "",
    wrappedVaultKey = getString("wrappedVaultKey"),
    vaultKeySalt = getString("vaultKeySalt"),
    biometricLockEnabled = getBoolean("biometricLockEnabled") ?: false,
    twoFactorEnabled = getBoolean("twoFactorEnabled") ?: false,
    discoverabilityEnabled = getBoolean("discoverabilityEnabled") ?: false,
    phoneDiscoverabilityEnabled = getBoolean("phoneDiscoverabilityEnabled") ?: false,
    phoneVerified = getBoolean("phoneVerified") ?: false,
    phoneLast4 = getString("phoneLast4"),
    createdAtMs = getLong("createdAtMs") ?: 0L,
    updatedAtMs = getLong("updatedAtMs") ?: 0L
)

private fun SpendingCategory.toFirestoreMap(): Map<String, Any> = mapOf(
    "name" to name,
    "iconKey" to iconKey,
    "colorHex" to colorHex,
    "monthlyBudgetCents" to monthlyBudgetCents,
    "customCategory" to customCategory,
    "createdAtMs" to createdAtMs,
    "updatedAtMs" to updatedAtMs
)

private fun DocumentSnapshot.toSpendingCategory(): SpendingCategory = SpendingCategory(
    id = id,
    name = getString("name") ?: "Category",
    iconKey = getString("iconKey") ?: "category",
    colorHex = getString("colorHex") ?: "#10B981",
    monthlyBudgetCents = getLong("monthlyBudgetCents") ?: 50_000L,
    customCategory = getBoolean("customCategory") ?: false,
    createdAtMs = getLong("createdAtMs") ?: 0L,
    updatedAtMs = getLong("updatedAtMs") ?: 0L
)

private fun DocumentSnapshot.toRawEncryptedExpense(): RawEncryptedExpense = RawEncryptedExpense(
    id = id,
    categoryId = getString("categoryId") ?: "cat_dining",
    monthKey = getString("monthKey") ?: LedgerFormatting.currentMonthKey(),
    occurredAtMs = getLong("occurredAtMs") ?: 0L,
    encryptedPayload = getString("encryptedPayload") ?: "",
    receiptScanned = getBoolean("receiptScanned") ?: false,
    createdAtMs = getLong("createdAtMs") ?: 0L,
    updatedAtMs = getLong("updatedAtMs") ?: 0L
)

private fun SharedLendingLedger.toFirestoreMap(): Map<String, Any> = mapOf(
    "ownerUid" to ownerUid,
    "title" to title,
    "friendName" to friendName,
    "inviteCode" to inviteCode,
    "currencyCode" to currencyCode,
    "memberUids" to memberUids,
    "memberNames" to memberNames,
    "lendCount" to lendCount,
    "borrowCount" to borrowCount,
    "settledCount" to settledCount,
    "totalLentCents" to totalLentCents,
    "totalBorrowedCents" to totalBorrowedCents,
    "netBalanceCents" to netBalanceCents,
    "reminderIntervalDays" to reminderIntervalDays,
    "nextReminderAtMs" to nextReminderAtMs,
    "status" to status,
    "createdAtMs" to createdAtMs,
    "updatedAtMs" to updatedAtMs
)

private fun SharedLendingLedger.toActivityUpdateMap(): Map<String, Any> = mapOf(
    "lendCount" to lendCount,
    "borrowCount" to borrowCount,
    "settledCount" to settledCount,
    "totalLentCents" to totalLentCents,
    "totalBorrowedCents" to totalBorrowedCents,
    "netBalanceCents" to netBalanceCents,
    "nextReminderAtMs" to nextReminderAtMs,
    "updatedAtMs" to updatedAtMs
)

private fun DocumentSnapshot.toSharedLendingLedger(): SharedLendingLedger {
    val membersRaw = get("memberUids") as? List<*>
    val memberUids = membersRaw?.mapNotNull { it as? String }.orEmpty()
    val namesRaw = get("memberNames") as? Map<*, *>
    val memberNames = namesRaw?.entries
        ?.mapNotNull { (k, v) ->
            val ks = k as? String
            val vs = v as? String
            if (ks != null && vs != null) ks to vs else null
        }
        ?.toMap()
        .orEmpty()

    return SharedLendingLedger(
        id = id,
        ownerUid = getString("ownerUid") ?: "",
        title = getString("title") ?: "Shared Ledger",
        friendName = getString("friendName") ?: "Friend",
        inviteCode = getString("inviteCode") ?: "VL-000000",
        currencyCode = getString("currencyCode") ?: "USD",
        memberUids = memberUids,
        memberNames = memberNames,
        lendCount = (getLong("lendCount") ?: 0L).toInt(),
        borrowCount = (getLong("borrowCount") ?: 0L).toInt(),
        settledCount = (getLong("settledCount") ?: 0L).toInt(),
        totalLentCents = getLong("totalLentCents") ?: 0L,
        totalBorrowedCents = getLong("totalBorrowedCents") ?: 0L,
        netBalanceCents = getLong("netBalanceCents") ?: 0L,
        reminderIntervalDays = (getLong("reminderIntervalDays") ?: 7L).toInt(),
        nextReminderAtMs = getLong("nextReminderAtMs") ?: 0L,
        status = getString("status") ?: "active",
        createdAtMs = getLong("createdAtMs") ?: 0L,
        updatedAtMs = getLong("updatedAtMs") ?: 0L,
        lastJoinedAtMs = getTimestamp("lastJoinedAt")?.toDate()?.time
    )
}

private fun DocumentSnapshot.toLendingEntry(): LendingEntry {
    val membersRaw = get("memberUids") as? List<*>
    val memberUids = membersRaw?.mapNotNull { it as? String }.orEmpty()
    return LendingEntry(
        id = id,
        ledgerId = getString("ledgerId") ?: "",
        memberUids = memberUids,
        createdByUid = getString("createdByUid") ?: "",
        createdByName = getString("createdByName") ?: "Member",
        entryType = getString("entryType") ?: "lend",
        amountCents = getLong("amountCents") ?: 0L,
        note = getString("note") ?: "",
        occurredAtMs = getLong("occurredAtMs") ?: 0L,
        createdAtMs = getLong("createdAtMs") ?: 0L
    )
}
