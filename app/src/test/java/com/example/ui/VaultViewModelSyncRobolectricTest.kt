package com.example.ui

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiFinancialCoachReport
import com.example.ai.FinancialCoachSnapshot
import com.example.ai.NaturalLanguageEntryDraft
import com.example.ai.ReceiptScannerService
import com.example.ai.VaultAiAdvisor
import com.example.ai.VaultAiFeatureConfig
import com.example.data.DefaultCategories
import com.example.data.ExpenseItem
import com.example.data.ExpensePageCursor
import com.example.data.ExpensePageWindow
import com.example.data.JoinedLedgerResult
import com.example.data.LedgerFormatting
import com.example.data.LendingEntry
import com.example.data.SharedLendingLedger
import com.example.data.SpendingCategory
import com.example.data.UserProfile
import com.example.data.VaultSyncDataSource
import com.example.firebase.AuthAndAppCheckReadiness
import com.example.firebase.NetworkConnectivityObserver
import com.example.firebase.SyncAuthState
import com.example.firebase.SyncFailureKind
import com.example.firebase.SyncSnapshot
import com.example.firebase.SyncStreamEvent
import com.example.firebase.VaultSyncPhase
import com.example.notifications.BudgetAlertNotifier
import com.example.security.LocalPreferencesStore
import com.example.security.TotpManager
import com.example.security.VaultCryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VaultViewModelSyncRobolectricTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        repo: FakeVaultSyncDataSource,
        network: FakeNetworkObserver
    ): VaultViewModel {
        return VaultViewModel(
            uid = "user_test_1",
            displayName = "Alice",
            email = "alice@example.com",
            repository = repo,
            cryptoManager = VaultCryptoManager(context),
            totpManager = TotpManager(context),
            receiptScanner = ReceiptScannerService(context),
            notifier = BudgetAlertNotifier(context),
            prefsStore = LocalPreferencesStore(context),
            networkMonitor = network
        )
    }

    @Test
    fun `bootstrap waits for auth readiness and user init before attaching listeners and stays loading until hydrated`() = runTest(testDispatcher) {
        val repo = FakeVaultSyncDataSource()
        val network = FakeNetworkObserver(initialOnline = true)
        val vm = createViewModel(repo, network)

        advanceUntilIdle()

        // Verify strict startup ordering: auth/appcheck -> ensureUserInitialized -> listeners
        assertEquals(
            listOf("awaitAuthAndAppCheckReady", "ensureUserInitialized", "attachListeners"),
            repo.bootstrapEvents.take(3)
        )
        // Before any snapshot emits, profile was pre-seeded by ensureUserInitialized,
        // and syncStatus starts in SYNCING
        assertEquals(VaultSyncPhase.SYNCING, vm.uiState.value.syncStatus.phase)

        // Emit server-confirmed snapshots for core streams
        repo.emitCoreOnlineSnapshots()
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isLoading)
        assertEquals(VaultSyncPhase.ONLINE, vm.uiState.value.syncStatus.phase)
        assertEquals(1, repo.activeProfileListenerCount)
        assertEquals(1, repo.activeSharedLedgersListenerCount)
    }

    @Test
    fun `metadata transitions update UI sync phase across offline cached, pending writes, and online`() = runTest(testDispatcher) {
        val repo = FakeVaultSyncDataSource()
        val network = FakeNetworkObserver(initialOnline = false)
        val vm = createViewModel(repo, network)
        advanceUntilIdle()

        // 1. Offline cached snapshots
        repo.profileEvents.emit(SyncStreamEvent.Data(SyncSnapshot(repo.sampleProfile, isFromCache = true, hasPendingWrites = false)))
        repo.categoriesEvents.emit(SyncStreamEvent.Data(SyncSnapshot(DefaultCategories.presets, isFromCache = true, hasPendingWrites = false)))
        repo.recentExpensesEvents.emit(SyncStreamEvent.Data(SyncSnapshot(ExpensePageWindow(emptyList()), isFromCache = true, hasPendingWrites = false)))
        repo.monthEventsFor(LedgerFormatting.currentMonthKey()).emit(SyncStreamEvent.Data(SyncSnapshot(emptyList(), isFromCache = true, hasPendingWrites = false)))
        repo.monthEventsFor(LedgerFormatting.shiftMonthKey(LedgerFormatting.currentMonthKey(), -1)).emit(SyncStreamEvent.Data(SyncSnapshot(emptyList(), isFromCache = true, hasPendingWrites = false)))
        repo.sharedLedgersEvents.emit(SyncStreamEvent.Data(SyncSnapshot(emptyList(), isFromCache = true, hasPendingWrites = false)))
        advanceUntilIdle()

        assertEquals(VaultSyncPhase.OFFLINE_CACHED, vm.uiState.value.syncStatus.phase)
        assertTrue(vm.uiState.value.syncStatus.isFromCache)

        // 2. Local offline write produces pending writes metadata
        val localExpense = ExpenseItem(
            id = "exp_local_1",
            categoryId = "cat_dining",
            monthKey = LedgerFormatting.currentMonthKey(),
            occurredAtMs = System.currentTimeMillis(),
            merchant = "Local Cafe",
            amountCents = 850L
        )
        repo.recentExpensesEvents.emit(
            SyncStreamEvent.Data(
                SyncSnapshot(
                    data = ExpensePageWindow(listOf(localExpense)),
                    isFromCache = true,
                    hasPendingWrites = true
                )
            )
        )
        advanceUntilIdle()

        assertEquals(VaultSyncPhase.PENDING_WRITES, vm.uiState.value.syncStatus.phase)
        assertTrue(vm.uiState.value.syncStatus.hasPendingWrites)

        // 3. Network reconnects and server confirms all streams
        network.setOnline(true)
        repo.emitCoreOnlineSnapshots(recentItems = listOf(localExpense))
        advanceUntilIdle()

        assertEquals(VaultSyncPhase.ONLINE, vm.uiState.value.syncStatus.phase)
        assertFalse(vm.uiState.value.syncStatus.hasPendingWrites)
        assertFalse(vm.uiState.value.syncStatus.isFromCache)
    }

    @Test
    fun `selected ledger survives cached snapshots and invite join immediately selects joined ledger`() = runTest(testDispatcher) {
        val repo = FakeVaultSyncDataSource()
        val network = FakeNetworkObserver(initialOnline = true)
        val vm = createViewModel(repo, network)
        advanceUntilIdle()
        repo.emitCoreOnlineSnapshots()
        advanceUntilIdle()

        // Join via server-authoritative invite join
        repo.joinResult = Result.success(JoinedLedgerResult(ledgerId = "led_joined_99", title = "Ski Trip"))
        vm.joinSharedLedger("VL-ABC123")
        advanceUntilIdle()

        assertEquals("led_joined_99", vm.uiState.value.selectedLedgerId)

        // An intermediate cached snapshot without led_joined_99 arrives -> MUST NOT wipe selection!
        val existingLedger = SharedLendingLedger(id = "led_old_1", ownerUid = "user_test_1", title = "Old Ledger")
        repo.sharedLedgersEvents.emit(
            SyncStreamEvent.Data(
                SyncSnapshot(
                    data = listOf(existingLedger),
                    isFromCache = true,
                    hasPendingWrites = false
                )
            )
        )
        advanceUntilIdle()
        assertEquals("led_joined_99", vm.uiState.value.selectedLedgerId)

        // Server-confirmed snapshot arrives with led_joined_99 -> stays selected and streams entries
        val joinedLedger = SharedLendingLedger(id = "led_joined_99", ownerUid = "friend_2", title = "Ski Trip")
        repo.sharedLedgersEvents.emit(
            SyncStreamEvent.Data(
                SyncSnapshot(
                    data = listOf(existingLedger, joinedLedger),
                    isFromCache = false,
                    hasPendingWrites = false
                )
            )
        )
        advanceUntilIdle()
        assertEquals("led_joined_99", vm.uiState.value.selectedLedgerId)
    }

    @Test
    fun `network reconnection and manual retry recover transient failures without duplicating listeners`() = runTest(testDispatcher) {
        val repo = FakeVaultSyncDataSource()
        val network = FakeNetworkObserver(initialOnline = false)
        repo.ensureInitShouldFail = true
        val vm = createViewModel(repo, network)
        advanceUntilIdle()

        // Simulate transient failure exhausting retries while offline
        repo.sharedLedgersEvents.emit(
            SyncStreamEvent.Failed(
                kind = SyncFailureKind.TRANSIENT,
                message = "Cloud vault is temporarily unreachable."
            )
        )
        advanceUntilIdle()

        assertEquals(VaultSyncPhase.SYNC_ERROR, vm.uiState.value.syncStatus.phase)
        assertFalse(vm.uiState.value.syncStatus.isPermanentError)

        // Network reconnects -> should automatically recover & never leave duplicate listeners
        repo.ensureInitShouldFail = false
        network.setOnline(true)
        advanceUntilIdle()

        assertEquals(1, repo.activeProfileListenerCount)
        assertEquals(1, repo.activeSharedLedgersListenerCount)

        repo.emitCoreOnlineSnapshots()
        advanceUntilIdle()
        assertEquals(VaultSyncPhase.ONLINE, vm.uiState.value.syncStatus.phase)

        // Permanent permission error surfaces SYNC_ERROR; manual retrySync() restarts cleanly with 1 active listener
        repo.sharedLedgersEvents.emit(
            SyncStreamEvent.Failed(
                kind = SyncFailureKind.PERMANENT_PERMISSION,
                message = "Access denied"
            )
        )
        advanceUntilIdle()
        assertEquals(VaultSyncPhase.SYNC_ERROR, vm.uiState.value.syncStatus.phase)
        assertTrue(vm.uiState.value.syncStatus.isPermanentError)

        // Foreground resume alone does NOT blindly retry permanent permission errors
        vm.onAppForegrounded()
        advanceUntilIdle()
        assertEquals(VaultSyncPhase.SYNC_ERROR, vm.uiState.value.syncStatus.phase)

        // Explicit manual retrySync() cleanly restarts listeners (still 1 active listener per stream)
        vm.retrySync()
        advanceUntilIdle()
        assertEquals(1, repo.activeProfileListenerCount)
        assertEquals(1, repo.activeSharedLedgersListenerCount)
        repo.emitCoreOnlineSnapshots()
        advanceUntilIdle()
        assertEquals(VaultSyncPhase.ONLINE, vm.uiState.value.syncStatus.phase)
    }

    @Test
    fun `historical expense pagination and month-scoped analytics query older months without truncation`() = runTest(testDispatcher) {
        val repo = FakeVaultSyncDataSource()
        val network = FakeNetworkObserver(initialOnline = true)
        val currentMonth = LedgerFormatting.currentMonthKey()
        val sixMonthsAgo = LedgerFormatting.shiftMonthKey(currentMonth, -6)
        val sevenMonthsAgo = LedgerFormatting.shiftMonthKey(currentMonth, -7)

        val recentItem = ExpenseItem(
            id = "exp_recent_1",
            categoryId = "cat_dining",
            monthKey = currentMonth,
            occurredAtMs = 5_000_000L,
            merchant = "Recent Bistro",
            amountCents = 2_000L
        )
        val page2Item = ExpenseItem(
            id = "exp_page2_1",
            categoryId = "cat_groceries",
            monthKey = LedgerFormatting.shiftMonthKey(currentMonth, -2),
            occurredAtMs = 3_000_000L,
            merchant = "Older Market",
            amountCents = 4_500L
        )
        val historicalTargetItem = ExpenseItem(
            id = "exp_hist_target",
            categoryId = "cat_dining",
            monthKey = sixMonthsAgo,
            occurredAtMs = 2_000_000L,
            merchant = "Summer Cafe",
            amountCents = 6_000L
        )
        val historicalPriorItem = ExpenseItem(
            id = "exp_hist_prior",
            categoryId = "cat_dining",
            monthKey = sevenMonthsAgo,
            occurredAtMs = 1_000_000L,
            merchant = "Spring Cafe",
            amountCents = 3_000L
        )

        repo.nextPageResult = Result.success(
            ExpensePageWindow(
                items = listOf(page2Item),
                nextCursor = ExpensePageCursor(occurredAtMs = 3_000_000L, documentId = "exp_page2_1"),
                hasMore = false
            )
        )

        val vm = createViewModel(repo, network)
        advanceUntilIdle()

        repo.emitCoreOnlineSnapshots(
            recentItems = listOf(recentItem),
            recentHasMore = true,
            recentCursor = ExpensePageCursor(occurredAtMs = 5_000_000L, documentId = "exp_recent_1")
        )
        advanceUntilIdle()

        assertTrue(vm.uiState.value.hasMoreExpenses)
        assertEquals(1, vm.uiState.value.expenses.size)

        // Paginate older transactions on demand
        vm.loadMoreExpenses()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.hasMoreExpenses)
        assertEquals(setOf("exp_recent_1", "exp_page2_1"), vm.uiState.value.expenses.map { it.id }.toSet())

        // Navigate Analytics 6 months into the past -> automatically observes target month + prior month for MoM delta
        repeat(6) { vm.shiftMonth(-1) }
        advanceUntilIdle()

        assertEquals(sixMonthsAgo, vm.uiState.value.selectedMonthKey)
        assertTrue(sixMonthsAgo in repo.observedMonths)
        assertTrue(sevenMonthsAgo in repo.observedMonths)

        repo.monthEventsFor(sixMonthsAgo).emit(
            SyncStreamEvent.Data(SyncSnapshot(listOf(historicalTargetItem), isFromCache = false, hasPendingWrites = false))
        )
        repo.monthEventsFor(sevenMonthsAgo).emit(
            SyncStreamEvent.Data(SyncSnapshot(listOf(historicalPriorItem), isFromCache = false, hasPendingWrites = false))
        )
        advanceUntilIdle()

        val analytics = vm.uiState.value.monthlyAnalytics
        assertEquals(sixMonthsAgo, analytics.monthKey)
        assertEquals(6_000L, analytics.totalSpentCents)
        assertEquals(3_000L, analytics.previousMonthSpentCents)
        assertEquals(100.0, analytics.momDeltaPct ?: 0.0, 0.01)
    }

    @Test
    fun `expired or mismatched auth session halts blind listener storms and manual retry forces token refresh without duplicate listeners`() = runTest {
        val repo = FakeVaultSyncDataSource()
        val network = FakeNetworkObserver(initialOnline = true)

        // Start with a mismatched / expired auth session
        repo.nextReadiness = AuthAndAppCheckReadiness(
            authState = SyncAuthState.SIGNED_OUT,
            idTokenValid = false,
            appCheckAvailable = false
        )

        val vm = createViewModel(repo, network)
        advanceUntilIdle()

        // Must NOT blindly attach listeners when session is missing
        assertEquals(0, repo.activeProfileListenerCount)
        assertEquals(0, repo.activeSharedLedgersListenerCount)
        assertEquals(VaultSyncPhase.SYNC_ERROR, vm.uiState.value.syncStatus.phase)
        assertTrue(vm.uiState.value.syncStatus.isPermanentError)
        assertEquals("auth/session", vm.uiState.value.syncStatus.failedOperation)
        assertEquals("SIGNED_OUT", vm.uiState.value.syncStatus.diagnosticCode)
        assertFalse(vm.uiState.value.isLoading)
        assertEquals(listOf(false), repo.forceRefreshCalls)

        // Restore session and tap Retry -> forces token refresh (true) and attaches exactly 1 listener generation
        repo.nextReadiness = AuthAndAppCheckReadiness(
            authState = SyncAuthState.AUTHENTICATED,
            idTokenValid = true,
            appCheckAvailable = true
        )
        vm.retrySync()
        advanceUntilIdle()

        assertEquals(listOf(false, true), repo.forceRefreshCalls)
        assertEquals(1, repo.activeProfileListenerCount)
        assertEquals(1, repo.activeSharedLedgersListenerCount)

        repo.emitCoreOnlineSnapshots()
        advanceUntilIdle()

        assertEquals(VaultSyncPhase.ONLINE, vm.uiState.value.syncStatus.phase)
        assertNull(vm.uiState.value.syncStatus.failedOperation)

        // Repeated retries never duplicate listeners
        vm.retrySync()
        advanceUntilIdle()
        assertEquals(1, repo.activeProfileListenerCount)
        assertEquals(1, repo.activeSharedLedgersListenerCount)
    }

    @Test
    fun `permission denied on a specific stream propagates failedOperation and diagnosticCode without masking the failing path`() = runTest {
        val repo = FakeVaultSyncDataSource()
        val network = FakeNetworkObserver(initialOnline = true)
        val vm = createViewModel(repo, network)
        advanceUntilIdle()

        repo.emitCoreOnlineSnapshots()
        advanceUntilIdle()
        assertEquals(VaultSyncPhase.ONLINE, vm.uiState.value.syncStatus.phase)

        repo.sharedLedgersEvents.emit(
            SyncStreamEvent.Failed(
                kind = SyncFailureKind.PERMANENT_PERMISSION,
                message = "Access denied while syncing shared ledgers. Tap Retry or verify vault permissions.",
                failedOperation = "LIST shared_ledgers",
                diagnosticCode = "PERMISSION_DENIED"
            )
        )
        advanceUntilIdle()

        val status = vm.uiState.value.syncStatus
        assertEquals(VaultSyncPhase.SYNC_ERROR, status.phase)
        assertTrue(status.isPermanentError)
        assertEquals("LIST shared_ledgers", status.failedOperation)
        assertEquals("PERMISSION_DENIED", status.diagnosticCode)
        assertTrue(status.errorMessage?.contains("shared ledgers", ignoreCase = true) == true)
    }

    @Test
    fun `disabled cloud AI blocks manual and automatic calls without leaving loading stuck or leaking App Check`() = runTest(testDispatcher) {
        val repo = FakeVaultSyncDataSource()
        val network = FakeNetworkObserver(initialOnline = true)
        val advisor = RecordingVaultAiAdvisor()
        val vm = VaultViewModel(
            uid = "user_ai_off",
            displayName = "Alice",
            email = "alice@example.com",
            repository = repo,
            cryptoManager = VaultCryptoManager(context),
            totpManager = TotpManager(context),
            receiptScanner = ReceiptScannerService(context),
            notifier = BudgetAlertNotifier(context),
            prefsStore = LocalPreferencesStore(context),
            networkMonitor = network,
            aiAdvisor = advisor,
            isCloudAiEnabled = false
        )

        assertFalse(vm.uiState.value.isCloudAiAvailable)

        vm.parseNaturalLanguageEntry("Spent 450 on coffee")
        advanceUntilIdle()
        assertEquals(0, advisor.parseCalls)
        assertFalse(vm.uiState.value.isParsingNlEntry)
        assertEquals(VaultAiFeatureConfig.TEMPORARILY_UNAVAILABLE_MESSAGE, vm.uiState.value.nlEntryError)
        assertFalse(vm.uiState.value.nlEntryError.orEmpty().contains("App Check", ignoreCase = true))

        vm.analyzeFinancesWithAi(isAutomatic = false)
        advanceUntilIdle()
        assertEquals(0, advisor.coachCalls)
        assertFalse(vm.uiState.value.isLoadingAiCoach)
        assertEquals(VaultAiFeatureConfig.TEMPORARILY_UNAVAILABLE_MESSAGE, vm.uiState.value.aiCoachError)

        // Automatic proactive checks fail silently with zero UI error and zero AI calls
        vm.analyzeFinancesWithAi(isAutomatic = true)
        advanceUntilIdle()
        assertEquals(0, advisor.coachCalls)
        assertFalse(vm.uiState.value.isLoadingAiCoach)
        assertNull(vm.uiState.value.aiCoachError)
    }

    @Test
    fun `enabled cloud AI sanitizes App Check failures without exposing raw SDK error`() = runTest(testDispatcher) {
        val repo = FakeVaultSyncDataSource()
        val network = FakeNetworkObserver(initialOnline = true)
        val advisor = RecordingVaultAiAdvisor(
            failWith = IllegalStateException("Firebase App Check token is invalid.")
        )
        val vm = VaultViewModel(
            uid = "user_ai_err",
            displayName = "Alice",
            email = "alice@example.com",
            repository = repo,
            cryptoManager = VaultCryptoManager(context),
            totpManager = TotpManager(context),
            receiptScanner = ReceiptScannerService(context),
            notifier = BudgetAlertNotifier(context),
            prefsStore = LocalPreferencesStore(context),
            networkMonitor = network,
            aiAdvisor = advisor,
            isCloudAiEnabled = true
        )

        assertTrue(vm.uiState.value.isCloudAiAvailable)

        vm.parseNaturalLanguageEntry("Spent 200 on tea")
        advanceUntilIdle()
        assertEquals(1, advisor.parseCalls)
        assertFalse(vm.uiState.value.isParsingNlEntry)
        assertEquals(VaultAiFeatureConfig.TEMPORARILY_UNAVAILABLE_MESSAGE, vm.uiState.value.nlEntryError)

        vm.analyzeFinancesWithAi(isAutomatic = false)
        advanceUntilIdle()
        assertEquals(1, advisor.coachCalls)
        assertFalse(vm.uiState.value.isLoadingAiCoach)
        assertEquals(VaultAiFeatureConfig.TEMPORARILY_UNAVAILABLE_MESSAGE, vm.uiState.value.aiCoachError)
    }
}

