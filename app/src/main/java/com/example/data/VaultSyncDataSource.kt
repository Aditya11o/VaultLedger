package com.example.data

import com.example.firebase.AuthAndAppCheckReadiness
import com.example.firebase.SyncAuthState
import com.example.firebase.SyncStreamEvent
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Contract for cloud vault persistence and real-time synchronization.
 * Implemented by [VaultRepository] in production and by deterministic fakes in JVM/Robolectric tests.
 */
interface VaultSyncDataSource {

    suspend fun awaitAuthAndAppCheckReady(expectedUid: String): Boolean

    suspend fun checkAuthAndAppCheckReadiness(
        expectedUid: String,
        forceRefreshToken: Boolean = false
    ): AuthAndAppCheckReadiness {
        val ready = awaitAuthAndAppCheckReady(expectedUid)
        return AuthAndAppCheckReadiness(
            authState = SyncAuthState.AUTHENTICATED,
            idTokenValid = ready,
            appCheckAvailable = ready
        )
    }

    suspend fun ensureUserInitialized(
        uid: String,
        displayName: String,
        email: String
    ): Result<UserProfile>

    fun observeUserProfileWithSync(uid: String): Flow<SyncStreamEvent<UserProfile?>>

    fun observeCategoriesWithSync(uid: String): Flow<SyncStreamEvent<List<SpendingCategory>>>

    fun observeRecentExpensesWithSync(
        uid: String,
        pageSize: Int = DEFAULT_EXPENSE_PAGE_SIZE,
        keyRevision: Flow<Int> = flowOf(0)
    ): Flow<SyncStreamEvent<ExpensePageWindow>>

    fun observeMonthExpensesWithSync(
        uid: String,
        monthKey: String,
        keyRevision: Flow<Int> = flowOf(0)
    ): Flow<SyncStreamEvent<List<ExpenseItem>>>

    suspend fun loadMoreExpenses(
        uid: String,
        cursor: ExpensePageCursor,
        pageSize: Int = DEFAULT_EXPENSE_PAGE_SIZE
    ): Result<ExpensePageWindow>

    fun redecryptCachedPaginatedExpenses(uid: String): List<ExpenseItem>

    fun clearCachedPaginatedExpenses(uid: String)

    fun observeSharedLedgersWithSync(uid: String): Flow<SyncStreamEvent<List<SharedLendingLedger>>>

    fun observeLedgerEntriesWithSync(
        ledgerId: String,
        uid: String
    ): Flow<SyncStreamEvent<List<LendingEntry>>>

    suspend fun updateUserProfile(profile: UserProfile): Result<Unit>

    suspend fun saveCategory(uid: String, category: SpendingCategory): Result<Unit>

    suspend fun deleteCategory(uid: String, categoryId: String): Result<Unit>

    suspend fun addExpense(
        uid: String,
        categoryId: String,
        merchant: String,
        amountCents: Long,
        note: String,
        paymentMethod: String,
        occurredAtMs: Long,
        receiptScanned: Boolean,
        receiptItems: List<String>
    ): Result<String>

    suspend fun addExpenseWithMetadata(
        uid: String,
        categoryId: String,
        merchant: String,
        amountCents: Long,
        note: String,
        paymentMethod: String,
        occurredAtMs: Long,
        receiptScanned: Boolean,
        receiptItems: List<String>,
        accountId: String = "",
        originalCurrencyCode: String = "",
        originalAmountCents: Long = 0L
    ): Result<String> = addExpense(
        uid = uid,
        categoryId = categoryId,
        merchant = merchant,
        amountCents = amountCents,
        note = note,
        paymentMethod = paymentMethod,
        occurredAtMs = occurredAtMs,
        receiptScanned = receiptScanned,
        receiptItems = receiptItems
    )

    suspend fun updateExpense(
        uid: String,
        existing: ExpenseItem,
        categoryId: String,
        merchant: String,
        amountCents: Long,
        note: String,
        paymentMethod: String,
        occurredAtMs: Long
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Editing expenses is not supported by this data source."))

    suspend fun deleteExpense(uid: String, expenseId: String): Result<Unit>

    suspend fun createSharedLedger(
        ownerUid: String,
        ownerName: String,
        title: String,
        friendName: String,
        currencyCode: String,
        reminderIntervalDays: Int
    ): Result<SharedLendingLedger>

    suspend fun joinLedgerByInviteCode(
        uid: String,
        displayName: String,
        rawCode: String
    ): Result<String>

    suspend fun joinLedgerByInviteCodeDetailed(
        uid: String,
        displayName: String,
        rawCode: String
    ): Result<JoinedLedgerResult>

    suspend fun recordLendingActivity(
        ledger: SharedLendingLedger,
        actorUid: String,
        actorName: String,
        entryType: String,
        amountCents: Long,
        note: String
    ): Result<Unit>

    suspend fun updateReminderSchedule(
        ledger: SharedLendingLedger,
        intervalDays: Int
    ): Result<Unit>

    suspend fun archiveLedger(ledger: SharedLendingLedger): Result<Unit>

    suspend fun reverseLendingEntry(
        ledger: SharedLendingLedger,
        originalEntryId: String,
        actorUid: String,
        actorName: String,
        note: String = ""
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Reversals are not supported by this data source."))

    suspend fun removeMemberFromLedger(
        ledgerId: String,
        targetUid: String,
        rotateInvite: Boolean = true
    ): Result<String?> = Result.failure(UnsupportedOperationException("Member removal is not supported by this data source."))

    suspend fun rotateLedgerInvite(
        ledgerId: String
    ): Result<String> = Result.failure(UnsupportedOperationException("Invite rotation is not supported by this data source."))

    suspend fun leaveSharedLedger(
        ledgerId: String,
        memberUid: String
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Leaving a ledger is not supported by this data source."))

    suspend fun deleteEmptyLedger(
        ledgerId: String
    ): Result<Unit> = Result.failure(UnsupportedOperationException("Empty ledger deletion is not supported by this data source."))

    companion object {
        const val DEFAULT_EXPENSE_PAGE_SIZE = 50
    }
}
