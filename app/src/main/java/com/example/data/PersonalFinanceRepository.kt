package com.example.data

import android.content.Context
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
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.tasks.await
import org.json.JSONObject
import java.util.UUID

interface PersonalFinanceDataSource {
    fun observeAccountsWithSync(
        uid: String,
        keyRevision: Flow<Int> = flowOf(0)
    ): Flow<SyncStreamEvent<List<FinancialAccount>>> = flowOf(
        SyncStreamEvent.Data(SyncSnapshot(emptyList(), isFromCache = false, hasPendingWrites = false))
    )

    fun observeIncomesWithSync(
        uid: String,
        keyRevision: Flow<Int> = flowOf(0)
    ): Flow<SyncStreamEvent<List<IncomeEntry>>> = flowOf(
        SyncStreamEvent.Data(SyncSnapshot(emptyList(), isFromCache = false, hasPendingWrites = false))
    )

    fun observeSavingsGoalsWithSync(
        uid: String,
        keyRevision: Flow<Int> = flowOf(0)
    ): Flow<SyncStreamEvent<List<SavingsGoal>>> = flowOf(
        SyncStreamEvent.Data(SyncSnapshot(emptyList(), isFromCache = false, hasPendingWrites = false))
    )

    suspend fun saveAccount(uid: String, account: FinancialAccount): Result<FinancialAccount> =
        Result.failure(UnsupportedOperationException("Accounts are not configured."))

    suspend fun deleteAccount(uid: String, accountId: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("Accounts are not configured."))

    suspend fun saveIncome(uid: String, income: IncomeEntry): Result<IncomeEntry> =
        Result.failure(UnsupportedOperationException("Income tracking is not configured."))

    suspend fun deleteIncome(uid: String, incomeId: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("Income tracking is not configured."))

    suspend fun saveSavingsGoal(uid: String, goal: SavingsGoal): Result<SavingsGoal> =
        Result.failure(UnsupportedOperationException("Savings goals are not configured."))

    suspend fun contributeToSavingsGoal(
        uid: String,
        goal: SavingsGoal,
        deltaCents: Long
    ): Result<SavingsGoal> =
        Result.failure(UnsupportedOperationException("Savings goals are not configured."))

    suspend fun deleteSavingsGoal(uid: String, goalId: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("Savings goals are not configured."))
}

object NoOpPersonalFinanceDataSource : PersonalFinanceDataSource

private data class RawEncryptedAccount(
    val id: String,
    val accountType: String,
    val archived: Boolean,
    val encryptedPayload: String,
    val createdAtMs: Long,
    val updatedAtMs: Long
) {
    fun decryptWith(uid: String, cryptoManager: VaultCryptoManager): FinancialAccount {
        val plain = cryptoManager.decryptUtf8Payload(uid, encryptedPayload)
        if (plain == null) {
            return FinancialAccount(
                id = id,
                name = "Locked Account (Restore Key)",
                type = AccountType.fromWire(accountType),
                archived = archived,
                decryptionError = true,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs
            )
        }
        return runCatching {
            val obj = JSONObject(plain)
            FinancialAccount(
                id = id,
                name = obj.optString("name", "Account"),
                type = AccountType.fromWire(obj.optString("type", accountType)),
                openingBalanceCents = obj.optLong("openingBalanceCents", 0L),
                institution = obj.optString("institution", ""),
                colorHex = obj.optString("colorHex", "#36C98F"),
                archived = archived,
                decryptionError = false,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs
            )
        }.getOrElse {
            FinancialAccount(
                id = id,
                name = "Locked Account",
                type = AccountType.fromWire(accountType),
                archived = archived,
                decryptionError = true,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs
            )
        }
    }
}