private class RecordingVaultAiAdvisor(
    private val failWith: Throwable? = null
) : VaultAiAdvisor {
    var parseCalls: Int = 0
    var coachCalls: Int = 0

    override suspend fun parseNaturalLanguageEntry(
        userText: String,
        homeCurrencyCode: String,
        categoryNames: List<String>,
        accountNames: List<String>
    ): Result<NaturalLanguageEntryDraft> {
        parseCalls += 1
        return failWith?.let { Result.failure(it) }
            ?: Result.failure(IllegalStateException("Unexpected call"))
    }

    override suspend fun generateFinancialInsights(
        snapshot: FinancialCoachSnapshot
    ): Result<AiFinancialCoachReport> {
        coachCalls += 1
        return failWith?.let { Result.failure(it) }
            ?: Result.failure(IllegalStateException("Unexpected call"))
    }
}

private class FakeNetworkObserver(initialOnline: Boolean) : NetworkConnectivityObserver {
    private val state = MutableStateFlow(initialOnline)
    override val isOnlineFlow: Flow<Boolean> = state
    override fun isCurrentlyOnline(): Boolean = state.value
    fun setOnline(online: Boolean) {
        state.value = online
    }
}

private class FakeVaultSyncDataSource : VaultSyncDataSource {

    val sampleProfile = UserProfile(
        uid = "user_test_1",
        displayName = "Alice",
        email = "alice@example.com",
        currencyCode = "USD",
        monthlyBudgetCents = 250_000L,
        budgetAlertThresholdPct = 80,
        createdAtMs = 1_000L,
        updatedAtMs = 1_000L
    )

