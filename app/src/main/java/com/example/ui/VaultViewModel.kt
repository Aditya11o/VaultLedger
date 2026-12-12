package com.example.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.ai.ReceiptScannerService
import com.example.data.BudgetAlert
import com.example.data.ExpenseItem
import com.example.data.ExpensePageCursor
import com.example.data.ExpenseWindowMerger
import com.example.data.FinancialAnalyticsEngine
import com.example.data.LedgerFormatting
import com.example.data.LendingBalanceEngine
import com.example.data.LendingEntry
import com.example.data.MonthlyAnalyticsSummary
import com.example.data.ScannedReceiptResult
import com.example.data.SharedLendingLedger
import com.example.data.SpendingCategory
import com.example.data.UserProfile
import com.example.data.VaultRepository
import com.example.data.VaultSyncDataSource
import com.example.firebase.AndroidNetworkSyncMonitor
import com.example.firebase.NetworkConnectivityObserver
import com.example.firebase.StreamSyncState
import com.example.firebase.SyncAuthState
import com.example.firebase.SyncFailureKind
import com.example.firebase.SyncStatusAggregator
import com.example.firebase.SyncStreamEvent
import com.example.firebase.VaultSyncStatus
import com.example.notifications.BudgetAlertNotifier
import com.example.security.LocalPreferencesStore
import com.example.security.TotpManager
import com.example.security.VaultCryptoManager
import com.example.security.VaultKeyStatus
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

enum class VaultTab {
    OVERVIEW,
    ANALYTICS,
    FRIENDS,
    VAULT
}

sealed interface SensitiveAction {
    val label: String

    data class DeleteExpense(val expense: ExpenseItem) : SensitiveAction {
        override val label: String = "Delete expense at ${expense.merchant}"
    }

    data class DeleteCategory(val category: SpendingCategory) : SensitiveAction {
        override val label: String = "Delete category \"${category.name}\""
    }

    data class SettleLedger(
        val ledger: SharedLendingLedger,
        val amountCents: Long,
        val note: String
    ) : SensitiveAction {
        override val label: String = "Reconcile debt on \"${ledger.title}\""
    }

    data class ArchiveLedger(val ledger: SharedLendingLedger) : SensitiveAction {
        override val label: String = "Archive shared ledger \"${ledger.title}\""
    }

    data object ExportMonthlyReport : SensitiveAction {
        override val label: String = "Export monthly financial report"
    }

    data object RevealRecoveryKey : SensitiveAction {
        override val label: String = "Reveal 256-bit E2EE recovery key"
    }

    data class DisableTwoFactor(val currentProfile: UserProfile) : SensitiveAction {
        override val label: String = "Disable Two-Factor Verification"
    }

    data class DisableBiometricLock(val currentProfile: UserProfile) : SensitiveAction {
        override val label: String = "Disable Biometric Vault Lock"
    }

    data object SignOut : SensitiveAction {
        override val label: String = "Sign out of VaultLedger"
    }
}

data class VaultUiState(
    val uid: String = "",
    val displayName: String = "",
    val email: String = "",
    val profile: UserProfile? = null,
    val categories: List<SpendingCategory> = emptyList(),
    val expenses: List<ExpenseItem> = emptyList(),
    val sharedLedgers: List<SharedLendingLedger> = emptyList(),
    val selectedLedgerId: String? = null,
    val selectedLedgerEntries: List<LendingEntry> = emptyList(),
    val selectedMonthKey: String = LedgerFormatting.currentMonthKey(),
    val selectedCategoryFilterId: String? = null,
    val currentTab: VaultTab = VaultTab.OVERVIEW,
    val budgetAlerts: List<BudgetAlert> = emptyList(),
    val monthlyAnalytics: MonthlyAnalyticsSummary = MonthlyAnalyticsSummary(
        monthKey = LedgerFormatting.currentMonthKey(),
        totalSpentCents = 0L,
        previousMonthSpentCents = 0L,
        momDeltaPct = null,
        transactionCount = 0,
        dailyAverageCents = 0L,
        projectedMonthCents = 0L,
        categoryBreakdown = emptyList(),
        dailySeries = emptyList()
    ),
    val dueSettlementReminders: List<SharedLendingLedger> = emptyList(),
    val syncStatus: VaultSyncStatus = VaultSyncStatus(),
    val hasMoreExpenses: Boolean = false,
    val isLoadingMoreExpenses: Boolean = false,
    val isLoadingSelectedMonth: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val localBiometricEnabled: Boolean = false,
    val isAppLockedByBiometric: Boolean = false,
    val e2eeKeyLocked: Boolean = false,
    val e2eeKeyLockedReason: String? = null,
    val isScanningReceipt: Boolean = false,
    val isSubmittingExpense: Boolean = false,
    val isSubmittingLendingEntry: Boolean = false,
    val scannedReceiptDraft: ScannedReceiptResult? = null,
    val pendingSensitiveAction: SensitiveAction? = null,
    val pendingSignOutConfirmed: Boolean = false,
    val revealedRecoveryKey: String? = null,
    val exportReportText: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val isLoading: Boolean = true
)