private data class RawEncryptedIncome(
    val id: String,
    val monthKey: String,
    val occurredAtMs: Long,
    val source: String,
    val encryptedPayload: String,
    val createdAtMs: Long,
    val updatedAtMs: Long
) {
    fun decryptWith(uid: String, cryptoManager: VaultCryptoManager): IncomeEntry {
        val plain = cryptoManager.decryptUtf8Payload(uid, encryptedPayload)
        if (plain == null) {
            return IncomeEntry(
                id = id,
                monthKey = monthKey,
                occurredAtMs = occurredAtMs,
                title = "Locked Income (Restore Key)",
                source = IncomeSource.fromWire(source),
                decryptionError = true,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs
            )
        }
        return runCatching {
            val obj = JSONObject(plain)
            IncomeEntry(
                id = id,
                monthKey = monthKey,
                occurredAtMs = occurredAtMs,
                title = obj.optString("title", "Income"),
                source = IncomeSource.fromWire(obj.optString("source", source)),
                amountCents = obj.optLong("amountCents", 0L),
                accountId = obj.optString("accountId", ""),
                note = obj.optString("note", ""),
                originalCurrencyCode = obj.optString("originalCurrencyCode", ""),
                originalAmountCents = obj.optLong("originalAmountCents", 0L),
                decryptionError = false,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs
            )
        }.getOrElse {
            IncomeEntry(
                id = id,
                monthKey = monthKey,
                occurredAtMs = occurredAtMs,
                title = "Locked Income",
                source = IncomeSource.fromWire(source),
                decryptionError = true,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs
            )
        }
    }
}

private data class RawEncryptedSavingsGoal(
    val id: String,
    val targetDateMs: Long,
    val encryptedPayload: String,
    val createdAtMs: Long,
    val updatedAtMs: Long
) {
    fun decryptWith(uid: String, cryptoManager: VaultCryptoManager): SavingsGoal {
        val plain = cryptoManager.decryptUtf8Payload(uid, encryptedPayload)
        if (plain == null) {
            return SavingsGoal(
                id = id,
                name = "Locked Goal (Restore Key)",
                targetDateMs = targetDateMs,
                decryptionError = true,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs
            )
        }
        return runCatching {
            val obj = JSONObject(plain)
            SavingsGoal(
                id = id,
                name = obj.optString("name", "Savings Goal"),
                targetAmountCents = obj.optLong("targetAmountCents", 0L),
                savedAmountCents = obj.optLong("savedAmountCents", 0L),
                targetDateMs = targetDateMs,
                colorHex = obj.optString("colorHex", "#36C98F"),
                note = obj.optString("note", ""),
                linkedAccountId = obj.optString("linkedAccountId", ""),
                decryptionError = false,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs
            )
        }.getOrElse {
            SavingsGoal(
                id = id,
                name = "Locked Goal",
                targetDateMs = targetDateMs,
                decryptionError = true,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs
            )
        }
    }
}