    val bootstrapEvents = mutableListOf<String>()
    var ensureInitShouldFail = false
    var activeProfileListenerCount = 0
    var activeSharedLedgersListenerCount = 0
    val observedMonths = mutableSetOf<String>()
    var nextPageResult: Result<ExpensePageWindow> = Result.success(ExpensePageWindow(emptyList()))
    var joinResult: Result<JoinedLedgerResult> = Result.success(JoinedLedgerResult("led_1", "Default"))

    val profileEvents = MutableSharedFlow<SyncStreamEvent<UserProfile?>>(extraBufferCapacity = 16)
    val categoriesEvents = MutableSharedFlow<SyncStreamEvent<List<SpendingCategory>>>(extraBufferCapacity = 16)
    val recentExpensesEvents = MutableSharedFlow<SyncStreamEvent<ExpensePageWindow>>(extraBufferCapacity = 16)
    val sharedLedgersEvents = MutableSharedFlow<SyncStreamEvent<List<SharedLendingLedger>>>(extraBufferCapacity = 16)
    val ledgerEntriesEvents = MutableSharedFlow<SyncStreamEvent<List<LendingEntry>>>(extraBufferCapacity = 16)
    private val monthFlows = LinkedHashMap<String, MutableSharedFlow<SyncStreamEvent<List<ExpenseItem>>>>()