@OptIn(ExperimentalCoroutinesApi::class)
class VaultViewModel(
    private val uid: String,
    private val displayName: String,
    private val email: String,
    private val repository: VaultSyncDataSource,
    val cryptoManager: VaultCryptoManager,
    val totpManager: TotpManager,
    private val receiptScanner: ReceiptScannerService,
    private val notifier: BudgetAlertNotifier,
    private val prefsStore: LocalPreferencesStore,
    private val networkMonitor: NetworkConnectivityObserver
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        VaultUiState(
            uid = uid,
            displayName = displayName,
            email = email,
            syncStatus = VaultSyncStatus(isNetworkAvailable = networkMonitor.isCurrentlyOnline())
        )
    )
    val uiState: StateFlow<VaultUiState> = _uiState.asStateFlow()

    private val selectedLedgerIdFlow = MutableStateFlow<String?>(null)
    private val selectedMonthKeyFlow = MutableStateFlow(LedgerFormatting.currentMonthKey())
    private val keyRevisionFlow = MutableStateFlow(0)
    val keyRevisionState: StateFlow<Int> = keyRevisionFlow.asStateFlow()
    private val postedAlertIds = mutableSetOf<String>()
    private val postedReminderIds = mutableSetOf<String>()

    // Single-generation lifecycle jobs to prevent duplicate listeners across retries/reconnects
    private var bootstrapJob: Job? = null
    private var syncJob: Job? = null

    // Hydration tracking so screens never flash empty state prematurely during cold start
    private var userInitializedOnServer = false
    private var profileHydrated = false
    private var categoriesHydrated = false
    private var recentExpensesHydrated = false
    private var currentMonthHydrated = false
    private var pendingSelectedLedgerId: String? = null

    // Per-stream sync state map + network flag
    private val streamStates = LinkedHashMap<String, StreamSyncState>()
    private var isNetworkOnline: Boolean = networkMonitor.isCurrentlyOnline()
    private var hasSeenNetworkState = false

    // Multi-window expense storage (recent head + paginated older pages + month-scoped analytics)
    private var recentExpenses: List<ExpenseItem> = emptyList()
    private var recentPageCursor: ExpensePageCursor? = null
    private var recentHasMore: Boolean = false
    private var paginatedOlderExpenses: List<ExpenseItem> = emptyList()
    private var paginatedCursor: ExpensePageCursor? = null
    private var paginatedHasMore: Boolean? = null
    private val monthWindows = LinkedHashMap<String, List<ExpenseItem>>()

    private var initialBiometricChecked = false
    private var suppressAutoLockOnce = false
    private var wasBackgroundedForAutoLock = false

    companion object {
        private const val STREAM_PROFILE = "profile"
        private const val STREAM_CATEGORIES = "categories"
        private const val STREAM_RECENT_EXPENSES = "recent_expenses"
        private const val STREAM_CURRENT_MONTH = "current_month"
        private const val STREAM_SELECTED_MONTH = "selected_month"
        private const val STREAM_PREVIOUS_MONTH = "previous_month"
        private const val STREAM_SHARED_LEDGERS = "shared_ledgers"
        private const val STREAM_LEDGER_ENTRIES = "ledger_entries"
    }

    init {
        refreshKeyStatus()
        startLocalPreferenceObservers()
        startNetworkMonitor()
        bootstrap(isManualRetry = false)
    }

    private fun refreshKeyStatus() {
        when (val status = cryptoManager.getKeyStatus(uid)) {
            VaultKeyStatus.Ready -> _uiState.update {
                it.copy(e2eeKeyLocked = false, e2eeKeyLockedReason = null)
            }
            is VaultKeyStatus.KeyLocked -> _uiState.update {
                it.copy(e2eeKeyLocked = true, e2eeKeyLockedReason = status.reason)
            }
        }
    }

    private fun startLocalPreferenceObservers() {
        viewModelScope.launch {
            prefsStore.themeModeFlow.collectLatest { mode ->
                _uiState.update { it.copy(themeMode = mode) }
            }
        }

        // Read local biometric preference immediately so offline startup still locks the vault.
        viewModelScope.launch {
            prefsStore.localBiometricLockFlow.collectLatest { localEnabled ->
                if (!initialBiometricChecked && localEnabled) {
                    initialBiometricChecked = true
                    _uiState.update {
                        it.copy(
                            localBiometricEnabled = true,
                            isAppLockedByBiometric = true
                        )
                    }
                } else {
                    _uiState.update { it.copy(localBiometricEnabled = localEnabled) }
                }
            }
        }
    }

    private fun startNetworkMonitor() {
        viewModelScope.launch {
            networkMonitor.isOnlineFlow
                .distinctUntilChanged()
                .collect { online ->
                    val previouslyOffline = hasSeenNetworkState && !isNetworkOnline
                    hasSeenNetworkState = true
                    isNetworkOnline = online
                    publishSyncStatus()

                    if (online && previouslyOffline) {
                        recoverIfNeededOnReconnect()
                    }
                }
        }
    }

    /**
     * Ordered bootstrap preventing auth/App Check/profile initialization races and premature
     * loading completion. Cancels any prior bootstrap/sync generation to guarantee zero duplicate
     * listeners.
     */
    private fun bootstrap(isManualRetry: Boolean) {
        bootstrapJob?.cancel()
        syncJob?.cancel()

        bootstrapJob = viewModelScope.launch {
            if (isManualRetry) {
                streamStates.keys.forEach { key ->
                    streamStates[key] = StreamSyncState.Syncing
                }
                publishSyncStatus()
            } else {
                streamStates[STREAM_PROFILE] = StreamSyncState.Syncing
                streamStates[STREAM_CATEGORIES] = StreamSyncState.Syncing
                streamStates[STREAM_RECENT_EXPENSES] = StreamSyncState.Syncing
                streamStates[STREAM_CURRENT_MONTH] = StreamSyncState.Syncing
                streamStates[STREAM_SHARED_LEDGERS] = StreamSyncState.Syncing
                publishSyncStatus()
            }

            // 1. Wait for Auth + App Check token readiness (force-refresh ID token on manual retry)
            val readiness = repository.checkAuthAndAppCheckReadiness(
                expectedUid = uid,
                forceRefreshToken = isManualRetry
            )
            if (readiness.authState == SyncAuthState.SIGNED_OUT ||
                readiness.authState == SyncAuthState.UID_MISMATCH
            ) {
                profileHydrated = true
                streamStates.clear()
                streamStates[STREAM_PROFILE] = StreamSyncState.Error(
                    kind = SyncFailureKind.PERMANENT_PERMISSION,
                    message = if (readiness.authState == SyncAuthState.UID_MISMATCH) {
                        "Active sign-in account changed. Tap Retry or sign in again to resume sync."
                    } else {
                        "Your sign-in session could not be verified. Tap Retry or sign in again."
                    },
                    failedOperation = "auth/session",
                    diagnosticCode = readiness.authState.name
                )
                publishSyncStatus()
                updateHydrationLoadingFlag()
                return@launch
            }

            // 2. Ensure users/{uid} and default categories exist BEFORE attaching listeners so
            //    first-time sign-ins do not race empty profile emissions.
            if (!userInitializedOnServer) {
                repository.ensureUserInitialized(uid, displayName, email)
                    .onSuccess { initializedProfile ->
                        userInitializedOnServer = true
                        _uiState.update { state ->
                            if (state.profile == null) {
                                recomputeDerived(state.copy(profile = initializedProfile))
                            } else {
                                state
                            }
                        }
                    }
                    .onFailure { err ->
                        // Offline or transient startup error: proceed to attach cached listeners,
                        // and surface an actionable message only if no cached profile exists yet.
                        if (isManualRetry) {
                            _uiState.update {
                                it.copy(errorMessage = err.localizedMessage ?: "Failed to initialize vault.")
                            }
                        }
                    }
                refreshKeyStatus()
            }

            // 3. Attach single-generation resilient Firestore listeners
            attachRealtimeListeners()
        }
    }

    private fun attachRealtimeListeners() {
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            val currentMonthKey = LedgerFormatting.currentMonthKey()

            // Profile stream
            launch {
                repository.observeUserProfileWithSync(uid).collect { event ->
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_PROFILE, StreamSyncState.Syncing)

                        is SyncStreamEvent.Retrying ->
                            updateStreamState(
                                STREAM_PROFILE,
                                StreamSyncState.Retrying(
                                    attempt = event.attempt,
                                    maxAttempts = event.maxAttempts,
                                    nextDelayMs = event.nextDelayMs,
                                    message = event.message
                                )
                            )

                        is SyncStreamEvent.Failed -> {
                            profileHydrated = true
                            updateStreamState(
                                STREAM_PROFILE,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "READ users/{uid}",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )
                            updateHydrationLoadingFlag()
                        }

                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            val profile = snap.data
                            profileHydrated = true
                            updateStreamState(
                                STREAM_PROFILE,
                                StreamSyncState.Synced(
                                    isFromCache = snap.isFromCache,
                                    hasPendingWrites = snap.hasPendingWrites,
                                    syncedAtMs = snap.syncedAtMs
                                )
                            )
                            if (profile != null) {
                                userInitializedOnServer = true
                                if (!initialBiometricChecked) {
                                    initialBiometricChecked = true
                                    if (profile.biometricLockEnabled) {
                                        _uiState.update { it.copy(isAppLockedByBiometric = true) }
                                    }
                                }
                                if (_uiState.value.localBiometricEnabled != profile.biometricLockEnabled) {
                                    prefsStore.setLocalBiometricLock(profile.biometricLockEnabled)
                                }
                            }
                            _uiState.update { state ->
                                recomputeDerived(
                                    state.copy(
                                        profile = profile ?: state.profile,
                                        isLoading = computeIsLoading(state.copy(profile = profile ?: state.profile))
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Categories stream
            launch {
                repository.observeCategoriesWithSync(uid).collect { event ->
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_CATEGORIES, StreamSyncState.Syncing)

                        is SyncStreamEvent.Retrying ->
                            updateStreamState(
                                STREAM_CATEGORIES,
                                StreamSyncState.Retrying(
                                    attempt = event.attempt,
                                    maxAttempts = event.maxAttempts,
                                    nextDelayMs = event.nextDelayMs,
                                    message = event.message
                                )
                            )

                        is SyncStreamEvent.Failed -> {
                            categoriesHydrated = true
                            updateStreamState(
                                STREAM_CATEGORIES,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST users/{uid}/categories",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )
                            updateHydrationLoadingFlag()
                        }

                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            categoriesHydrated = true
                            updateStreamState(
                                STREAM_CATEGORIES,
                                StreamSyncState.Synced(
                                    isFromCache = snap.isFromCache,
                                    hasPendingWrites = snap.hasPendingWrites,
                                    syncedAtMs = snap.syncedAtMs
                                )
                            )
                            _uiState.update { state ->
                                recomputeDerived(
                                    state.copy(
                                        categories = snap.data,
                                        isLoading = computeIsLoading(state)
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Live recent head page of expenses (paginated; never silently truncated at 300)
            launch {
                repository.observeRecentExpensesWithSync(
                    uid = uid,
                    pageSize = VaultSyncDataSource.DEFAULT_EXPENSE_PAGE_SIZE,
                    keyRevision = keyRevisionFlow
                ).collect { event ->
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_RECENT_EXPENSES, StreamSyncState.Syncing)

                        is SyncStreamEvent.Retrying ->
                            updateStreamState(
                                STREAM_RECENT_EXPENSES,
                                StreamSyncState.Retrying(
                                    attempt = event.attempt,
                                    maxAttempts = event.maxAttempts,
                                    nextDelayMs = event.nextDelayMs,
                                    message = event.message
                                )
                            )

                        is SyncStreamEvent.Failed -> {
                            recentExpensesHydrated = true
                            updateStreamState(
                                STREAM_RECENT_EXPENSES,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST users/{uid}/expenses",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )
                            updateHydrationLoadingFlag()
                        }

                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            recentExpensesHydrated = true
                            recentExpenses = snap.data.items
                            recentPageCursor = snap.data.nextCursor
                            recentHasMore = snap.data.hasMore
                            updateStreamState(
                                STREAM_RECENT_EXPENSES,
                                StreamSyncState.Synced(
                                    isFromCache = snap.isFromCache,
                                    hasPendingWrites = snap.hasPendingWrites,
                                    syncedAtMs = snap.syncedAtMs
                                )
                            )
                            publishMergedExpenses()
                        }
                    }
                }
            }

            // Real-time current-month window so budget cap & alerts are always 100% complete
            launch {
                repository.observeMonthExpensesWithSync(
                    uid = uid,
                    monthKey = currentMonthKey,
                    keyRevision = keyRevisionFlow
                ).collect { event ->
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_CURRENT_MONTH, StreamSyncState.Syncing)

                        is SyncStreamEvent.Retrying ->
                            updateStreamState(
                                STREAM_CURRENT_MONTH,
                                StreamSyncState.Retrying(
                                    attempt = event.attempt,
                                    maxAttempts = event.maxAttempts,
                                    nextDelayMs = event.nextDelayMs,
                                    message = event.message
                                )
                            )

                        is SyncStreamEvent.Failed -> {
                            currentMonthHydrated = true
                            updateStreamState(
                                STREAM_CURRENT_MONTH,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST users/{uid}/expenses?monthKey={yyyy-MM}",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )
                            updateHydrationLoadingFlag()
                        }

                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            currentMonthHydrated = true
                            monthWindows[currentMonthKey] = snap.data
                            updateStreamState(
                                STREAM_CURRENT_MONTH,
                                StreamSyncState.Synced(
                                    isFromCache = snap.isFromCache,
                                    hasPendingWrites = snap.hasPendingWrites,
                                    syncedAtMs = snap.syncedAtMs
                                )
                            )
                            publishMergedExpenses()
                        }
                    }
                }
            }

            // Dynamic month-scoped real-time observer for Analytics selectedMonthKey
            launch {
                selectedMonthKeyFlow.flatMapLatest { monthKey ->
                    if (monthKey == currentMonthKey) {
                        streamStates.remove(STREAM_SELECTED_MONTH)
                        publishSyncStatus()
                        _uiState.update { it.copy(isLoadingSelectedMonth = false) }
                        flowOf<SyncStreamEvent<List<ExpenseItem>>>()
                    } else {
                        _uiState.update { it.copy(isLoadingSelectedMonth = !monthWindows.containsKey(monthKey)) }
                        repository.observeMonthExpensesWithSync(uid, monthKey, keyRevisionFlow)
                    }
                }.collect { event ->
                    val activeMonth = selectedMonthKeyFlow.value
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_SELECTED_MONTH, StreamSyncState.Syncing)

                        is SyncStreamEvent.Retrying ->
                            updateStreamState(
                                STREAM_SELECTED_MONTH,
                                StreamSyncState.Retrying(
                                    attempt = event.attempt,
                                    maxAttempts = event.maxAttempts,
                                    nextDelayMs = event.nextDelayMs,
                                    message = event.message
                                )
                            )

                        is SyncStreamEvent.Failed -> {
                            updateStreamState(
                                STREAM_SELECTED_MONTH,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST users/{uid}/expenses?monthKey={yyyy-MM}",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )
                            _uiState.update { it.copy(isLoadingSelectedMonth = false) }
                        }

                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            monthWindows[activeMonth] = snap.data
                            updateStreamState(
                                STREAM_SELECTED_MONTH,
                                StreamSyncState.Synced(
                                    isFromCache = snap.isFromCache,
                                    hasPendingWrites = snap.hasPendingWrites,
                                    syncedAtMs = snap.syncedAtMs
                                )
                            )
                            _uiState.update { it.copy(isLoadingSelectedMonth = false) }
                            publishMergedExpenses()
                        }
                    }
                }
            }

            // Dynamic previous-month observer so MoM delta on Analytics works for any historical month
            launch {
                selectedMonthKeyFlow.flatMapLatest { monthKey ->
                    val prevMonthKey = LedgerFormatting.shiftMonthKey(monthKey, -1)
                    if (prevMonthKey == currentMonthKey) {
                        streamStates.remove(STREAM_PREVIOUS_MONTH)
                        publishSyncStatus()
                        flowOf<SyncStreamEvent<List<ExpenseItem>>>()
                    } else {
                        repository.observeMonthExpensesWithSync(uid, prevMonthKey, keyRevisionFlow)
                    }
                }.collect { event ->
                    val prevMonthKey = LedgerFormatting.shiftMonthKey(selectedMonthKeyFlow.value, -1)
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_PREVIOUS_MONTH, StreamSyncState.Syncing)

                        is SyncStreamEvent.Retrying ->
                            updateStreamState(
                                STREAM_PREVIOUS_MONTH,
                                StreamSyncState.Retrying(
                                    attempt = event.attempt,
                                    maxAttempts = event.maxAttempts,
                                    nextDelayMs = event.nextDelayMs,
                                    message = event.message
                                )
                            )

                        is SyncStreamEvent.Failed ->
                            updateStreamState(
                                STREAM_PREVIOUS_MONTH,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST users/{uid}/expenses?monthKey={yyyy-MM}",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )

                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            monthWindows[prevMonthKey] = snap.data
                            updateStreamState(
                                STREAM_PREVIOUS_MONTH,
                                StreamSyncState.Synced(
                                    isFromCache = snap.isFromCache,
                                    hasPendingWrites = snap.hasPendingWrites,
                                    syncedAtMs = snap.syncedAtMs
                                )
                            )
                            publishMergedExpenses()
                        }
                    }
                }
            }

            // Shared ledgers stream with cache-safe selectedLedgerId preservation
            launch {
                repository.observeSharedLedgersWithSync(uid).collect { event ->
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_SHARED_LEDGERS, StreamSyncState.Syncing)

                        is SyncStreamEvent.Retrying ->
                            updateStreamState(
                                STREAM_SHARED_LEDGERS,
                                StreamSyncState.Retrying(
                                    attempt = event.attempt,
                                    maxAttempts = event.maxAttempts,
                                    nextDelayMs = event.nextDelayMs,
                                    message = event.message
                                )
                            )

                        is SyncStreamEvent.Failed ->
                            updateStreamState(
                                STREAM_SHARED_LEDGERS,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST shared_ledgers",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )

                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            val ledgers = snap.data
                            updateStreamState(
                                STREAM_SHARED_LEDGERS,
                                StreamSyncState.Synced(
                                    isFromCache = snap.isFromCache,
                                    hasPendingWrites = snap.hasPendingWrites,
                                    syncedAtMs = snap.syncedAtMs
                                )
                            )
                            val now = System.currentTimeMillis()
                            val due = ledgers.filter { ledger ->
                                !ledger.isArchived &&
                                    ledger.netBalanceCents != 0L &&
                                    ledger.nextReminderAtMs > 0L &&
                                    ledger.nextReminderAtMs <= now
                            }
                            due.forEach { ledger ->
                                if (postedReminderIds.add("${ledger.id}_${ledger.updatedAtMs}")) {
                                    notifier.postSettlementReminder(
                                        ledgerId = ledger.id,
                                        title = "Settlement Reminder: ${ledger.title}",
                                        message = LendingBalanceEngine.formatSettlementReminderMessage(ledger, uid)
                                    )
                                }
                            }
                            _uiState.update { state ->
                                val (resolvedSelected, resolvedPending) =
                                    ExpenseWindowMerger.resolveSelectedLedgerId(
                                        currentSelectedId = state.selectedLedgerId,
                                        pendingSelectedId = pendingSelectedLedgerId,
                                        ledgers = ledgers,
                                        isFromCache = snap.isFromCache,
                                        hasPendingWrites = snap.hasPendingWrites
                                    )
                                pendingSelectedLedgerId = resolvedPending
                                if (selectedLedgerIdFlow.value != resolvedSelected) {
                                    selectedLedgerIdFlow.value = resolvedSelected
                                }
                                state.copy(
                                    sharedLedgers = ledgers,
                                    selectedLedgerId = resolvedSelected,
                                    dueSettlementReminders = due
                                )
                            }
                        }
                    }
                }
            }

            // Selected ledger entries stream
            launch {
                selectedLedgerIdFlow.flatMapLatest { ledgerId ->
                    if (ledgerId == null) {
                        streamStates.remove(STREAM_LEDGER_ENTRIES)
                        publishSyncStatus()
                        _uiState.update { it.copy(selectedLedgerEntries = emptyList()) }
                        flowOf<SyncStreamEvent<List<LendingEntry>>>()
                    } else {
                        repository.observeLedgerEntriesWithSync(ledgerId, uid)
                    }
                }.collect { event ->
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_LEDGER_ENTRIES, StreamSyncState.Syncing)

                        is SyncStreamEvent.Retrying ->
                            updateStreamState(
                                STREAM_LEDGER_ENTRIES,
                                StreamSyncState.Retrying(
                                    attempt = event.attempt,
                                    maxAttempts = event.maxAttempts,
                                    nextDelayMs = event.nextDelayMs,
                                    message = event.message
                                )
                            )

                        is SyncStreamEvent.Failed ->
                            updateStreamState(
                                STREAM_LEDGER_ENTRIES,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST shared_ledgers/{ledgerId}/entries",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )

                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            updateStreamState(
                                STREAM_LEDGER_ENTRIES,
                                StreamSyncState.Synced(
                                    isFromCache = snap.isFromCache,
                                    hasPendingWrites = snap.hasPendingWrites,
                                    syncedAtMs = snap.syncedAtMs
                                )
                            )
                            _uiState.update { it.copy(selectedLedgerEntries = snap.data) }
                        }
                    }
                }
            }
        }
    }

    private fun updateStreamState(streamKey: String, state: StreamSyncState) {
        streamStates[streamKey] = state
        publishSyncStatus()
    }

    private fun publishSyncStatus() {
        val aggregated = SyncStatusAggregator.aggregate(streamStates, isNetworkOnline)
        _uiState.update { it.copy(syncStatus = aggregated) }
    }

    private fun computeIsLoading(state: VaultUiState): Boolean {
        val hasAnySyncError = streamStates.values.any { it is StreamSyncState.Error }
        if (hasAnySyncError) return false
        val coreHydrated = profileHydrated && categoriesHydrated &&
            (recentExpensesHydrated || currentMonthHydrated)
        return !coreHydrated && state.profile == null
    }

    private fun updateHydrationLoadingFlag() {
        _uiState.update { state ->
            state.copy(isLoading = computeIsLoading(state))
        }
    }

    private fun publishMergedExpenses() {
        val merged = ExpenseWindowMerger.merge(
            recentWindow = recentExpenses,
            monthWindows = monthWindows,
            paginatedPages = paginatedOlderExpenses
        )
        val effectiveHasMore = paginatedHasMore ?: recentHasMore
        val status = cryptoManager.getKeyStatus(uid)
        val keyLocked = status is VaultKeyStatus.KeyLocked
        val keyLockedReason = (status as? VaultKeyStatus.KeyLocked)?.reason

        _uiState.update { state ->
            recomputeDerived(
                state.copy(
                    expenses = merged,
                    hasMoreExpenses = effectiveHasMore,
                    e2eeKeyLocked = keyLocked,
                    e2eeKeyLockedReason = keyLockedReason,
                    isLoading = computeIsLoading(state)
                )
            )
        }
    }

    private fun hasRecoverableSyncIssue(): Boolean {
        if (!userInitializedOnServer) return true
        return streamStates.values.any { state ->
            when (state) {
                is StreamSyncState.Retrying -> true
                is StreamSyncState.Error -> state.kind == SyncFailureKind.TRANSIENT
                else -> false
            }
        }
    }

    private fun recoverIfNeededOnReconnect() {
        if (hasRecoverableSyncIssue()) {
            bootstrap(isManualRetry = false)
        }
    }

    /**
     * Explicit user-triggered retry that cleanly cancels existing listeners and restarts
     * bootstrap + Firestore streams without clearing currently rendered vault data.
     */
    fun retrySync() {
        bootstrap(isManualRetry = true)
    }

    /**
     * Loads the next historical page of personal expenses using cursor pagination so records
     * beyond the live head window remain accessible without truncation.
     */
    fun loadMoreExpenses() {
        val currentState = _uiState.value
        if (currentState.isLoadingMoreExpenses || !currentState.hasMoreExpenses) return
        val cursor = paginatedCursor ?: recentPageCursor ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMoreExpenses = true, errorMessage = null) }
            try {
                repository.loadMoreExpenses(
                    uid = uid,
                    cursor = cursor,
                    pageSize = VaultSyncDataSource.DEFAULT_EXPENSE_PAGE_SIZE
                ).onSuccess { page ->
                    val combinedPages = LinkedHashMap<String, ExpenseItem>()
                    paginatedOlderExpenses.forEach { combinedPages[it.id] = it }
                    page.items.forEach { combinedPages[it.id] = it }
                    paginatedOlderExpenses = combinedPages.values.toList()
                    paginatedCursor = page.nextCursor ?: paginatedCursor
                    paginatedHasMore = page.hasMore
                    publishMergedExpenses()
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to load older transactions.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isLoadingMoreExpenses = false) }
            }
        }
    }

    private fun recomputeDerived(state: VaultUiState): VaultUiState {
        val monthKey = state.selectedMonthKey
        val currency = state.profile?.currencyCode ?: "USD"
        val thresholdPct = state.profile?.budgetAlertThresholdPct ?: 80
        val globalBudgetCents = state.profile?.monthlyBudgetCents ?: 250_000L

        val summary = FinancialAnalyticsEngine.computeMonthlyAnalytics(
            monthKey = monthKey,
            expenses = state.expenses,
            categories = state.categories
        )

        val currentMonthKey = LedgerFormatting.currentMonthKey()
        val alerts = FinancialAnalyticsEngine.computeBudgetAlerts(
            currentMonthKey = currentMonthKey,
            expenses = state.expenses,
            categories = state.categories,
            globalBudgetCents = globalBudgetCents,
            thresholdPct = thresholdPct,
            currencyCode = currency
        )

        alerts.forEach { alert ->
            val dedupeKey = "${alert.categoryId ?: "global"}_${alert.severity}_$currentMonthKey"
            if (postedAlertIds.add(dedupeKey)) {
                notifier.postBudgetAlert(alert)
            }
        }

        return state.copy(
            budgetAlerts = alerts,
            monthlyAnalytics = summary
        )
    }

    fun selectTab(tab: VaultTab) {
        _uiState.update { it.copy(currentTab = tab) }
    }

    fun shiftMonth(delta: Int) {
        val nextMonth = LedgerFormatting.shiftMonthKey(_uiState.value.selectedMonthKey, delta)
        selectedMonthKeyFlow.value = nextMonth
        _uiState.update { state ->
            recomputeDerived(
                state.copy(selectedMonthKey = nextMonth)
            )
        }
    }

    fun selectCategoryFilter(categoryId: String?) {
        _uiState.update { it.copy(selectedCategoryFilterId = categoryId) }
    }

    fun selectLedger(ledgerId: String?) {
        pendingSelectedLedgerId = null
        selectedLedgerIdFlow.value = ledgerId
        _uiState.update { it.copy(selectedLedgerId = ledgerId) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            prefsStore.setThemeMode(mode)
        }
    }

    fun unlockBiometricSession() {
        wasBackgroundedForAutoLock = false
        _uiState.update { it.copy(isAppLockedByBiometric = false) }
    }

    fun lockVaultNow() {
        _uiState.update { it.copy(isAppLockedByBiometric = true) }
    }

    /**
     * Suppresses auto-lock for a single transient system activity launch
     * (e.g., camera receipt capture, photo picker, share sheet, or biometric prompt).
     */
    fun suppressNextAutoLock() {
        suppressAutoLockOnce = true
    }

    fun onAppBackgrounded(isChangingConfigurations: Boolean) {
        if (isChangingConfigurations) return
        if (suppressAutoLockOnce) {
            suppressAutoLockOnce = false
            return
        }
        val state = _uiState.value
        val biometricActive = state.localBiometricEnabled || state.profile?.biometricLockEnabled == true
        if (biometricActive) {
            wasBackgroundedForAutoLock = true
        }
    }

    fun onAppForegrounded() {
        if (wasBackgroundedForAutoLock) {
            wasBackgroundedForAutoLock = false
            val state = _uiState.value
            val biometricActive = state.localBiometricEnabled || state.profile?.biometricLockEnabled == true
            if (biometricActive) {
                _uiState.update { it.copy(isAppLockedByBiometric = true) }
            }
        }
        // Check listener health on foreground resume and recover stalled transient streams.
        val onlineNow = networkMonitor.isCurrentlyOnline()
        if (onlineNow != isNetworkOnline) {
            isNetworkOnline = onlineNow
            publishSyncStatus()
        }
        if (onlineNow && hasRecoverableSyncIssue()) {
            bootstrap(isManualRetry = false)
        }
    }

    fun reportBiometricError(message: String) {
        _uiState.update { it.copy(errorMessage = message) }
    }

    fun clearMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun clearScannedDraft() {
        _uiState.update { it.copy(scannedReceiptDraft = null) }
    }

    fun dismissRecoveryKey() {
        _uiState.update { it.copy(revealedRecoveryKey = null) }
    }

    fun consumeExportReport() {
        _uiState.update { it.copy(exportReportText = null) }
    }

    fun cancelSensitiveAction() {
        _uiState.update { it.copy(pendingSensitiveAction = null) }
    }

    fun scanReceiptImage(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningReceipt = true, errorMessage = null) }
            val catNames = _uiState.value.categories.map { it.name }
            val currency = _uiState.value.profile?.currencyCode ?: "USD"
            receiptScanner.scanReceipt(uri, catNames, currency)
                .onSuccess { scanned ->
                    _uiState.update {
                        it.copy(
                            isScanningReceipt = false,
                            scannedReceiptDraft = scanned,
                            statusMessage = "Receipt scanned: ${scanned.merchant}"
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isScanningReceipt = false,
                            errorMessage = err.localizedMessage
                                ?: "Receipt scan failed. You can still enter details manually."
                        )
                    }
                }
        }
    }

    fun addExpense(
        categoryId: String,
        merchant: String,
        amountCents: Long,
        note: String,
        paymentMethod: String,
        occurredAtMs: Long,
        receiptScanned: Boolean,
        receiptItems: List<String>
    ) {
        if (_uiState.value.isSubmittingExpense) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingExpense = true, errorMessage = null) }
            try {
                repository.addExpense(
                    uid = uid,
                    categoryId = categoryId,
                    merchant = merchant,
                    amountCents = amountCents,
                    note = note,
                    paymentMethod = paymentMethod,
                    occurredAtMs = occurredAtMs,
                    receiptScanned = receiptScanned,
                    receiptItems = receiptItems
                ).onSuccess {
                    _uiState.update {
                        it.copy(
                            scannedReceiptDraft = null,
                            statusMessage = "Expense encrypted & synced to cloud vault"
                        )
                    }
                }.onFailure { err ->
                    refreshKeyStatus()
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to save expense.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isSubmittingExpense = false) }
            }
        }
    }

    fun saveCategory(category: SpendingCategory) {
        viewModelScope.launch {
            repository.saveCategory(uid, category)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Saved category \"${category.name}\"") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage) }
                }
        }
    }

    fun updateBudgetSettings(monthlyBudgetCents: Long, alertThresholdPct: Int, currencyCode: String) {
        val current = _uiState.value.profile ?: return
        viewModelScope.launch {
            val updated = current.copy(
                monthlyBudgetCents = monthlyBudgetCents.coerceAtLeast(0L),
                budgetAlertThresholdPct = alertThresholdPct.coerceIn(50, 100),
                currencyCode = currencyCode
            )
            repository.updateUserProfile(updated)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Budget preferences synced to cloud") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage) }
                }
        }
    }

    fun createSharedLedger(title: String, friendName: String, reminderIntervalDays: Int) {
        val currency = _uiState.value.profile?.currencyCode ?: "USD"
        viewModelScope.launch {
            repository.createSharedLedger(
                ownerUid = uid,
                ownerName = displayName,
                title = title,
                friendName = friendName,
                currencyCode = currency,
                reminderIntervalDays = reminderIntervalDays
            ).onSuccess { ledger ->
                pendingSelectedLedgerId = ledger.id
                selectedLedgerIdFlow.value = ledger.id
                _uiState.update {
                    it.copy(
                        selectedLedgerId = ledger.id,
                        statusMessage = "Created shared dashboard · Invite code ${ledger.inviteCode}"
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.localizedMessage) }
            }
        }
    }

    fun joinSharedLedger(inviteCode: String) {
        viewModelScope.launch {
            repository.joinLedgerByInviteCodeDetailed(uid, displayName, inviteCode)
                .onSuccess { joined ->
                    pendingSelectedLedgerId = joined.ledgerId
                    selectedLedgerIdFlow.value = joined.ledgerId
                    _uiState.update {
                        it.copy(
                            selectedLedgerId = joined.ledgerId,
                            statusMessage = "Joined shared dashboard \"${joined.title}\""
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage) }
                }
        }
    }

    fun recordLendOrBorrow(
        ledger: SharedLendingLedger,
        entryType: String,
        amountCents: Long,
        note: String
    ) {
        if (_uiState.value.isSubmittingLendingEntry) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingLendingEntry = true, errorMessage = null) }
            try {
                val counterparty = LendingBalanceEngine.viewerPerspective(ledger, uid).counterpartyName
                repository.recordLendingActivity(
                    ledger = ledger,
                    actorUid = uid,
                    actorName = displayName,
                    entryType = entryType,
                    amountCents = amountCents,
                    note = note
                ).onSuccess {
                    val verb = if (entryType == "lend") "Lent" else "Borrowed"
                    _uiState.update {
                        it.copy(statusMessage = "$verb recorded & synced with $counterparty")
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to record lending entry.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isSubmittingLendingEntry = false) }
            }
        }
    }

    fun updateReminderCadence(ledger: SharedLendingLedger, days: Int) {
        viewModelScope.launch {
            repository.updateReminderSchedule(ledger, days)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Settlement reminder set to every $days days") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage) }
                }
        }
    }

    fun enableBiometricLock() {
        val current = _uiState.value.profile ?: return
        viewModelScope.launch {
            prefsStore.setLocalBiometricLock(true)
            repository.updateUserProfile(current.copy(biometricLockEnabled = true))
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Biometric vault lock enabled") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage) }
                }
        }
    }

    fun enableTwoFactorWithCode(verificationCode: String): Boolean {
        val current = _uiState.value.profile ?: return false
        if (!totpManager.verifyCode(uid, verificationCode)) {
            _uiState.update {
                it.copy(errorMessage = "Invalid 6-digit verification code. Check your authenticator clock.")
            }
            return false
        }
        viewModelScope.launch {
            repository.updateUserProfile(current.copy(twoFactorEnabled = true))
                .onSuccess {
                    _uiState.update {
                        it.copy(statusMessage = "Two-Factor Verification enabled for sensitive actions")
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage) }
                }
        }
        return true
    }

    fun backupVaultKeyWithPassphrase(passphrase: String) {
        val current = _uiState.value.profile ?: return
        if (passphrase.length < 8) {
            _uiState.update { it.copy(errorMessage = "Passphrase must be at least 8 characters.") }
            return
        }
        viewModelScope.launch {
            val wrapped = cryptoManager.wrapKeyWithPassphrase(uid, passphrase)
            if (wrapped == null) {
                refreshKeyStatus()
                _uiState.update {
                    it.copy(
                        errorMessage = "Local encryption key is locked. Restore your key before creating a new cloud backup."
                    )
                }
                return@launch
            }
            repository.updateUserProfile(
                current.copy(
                    wrappedVaultKey = wrapped.wrappedKeyB64,
                    vaultKeySalt = wrapped.saltB64,
                    e2eeKeyFingerprint = cryptoManager.getKeyFingerprint(uid).ifBlank { current.e2eeKeyFingerprint }
                )
            ).onSuccess {
                _uiState.update { it.copy(statusMessage = "Encrypted vault key backed up to cloud") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.localizedMessage) }
            }
        }
    }

    fun restoreVaultKeyWithPassphrase(passphrase: String) {
        val current = _uiState.value.profile ?: return
        val wrapped = current.wrappedVaultKey
        val salt = current.vaultKeySalt
        if (wrapped.isNullOrBlank() || salt.isNullOrBlank()) {
            _uiState.update {
                it.copy(errorMessage = "No cloud-wrapped key backup found. Use a 64-character hex recovery key instead.")
            }
            return
        }
        val ok = cryptoManager.restoreKeyFromPassphrase(uid, passphrase, wrapped, salt)
        if (ok) {
            keyRevisionFlow.update { it + 1 }
            if (paginatedOlderExpenses.isNotEmpty()) {
                paginatedOlderExpenses = repository.redecryptCachedPaginatedExpenses(uid)
                publishMergedExpenses()
            }
            refreshKeyStatus()
            _uiState.update {
                it.copy(statusMessage = "E2EE key restored! Encrypted expenses refreshed.")
            }
        } else {
            _uiState.update { it.copy(errorMessage = "Incorrect vault passphrase. Decryption failed.") }
        }
    }

    fun importHexRecoveryKey(hexKey: String) {
        val ok = cryptoManager.importRecoveryKeyHex(uid, hexKey)
        if (ok) {
            keyRevisionFlow.update { it + 1 }
            if (paginatedOlderExpenses.isNotEmpty()) {
                paginatedOlderExpenses = repository.redecryptCachedPaginatedExpenses(uid)
                publishMergedExpenses()
            }
            refreshKeyStatus()
            _uiState.update {
                it.copy(statusMessage = "256-bit recovery key imported! Encrypted expenses refreshed.")
            }
        } else {
            _uiState.update {
                it.copy(errorMessage = "Recovery key must be a valid 64-character hexadecimal string.")
            }
        }
    }

    /**
     * Routes all sensitive account actions through Two-Factor Verification when 2FA is active.
     */
    fun requestSensitiveAction(action: SensitiveAction) {
        val twoFaEnabled = _uiState.value.profile?.twoFactorEnabled == true
        if (twoFaEnabled) {
            _uiState.update { it.copy(pendingSensitiveAction = action) }
        } else {
            executeSensitiveAction(action)
        }
    }

    fun verifyAndExecuteSensitiveAction(totpCode: String): Boolean {
        val action = _uiState.value.pendingSensitiveAction ?: return false
        if (!totpManager.verifyCode(uid, totpCode)) {
            _uiState.update { it.copy(errorMessage = "Verification code did not match. Try again.") }
            return false
        }
        _uiState.update { it.copy(pendingSensitiveAction = null) }
        executeSensitiveAction(action)
        return true
    }

    private fun executeSensitiveAction(action: SensitiveAction) {
        when (action) {
            is SensitiveAction.DeleteExpense -> viewModelScope.launch {
                repository.deleteExpense(uid, action.expense.id)
                    .onSuccess {
                        paginatedOlderExpenses = paginatedOlderExpenses.filterNot { it.id == action.expense.id }
                        publishMergedExpenses()
                        _uiState.update { it.copy(statusMessage = "Expense deleted from cloud vault") }
                    }
                    .onFailure { err -> _uiState.update { it.copy(errorMessage = err.localizedMessage) } }
            }

            is SensitiveAction.DeleteCategory -> viewModelScope.launch {
                repository.deleteCategory(uid, action.category.id)
                    .onSuccess {
                        _uiState.update {
                            it.copy(statusMessage = "Category \"${action.category.name}\" deleted")
                        }
                    }
                    .onFailure { err -> _uiState.update { it.copy(errorMessage = err.localizedMessage) } }
            }

            is SensitiveAction.SettleLedger -> {
                if (_uiState.value.isSubmittingLendingEntry) return
                viewModelScope.launch {
                    _uiState.update { it.copy(isSubmittingLendingEntry = true, errorMessage = null) }
                    try {
                        repository.recordLendingActivity(
                            ledger = action.ledger,
                            actorUid = uid,
                            actorName = displayName,
                            entryType = "settlement",
                            amountCents = action.amountCents,
                            note = action.note
                        ).onSuccess {
                            _uiState.update {
                                it.copy(statusMessage = "Debt reconciled on \"${action.ledger.title}\"")
                            }
                        }.onFailure { err ->
                            _uiState.update { it.copy(errorMessage = err.localizedMessage) }
                        }
                    } finally {
                        _uiState.update { it.copy(isSubmittingLendingEntry = false) }
                    }
                }
            }

            is SensitiveAction.ArchiveLedger -> viewModelScope.launch {
                repository.archiveLedger(action.ledger)
                    .onSuccess { _uiState.update { it.copy(statusMessage = "Shared ledger archived") } }
                    .onFailure { err -> _uiState.update { it.copy(errorMessage = err.localizedMessage) } }
            }

            SensitiveAction.ExportMonthlyReport -> {
                _uiState.update { it.copy(exportReportText = buildMonthlyReportText(it)) }
            }

            SensitiveAction.RevealRecoveryKey -> {
                val hex = cryptoManager.exportRecoveryKeyHex(uid)
                if (hex == null) {
                    refreshKeyStatus()
                    _uiState.update {
                        it.copy(
                            errorMessage = "Local encryption key is locked and cannot be exported until restored."
                        )
                    }
                } else {
                    _uiState.update { it.copy(revealedRecoveryKey = hex) }
                }
            }

            is SensitiveAction.DisableTwoFactor -> viewModelScope.launch {
                repository.updateUserProfile(action.currentProfile.copy(twoFactorEnabled = false))
                    .onSuccess { _uiState.update { it.copy(statusMessage = "Two-Factor Verification disabled") } }
                    .onFailure { err -> _uiState.update { it.copy(errorMessage = err.localizedMessage) } }
            }

            is SensitiveAction.DisableBiometricLock -> viewModelScope.launch {
                prefsStore.setLocalBiometricLock(false)
                repository.updateUserProfile(action.currentProfile.copy(biometricLockEnabled = false))
                    .onSuccess { _uiState.update { it.copy(statusMessage = "Biometric vault lock disabled") } }
                    .onFailure { err -> _uiState.update { it.copy(errorMessage = err.localizedMessage) } }
            }

            SensitiveAction.SignOut -> {
                repository.clearCachedPaginatedExpenses(uid)
                _uiState.update { it.copy(pendingSignOutConfirmed = true) }
            }
        }
    }

    override fun onCleared() {
        bootstrapJob?.cancel()
        syncJob?.cancel()
        super.onCleared()
    }

    private fun buildMonthlyReportText(state: VaultUiState): String {
        val summary = state.monthlyAnalytics
        val currency = state.profile?.currencyCode ?: "USD"
        val budget = state.profile?.monthlyBudgetCents ?: 0L
        return buildString {
            appendLine("VaultLedger Monthly Analytics Report")
            appendLine("Period: ${LedgerFormatting.formatMonthLabel(summary.monthKey)}")
            appendLine("Account: ${state.displayName}")
            appendLine("----------------------------------------")
            appendLine("Total Spend: ${LedgerFormatting.formatCents(summary.totalSpentCents, currency)}")
            appendLine("Monthly Budget: ${LedgerFormatting.formatCents(budget, currency)}")
            appendLine("Transactions: ${summary.transactionCount}")
            appendLine("Daily Average: ${LedgerFormatting.formatCents(summary.dailyAverageCents, currency)}")
            appendLine("Projected Month-End: ${LedgerFormatting.formatCents(summary.projectedMonthCents, currency)}")
            summary.momDeltaPct?.let { delta ->
                val sign = if (delta >= 0) "+" else ""
                appendLine("vs Previous Month: $sign${delta.roundToInt()}%")
            }
            appendLine()
            appendLine("Category Breakdown:")
            summary.categoryBreakdown.filter { it.spentCents > 0 }.forEach { cat ->
                val sharePct = (cat.shareFraction * 100f).roundToInt()
                appendLine("- ${cat.category.name}: ${LedgerFormatting.formatCents(cat.spentCents, currency)} ($sharePct%, ${cat.transactionCount} tx)")
            }
            if (state.sharedLedgers.isNotEmpty()) {
                appendLine()
                appendLine("Shared Lending Summary:")
                state.sharedLedgers.forEach { ledger ->
                    val perspective = LendingBalanceEngine.viewerPerspective(ledger, state.uid)
                    appendLine(
                        "- ${ledger.title} (${perspective.counterpartyName}): " +
                            "${perspective.viewerLendCount}x lent, ${perspective.viewerBorrowCount}x borrowed, " +
                            "Net ${LedgerFormatting.formatSignedCents(perspective.viewerNetBalanceCents, ledger.currencyCode)}"
                    )
                }
            }
        }
    }

    class Factory(
        private val context: Context,
        private val uid: String,
        private val displayName: String,
        private val email: String
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val appCtx = context.applicationContext
            val crypto = VaultCryptoManager(appCtx)
            val totp = TotpManager(appCtx)
            val repo = VaultRepository(appCtx, crypto)
            val scanner = ReceiptScannerService(appCtx)
            val notifier = BudgetAlertNotifier(appCtx)
            val prefs = LocalPreferencesStore(appCtx)
            val network = AndroidNetworkSyncMonitor(appCtx)
            return VaultViewModel(
                uid = uid,
                displayName = displayName,
                email = email,
                repository = repo,
                cryptoManager = crypto,
                totpManager = totp,
                receiptScanner = scanner,
                notifier = notifier,
                prefsStore = prefs,
                networkMonitor = network
            ) as T
        }
    }
}
