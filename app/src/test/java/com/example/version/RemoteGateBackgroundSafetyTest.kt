package com.example.version

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.BuildConfig
import com.example.ai.ReceiptScannerService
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
import com.example.firebase.SyncSnapshot
import com.example.firebase.SyncStreamEvent
import com.example.firebase.VaultSyncPhase
import com.example.notifications.BackgroundReminderScheduler
import com.example.notifications.BudgetAlertNotifier
import com.example.security.LocalPreferencesStore
import com.example.security.TotpManager
import com.example.security.VaultCryptoManager
import com.example.ui.VaultViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RemoteGateBackgroundSafetyTest {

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

    private fun maintenanceConfig(msg: String = "Scheduled upgrade") = AppReleaseConfig(
        latestVersionCode = BuildConfig.VERSION_CODE,
        latestVersionName = BuildConfig.VERSION_NAME,
        minSupportedVersionCode = 1,
        forceUpdate = false,
        maintenanceMode = true,
        maintenanceMessage = msg
    )

    private fun forceUpdateConfig(targetCode: Int = BuildConfig.VERSION_CODE + 1) = AppReleaseConfig(
        latestVersionCode = targetCode,
        latestVersionName = "2.0",
        minSupportedVersionCode = targetCode,
        forceUpdate = true,
        maintenanceMode = false
    )

    private fun optionalUpdateConfig(targetCode: Int = BuildConfig.VERSION_CODE + 1) = AppReleaseConfig(
        latestVersionCode = targetCode,
        latestVersionName = "1.1",
        minSupportedVersionCode = 1,
        forceUpdate = false,
        maintenanceMode = false
    )

    private fun normalConfig() = AppReleaseConfig(
        latestVersionCode = BuildConfig.VERSION_CODE,
        latestVersionName = BuildConfig.VERSION_NAME,
        minSupportedVersionCode = 1,
        forceUpdate = false,
        maintenanceMode = false
    )

    private fun createVm(
        repo: CountingVaultRepo,
        configSource: FakeAppConfigSource,
        scheduler: RecordingReminderScheduler,
        network: FakeNetwork = FakeNetwork(initialOnline = true),
        precheckTimeoutMs: Long = 2_000L
    ): VaultViewModel = VaultViewModel(
        uid = "uid_gate_test",
        displayName = "Alice",
        email = "alice@example.com",
        repository = repo,
        cryptoManager = VaultCryptoManager(context),
        totpManager = TotpManager(context),
        receiptScanner = ReceiptScannerService(context),
        notifier = BudgetAlertNotifier(context),
        prefsStore = LocalPreferencesStore(context),
        networkMonitor = network,
        reminderScheduler = scheduler,
        appConfigDataSource = configSource,
        resumeFirestoreNetwork = { repo.resumeNetworkCalls += 1 },
        remoteConfigPrecheckTimeoutMs = precheckTimeoutMs
    )

    @Test
    fun appUpdateStatus_blocksBackgroundActivity_matchesExpectedStates() {
        assertFalse(AppUpdateStatus.UP_TO_DATE.blocksBackgroundActivity)
        assertFalse(AppUpdateStatus.OPTIONAL_UPDATE.blocksBackgroundActivity)
        assertTrue(AppUpdateStatus.MAINTENANCE.blocksBackgroundActivity)
        assertTrue(AppUpdateStatus.FORCE_UPDATE.blocksBackgroundActivity)
    }

    @Test
    fun maintenanceOnColdStart_preventsBootstrapListenersAndReminderChanges() = runTest(testDispatcher) {
        val repo = CountingVaultRepo()
        val configSource = FakeAppConfigSource(initialFetchResult = Result.success(maintenanceConfig()))
        val scheduler = RecordingReminderScheduler()
        val vm = createVm(repo, configSource, scheduler)

        advanceUntilIdle()

        assertTrue(vm.uiState.value.remoteConfigChecked)
        assertEquals(AppUpdateStatus.MAINTENANCE, vm.uiState.value.appUpdateStatus)
        assertTrue(vm.uiState.value.isBlockedByRemoteGate)
        assertTrue(vm.remoteGateBlockedState.value)
        assertEquals(0, repo.ensureUserInitializedCalls)
        assertEquals(0, repo.profileListenerAttachments)
        assertEquals(0, repo.activeProfileListeners)
        assertEquals(0, scheduler.scheduleCalls.size)
        assertEquals(0, scheduler.cancelCalls)
        assertEquals(0, scheduler.immediateChecks)

        // Manual retry / foreground / immediate reminder check stay suppressed while blocked
        vm.retrySync()
        vm.onAppForegrounded()
        vm.checkDueRemindersNow()
        advanceUntilIdle()

        assertEquals(0, repo.ensureUserInitializedCalls)
        assertEquals(0, repo.profileListenerAttachments)
        assertEquals(0, repo.resumeNetworkCalls)
        assertEquals(0, scheduler.immediateChecks)
        assertEquals(0, scheduler.cancelCalls)
    }

    @Test
    fun forceUpdateOnColdStart_preventsBootstrapListenersAndKeepsUpdateUrl() = runTest(testDispatcher) {
        val repo = CountingVaultRepo()
        val forceCfg = forceUpdateConfig()
        val configSource = FakeAppConfigSource(initialFetchResult = Result.success(forceCfg))
        val scheduler = RecordingReminderScheduler()
        val vm = createVm(repo, configSource, scheduler)

        advanceUntilIdle()

        assertTrue(vm.uiState.value.remoteConfigChecked)
        assertEquals(AppUpdateStatus.FORCE_UPDATE, vm.uiState.value.appUpdateStatus)
        assertTrue(vm.uiState.value.isBlockedByRemoteGate)
        assertEquals(forceCfg.updateUrl, vm.uiState.value.appReleaseConfig?.updateUrl)
        assertEquals(0, repo.ensureUserInitializedCalls)
        assertEquals(0, repo.profileListenerAttachments)
        assertEquals(0, scheduler.scheduleCalls.size)
        assertEquals(0, scheduler.cancelCalls)
    }

    @Test
    fun liveTransition_normalToMaintenanceAndBack_pausesPreservesDataAndResumesWithoutDuplicates() = runTest(testDispatcher) {
        val repo = CountingVaultRepo()
        val configSource = FakeAppConfigSource(initialFetchResult = Result.success(normalConfig()))
        val scheduler = RecordingReminderScheduler()
        val vm = createVm(repo, configSource, scheduler)

        advanceUntilIdle()

        assertEquals(1, repo.ensureUserInitializedCalls)
        assertEquals(1, repo.profileListenerAttachments)
        assertEquals(1, repo.activeProfileListeners)
        val initialSchedules = scheduler.scheduleCalls.size
        assertEquals(1, initialSchedules)

        // Load cached/pending-write expense data
        val pendingExpense = ExpenseItem(
            id = "exp_pending_1",
            categoryId = "cat_dining",
            monthKey = LedgerFormatting.currentMonthKey(),
            occurredAtMs = 1_700_000_000_000L,
            merchant = "Corner Bakery",
            amountCents = 1250L
        )
        repo.emitAllOnlineWithPendingExpense(pendingExpense)
        advanceUntilIdle()

        assertEquals(VaultSyncPhase.PENDING_WRITES, vm.uiState.value.syncStatus.phase)
        assertTrue(vm.uiState.value.expenses.any { it.id == "exp_pending_1" })

        // Repeated identical UP_TO_DATE and OPTIONAL_UPDATE transitions do not duplicate listeners or schedules
        configSource.liveConfigs.emit(normalConfig())
        configSource.liveConfigs.emit(optionalUpdateConfig())
        advanceUntilIdle()

        assertEquals(1, repo.profileListenerAttachments)
        assertEquals(1, repo.activeProfileListeners)
        assertEquals(initialSchedules, scheduler.scheduleCalls.size)

        // Enter MAINTENANCE: listeners detach, cached/pending data stays, WorkManager is NOT cancelled
        configSource.liveConfigs.emit(maintenanceConfig("Upgrading backend"))
        advanceUntilIdle()

        assertTrue(vm.remoteGateBlockedState.value)
        assertEquals(0, repo.activeProfileListeners)
        assertEquals(0, scheduler.cancelCalls)
        assertTrue(vm.uiState.value.expenses.any { it.id == "exp_pending_1" })
        assertTrue(vm.uiState.value.syncStatus.hasPendingWrites)

        // Repeated MAINTENANCE update (message change) does not restart or cancel anything
        configSource.liveConfigs.emit(maintenanceConfig("Almost done"))
        advanceUntilIdle()

        assertEquals(0, repo.activeProfileListeners)
        assertEquals(0, scheduler.cancelCalls)
        assertEquals("Almost done", vm.uiState.value.appReleaseConfig?.maintenanceMessage)

        // Exit MAINTENANCE -> NORMAL: resumes sync cleanly, zero duplicate listeners, zero redundant WorkManager enqueue
        configSource.liveConfigs.emit(normalConfig())
        advanceUntilIdle()

        assertFalse(vm.remoteGateBlockedState.value)
        assertEquals(2, repo.profileListenerAttachments)
        assertEquals(1, repo.activeProfileListeners)
        assertEquals(initialSchedules, scheduler.scheduleCalls.size)
        assertEquals(0, scheduler.cancelCalls)
    }

    @Test
    fun liveTransition_normalToForceUpdate_detachesListenersAndPreservesWorkManager() = runTest(testDispatcher) {
        val repo = CountingVaultRepo()
        val configSource = FakeAppConfigSource(initialFetchResult = Result.success(normalConfig()))
        val scheduler = RecordingReminderScheduler()
        val vm = createVm(repo, configSource, scheduler)

        advanceUntilIdle()
        assertEquals(1, repo.activeProfileListeners)
        val initialSchedules = scheduler.scheduleCalls.size

        configSource.liveConfigs.emit(forceUpdateConfig())
        advanceUntilIdle()

        assertTrue(vm.remoteGateBlockedState.value)
        assertEquals(AppUpdateStatus.FORCE_UPDATE, vm.uiState.value.appUpdateStatus)
        assertEquals(0, repo.activeProfileListeners)
        assertEquals(0, scheduler.cancelCalls)
        assertEquals(initialSchedules, scheduler.scheduleCalls.size)
    }

    @Test
    fun configFetchFailure_failsOpenToNormalWithoutUnsafeLock() = runTest(testDispatcher) {
        val repo = CountingVaultRepo()
        val configSource = FakeAppConfigSource(
            initialFetchResult = Result.failure(IllegalStateException("Network error"))
        )
        val scheduler = RecordingReminderScheduler()
        val vm = createVm(repo, configSource, scheduler)

        advanceUntilIdle()

        assertTrue(vm.uiState.value.remoteConfigChecked)
        assertEquals(AppUpdateStatus.UP_TO_DATE, vm.uiState.value.appUpdateStatus)
        assertFalse(vm.uiState.value.isBlockedByRemoteGate)
        assertEquals(1, repo.ensureUserInitializedCalls)
        assertEquals(1, repo.activeProfileListeners)
        assertEquals(1, scheduler.scheduleCalls.size)
    }

    @Test
    fun configFetchTimeout_failsOpenAndStartsNormalBootstrap() = runTest(testDispatcher) {
        val repo = CountingVaultRepo()
        val neverCompletes = CompletableDeferred<Result<AppReleaseConfig?>>()
        val configSource = FakeAppConfigSource(deferredFetch = neverCompletes)
        val scheduler = RecordingReminderScheduler()
        val vm = createVm(repo, configSource, scheduler, precheckTimeoutMs = 500L)

        advanceTimeBy(499L)
        assertFalse(vm.uiState.value.remoteConfigChecked)
        assertEquals(0, repo.ensureUserInitializedCalls)

        advanceTimeBy(10L)
        advanceUntilIdle()

        assertTrue(vm.uiState.value.remoteConfigChecked)
        assertEquals(AppUpdateStatus.UP_TO_DATE, vm.uiState.value.appUpdateStatus)
        assertFalse(vm.uiState.value.isBlockedByRemoteGate)
        assertEquals(1, repo.ensureUserInitializedCalls)
        assertEquals(1, repo.activeProfileListeners)
    }

    @Test
    fun checkForAppUpdate_failureDuringMaintenance_doesNotLeaveUnsafeState() = runTest(testDispatcher) {
        val repo = CountingVaultRepo()
        val configSource = FakeAppConfigSource(initialFetchResult = Result.success(maintenanceConfig()))
        val scheduler = RecordingReminderScheduler()
        val vm = createVm(repo, configSource, scheduler)

        advanceUntilIdle()
        assertEquals(AppUpdateStatus.MAINTENANCE, vm.uiState.value.appUpdateStatus)

        configSource.nextFetchResult = Result.failure(IllegalStateException("Still offline"))
        vm.checkForAppUpdate()
        advanceUntilIdle()

        assertEquals(AppUpdateStatus.MAINTENANCE, vm.uiState.value.appUpdateStatus)
        assertTrue(vm.remoteGateBlockedState.value)
        assertEquals(0, repo.activeProfileListeners)
        assertEquals(0, scheduler.cancelCalls)

        // Manual check succeeds with UP_TO_DATE -> resumes normal bootstrap
        configSource.nextFetchResult = Result.success(normalConfig())
        vm.checkForAppUpdate()
        advanceUntilIdle()

        assertEquals(AppUpdateStatus.UP_TO_DATE, vm.uiState.value.appUpdateStatus)
        assertFalse(vm.remoteGateBlockedState.value)
        assertEquals(1, repo.activeProfileListeners)
        assertEquals(1, scheduler.scheduleCalls.size)
    }

    private class FakeNetwork(initialOnline: Boolean) : NetworkConnectivityObserver {
        val onlineFlow = MutableStateFlow(initialOnline)
        override val isOnlineFlow: Flow<Boolean> = onlineFlow
        override fun isCurrentlyOnline(): Boolean = onlineFlow.value
    }

    private class RecordingReminderScheduler : BackgroundReminderScheduler {
        val scheduleCalls = mutableListOf<Int>()
        var cancelCalls = 0
        var immediateChecks = 0

        override fun schedulePeriodicReminders(intervalHours: Int) {
            scheduleCalls.add(intervalHours)
        }

        override fun cancelPeriodicReminders() {
            cancelCalls += 1
        }

        override fun triggerImmediateCheck() {
            immediateChecks += 1
        }
    }

    private class FakeAppConfigSource(
        initialFetchResult: Result<AppReleaseConfig?> = Result.success(null),
        private val deferredFetch: CompletableDeferred<Result<AppReleaseConfig?>>? = null
    ) : AppConfigDataSource {
        var nextFetchResult: Result<AppReleaseConfig?> = initialFetchResult
        val liveConfigs = MutableSharedFlow<AppReleaseConfig?>()

        override fun observeAndroidConfig(): Flow<AppReleaseConfig?> = liveConfigs

        override suspend fun fetchAndroidConfigOnce(): Result<AppReleaseConfig?> {
            return deferredFetch?.await() ?: nextFetchResult
        }
    }

    private class CountingVaultRepo : VaultSyncDataSource {
        val sampleProfile = UserProfile(
            uid = "uid_gate_test",
            displayName = "Alice",
            email = "alice@example.com",
            monthlyBudgetCents = 100_000L
        )
        val profileEvents = MutableSharedFlow<SyncStreamEvent<UserProfile?>>(replay = 1)
        val categoriesEvents = MutableSharedFlow<SyncStreamEvent<List<SpendingCategory>>>(replay = 1)
        val recentExpensesEvents = MutableSharedFlow<SyncStreamEvent<ExpensePageWindow>>(replay = 1)
        val monthEvents = mutableMapOf<String, MutableSharedFlow<SyncStreamEvent<List<ExpenseItem>>>>()
        val sharedLedgersEvents = MutableSharedFlow<SyncStreamEvent<List<SharedLendingLedger>>>(replay = 1)

        var ensureUserInitializedCalls = 0
        var profileListenerAttachments = 0
        var activeProfileListeners = 0
        var resumeNetworkCalls = 0

        private fun monthFlow(monthKey: String) = monthEvents.getOrPut(monthKey) {
            MutableSharedFlow(replay = 1)
        }

        suspend fun emitAllOnlineWithPendingExpense(expense: ExpenseItem) {
            val currentMonth = LedgerFormatting.currentMonthKey()
            val prevMonth = LedgerFormatting.shiftMonthKey(currentMonth, -1)
            profileEvents.emit(SyncStreamEvent.Data(SyncSnapshot(sampleProfile, isFromCache = false, hasPendingWrites = false)))
            categoriesEvents.emit(SyncStreamEvent.Data(SyncSnapshot(DefaultCategories.presets, isFromCache = false, hasPendingWrites = false)))
            recentExpensesEvents.emit(
                SyncStreamEvent.Data(
                    SyncSnapshot(
                        data = ExpensePageWindow(listOf(expense)),
                        isFromCache = true,
                        hasPendingWrites = true
                    )
                )
            )
            monthFlow(currentMonth).emit(SyncStreamEvent.Data(SyncSnapshot(listOf(expense), isFromCache = true, hasPendingWrites = true)))
            monthFlow(prevMonth).emit(SyncStreamEvent.Data(SyncSnapshot(emptyList(), isFromCache = false, hasPendingWrites = false)))
            sharedLedgersEvents.emit(SyncStreamEvent.Data(SyncSnapshot(emptyList(), isFromCache = false, hasPendingWrites = false)))
        }

        override suspend fun awaitAuthAndAppCheckReady(expectedUid: String): Boolean = true

        override suspend fun checkAuthAndAppCheckReadiness(
            expectedUid: String,
            forceRefreshToken: Boolean
        ): AuthAndAppCheckReadiness = AuthAndAppCheckReadiness(
            authState = SyncAuthState.AUTHENTICATED,
            idTokenValid = true,
            appCheckAvailable = true
        )

        override suspend fun ensureUserInitialized(uid: String, displayName: String, email: String): Result<UserProfile> {
            ensureUserInitializedCalls += 1
            return Result.success(sampleProfile)
        }

        override fun observeUserProfileWithSync(uid: String): Flow<SyncStreamEvent<UserProfile?>> = flow {
            profileListenerAttachments += 1
            activeProfileListeners += 1
            try {
                profileEvents.collect { emit(it) }
            } finally {
                activeProfileListeners -= 1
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
        ): Flow<SyncStreamEvent<List<ExpenseItem>>> = monthFlow(monthKey)

        override suspend fun loadMoreExpenses(uid: String, cursor: ExpensePageCursor, pageSize: Int) =
            Result.success(ExpensePageWindow(emptyList()))

        override fun redecryptCachedPaginatedExpenses(uid: String): List<ExpenseItem> = emptyList()
        override fun clearCachedPaginatedExpenses(uid: String) = Unit
        override fun observeSharedLedgersWithSync(uid: String): Flow<SyncStreamEvent<List<SharedLendingLedger>>> = sharedLedgersEvents
        override fun observeLedgerEntriesWithSync(ledgerId: String, uid: String): Flow<SyncStreamEvent<List<LendingEntry>>> = MutableSharedFlow()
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
            SharedLendingLedger(id = "led_1", ownerUid = ownerUid, title = title, inviteCode = "VL-TEST12")
        )
        override suspend fun joinLedgerByInviteCode(uid: String, displayName: String, rawCode: String): Result<String> =
            Result.success("Joined")
        override suspend fun joinLedgerByInviteCodeDetailed(uid: String, displayName: String, rawCode: String): Result<JoinedLedgerResult> =
            Result.failure(IllegalStateException("unused"))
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
}