    fun monthEventsFor(monthKey: String): MutableSharedFlow<SyncStreamEvent<List<ExpenseItem>>> =
        monthFlows.getOrPut(monthKey) { MutableSharedFlow(extraBufferCapacity = 16) }

    suspend fun emitCoreOnlineSnapshots(
        recentItems: List<ExpenseItem> = emptyList(),
        recentHasMore: Boolean = false,
        recentCursor: ExpensePageCursor? = null,
        ledgers: List<SharedLendingLedger> = emptyList()
    ) {
        val currentMonth = LedgerFormatting.currentMonthKey()
        val prevMonth = LedgerFormatting.shiftMonthKey(currentMonth, -1)
        profileEvents.emit(SyncStreamEvent.Data(SyncSnapshot(sampleProfile, isFromCache = false, hasPendingWrites = false)))
        categoriesEvents.emit(SyncStreamEvent.Data(SyncSnapshot(DefaultCategories.presets, isFromCache = false, hasPendingWrites = false)))
        recentExpensesEvents.emit(
            SyncStreamEvent.Data(
                SyncSnapshot(
                    data = ExpensePageWindow(recentItems, recentCursor, recentHasMore),
                    isFromCache = false,
                    hasPendingWrites = false
                )
            )
        )
        monthEventsFor(currentMonth).emit(
            SyncStreamEvent.Data(SyncSnapshot(recentItems.filter { it.monthKey == currentMonth }, isFromCache = false, hasPendingWrites = false))
        )
        monthEventsFor(prevMonth).emit(
            SyncStreamEvent.Data(SyncSnapshot(emptyList(), isFromCache = false, hasPendingWrites = false))
        )
        sharedLedgersEvents.emit(SyncStreamEvent.Data(SyncSnapshot(ledgers, isFromCache = false, hasPendingWrites = false)))
    }

