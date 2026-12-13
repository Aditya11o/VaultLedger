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
import com.google.firebase.firestore.DocumentSnapshot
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

interface RecurringBillsDataSource {
    fun observeRecurringBillsWithSync(
        uid: String,
        keyRevision: Flow<Int> = flowOf(0)
    ): Flow<SyncStreamEvent<List<RecurringBill>>> = flowOf(
        SyncStreamEvent.Data(
            SyncSnapshot(data = emptyList(), isFromCache = false, hasPendingWrites = false)
        )
    )

    suspend fun saveRecurringBill(uid: String, bill: RecurringBill): Result<RecurringBill> =
        Result.failure(UnsupportedOperationException("Recurring bills are not configured."))

    suspend fun toggleRecurringBillActive(
        uid: String,
        bill: RecurringBill,
        active: Boolean
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Recurring bills are not configured."))

    suspend fun advanceRecurringBillNextDue(
        uid: String,
        bill: RecurringBill,
        nextDueAtMs: Long
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Recurring bills are not configured."))

    suspend fun deleteRecurringBill(uid: String, billId: String): Result<Unit> =
        Result.failure(UnsupportedOperationException("Recurring bills are not configured."))
}

object NoOpRecurringBillsDataSource : RecurringBillsDataSource

private data class RawEncryptedRecurringBill(
    val id: String,
    val active: Boolean,
    val nextDueAtMs: Long,
    val encryptedPayload: String,
    val createdAtMs: Long,
    val updatedAtMs: Long
) {
    fun decryptWith(uid: String, cryptoManager: VaultCryptoManager): RecurringBill {
        val rawJson = cryptoManager.decryptUtf8Payload(uid, encryptedPayload)
        val parsed = rawJson?.let {
            runCatching { JSONObject(it) }.getOrNull()
        }
        return if (parsed == null) {
            RecurringBill(
                id = id,
                title = "Encrypted Recurring Bill",
                amountCents = 0L,
                categoryId = DefaultCategories.presets.first().id,
                paymentMethod = "UPI",
                note = "Unlock your E2EE vault key to view this recurring bill.",
                cadence = RecurringCadence.MONTHLY,
                nextDueAtMs = nextDueAtMs,
                active = active,
                decryptionError = true,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs
            )
        } else {
            RecurringBill(
                id = id,
                title = parsed.optString("title", "Recurring Bill"),
                amountCents = parsed.optLong("amountCents", 0L).coerceAtLeast(0L),
                categoryId = parsed.optString("categoryId", DefaultCategories.presets.first().id),
                paymentMethod = parsed.optString("paymentMethod", "UPI"),
                note = parsed.optString("note", ""),
                cadence = RecurringCadence.fromWire(parsed.optString("cadence", "monthly")),
                nextDueAtMs = nextDueAtMs,
                active = active,
                decryptionError = false,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs
            )
        }
    }
}

/**
 * E2EE Firestore repository for `/users/{uid}/recurring_transactions/{recurringId}`.
 * Uses [VaultCryptoManager.encryptUtf8Payload] / [VaultCryptoManager.decryptUtf8Payload]
 * so titles, amounts, notes, and payment methods stay AES-256-GCM encrypted in the cloud
 * while matching the existing `isValidEncryptedRecurring` rules in `firestore.rules`.
 */
class RecurringBillsRepository(
    context: Context,
    private val cryptoManager: VaultCryptoManager,
    private val retryPolicy: SyncRetryPolicy = SyncRetryPolicy()
) : RecurringBillsDataSource {

    private val db: FirebaseFirestore = FirestoreProvider.getInstance(context)

    private fun recurringCol(uid: String) =
        db.collection("users").document(uid).collection("recurring_transactions")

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
        val friendly = FirestoreErrorHandler.handle(e, operation, path)
        Result.failure(VaultSyncException(friendly, e))
    }

    override fun observeRecurringBillsWithSync(
        uid: String,
        keyRevision: Flow<Int>
    ): Flow<SyncStreamEvent<List<RecurringBill>>> {
        val rawFlow = resilientSyncFlow(
            policy = retryPolicy,
            operationLabel = "LIST users/{uid}/recurring_transactions",
            onPermissionRecovery = { recoverAuthSessionOnce(uid) },
            formatError = { err ->
                FirestoreErrorHandler.handleWithDiagnostics(
                    throwable = err,
                    operation = FirestoreOperation.LIST,
                    path = "users/$uid/recurring_transactions",
                    expectedUid = uid,
                    streamName = "recurring_transactions"
                ).userMessage
            }
        ) {
            callbackFlow {
                val reg = recurringCol(uid)
                    .orderBy("nextDueAtMs", Query.Direction.ASCENDING)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snaps, error ->
                        if (error != null) {
                            close(error)
                            return@addSnapshotListener
                        }
                        if (snaps == null) return@addSnapshotListener
                        val rawList = snaps.documents.map { it.toRawRecurringBill() }
                        trySend(
                            SyncSnapshot(
                                data = rawList,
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
                SyncStreamEvent.Connecting -> SyncStreamEvent.Connecting
                is SyncStreamEvent.Retrying -> event
                is SyncStreamEvent.Failed -> event
                is SyncStreamEvent.Data -> {
                    val decrypted = event.snapshot.data
                        .map { it.decryptWith(uid, cryptoManager) }
                        .sortedWith(
                            compareByDescending<RecurringBill> { it.active }
                                .thenBy { it.nextDueAtMs }
                        )
                    SyncStreamEvent.Data(
                        SyncSnapshot(
                            data = decrypted,
                            isFromCache = event.snapshot.isFromCache,
                            hasPendingWrites = event.snapshot.hasPendingWrites
                        )
                    )
                }
            }
        }
    }

    override suspend fun saveRecurringBill(uid: String, bill: RecurringBill): Result<RecurringBill> =
        runOp(FirestoreOperation.WRITE, "users/$uid/recurring_transactions") {
            require(bill.title.isNotBlank()) { "Bill name is required." }
            require(bill.amountCents > 0L) { "Amount must be greater than zero." }
            val now = System.currentTimeMillis()
            val id = bill.id.ifBlank { "rec_${UUID.randomUUID().toString().take(12)}" }
            val createdAtMs = if (bill.createdAtMs > 0L) bill.createdAtMs else now
            val updatedAtMs = maxOf(now, createdAtMs, bill.updatedAtMs)
            val safeNextDue = bill.nextDueAtMs.coerceAtLeast(0L)
            val sanitized = bill.copy(
                id = id,
                title = bill.title.trim().take(80),
                note = bill.note.trim().take(240),
                paymentMethod = bill.paymentMethod.trim().ifBlank { "UPI" }.take(40),
                nextDueAtMs = safeNextDue,
                createdAtMs = createdAtMs,
                updatedAtMs = updatedAtMs
            )
            val encrypted = encryptBillPayload(uid, sanitized)
            val docMap = mapOf(
                "active" to sanitized.active,
                "nextDueAtMs" to sanitized.nextDueAtMs,
                "encryptedPayload" to encrypted,
                "encryptionVersion" to 1,
                "createdAtMs" to sanitized.createdAtMs,
                "updatedAtMs" to sanitized.updatedAtMs
            )
            recurringCol(uid).document(id).set(docMap).await()
            sanitized
        }

    override suspend fun toggleRecurringBillActive(
        uid: String,
        bill: RecurringBill,
        active: Boolean
    ): Result<Unit> = saveRecurringBill(uid, bill.copy(active = active)).map { }

    override suspend fun advanceRecurringBillNextDue(
        uid: String,
        bill: RecurringBill,
        nextDueAtMs: Long
    ): Result<Unit> = saveRecurringBill(uid, bill.copy(nextDueAtMs = nextDueAtMs)).map { }

    override suspend fun deleteRecurringBill(uid: String, billId: String): Result<Unit> =
        runOp(FirestoreOperation.DELETE, "users/$uid/recurring_transactions/$billId") {
            recurringCol(uid).document(billId).delete().await()
        }

    private fun encryptBillPayload(uid: String, bill: RecurringBill): String {
        val json = JSONObject().apply {
            put("title", bill.title)
            put("amountCents", bill.amountCents)
            put("categoryId", bill.categoryId)
            put("paymentMethod", bill.paymentMethod)
            put("note", bill.note)
            put("cadence", bill.cadence.wireValue)
        }.toString()
        return cryptoManager.encryptUtf8Payload(uid, json)
    }

    private fun DocumentSnapshot.toRawRecurringBill(): RawEncryptedRecurringBill =
        RawEncryptedRecurringBill(
            id = id,
            active = getBoolean("active") ?: true,
            nextDueAtMs = getLong("nextDueAtMs") ?: 0L,
            encryptedPayload = getString("encryptedPayload").orEmpty(),
            createdAtMs = getLong("createdAtMs") ?: 0L,
            updatedAtMs = getLong("updatedAtMs") ?: 0L
        )
}