class FirestorePersonalFinanceRepository(
    context: Context,
    private val cryptoManager: VaultCryptoManager,
    private val retryPolicy: SyncRetryPolicy = SyncRetryPolicy()
) : PersonalFinanceDataSource {

    private val db: FirebaseFirestore = FirestoreProvider.getInstance(context)

    private fun accountsCol(uid: String) = db.collection("users").document(uid).collection("accounts")
    private fun incomesCol(uid: String) = db.collection("users").document(uid).collection("incomes")
    private fun goalsCol(uid: String) = db.collection("users").document(uid).collection("savings_goals")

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
    } catch (e: VaultKeyLockedException) {
        Result.failure(e)
    } catch (e: IllegalArgumentException) {
        Result.failure(e)
    } catch (e: IllegalStateException) {
        Result.failure(e)
    } catch (e: Throwable) {
        Result.failure(VaultSyncException(FirestoreErrorHandler.handle(e, operation, path), e))
    }

    override fun observeAccountsWithSync(
        uid: String,
        keyRevision: Flow<Int>
    ): Flow<SyncStreamEvent<List<FinancialAccount>>> {
        val rawFlow = resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST users/{uid}/accounts",
            onPermissionRecovery = { recoverAuthSessionOnce(uid) },
            formatError = { err ->
                FirestoreErrorHandler.handle(err, FirestoreOperation.LIST, "users/$uid/accounts")
            }
        ) {
            callbackFlow {
                val reg = accountsCol(uid)
                    .orderBy("createdAtMs", Query.Direction.ASCENDING)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, err ->
                        if (err != null) {
                            close(err)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val raw = snaps.documents.map { doc ->
                            RawEncryptedAccount(
                                id = doc.id,
                                accountType = doc.getString("accountType") ?: AccountType.BANK.wireValue,
                                archived = doc.getBoolean("archived") ?: false,
                                encryptedPayload = doc.getString("encryptedPayload").orEmpty(),
                                createdAtMs = doc.getLong("createdAtMs") ?: 0L,
                                updatedAtMs = doc.getLong("updatedAtMs") ?: 0L
                            )
                        }
                        trySend(
                            SyncSnapshot(
                                data = raw,
                                isFromCache = snaps.metadata.isFromCache,
                                hasPendingWrites = snaps.metadata.hasPendingWrites()
                            )
                        )
                    }
                awaitClose { reg.remove() }
            }
        }
        return combine(rawFlow, keyRevision) { event, _ ->
            when (event) {
                is SyncStreamEvent.Data -> SyncStreamEvent.Data(
                    SyncSnapshot(
                        data = event.snapshot.data.map { it.decryptWith(uid, cryptoManager) },
                        isFromCache = event.snapshot.isFromCache,
                        hasPendingWrites = event.snapshot.hasPendingWrites,
                        syncedAtMs = event.snapshot.syncedAtMs
                    )
                )
                SyncStreamEvent.Connecting -> SyncStreamEvent.Connecting
                is SyncStreamEvent.Retrying -> event
                is SyncStreamEvent.Failed -> event
            }
        }
    }

    override fun observeIncomesWithSync(
        uid: String,
        keyRevision: Flow<Int>
    ): Flow<SyncStreamEvent<List<IncomeEntry>>> {
        val rawFlow = resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST users/{uid}/incomes",
            onPermissionRecovery = { recoverAuthSessionOnce(uid) },
            formatError = { err ->
                FirestoreErrorHandler.handle(err, FirestoreOperation.LIST, "users/$uid/incomes")
            }
        ) {
            callbackFlow {
                val reg = incomesCol(uid)
                    .orderBy("occurredAtMs", Query.Direction.DESCENDING)
                    .limit(120)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, err ->
                        if (err != null) {
                            close(err)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val raw = snaps.documents.map { doc ->
                            RawEncryptedIncome(
                                id = doc.id,
                                monthKey = doc.getString("monthKey").orEmpty(),
                                occurredAtMs = doc.getLong("occurredAtMs") ?: 0L,
                                source = doc.getString("source") ?: IncomeSource.OTHER.wireValue,
                                encryptedPayload = doc.getString("encryptedPayload").orEmpty(),
                                createdAtMs = doc.getLong("createdAtMs") ?: 0L,
                                updatedAtMs = doc.getLong("updatedAtMs") ?: 0L
                            )
                        }
                        trySend(
                            SyncSnapshot(
                                data = raw,
                                isFromCache = snaps.metadata.isFromCache,
                                hasPendingWrites = snaps.metadata.hasPendingWrites()
                            )
                        )
                    }
                awaitClose { reg.remove() }
            }
        }
        return combine(rawFlow, keyRevision) { event, _ ->
            when (event) {
                is SyncStreamEvent.Data -> SyncStreamEvent.Data(
                    SyncSnapshot(
                        data = event.snapshot.data.map { it.decryptWith(uid, cryptoManager) },
                        isFromCache = event.snapshot.isFromCache,
                        hasPendingWrites = event.snapshot.hasPendingWrites,
                        syncedAtMs = event.snapshot.syncedAtMs
                    )
                )
                SyncStreamEvent.Connecting -> SyncStreamEvent.Connecting
                is SyncStreamEvent.Retrying -> event
                is SyncStreamEvent.Failed -> event
            }
        }
    }

    override fun observeSavingsGoalsWithSync(
        uid: String,
        keyRevision: Flow<Int>
    ): Flow<SyncStreamEvent<List<SavingsGoal>>> {
        val rawFlow = resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST users/{uid}/savings_goals",
            onPermissionRecovery = { recoverAuthSessionOnce(uid) },
            formatError = { err ->
                FirestoreErrorHandler.handle(err, FirestoreOperation.LIST, "users/$uid/savings_goals")
            }
        ) {
            callbackFlow {
                val reg = goalsCol(uid)
                    .orderBy("createdAtMs", Query.Direction.ASCENDING)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, err ->
                        if (err != null) {
                            close(err)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val raw = snaps.documents.map { doc ->
                            RawEncryptedSavingsGoal(
                                id = doc.id,
                                targetDateMs = doc.getLong("targetDateMs") ?: 0L,
                                encryptedPayload = doc.getString("encryptedPayload").orEmpty(),
                                createdAtMs = doc.getLong("createdAtMs") ?: 0L,
                                updatedAtMs = doc.getLong("updatedAtMs") ?: 0L
                            )
                        }
                        trySend(
                            SyncSnapshot(
                                data = raw,
                                isFromCache = snaps.metadata.isFromCache,
                                hasPendingWrites = snaps.metadata.hasPendingWrites()
                            )
                        )
                    }
                awaitClose { reg.remove() }
            }
        }
        return combine(rawFlow, keyRevision) { event, _ ->
            when (event) {
                is SyncStreamEvent.Data -> SyncStreamEvent.Data(
                    SyncSnapshot(
                        data = event.snapshot.data.map { it.decryptWith(uid, cryptoManager) },
                        isFromCache = event.snapshot.isFromCache,
                        hasPendingWrites = event.snapshot.hasPendingWrites,
                        syncedAtMs = event.snapshot.syncedAtMs
                    )
                )
                SyncStreamEvent.Connecting -> SyncStreamEvent.Connecting
                is SyncStreamEvent.Retrying -> event
                is SyncStreamEvent.Failed -> event
            }
        }
    }

    override suspend fun saveAccount(uid: String, account: FinancialAccount): Result<FinancialAccount> =
        runOp(FirestoreOperation.WRITE, "users/$uid/accounts") {
            val cleanName = account.name.trim().take(60)
            require(cleanName.isNotEmpty()) { "Account name is required." }
            val now = System.currentTimeMillis()
            val id = account.id.ifBlank { "acc_${UUID.randomUUID().toString().replace("-", "").take(12)}" }
            val created = if (account.createdAtMs > 0L) account.createdAtMs else now
            val updated = maxOf(now, created, account.updatedAtMs)
            val saved = account.copy(
                id = id,
                name = cleanName,
                institution = account.institution.trim().take(60),
                createdAtMs = created,
                updatedAtMs = updated
            )
            val plainJson = JSONObject().apply {
                put("name", saved.name)
                put("type", saved.type.wireValue)
                put("openingBalanceCents", saved.openingBalanceCents)
                put("institution", saved.institution)
                put("colorHex", saved.colorHex)
            }.toString()
            val encrypted = cryptoManager.encryptUtf8Payload(uid, plainJson)
            val docMap = mapOf(
                "accountType" to saved.type.wireValue,
                "archived" to saved.archived,
                "encryptedPayload" to encrypted,
                "encryptionVersion" to 1,
                "createdAtMs" to created,
                "updatedAtMs" to updated
            )
            accountsCol(uid).document(id).set(docMap).await()
            saved
        }

    override suspend fun deleteAccount(uid: String, accountId: String): Result<Unit> =
        runOp(FirestoreOperation.DELETE, "users/$uid/accounts/$accountId") {
            accountsCol(uid).document(accountId).delete().await()
        }

    override suspend fun saveIncome(uid: String, income: IncomeEntry): Result<IncomeEntry> =
        runOp(FirestoreOperation.WRITE, "users/$uid/incomes") {
            val cleanTitle = income.title.trim().take(80)
            require(cleanTitle.isNotEmpty()) { "Income description is required." }
            require(income.amountCents > 0L) { "Income amount must be greater than zero." }
            val now = System.currentTimeMillis()
            val id = income.id.ifBlank { "inc_${UUID.randomUUID().toString().replace("-", "").take(12)}" }
            val occurred = if (income.occurredAtMs > 0L) income.occurredAtMs else now
            val monthKey = LedgerFormatting.monthKeyFromMillis(occurred)
            val created = if (income.createdAtMs > 0L) income.createdAtMs else now
            val updated = maxOf(now, created, income.updatedAtMs)
            val saved = income.copy(
                id = id,
                title = cleanTitle,
                monthKey = monthKey,
                occurredAtMs = occurred,
                note = income.note.trim().take(240),
                createdAtMs = created,
                updatedAtMs = updated
            )
            val plainJson = JSONObject().apply {
                put("title", saved.title)
                put("source", saved.source.wireValue)
                put("amountCents", saved.amountCents)
                put("accountId", saved.accountId)
                put("note", saved.note)
                if (saved.originalCurrencyCode.isNotBlank()) {
                    put("originalCurrencyCode", saved.originalCurrencyCode)
                    put("originalAmountCents", saved.originalAmountCents)
                }
            }.toString()
            val encrypted = cryptoManager.encryptUtf8Payload(uid, plainJson)
            val docMap = mapOf(
                "monthKey" to monthKey,
                "occurredAtMs" to occurred,
                "source" to saved.source.wireValue,
                "encryptedPayload" to encrypted,
                "encryptionVersion" to 1,
                "createdAtMs" to created,
                "updatedAtMs" to updated
            )
            incomesCol(uid).document(id).set(docMap).await()
            saved
        }

    override suspend fun deleteIncome(uid: String, incomeId: String): Result<Unit> =
        runOp(FirestoreOperation.DELETE, "users/$uid/incomes/$incomeId") {
            incomesCol(uid).document(incomeId).delete().await()
        }

    override suspend fun saveSavingsGoal(uid: String, goal: SavingsGoal): Result<SavingsGoal> =
        runOp(FirestoreOperation.WRITE, "users/$uid/savings_goals") {
            val cleanName = goal.name.trim().take(64)
            require(cleanName.isNotEmpty()) { "Goal name is required." }
            require(goal.targetAmountCents > 0L) { "Target amount must be greater than zero." }
            val now = System.currentTimeMillis()
            val id = goal.id.ifBlank { "goal_${UUID.randomUUID().toString().replace("-", "").take(12)}" }
            val created = if (goal.createdAtMs > 0L) goal.createdAtMs else now
            val updated = maxOf(now, created, goal.updatedAtMs)
            val targetDate = if (goal.targetDateMs > 0L) goal.targetDateMs else now + 180L * 86_400_000L
            val saved = goal.copy(
                id = id,
                name = cleanName,
                savedAmountCents = goal.savedAmountCents.coerceAtLeast(0L),
                targetDateMs = targetDate,
                note = goal.note.trim().take(200),
                createdAtMs = created,
                updatedAtMs = updated
            )
            val plainJson = JSONObject().apply {
                put("name", saved.name)
                put("targetAmountCents", saved.targetAmountCents)
                put("savedAmountCents", saved.savedAmountCents)
                put("colorHex", saved.colorHex)
                put("note", saved.note)
                put("linkedAccountId", saved.linkedAccountId)
            }.toString()
            val encrypted = cryptoManager.encryptUtf8Payload(uid, plainJson)
            val docMap = mapOf(
                "targetDateMs" to targetDate,
                "encryptedPayload" to encrypted,
                "encryptionVersion" to 1,
                "createdAtMs" to created,
                "updatedAtMs" to updated
            )
            goalsCol(uid).document(id).set(docMap).await()
            saved
        }

    override suspend fun contributeToSavingsGoal(
        uid: String,
        goal: SavingsGoal,
        deltaCents: Long
    ): Result<SavingsGoal> {
        if (deltaCents <= 0L) return Result.failure(IllegalArgumentException("Contribution must be positive."))
        val updated = goal.copy(savedAmountCents = (goal.savedAmountCents + deltaCents).coerceAtLeast(0L))
        return saveSavingsGoal(uid, updated)
    }

    override suspend fun deleteSavingsGoal(uid: String, goalId: String): Result<Unit> =
        runOp(FirestoreOperation.DELETE, "users/$uid/savings_goals/$goalId") {
            goalsCol(uid).document(goalId).delete().await()
        }
}