    val forceRefreshCalls = mutableListOf<Boolean>()
    var nextReadiness: AuthAndAppCheckReadiness = AuthAndAppCheckReadiness(
        authState = SyncAuthState.AUTHENTICATED,
        idTokenValid = true,
        appCheckAvailable = true
    )

    override suspend fun awaitAuthAndAppCheckReady(expectedUid: String): Boolean {
        bootstrapEvents.add("awaitAuthAndAppCheckReady")
        return nextReadiness.isFullyReady
    }

    override suspend fun checkAuthAndAppCheckReadiness(
        expectedUid: String,
        forceRefreshToken: Boolean
    ): AuthAndAppCheckReadiness {
        bootstrapEvents.add("awaitAuthAndAppCheckReady")
        forceRefreshCalls.add(forceRefreshToken)
        return nextReadiness
    }

    override suspend fun ensureUserInitialized(uid: String, displayName: String, email: String): Result<UserProfile> {
        bootstrapEvents.add("ensureUserInitialized")
        return if (ensureInitShouldFail) {
            Result.failure(IllegalStateException("Offline"))
        } else {
            Result.success(sampleProfile)
        }
    }

    override fun observeUserProfileWithSync(uid: String): Flow<SyncStreamEvent<UserProfile?>> = flow {
        if ("attachListeners" !in bootstrapEvents) bootstrapEvents.add("attachListeners")
        activeProfileListenerCount += 1
        try {
            profileEvents.collect { emit(it) }
        } finally {
            activeProfileListenerCount -= 1
        }
    }

    override fun observeCategoriesWithSync(uid: String): Flow<SyncStreamEvent<List<SpendingCategory>>> = categoriesEvents

    override fun observeRecentExpensesWithSync(
        uid: String,
        pageSize: Int,
        keyRevision: Flow<Int>
    ): Flow<SyncStreamEvent<ExpensePageWindow>> = recentExpensesEvents

    override fun observeMonthExpensesWithSync(
        uid: String,
        monthKey: String,
        keyRevision: Flow<Int>
    ): Flow<SyncStreamEvent<List<ExpenseItem>>> {
        observedMonths.add(monthKey)
        return monthEventsFor(monthKey)
    }

    override suspend fun loadMoreExpenses(
        uid: String,
        cursor: ExpensePageCursor,
        pageSize: Int
    ): Result<ExpensePageWindow> = nextPageResult

    override fun redecryptCachedPaginatedExpenses(uid: String): List<ExpenseItem> = emptyList()

    override fun clearCachedPaginatedExpenses(uid: String) = Unit

    override fun observeSharedLedgersWithSync(uid: String): Flow<SyncStreamEvent<List<SharedLendingLedger>>> = flow {
        activeSharedLedgersListenerCount += 1
        try {
            sharedLedgersEvents.collect { emit(it) }
        } finally {
            activeSharedLedgersListenerCount -= 1
        }
    }

    override fun observeLedgerEntriesWithSync(ledgerId: String, uid: String): Flow<SyncStreamEvent<List<LendingEntry>>> =
        ledgerEntriesEvents

    override suspend fun updateUserProfile(profile: UserProfile): Result<Unit> = Result.success(Unit)
    override suspend fun saveCategory(uid: String, category: SpendingCategory): Result<Unit> = Result.success(Unit)
    override suspend fun deleteCategory(uid: String, categoryId: String): Result<Unit> = Result.success(Unit)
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
    ): Result<String> = Result.success("exp_new")

    override suspend fun deleteExpense(uid: String, expenseId: String): Result<Unit> = Result.success(Unit)

    override suspend fun createSharedLedger(
        ownerUid: String,
        ownerName: String,
        title: String,
        friendName: String,
        currencyCode: String,
        reminderIntervalDays: Int
    ): Result<SharedLendingLedger> = Result.success(
        SharedLendingLedger(id = "led_created", ownerUid = ownerUid, title = title, inviteCode = "VL-NEW123")
    )

    override suspend fun joinLedgerByInviteCode(uid: String, displayName: String, rawCode: String): Result<String> =
        joinResult.map { it.title }

    override suspend fun joinLedgerByInviteCodeDetailed(
        uid: String,
        displayName: String,
        rawCode: String
    ): Result<JoinedLedgerResult> = joinResult

    override suspend fun recordLendingActivity(
        ledger: SharedLendingLedger,
        actorUid: String,
        actorName: String,
        entryType: String,
        amountCents: Long,
        note: String
    ): Result<Unit> = Result.success(Unit)

    override suspend fun updateReminderSchedule(ledger: SharedLendingLedger, intervalDays: Int): Result<Unit> =
        Result.success(Unit)

    override suspend fun archiveLedger(ledger: SharedLendingLedger): Result<Unit> = Result.success(Unit)
}
