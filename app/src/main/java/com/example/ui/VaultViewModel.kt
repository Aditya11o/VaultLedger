package com.example.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.ai.AiFinancialCoachReport
import com.example.ai.FinancialCoachSnapshot
import com.example.ai.FirebaseVaultAiService
import com.example.ai.NaturalLanguageEntryDraft
import com.example.ai.ReceiptScannerService
import com.example.ai.VaultAiAdvisor
import com.example.ai.VaultAiFeatureConfig
import com.example.data.BudgetAlert
import com.example.data.BudgetAlertSeverity
import com.example.data.CashflowSummary
import com.example.data.CsvImportPreview
import com.example.data.CsvStatementImporter
import com.example.data.CurrencyConverter
import com.example.data.ExpenseItem
import com.example.data.ExpensePageCursor
import com.example.data.ExpenseWindowMerger
import com.example.data.FinancialAccount
import com.example.data.FinancialAnalyticsEngine
import com.example.data.FirestorePersonalFinanceRepository
import com.example.data.IncomeEntry
import com.example.data.IncomeSource
import com.example.data.LedgerFormatting
import com.example.data.LendingBalanceEngine
import com.example.data.LendingEntry
import com.example.data.MonthlyAnalyticsSummary
import com.example.data.MonthlyTrendPoint
import com.example.data.NoOpPersonalFinanceDataSource
import com.example.data.NoOpRecurringBillsDataSource
import com.example.data.PersonalFinanceDataSource
import com.example.data.PersonalFinanceEngine
import com.example.data.RecurringBill
import com.example.data.RecurringBillsDataSource
import com.example.data.RecurringBillsRepository
import com.example.data.RecurringScheduleMath
import com.example.data.SavingsGoal
import com.example.data.ScannedReceiptResult
import com.example.data.SharedLendingLedger
import com.example.data.SpendingCategory
import com.example.data.StatementExportFormat
import com.example.data.UserProfile
import com.example.data.VaultRepository
import com.example.data.VaultSyncDataSource
import com.example.firebase.AndroidNetworkSyncMonitor
import com.example.firebase.FirestoreProvider
import com.example.firebase.NetworkConnectivityObserver
import com.example.firebase.StreamSyncState
import com.example.firebase.SyncAuthState
import com.example.firebase.SyncFailureKind
import com.example.firebase.SyncStatusAggregator
import com.example.firebase.SyncStreamEvent
import com.example.firebase.VaultSyncStatus
import com.example.firebase.ensureAuthAndAppCheckReady
import com.example.friends.FriendRecord
import com.example.notifications.BackgroundReminderScheduler
import com.example.notifications.BudgetAlertNotifier
import com.example.notifications.NoOpBackgroundReminderScheduler
import com.example.notifications.WorkManagerSplitReminderScheduler
import com.example.security.LocalPreferencesStore
import com.example.security.RestoreKeyResult
import com.example.security.TotpManager
import com.example.security.TotpSecretStatus
import com.example.security.VaultCryptoManager
import com.example.security.VaultKeyStatus
import com.example.splits.FirestoreGroupSpaceRepository
import com.example.splits.FriendNetBalanceAggregator
import com.example.splits.FriendNetBalanceSummary
import com.example.splits.GroupSettlementStatus
import com.example.splits.GroupSpace
import com.example.splits.GroupSpaceDataSource
import com.example.splits.GroupSpaceExpense
import com.example.splits.NoOpGroupSpaceDataSource
import com.example.splits.NoOpSplitExpenseDataSource
import com.example.splits.SharedExpenseSplit
import com.example.splits.SplitExpenseDataSource
import com.example.splits.SplitExpenseRepository
import com.example.splits.SplitType
import com.example.splits.UpiPaymentHelper
import com.example.ui.theme.ThemeMode
import com.example.version.AppConfigDataSource
import com.example.version.AppReleaseConfig
import com.example.version.AppUpdateStatus
import com.example.version.AppVersionEvaluator
import com.example.version.FirestoreAppConfigRepository
import com.example.version.NoOpAppConfigDataSource
import com.example.widget.VaultWidgetSnapshot
import com.example.widget.WidgetSnapshotStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.math.BigDecimal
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

    data class ExportMonthlyReport(
        val format: StatementExportFormat = StatementExportFormat.TEXT
    ) : SensitiveAction {
        override val label: String = "Export monthly ${format.label}"
    }

    data object RevealRecoveryKey : SensitiveAction {
        override val label: String = "Reveal recovery key"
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
    val transactionSearchQuery: String = "",
    val recurringBills: List<RecurringBill> = emptyList(),
    val isMutatingRecurringBill: Boolean = false,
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
    val sixMonthTrends: List<MonthlyTrendPoint> = emptyList(),
    val dueSettlementReminders: List<SharedLendingLedger> = emptyList(),
    val splitExpenses: List<SharedExpenseSplit> = emptyList(),
    val isMutatingSplit: Boolean = false,
    val syncStatus: VaultSyncStatus = VaultSyncStatus(),
    val hasMoreExpenses: Boolean = false,
    val isLoadingMoreExpenses: Boolean = false,
    val isLoadingSelectedMonth: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val localBiometricEnabled: Boolean = false,
    val backgroundRemindersEnabled: Boolean = true,
    val backgroundReminderIntervalHours: Int = LocalPreferencesStore.DEFAULT_REMINDER_INTERVAL_HOURS,
    val defaultUpiId: String = "",
    val isAppLockedByBiometric: Boolean = false,
    val e2eeKeyLocked: Boolean = false,
    val e2eeKeyLockedReason: String? = null,
    val isScanningReceipt: Boolean = false,
    val isSubmittingExpense: Boolean = false,
    val isSubmittingLendingEntry: Boolean = false,
    val isKeyOperationInProgress: Boolean = false,
    val scannedReceiptDraft: ScannedReceiptResult? = null,
    val pendingSensitiveAction: SensitiveAction? = null,
    val pendingSignOutConfirmed: Boolean = false,
    val revealedRecoveryKey: String? = null,
    val exportReportText: String? = null,
    val pendingStatementExportFormat: StatementExportFormat? = null,
    val accounts: List<FinancialAccount> = emptyList(),
    val incomes: List<IncomeEntry> = emptyList(),
    val savingsGoals: List<SavingsGoal> = emptyList(),
    val cashflowSummary: CashflowSummary = CashflowSummary(),
    val groupSpaces: List<GroupSpace> = emptyList(),
    val selectedGroupId: String? = null,
    val selectedGroupExpenses: List<GroupSpaceExpense> = emptyList(),
    val isParsingNlEntry: Boolean = false,
    val nlEntryDraft: NaturalLanguageEntryDraft? = null,
    val nlEntryError: String? = null,
    val isLoadingAiCoach: Boolean = false,
    val aiCoachReport: AiFinancialCoachReport? = null,
    val aiCoachError: String? = null,
    val isCloudAiAvailable: Boolean = VaultAiFeatureConfig.IS_CLOUD_AI_AVAILABLE,
    val csvImportPreview: CsvImportPreview? = null,
    val isImportingCsv: Boolean = false,
    val customFxRates: Map<String, BigDecimal> = emptyMap(),
    val widgetShowAmounts: Boolean = true,
    val backupOnboardingChecked: Boolean = false,
    val hasDismissedBackupOnboarding: Boolean = false,
    val remoteConfigChecked: Boolean = false,
    val appReleaseConfig: AppReleaseConfig? = null,
    val appUpdateStatus: AppUpdateStatus = AppUpdateStatus.UP_TO_DATE,
    val isCheckingForUpdate: Boolean = false,
    val versionPrefsChecked: Boolean = false,
    val lastSeenVersionCode: Int = 0,
    val dismissedUpdateVersionCode: Int = 0,
    val showWhatsNewDialog: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val isLoading: Boolean = true
) {
    val shouldShowBackupOnboarding: Boolean
        get() = backupOnboardingChecked &&
            !isLoading &&
            !hasDismissedBackupOnboarding &&
            !e2eeKeyLocked &&
            profile != null &&
            profile.wrappedVaultKey.isNullOrBlank()

    val isBlockedByRemoteGate: Boolean
        get() = appReleaseConfig != null && appUpdateStatus.blocksBackgroundActivity

    val shouldShowOptionalUpdateDialog: Boolean
        get() = !isLoading &&
            appUpdateStatus == AppUpdateStatus.OPTIONAL_UPDATE &&
            appReleaseConfig != null &&
            dismissedUpdateVersionCode < appReleaseConfig.latestVersionCode

    val activeSplits: List<SharedExpenseSplit>
        get() = splitExpenses.filter { !it.isSettled }

    val settledSplits: List<SharedExpenseSplit>
        get() = splitExpenses.filter { it.isSettled }

    val splitsIOwe: List<SharedExpenseSplit>
        get() = splitExpenses.filter { it.isOwedBy(uid) }

    val splitsOwedToMe: List<SharedExpenseSplit>
        get() = splitExpenses.filter { it.payerUid == uid && it.unpaidFriendShares.isNotEmpty() }

    val friendNetBalances: List<FriendNetBalanceSummary>
        get() = FriendNetBalanceAggregator.aggregate(viewerUid = uid, splits = splitExpenses)

    val dueRecurringBillsCount: Int
        get() = recurringBills.count { RecurringScheduleMath.isDueNow(it) }

    val pendingClaimedConfirmationsCount: Int
        get() = splitsOwedToMe.sumOf { it.claimedFriendShares.size }

    val totalIOweCents: Long
        get() = splitsIOwe.sumOf { it.amountOwedBy(uid) }

    val totalOwedToMeCents: Long
        get() = splitsOwedToMe.sumOf { it.amountOwedTo(uid) }

    val pendingSplitReminderCount: Int
        get() = splitsIOwe.size + splitsOwedToMe.sumOf { it.unpaidFriendShares.size }
}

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
    private val networkMonitor: NetworkConnectivityObserver,
    private val splitExpenseDataSource: SplitExpenseDataSource = NoOpSplitExpenseDataSource,
    private val resumeFirestoreNetwork: () -> Unit = {},
    private val reminderScheduler: BackgroundReminderScheduler = NoOpBackgroundReminderScheduler,
    private val recurringBillsDataSource: RecurringBillsDataSource = NoOpRecurringBillsDataSource,
    private val personalFinanceDataSource: PersonalFinanceDataSource = NoOpPersonalFinanceDataSource,
    private val groupSpaceDataSource: GroupSpaceDataSource = NoOpGroupSpaceDataSource,
    private val aiAdvisor: VaultAiAdvisor = FirebaseVaultAiService(),
    private val appConfigDataSource: AppConfigDataSource = NoOpAppConfigDataSource,
    private val onWidgetSnapshotUpdated: (VaultWidgetSnapshot) -> Unit = {},
    private val cryptoDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val isCloudAiEnabled: Boolean = VaultAiFeatureConfig.IS_CLOUD_AI_AVAILABLE,
    private val remoteConfigPrecheckTimeoutMs: Long = DEFAULT_REMOTE_CONFIG_PRECHECK_TIMEOUT_MS
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        VaultUiState(
            uid = uid,
            displayName = displayName,
            email = email,
            isCloudAiAvailable = isCloudAiEnabled,
            syncStatus = VaultSyncStatus(isNetworkAvailable = networkMonitor.isCurrentlyOnline())
        )
    )
    val uiState: StateFlow<VaultUiState> = _uiState.asStateFlow()

    private val selectedLedgerIdFlow = MutableStateFlow<String?>(null)
    private val selectedGroupIdFlow = MutableStateFlow<String?>(null)
    private val selectedMonthKeyFlow = MutableStateFlow(LedgerFormatting.currentMonthKey())
    private val keyRevisionFlow = MutableStateFlow(0)
    val keyRevisionState: StateFlow<Int> = keyRevisionFlow.asStateFlow()
    private val _remoteGateBlockedState = MutableStateFlow(false)
    val remoteGateBlockedState: StateFlow<Boolean> = _remoteGateBlockedState.asStateFlow()
    private val keyOperationInProgress = AtomicBoolean(false)
    private val postedAlertIds = mutableSetOf<String>()
    private val postedReminderIds = mutableSetOf<String>()
    private val postedSplitReminderKeys = mutableSetOf<String>()
    private val postedRecurringBillKeys = mutableSetOf<String>()
    private val triggeredProactiveAiKeys = mutableSetOf<String>()

    // Single-generation lifecycle jobs to prevent duplicate listeners across retries/reconnects
    private var bootstrapJob: Job? = null
    private var syncJob: Job? = null
    private var hasStartedInitialBootstrap = false
    private var hasReceivedLiveConfig = false
    private var latestReminderPrefs: Pair<Boolean, Int>? = null
    private var lastScheduledReminderPrefs: Pair<Boolean, Int>? = null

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
        private const val STREAM_SPLIT_EXPENSES = "split_expenses"
        private const val STREAM_RECURRING_BILLS = "recurring_bills"
        private const val STREAM_ACCOUNTS = "accounts"
        private const val STREAM_INCOMES = "incomes"
        private const val STREAM_SAVINGS_GOALS = "savings_goals"
        private const val STREAM_GROUP_SPACES = "group_spaces"
        private const val STREAM_GROUP_EXPENSES = "group_expenses"
        private const val DEFAULT_REMOTE_CONFIG_PRECHECK_TIMEOUT_MS = 2_000L
    }

    init {
        refreshKeyStatus()
        startLocalPreferenceObservers()
        startAppVersionObserver()
        startNetworkMonitor()
        runInitialRemoteConfigPrecheck()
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

        // Keep WorkManager periodic split due reminder schedule synced with user preferences.
        viewModelScope.launch {
            combine(
                prefsStore.backgroundRemindersEnabledFlow,
                prefsStore.backgroundReminderIntervalHoursFlow
            ) { enabled, hours -> enabled to hours }
                .distinctUntilChanged()
                .collectLatest { (enabled, hours) ->
                    latestReminderPrefs = enabled to hours
                    _uiState.update {
                        it.copy(
                            backgroundRemindersEnabled = enabled,
                            backgroundReminderIntervalHours = hours
                        )
                    }
                    syncReminderScheduleIfAllowed()
                }
        }

        viewModelScope.launch {
            prefsStore.defaultUpiIdFlow.collectLatest { upi ->
                _uiState.update { it.copy(defaultUpiId = upi) }
            }
        }

        viewModelScope.launch {
            prefsStore.customFxRatesRawFlow.collectLatest { raw ->
                _uiState.update { it.copy(customFxRates = CurrencyConverter.parseCustomRates(raw)) }
            }
        }

        viewModelScope.launch {
            prefsStore.widgetShowAmountsFlow.collectLatest { show ->
                _uiState.update { state ->
                    val next = state.copy(widgetShowAmounts = show)
                    publishWidgetSnapshot(next)
                    next
                }
            }
        }

        viewModelScope.launch {
            prefsStore.keyBackupOnboardingDismissedUidsFlow.collectLatest { dismissedUids ->
                _uiState.update { state ->
                    state.copy(
                        backupOnboardingChecked = true,
                        hasDismissedBackupOnboarding = uid in dismissedUids
                    )
                }
            }
        }

        viewModelScope.launch {
            prefsStore.lastSeenVersionCodeFlow.collectLatest { seenCode ->
                val currentCode = com.example.BuildConfig.VERSION_CODE
                if (seenCode == 0) {
                    // Fresh install: quietly record current version so "What's New" only pops on upgrades.
                    prefsStore.setLastSeenVersionCode(currentCode)
                    _uiState.update {
                        it.copy(
                            versionPrefsChecked = true,
                            lastSeenVersionCode = currentCode
                        )
                    }
                } else {
                    _uiState.update { state ->
                        state.copy(
                            versionPrefsChecked = true,
                            lastSeenVersionCode = seenCode,
                            showWhatsNewDialog = state.showWhatsNewDialog || (seenCode in 1 until currentCode)
                        )
                    }
                }
            }
        }

        viewModelScope.launch {
            prefsStore.dismissedUpdateVersionCodeFlow.collectLatest { dismissedCode ->
                _uiState.update { it.copy(dismissedUpdateVersionCode = dismissedCode) }
            }
        }
    }

    private fun startAppVersionObserver() {
        viewModelScope.launch {
            appConfigDataSource.observeAndroidConfig().collectLatest { config ->
                hasReceivedLiveConfig = true
                applyRemoteConfig(config)
            }
        }
    }

    /**
     * Performs a short, bounded remote-config precheck before starting authenticated vault
     * bootstrap so MAINTENANCE / FORCE_UPDATE states suppress unnecessary startup sync/writes.
     * Fails open to UP_TO_DATE on timeout or error so offline/unreachable config never traps users.
     */
    private fun runInitialRemoteConfigPrecheck() {
        viewModelScope.launch {
            val precheck = withTimeoutOrNull(remoteConfigPrecheckTimeoutMs) {
                appConfigDataSource.fetchAndroidConfigOnce()
            }
            if (!hasReceivedLiveConfig && !_uiState.value.remoteConfigChecked) {
                val resolvedConfig = if (precheck != null && precheck.isSuccess) {
                    precheck.getOrNull()
                } else {
                    null
                }
                applyRemoteConfig(resolvedConfig)
            }
        }
    }

    private fun applyRemoteConfig(config: AppReleaseConfig?) {
        val status = AppVersionEvaluator.evaluate(
            currentVersionCode = com.example.BuildConfig.VERSION_CODE,
            config = config
        )
        val wasBlocked = _remoteGateBlockedState.value
        val nowBlocked = config != null && status.blocksBackgroundActivity
        _remoteGateBlockedState.value = nowBlocked
        _uiState.update {
            it.copy(
                remoteConfigChecked = true,
                appReleaseConfig = config,
                appUpdateStatus = status
            )
        }

        if (nowBlocked) {
            pauseBackgroundActivityForRemoteGate()
        } else if (wasBlocked || !hasStartedInitialBootstrap) {
            hasStartedInitialBootstrap = true
            syncReminderScheduleIfAllowed()
            bootstrap(isManualRetry = false)
        }
    }

    /**
     * Cancels active coroutine-based Firestore listeners and in-flight bootstrap without clearing
     * local cached data, discarding Firestore pending offline writes, or cancelling WorkManager
     * reminder schedules.
     */
    private fun pauseBackgroundActivityForRemoteGate() {
        bootstrapJob?.cancel()
        syncJob?.cancel()
    }

    private fun syncReminderScheduleIfAllowed() {
        if (!_uiState.value.remoteConfigChecked || _remoteGateBlockedState.value) return
        val prefs = latestReminderPrefs ?: return
        if (prefs == lastScheduledReminderPrefs) return
        lastScheduledReminderPrefs = prefs
        if (prefs.first) {
            reminderScheduler.schedulePeriodicReminders(prefs.second)
        } else {
            reminderScheduler.cancelPeriodicReminders()
        }
    }

    fun checkForAppUpdate() {
        if (_uiState.value.isCheckingForUpdate) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingForUpdate = true) }
            val result = appConfigDataSource.fetchAndroidConfigOnce()
            result.onSuccess { config ->
                val status = AppVersionEvaluator.evaluate(
                    currentVersionCode = com.example.BuildConfig.VERSION_CODE,
                    config = config
                )
                val statusMsg = when (status) {
                    AppUpdateStatus.UP_TO_DATE -> "You're on the latest version (v${com.example.BuildConfig.VERSION_NAME})."
                    AppUpdateStatus.OPTIONAL_UPDATE -> "Update v${config?.latestVersionName.orEmpty()} is available."
                    AppUpdateStatus.FORCE_UPDATE -> "A required update (v${config?.latestVersionName.orEmpty()}) is ready."
                    AppUpdateStatus.MAINTENANCE -> "Scheduled maintenance is currently active."
                }
                _uiState.update {
                    it.copy(
                        isCheckingForUpdate = false,
                        dismissedUpdateVersionCode = if (status == AppUpdateStatus.OPTIONAL_UPDATE) 0 else it.dismissedUpdateVersionCode,
                        statusMessage = statusMsg
                    )
                }
                hasReceivedLiveConfig = true
                applyRemoteConfig(config)
            }.onFailure {
                _uiState.update {
                    it.copy(
                        isCheckingForUpdate = false,
                        errorMessage = "Could not check for updates right now. Please try again when online."
                    )
                }
            }
        }
    }

    fun dismissOptionalUpdate() {
        val targetCode = _uiState.value.appReleaseConfig?.latestVersionCode ?: return
        _uiState.update { it.copy(dismissedUpdateVersionCode = targetCode) }
        viewModelScope.launch {
            prefsStore.setDismissedUpdateVersionCode(targetCode)
        }
    }

    fun openWhatsNewDialog() {
        _uiState.update { it.copy(showWhatsNewDialog = true) }
    }

    fun dismissWhatsNewDialog() {
        val currentCode = com.example.BuildConfig.VERSION_CODE
        _uiState.update {
            it.copy(
                showWhatsNewDialog = false,
                lastSeenVersionCode = maxOf(it.lastSeenVersionCode, currentCode)
            )
        }
        viewModelScope.launch {
            prefsStore.setLastSeenVersionCode(currentCode)
        }
    }

    fun dismissBackupOnboarding() {
        _uiState.update { it.copy(hasDismissedBackupOnboarding = true) }
        viewModelScope.launch {
            prefsStore.markKeyBackupOnboardingDismissed(uid)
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
        if (_remoteGateBlockedState.value) return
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

            // Real-time Group Split Expenses & Automatic Due Reminders stream
            launch {
                splitExpenseDataSource.observeSplitExpensesWithSync(uid).collect { event ->
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_SPLIT_EXPENSES, StreamSyncState.Syncing)

                        is SyncStreamEvent.Retrying ->
                            updateStreamState(
                                STREAM_SPLIT_EXPENSES,
                                StreamSyncState.Retrying(
                                    attempt = event.attempt,
                                    maxAttempts = event.maxAttempts,
                                    nextDelayMs = event.nextDelayMs,
                                    message = event.message
                                )
                            )

                        is SyncStreamEvent.Failed ->
                            updateStreamState(
                                STREAM_SPLIT_EXPENSES,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST shared_expenses",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )

                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            val splits = snap.data
                            updateStreamState(
                                STREAM_SPLIT_EXPENSES,
                                StreamSyncState.Synced(
                                    isFromCache = snap.isFromCache,
                                    hasPendingWrites = snap.hasPendingWrites,
                                    syncedAtMs = snap.syncedAtMs
                                )
                            )
                            processSplitReminders(splits)
                            _uiState.update { it.copy(splitExpenses = splits) }
                        }
                    }
                }
            }

            // Encrypted Recurring Bills stream (rent, subscriptions, daily commute)
            launch {
                recurringBillsDataSource.observeRecurringBillsWithSync(uid, keyRevisionFlow).collect { event ->
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_RECURRING_BILLS, StreamSyncState.Syncing)

                        is SyncStreamEvent.Retrying ->
                            updateStreamState(
                                STREAM_RECURRING_BILLS,
                                StreamSyncState.Retrying(
                                    attempt = event.attempt,
                                    maxAttempts = event.maxAttempts,
                                    nextDelayMs = event.nextDelayMs,
                                    message = event.message
                                )
                            )

                        is SyncStreamEvent.Failed ->
                            updateStreamState(
                                STREAM_RECURRING_BILLS,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST users/{uid}/recurring_transactions",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )

                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            updateStreamState(
                                STREAM_RECURRING_BILLS,
                                StreamSyncState.Synced(
                                    isFromCache = snap.isFromCache,
                                    hasPendingWrites = snap.hasPendingWrites,
                                    syncedAtMs = snap.syncedAtMs
                                )
                            )
                            _uiState.update { it.copy(recurringBills = snap.data) }
                            processRecurringBillReminders(snap.data)
                        }
                    }
                }
            }

            // Encrypted Financial Accounts stream
            launch {
                personalFinanceDataSource.observeAccountsWithSync(uid, keyRevisionFlow).collect { event ->
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_ACCOUNTS, StreamSyncState.Syncing)
                        is SyncStreamEvent.Retrying ->
                            updateStreamState(STREAM_ACCOUNTS, StreamSyncState.Retrying(event.attempt, event.maxAttempts, event.nextDelayMs, event.message))
                        is SyncStreamEvent.Failed ->
                            updateStreamState(
                                STREAM_ACCOUNTS,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST users/{uid}/accounts",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )
                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            updateStreamState(STREAM_ACCOUNTS, StreamSyncState.Synced(snap.isFromCache, snap.hasPendingWrites, snap.syncedAtMs))
                            _uiState.update { state -> recomputeDerived(state.copy(accounts = snap.data)) }
                        }
                    }
                }
            }

            // Encrypted Incomes stream
            launch {
                personalFinanceDataSource.observeIncomesWithSync(uid, keyRevisionFlow).collect { event ->
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_INCOMES, StreamSyncState.Syncing)
                        is SyncStreamEvent.Retrying ->
                            updateStreamState(STREAM_INCOMES, StreamSyncState.Retrying(event.attempt, event.maxAttempts, event.nextDelayMs, event.message))
                        is SyncStreamEvent.Failed ->
                            updateStreamState(
                                STREAM_INCOMES,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST users/{uid}/incomes",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )
                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            updateStreamState(STREAM_INCOMES, StreamSyncState.Synced(snap.isFromCache, snap.hasPendingWrites, snap.syncedAtMs))
                            _uiState.update { state -> recomputeDerived(state.copy(incomes = snap.data)) }
                        }
                    }
                }
            }

            // Encrypted Savings Goals stream
            launch {
                personalFinanceDataSource.observeSavingsGoalsWithSync(uid, keyRevisionFlow).collect { event ->
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_SAVINGS_GOALS, StreamSyncState.Syncing)
                        is SyncStreamEvent.Retrying ->
                            updateStreamState(STREAM_SAVINGS_GOALS, StreamSyncState.Retrying(event.attempt, event.maxAttempts, event.nextDelayMs, event.message))
                        is SyncStreamEvent.Failed ->
                            updateStreamState(
                                STREAM_SAVINGS_GOALS,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST users/{uid}/savings_goals",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )
                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            updateStreamState(STREAM_SAVINGS_GOALS, StreamSyncState.Synced(snap.isFromCache, snap.hasPendingWrites, snap.syncedAtMs))
                            _uiState.update { state -> recomputeDerived(state.copy(savingsGoals = snap.data)) }
                        }
                    }
                }
            }

            // Shared Group Spaces stream
            launch {
                groupSpaceDataSource.observeGroupSpacesWithSync(uid).collect { event ->
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_GROUP_SPACES, StreamSyncState.Syncing)
                        is SyncStreamEvent.Retrying ->
                            updateStreamState(STREAM_GROUP_SPACES, StreamSyncState.Retrying(event.attempt, event.maxAttempts, event.nextDelayMs, event.message))
                        is SyncStreamEvent.Failed ->
                            updateStreamState(
                                STREAM_GROUP_SPACES,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST group_spaces",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )
                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            val groups = snap.data
                            updateStreamState(STREAM_GROUP_SPACES, StreamSyncState.Synced(snap.isFromCache, snap.hasPendingWrites, snap.syncedAtMs))
                            _uiState.update { state ->
                                val nextSelected = state.selectedGroupId?.takeIf { sel -> groups.any { it.id == sel } }
                                    ?: groups.firstOrNull()?.id
                                if (selectedGroupIdFlow.value != nextSelected) {
                                    selectedGroupIdFlow.value = nextSelected
                                }
                                state.copy(groupSpaces = groups, selectedGroupId = nextSelected)
                            }
                        }
                    }
                }
            }

            // Selected Group Space shared expense timeline stream
            launch {
                selectedGroupIdFlow.flatMapLatest { groupId ->
                    if (groupId == null) {
                        streamStates.remove(STREAM_GROUP_EXPENSES)
                        publishSyncStatus()
                        _uiState.update { it.copy(selectedGroupExpenses = emptyList()) }
                        flowOf<SyncStreamEvent<List<GroupSpaceExpense>>>()
                    } else {
                        groupSpaceDataSource.observeGroupExpensesWithSync(groupId, uid)
                    }
                }.collect { event ->
                    when (event) {
                        SyncStreamEvent.Connecting ->
                            updateStreamState(STREAM_GROUP_EXPENSES, StreamSyncState.Syncing)
                        is SyncStreamEvent.Retrying ->
                            updateStreamState(STREAM_GROUP_EXPENSES, StreamSyncState.Retrying(event.attempt, event.maxAttempts, event.nextDelayMs, event.message))
                        is SyncStreamEvent.Failed ->
                            updateStreamState(
                                STREAM_GROUP_EXPENSES,
                                StreamSyncState.Error(
                                    kind = event.kind,
                                    message = event.message,
                                    failedOperation = event.failedOperation ?: "LIST group_spaces/{id}/expenses",
                                    diagnosticCode = event.diagnosticCode
                                )
                            )
                        is SyncStreamEvent.Data -> {
                            val snap = event.snapshot
                            updateStreamState(STREAM_GROUP_EXPENSES, StreamSyncState.Synced(snap.isFromCache, snap.hasPendingWrites, snap.syncedAtMs))
                            _uiState.update { it.copy(selectedGroupExpenses = snap.data) }
                        }
                    }
                }
            }
        }
    }

    private fun processSplitReminders(splits: List<SharedExpenseSplit>) {
        splits.forEach { split ->
            if (split.payerUid == uid) {
                // Payer receives live confirmation nudges whenever a friend taps "I've Paid"
                split.nonPayerShares.forEach { share ->
                    val claimNotifId = com.example.notifications.SplitReminderEvaluator
                        .claimNotificationKey(split.id, share.uid)
                    if (share.isClaimedPaid) {
                        val claimKey = "${claimNotifId}_${share.claimedPaidAtMs}"
                        if (postedSplitReminderKeys.add(claimKey)) {
                            notifier.postSplitDueReminder(
                                splitId = claimNotifId,
                                title = "Confirm Payment: ${split.title}",
                                message = split.formatPayerConfirmationMessage(share.uid)
                            )
                        }
                    } else {
                        notifier.cancelSplitDueReminder(claimNotifId)
                    }
                }
                return@forEach
            }
            val myShare = split.shareFor(uid) ?: return@forEach
            if (myShare.isPaid || myShare.isClaimedPaid) {
                // Dismiss active debtor reminder once confirmed Paid or while awaiting confirmation
                notifier.cancelSplitDueReminder(split.id)
            } else {
                val reminderKey = "${split.id}_${myShare.lastRemindedAtMs}_${myShare.status.wireValue}"
                if (postedSplitReminderKeys.add(reminderKey)) {
                    notifier.postSplitDueReminder(
                        splitId = split.id,
                        title = "Payment Reminder: ${split.title}",
                        message = split.formatDebtorReminderMessage(uid)
                    )
                }
            }
        }
    }

    private fun processRecurringBillReminders(bills: List<RecurringBill>) {
        val currency = _uiState.value.profile?.currencyCode ?: "USD"
        bills.forEach { bill ->
            if (bill.decryptionError || !bill.active) {
                notifier.cancelRecurringBillDueReminder(bill.id)
                return@forEach
            }
            if (RecurringScheduleMath.isDueNow(bill)) {
                val key = "${bill.id}_${bill.nextDueAtMs}"
                if (postedRecurringBillKeys.add(key)) {
                    val amountLabel = LedgerFormatting.formatCents(bill.amountCents, currency)
                    notifier.postRecurringBillDueReminder(
                        billId = bill.id,
                        title = "Bill Due: ${bill.title}",
                        message = "$amountLabel (${bill.cadence.label}) is ready to confirm and log."
                    )
                }
            } else {
                notifier.cancelRecurringBillDueReminder(bill.id)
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
        if (syncJob?.isActive != true && bootstrapJob?.isActive != true) return true
        return streamStates.values.any { state ->
            when (state) {
                is StreamSyncState.Retrying -> true
                is StreamSyncState.Error -> state.kind == SyncFailureKind.TRANSIENT
                else -> false
            }
        }
    }

    private fun recoverIfNeededOnReconnect() {
        if (!_uiState.value.remoteConfigChecked || _remoteGateBlockedState.value) return
        resumeFirestoreNetwork()
        if (hasRecoverableSyncIssue()) {
            bootstrap(isManualRetry = false)
        }
    }

    /**
     * Explicit user-triggered retry that cleanly cancels existing listeners and restarts
     * bootstrap + Firestore streams without clearing currently rendered vault data.
     */
    fun retrySync() {
        if (_remoteGateBlockedState.value) return
        resumeFirestoreNetwork()
        bootstrap(isManualRetry = true)
    }

    /**
     * Force-refreshes both the Firebase Auth ID token and App Check attestation token
     * before restarting Firestore listeners — targeted recovery for "Sync Paused" /
     * PERMISSION_DENIED / UNAUTHENTICATED states.
     */
    fun refreshSessionAndRetrySync() {
        if (_remoteGateBlockedState.value) return
        viewModelScope.launch {
            _uiState.update { it.copy(statusMessage = "Refreshing sign-in session...", errorMessage = null) }
            val readiness = ensureAuthAndAppCheckReady(
                expectedUid = uid,
                forceRefreshIdToken = true,
                forceRefreshAppCheck = true
            )
            when {
                readiness.authState == SyncAuthState.SIGNED_OUT || readiness.authState == SyncAuthState.UID_MISMATCH -> {
                    _uiState.update {
                        it.copy(
                            statusMessage = null,
                            errorMessage = "Your sign-in session needs attention. Please sign out and sign in again."
                        )
                    }
                }
                !readiness.appCheckAvailable -> {
                    resumeFirestoreNetwork()
                    bootstrap(isManualRetry = true)
                    _uiState.update {
                        it.copy(
                            statusMessage = null,
                            errorMessage = "App verification is still unavailable (${readiness.appCheckFailureReason ?: "check network"}). Retrying sync anyway."
                        )
                    }
                }
                else -> {
                    resumeFirestoreNetwork()
                    bootstrap(isManualRetry = true)
                    _uiState.update {
                        it.copy(statusMessage = "Session refreshed — reconnecting sync.")
                    }
                }
            }
        }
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

        val cashflow = PersonalFinanceEngine.computeCashflowSummary(
            monthKey = currentMonthKey,
            accounts = state.accounts,
            incomes = state.incomes,
            expenses = state.expenses,
            goals = state.savingsGoals
        )

        val sixMonthTrends = FinancialAnalyticsEngine.computeSixMonthTrends(
            endMonthKey = monthKey,
            expenses = state.expenses,
            incomes = state.incomes,
            monthCount = 6
        )

        val nextState = state.copy(
            budgetAlerts = alerts,
            monthlyAnalytics = summary,
            sixMonthTrends = sixMonthTrends,
            cashflowSummary = cashflow
        )
        publishWidgetSnapshot(nextState)
        maybeTriggerProactiveAiCheck(currentMonthKey, alerts, nextState)
        return nextState
    }

    private fun maybeTriggerProactiveAiCheck(
        currentMonthKey: String,
        alerts: List<BudgetAlert>,
        state: VaultUiState
    ) {
        if (!isCloudAiEnabled) return
        if (alerts.isEmpty() || state.isLoadingAiCoach || !isNetworkOnline) return
        if (state.expenses.none { it.monthKey == currentMonthKey && !it.decryptionError }) return
        val hasExceeded = alerts.any { it.severity == BudgetAlertSeverity.EXCEEDED }
        val severityBucket = if (hasExceeded) "EXCEEDED" else "WARNING"
        val triggerKey = "${currentMonthKey}_$severityBucket"
        if (!triggeredProactiveAiKeys.add(triggerKey)) return
        analyzeFinancesWithAi(isAutomatic = true)
    }

    private fun publishWidgetSnapshot(state: VaultUiState) {
        val currency = state.profile?.currencyCode ?: "USD"
        val budget = state.profile?.monthlyBudgetCents ?: 250_000L
        val snapshot = WidgetSnapshotStore.computeSnapshot(
            expenses = state.expenses,
            monthlyBudgetCents = budget,
            currencyCode = currency,
            showAmounts = state.widgetShowAmounts
        )
        onWidgetSnapshotUpdated(snapshot)
    }

    fun selectTab(tab: VaultTab) {
        _uiState.update { it.copy(currentTab = tab) }
        val onlineNow = networkMonitor.isCurrentlyOnline()
        if (onlineNow && _uiState.value.remoteConfigChecked && !_remoteGateBlockedState.value && hasRecoverableSyncIssue()) {
            resumeFirestoreNetwork()
            bootstrap(isManualRetry = false)
        }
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

    fun setTransactionSearchQuery(query: String) {
        _uiState.update { it.copy(transactionSearchQuery = query) }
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

    fun setBackgroundRemindersEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsStore.setBackgroundRemindersEnabled(enabled)
            val hours = _uiState.value.backgroundReminderIntervalHours
            latestReminderPrefs = enabled to hours
            if (_remoteGateBlockedState.value || !_uiState.value.remoteConfigChecked) {
                return@launch
            }
            lastScheduledReminderPrefs = enabled to hours
            if (enabled) {
                reminderScheduler.schedulePeriodicReminders(hours)
                _uiState.update {
                    it.copy(statusMessage = "Background payment reminders enabled (every ${hours}h)")
                }
            } else {
                reminderScheduler.cancelPeriodicReminders()
                _uiState.update {
                    it.copy(statusMessage = "Background payment reminders paused")
                }
            }
        }
    }

    fun setBackgroundReminderIntervalHours(hours: Int) {
        val safeHours = LocalPreferencesStore.normalizeReminderIntervalHours(hours)
        viewModelScope.launch {
            prefsStore.setBackgroundReminderIntervalHours(safeHours)
            val enabled = _uiState.value.backgroundRemindersEnabled
            latestReminderPrefs = enabled to safeHours
            if (_remoteGateBlockedState.value || !_uiState.value.remoteConfigChecked) {
                return@launch
            }
            if (enabled) {
                lastScheduledReminderPrefs = enabled to safeHours
                reminderScheduler.schedulePeriodicReminders(safeHours)
            }
            _uiState.update {
                it.copy(statusMessage = "Background reminders will check every ${safeHours} hours")
            }
        }
    }

    fun checkDueRemindersNow() {
        if (_remoteGateBlockedState.value || !_uiState.value.remoteConfigChecked) return
        reminderScheduler.triggerImmediateCheck()
        _uiState.update {
            it.copy(statusMessage = "Checking unpaid split reminders in background...")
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
        // Check listener health on foreground resume and keep live Firestore gRPC stream awake.
        val onlineNow = networkMonitor.isCurrentlyOnline()
        if (onlineNow != isNetworkOnline) {
            isNetworkOnline = onlineNow
            publishSyncStatus()
        }
        if (onlineNow && _uiState.value.remoteConfigChecked && !_remoteGateBlockedState.value) {
            resumeFirestoreNetwork()
            if (hasRecoverableSyncIssue()) {
                bootstrap(isManualRetry = false)
            }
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
        _uiState.update { it.copy(exportReportText = null, pendingStatementExportFormat = null) }
    }

    fun cancelSensitiveAction() {
        _uiState.update { it.copy(pendingSensitiveAction = null) }
    }

    fun scanReceiptImage(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanningReceipt = true, errorMessage = null) }
            val catNames = _uiState.value.categories.map { it.name }
            val currency = _uiState.value.profile?.currencyCode ?: "USD"
            receiptScanner.scanReceipt(uid, uri, catNames, currency)
                .onSuccess { scanned ->
                    _uiState.update {
                        it.copy(
                            isScanningReceipt = false,
                            scannedReceiptDraft = scanned,
                            statusMessage = if (scanned.warnings.isEmpty()) {
                                "Receipt extracted on-device. Please review & confirm before saving."
                            } else {
                                "Receipt extracted with items to verify. Please review before saving."
                            }
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isScanningReceipt = false,
                            errorMessage = err.localizedMessage
                                ?: "On-device receipt scan failed. You can still enter details manually."
                        )
                    }
                }
        }
    }

    fun cleanupTempReceiptUri(uri: Uri?) {
        receiptScanner.cleanupTempCaptureUri(uri)
    }

    fun reportCameraPermissionDenied() {
        _uiState.update {
            it.copy(
                errorMessage = "Camera permission denied. You can pick a receipt from Photos or enter the expense manually."
            )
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
        receiptItems: List<String>,
        splitWithFriends: List<FriendRecord> = emptyList(),
        splitType: SplitType = SplitType.EQUAL,
        payerShareCents: Long? = null,
        customFriendSharesCents: Map<String, Long> = emptyMap(),
        payerUpiId: String = ""
    ) {
        if (_uiState.value.isSubmittingExpense) return
        val currency = _uiState.value.profile?.currencyCode ?: "USD"
        val validSplitFriends = splitWithFriends
            .filter { it.isRegistered && !it.linkedUid.isNullOrBlank() && it.linkedUid != uid }
            .distinctBy { it.linkedUid }
        val normalizedUpi = UpiPaymentHelper.normalizeUpiId(payerUpiId)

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
                    if (validSplitFriends.isNotEmpty()) {
                        if (UpiPaymentHelper.isValidUpiId(normalizedUpi)) {
                            prefsStore.setDefaultUpiId(normalizedUpi)
                        }
                        val splitResult = splitExpenseDataSource.createSplitExpense(
                            payerUid = uid,
                            payerName = displayName,
                            title = merchant,
                            note = note,
                            categoryId = categoryId,
                            currencyCode = currency,
                            totalAmountCents = amountCents,
                            selectedFriends = validSplitFriends,
                            splitType = splitType,
                            payerShareCents = payerShareCents,
                            customFriendSharesCents = customFriendSharesCents,
                            payerUpiId = normalizedUpi
                        )
                        splitResult.fold(
                            onSuccess = { createdSplit ->
                                val splitSummary = if (createdSplit.splitType == SplitType.CUSTOM) {
                                    "custom amounts"
                                } else {
                                    val perFriend = createdSplit.unpaidFriendShares.firstOrNull()?.shareCents ?: 0L
                                    "${LedgerFormatting.formatCents(perFriend, currency)} each"
                                }
                                _uiState.update {
                                    it.copy(
                                        scannedReceiptDraft = null,
                                        statusMessage = "Expense saved & split ($splitSummary) · Live reminders sent to ${validSplitFriends.size} friend${if (validSplitFriends.size > 1) "s" else ""}"
                                    )
                                }
                            },
                            onFailure = { splitErr ->
                                _uiState.update {
                                    it.copy(
                                        scannedReceiptDraft = null,
                                        errorMessage = "Expense saved, but split reminder failed: ${splitErr.localizedMessage ?: "Please try again."}"
                                    )
                                }
                            }
                        )
                    } else {
                        _uiState.update {
                            it.copy(
                                scannedReceiptDraft = null,
                                statusMessage = "Expense saved"
                            )
                        }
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

    fun updateExpense(
        existing: ExpenseItem,
        categoryId: String,
        merchant: String,
        amountCents: Long,
        note: String,
        paymentMethod: String,
        occurredAtMs: Long
    ) {
        if (_uiState.value.isSubmittingExpense) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingExpense = true, errorMessage = null) }
            try {
                repository.updateExpense(
                    uid = uid,
                    existing = existing,
                    categoryId = categoryId,
                    merchant = merchant,
                    amountCents = amountCents,
                    note = note,
                    paymentMethod = paymentMethod,
                    occurredAtMs = occurredAtMs
                ).onSuccess {
                    if (paginatedOlderExpenses.any { it.id == existing.id }) {
                        paginatedOlderExpenses = repository.redecryptCachedPaginatedExpenses(uid)
                        publishMergedExpenses()
                    }
                    _uiState.update {
                        it.copy(statusMessage = "Expense updated")
                    }
                }.onFailure { err ->
                    refreshKeyStatus()
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to update expense.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isSubmittingExpense = false) }
            }
        }
    }

    fun saveRecurringBill(bill: RecurringBill) {
        if (_uiState.value.isMutatingRecurringBill) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingRecurringBill = true, errorMessage = null) }
            try {
                recurringBillsDataSource.saveRecurringBill(uid, bill)
                    .onSuccess { saved ->
                        _uiState.update {
                            it.copy(statusMessage = "Recurring bill \"${saved.title}\" saved")
                        }
                    }
                    .onFailure { err ->
                        refreshKeyStatus()
                        _uiState.update {
                            it.copy(errorMessage = err.localizedMessage ?: "Unable to save recurring bill.")
                        }
                    }
            } finally {
                _uiState.update { it.copy(isMutatingRecurringBill = false) }
            }
        }
    }

    fun toggleRecurringBillActive(bill: RecurringBill, active: Boolean) {
        if (_uiState.value.isMutatingRecurringBill) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingRecurringBill = true, errorMessage = null) }
            try {
                recurringBillsDataSource.toggleRecurringBillActive(uid, bill, active)
                    .onSuccess {
                        val verb = if (active) "resumed" else "paused"
                        _uiState.update {
                            it.copy(statusMessage = "Recurring bill \"${bill.title}\" $verb")
                        }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(errorMessage = err.localizedMessage ?: "Unable to update recurring bill.")
                        }
                    }
            } finally {
                _uiState.update { it.copy(isMutatingRecurringBill = false) }
            }
        }
    }

    fun deleteRecurringBill(bill: RecurringBill) {
        if (_uiState.value.isMutatingRecurringBill) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingRecurringBill = true, errorMessage = null) }
            try {
                recurringBillsDataSource.deleteRecurringBill(uid, bill.id)
                    .onSuccess {
                        _uiState.update {
                            it.copy(statusMessage = "Deleted recurring bill \"${bill.title}\"")
                        }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(errorMessage = err.localizedMessage ?: "Unable to delete recurring bill.")
                        }
                    }
            } finally {
                _uiState.update { it.copy(isMutatingRecurringBill = false) }
            }
        }
    }

    fun logRecurringBillNow(bill: RecurringBill) {
        if (_uiState.value.isMutatingRecurringBill || _uiState.value.isSubmittingExpense) return
        if (bill.decryptionError) {
            _uiState.update {
                it.copy(errorMessage = "Restore your security key before logging this recurring bill.")
            }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingRecurringBill = true, errorMessage = null) }
            try {
                val now = System.currentTimeMillis()
                val notePrefix = "Recurring (${bill.cadence.label})"
                val fullNote = if (bill.note.isBlank()) notePrefix else "$notePrefix · ${bill.note}"
                repository.addExpense(
                    uid = uid,
                    categoryId = bill.categoryId,
                    merchant = bill.title,
                    amountCents = bill.amountCents,
                    note = fullNote,
                    paymentMethod = bill.paymentMethod,
                    occurredAtMs = now,
                    receiptScanned = false,
                    receiptItems = emptyList()
                ).onSuccess {
                    val nextDue = RecurringScheduleMath.advanceNextDue(
                        currentDueMs = bill.nextDueAtMs,
                        cadence = bill.cadence,
                        nowMs = now
                    )
                    recurringBillsDataSource.advanceRecurringBillNextDue(uid, bill, nextDue)
                    notifier.cancelRecurringBillDueReminder(bill.id)
                    _uiState.update {
                        it.copy(
                            statusMessage = "Logged \"${bill.title}\" · Next due ${LedgerFormatting.formatShortDate(nextDue)}"
                        )
                    }
                }.onFailure { err ->
                    refreshKeyStatus()
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to log recurring bill.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isMutatingRecurringBill = false) }
            }
        }
    }

    fun settleAllSplitsForFriend(summary: FriendNetBalanceSummary) {
        if (_uiState.value.isMutatingSplit) return
        if (summary.settleableByMeSplitIds.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingSplit = true, errorMessage = null) }
            try {
                splitExpenseDataSource.settleAllForFriend(
                    splitIds = summary.settleableByMeSplitIds,
                    targetUid = summary.friendUid,
                    actorUid = uid
                ).onSuccess { settledCount ->
                    summary.settleableByMeSplitIds.forEach { splitId ->
                        val claimNotifId = com.example.notifications.SplitReminderEvaluator
                            .claimNotificationKey(splitId, summary.friendUid)
                        notifier.cancelSplitDueReminder(claimNotifId)
                    }
                    _uiState.update {
                        it.copy(
                            statusMessage = "Settled $settledCount bill${if (settledCount == 1) "" else "s"} with ${summary.friendName}!"
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to settle all bills for ${summary.friendName}.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isMutatingSplit = false) }
            }
        }
    }

    fun claimAllSplitsPaidForFriend(summary: FriendNetBalanceSummary, claimNote: String = "") {
        if (_uiState.value.isMutatingSplit) return
        if (summary.claimableByMeSplitIds.isEmpty()) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingSplit = true, errorMessage = null) }
            try {
                splitExpenseDataSource.claimAllPaidForPayer(
                    splitIds = summary.claimableByMeSplitIds,
                    actorUid = uid,
                    claimNote = claimNote
                ).onSuccess { claimedCount ->
                    summary.claimableByMeSplitIds.forEach { splitId ->
                        notifier.cancelSplitDueReminder(splitId)
                    }
                    _uiState.update {
                        it.copy(
                            statusMessage = "Sent payment confirmation nudge to ${summary.friendName} across $claimedCount bill${if (claimedCount == 1) "" else "s"}."
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to mark bills as paid.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isMutatingSplit = false) }
            }
        }
    }

    fun markSplitParticipantPaid(splitId: String, targetUid: String) {
        if (_uiState.value.isMutatingSplit) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingSplit = true, errorMessage = null) }
            try {
                splitExpenseDataSource.markParticipantPaid(
                    splitId = splitId,
                    targetUid = targetUid,
                    actorUid = uid
                ).onSuccess { updated ->
                    val friendName = updated.shares[targetUid]?.displayName ?: "Friend"
                    val msg = if (updated.isSettled) {
                        "$friendName confirmed Paid · Split \"${updated.title}\" is fully settled!"
                    } else {
                        "$friendName confirmed Paid · Reminders stopped for $friendName."
                    }
                    _uiState.update { it.copy(statusMessage = msg) }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to update payment status.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isMutatingSplit = false) }
            }
        }
    }

    fun claimSplitPaid(splitId: String, claimNote: String = "") {
        if (_uiState.value.isMutatingSplit) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingSplit = true, errorMessage = null) }
            try {
                splitExpenseDataSource.claimParticipantPaid(
                    splitId = splitId,
                    actorUid = uid,
                    claimNote = claimNote
                ).onSuccess { updated ->
                    notifier.cancelSplitDueReminder(splitId)
                    _uiState.update {
                        it.copy(
                            statusMessage = "Confirmation nudge sent to ${updated.payerName}. Reminders paused while awaiting confirmation."
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to mark payment as sent.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isMutatingSplit = false) }
            }
        }
    }

    fun declineSplitPaymentClaim(splitId: String, targetUid: String) {
        if (_uiState.value.isMutatingSplit) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingSplit = true, errorMessage = null) }
            try {
                splitExpenseDataSource.declinePaymentClaim(
                    splitId = splitId,
                    targetUid = targetUid,
                    actorUid = uid
                ).onSuccess { updated ->
                    val friendName = updated.shares[targetUid]?.displayName ?: "Friend"
                    _uiState.update {
                        it.copy(
                            statusMessage = "Marked as not received for $friendName. Reminders resumed."
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to update payment claim.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isMutatingSplit = false) }
            }
        }
    }

    fun remindSplitParticipant(splitId: String, targetUid: String) {
        if (_uiState.value.isMutatingSplit) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutatingSplit = true, errorMessage = null) }
            try {
                splitExpenseDataSource.sendReminderPing(
                    splitId = splitId,
                    targetUid = targetUid,
                    actorUid = uid
                ).onSuccess { updated ->
                    val friendName = updated.shares[targetUid]?.displayName ?: "Friend"
                    _uiState.update {
                        it.copy(statusMessage = "Live reminder ping sent to $friendName.")
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to send reminder.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isMutatingSplit = false) }
            }
        }
    }

    fun saveDefaultUpiId(rawUpiId: String) {
        val clean = UpiPaymentHelper.normalizeUpiId(rawUpiId)
        if (clean.isNotEmpty() && !UpiPaymentHelper.isValidUpiId(clean)) {
            _uiState.update {
                it.copy(errorMessage = "Enter a valid UPI ID (e.g. name@okicici) or leave empty to clear.")
            }
            return
        }
        viewModelScope.launch {
            prefsStore.setDefaultUpiId(clean)
            _uiState.update {
                it.copy(
                    statusMessage = if (clean.isEmpty()) {
                        "Default UPI ID cleared."
                    } else {
                        "Default UPI ID saved ($clean) for future splits."
                    }
                )
            }
        }
    }

    fun reportSplitPaymentFeedback(message: String, isError: Boolean = false) {
        _uiState.update {
            if (isError) it.copy(errorMessage = message) else it.copy(statusMessage = message)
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

    fun reverseLendingEntry(
        ledger: SharedLendingLedger,
        originalEntryId: String,
        note: String = ""
    ) {
        if (_uiState.value.isSubmittingLendingEntry) return
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingLendingEntry = true, errorMessage = null) }
            try {
                repository.reverseLendingEntry(
                    ledger = ledger,
                    originalEntryId = originalEntryId,
                    actorUid = uid,
                    actorName = displayName,
                    note = note
                ).onSuccess {
                    _uiState.update {
                        it.copy(statusMessage = "Entry reversed & balance reconciled")
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to reverse lending entry.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isSubmittingLendingEntry = false) }
            }
        }
    }

    fun removeMemberFromLedger(
        ledgerId: String,
        targetUid: String,
        rotateInvite: Boolean = true
    ) {
        viewModelScope.launch {
            repository.removeMemberFromLedger(ledgerId, targetUid, rotateInvite)
                .onSuccess { newCode ->
                    val suffix = if (newCode != null) " New invite code: $newCode" else " Previous invite code revoked."
                    _uiState.update { it.copy(statusMessage = "Member removed.$suffix") }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to remove member.")
                    }
                }
        }
    }

    fun rotateLedgerInvite(ledgerId: String) {
        viewModelScope.launch {
            repository.rotateLedgerInvite(ledgerId)
                .onSuccess { newCode ->
                    _uiState.update { it.copy(statusMessage = "Invite code rotated to $newCode") }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to rotate invite code.")
                    }
                }
        }
    }

    fun leaveSharedLedger(ledgerId: String) {
        viewModelScope.launch {
            repository.leaveSharedLedger(ledgerId, uid)
                .onSuccess {
                    if (_uiState.value.selectedLedgerId == ledgerId) {
                        selectLedger(null)
                    }
                    _uiState.update { it.copy(statusMessage = "You left the shared ledger") }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to leave shared ledger.")
                    }
                }
        }
    }

    fun deleteEmptyLedger(ledgerId: String) {
        viewModelScope.launch {
            repository.deleteEmptyLedger(ledgerId)
                .onSuccess {
                    if (_uiState.value.selectedLedgerId == ledgerId) {
                        selectLedger(null)
                    }
                    _uiState.update { it.copy(statusMessage = "Empty shared ledger deleted") }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to delete shared ledger.")
                    }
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
        val status = totpManager.getSecretStatus(uid)
        if (status !is TotpSecretStatus.Unlocked) {
            val message = when (status) {
                is TotpSecretStatus.KeyLocked -> status.reason
                is TotpSecretStatus.InvalidData -> status.reason
                is TotpSecretStatus.Error -> status.reason
                TotpSecretStatus.NotProvisioned -> "Two-Factor key is not initialized yet. Re-open enrollment to continue."
            }
            _uiState.update { it.copy(errorMessage = message) }
            return false
        }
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
        if (!keyOperationInProgress.compareAndSet(false, true)) return
        _uiState.update { it.copy(isKeyOperationInProgress = true) }
        viewModelScope.launch {
            try {
                val (wrapped, fingerprint) = withContext(cryptoDispatcher) {
                    val w = cryptoManager.wrapKeyWithPassphrase(uid, passphrase)
                    val fp = if (w != null) cryptoManager.getKeyFingerprint(uid) else ""
                    w to fp
                }
                if (wrapped == null) {
                    refreshKeyStatus()
                    _uiState.update {
                        it.copy(
                            errorMessage = "Security key is locked. Restore your key before creating a new backup."
                        )
                    }
                    return@launch
                }
                repository.updateUserProfile(
                    current.copy(
                        wrappedVaultKey = wrapped.wrappedKeyB64,
                        vaultKeySalt = wrapped.saltB64,
                        e2eeKeyFingerprint = fingerprint.ifBlank { current.e2eeKeyFingerprint }
                    )
                ).onSuccess {
                    _uiState.update { it.copy(statusMessage = "Backup saved securely") }
                }.onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage) }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(errorMessage = "Unable to create backup. Please try again.")
                }
            } finally {
                keyOperationInProgress.set(false)
                _uiState.update { it.copy(isKeyOperationInProgress = false) }
            }
        }
    }

    fun restoreVaultKeyWithPassphrase(passphrase: String) {
        val current = _uiState.value.profile ?: return
        val wrapped = current.wrappedVaultKey
        val salt = current.vaultKeySalt
        if (wrapped.isNullOrBlank() || salt.isNullOrBlank()) {
            _uiState.update {
                it.copy(errorMessage = "No passphrase backup found. Use your recovery key instead.")
            }
            return
        }
        if (!keyOperationInProgress.compareAndSet(false, true)) return
        _uiState.update { it.copy(isKeyOperationInProgress = true) }
        viewModelScope.launch {
            try {
                val result = withContext(cryptoDispatcher) {
                    cryptoManager.restoreKeyFromPassphraseDetailed(uid, passphrase, wrapped, salt)
                }
                when (result) {
                    RestoreKeyResult.Success -> {
                        keyRevisionFlow.update { it + 1 }
                        if (paginatedOlderExpenses.isNotEmpty()) {
                            paginatedOlderExpenses = withContext(cryptoDispatcher) {
                                repository.redecryptCachedPaginatedExpenses(uid)
                            }
                            publishMergedExpenses()
                        }
                        refreshKeyStatus()
                        _uiState.update {
                            it.copy(statusMessage = "Security key restored! Your records are unlocked.")
                        }
                    }

                    RestoreKeyResult.WrongPassphrase -> {
                        _uiState.update {
                            it.copy(errorMessage = "Incorrect passphrase. Please try again.")
                        }
                    }

                    RestoreKeyResult.UnsupportedVersion -> {
                        _uiState.update {
                            it.copy(
                                errorMessage = "This backup uses an unsupported format version. Please update VaultLedger or use your recovery key."
                            )
                        }
                    }

                    RestoreKeyResult.InvalidEnvelope -> {
                        _uiState.update {
                            it.copy(
                                errorMessage = "Your cloud backup appears corrupted or invalid. Your existing backup was not modified."
                            )
                        }
                    }

                    RestoreKeyResult.Error -> {
                        _uiState.update {
                            it.copy(errorMessage = "Unable to restore security key. Please try again.")
                        }
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(errorMessage = "Unable to restore security key. Please try again.")
                }
            } finally {
                keyOperationInProgress.set(false)
                _uiState.update { it.copy(isKeyOperationInProgress = false) }
            }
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
                it.copy(statusMessage = "Recovery key imported! Your records are unlocked.")
            }
        } else {
            _uiState.update {
                it.copy(errorMessage = "Please enter a valid recovery key.")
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
        val status = totpManager.getSecretStatus(uid)
        if (status !is TotpSecretStatus.Unlocked) {
            val message = when (status) {
                is TotpSecretStatus.KeyLocked -> status.reason
                is TotpSecretStatus.InvalidData -> status.reason
                is TotpSecretStatus.Error -> status.reason
                TotpSecretStatus.NotProvisioned -> "Two-Factor authenticator secret is missing on this device."
            }
            _uiState.update { it.copy(errorMessage = message) }
            return false
        }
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

            is SensitiveAction.ExportMonthlyReport -> {
                when (action.format) {
                    StatementExportFormat.TEXT -> {
                        _uiState.update {
                            it.copy(
                                exportReportText = buildMonthlyReportText(it),
                                pendingStatementExportFormat = StatementExportFormat.TEXT
                            )
                        }
                    }
                    StatementExportFormat.CSV,
                    StatementExportFormat.PDF -> {
                        _uiState.update {
                            it.copy(pendingStatementExportFormat = action.format)
                        }
                    }
                }
            }

            SensitiveAction.RevealRecoveryKey -> {
                val hex = cryptoManager.exportRecoveryKeyHex(uid)
                if (hex == null) {
                    refreshKeyStatus()
                    _uiState.update {
                        it.copy(
                            errorMessage = "Security key is locked. Restore access to view your recovery key."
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
                reminderScheduler.cancelPeriodicReminders()
                viewModelScope.launch { prefsStore.clearSplitReminderHistory() }
                repository.clearCachedPaginatedExpenses(uid)
                _uiState.update { it.copy(pendingSignOutConfirmed = true) }
            }
        }
    }

    fun saveAccount(account: FinancialAccount) {
        viewModelScope.launch {
            personalFinanceDataSource.saveAccount(uid, account)
                .onSuccess { saved ->
                    _uiState.update { it.copy(statusMessage = "Account \"${saved.name}\" saved") }
                }
                .onFailure { err ->
                    refreshKeyStatus()
                    _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to save account.") }
                }
        }
    }

    fun deleteAccount(account: FinancialAccount) {
        viewModelScope.launch {
            personalFinanceDataSource.deleteAccount(uid, account.id)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Deleted account \"${account.name}\"") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to delete account.") }
                }
        }
    }

    fun saveIncome(income: IncomeEntry) {
        viewModelScope.launch {
            personalFinanceDataSource.saveIncome(uid, income)
                .onSuccess { saved ->
                    _uiState.update { it.copy(statusMessage = "Income \"${saved.title}\" logged") }
                }
                .onFailure { err ->
                    refreshKeyStatus()
                    _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to save income.") }
                }
        }
    }

    fun deleteIncome(income: IncomeEntry) {
        viewModelScope.launch {
            personalFinanceDataSource.deleteIncome(uid, income.id)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Deleted income \"${income.title}\"") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to delete income.") }
                }
        }
    }

    fun saveSavingsGoal(goal: SavingsGoal) {
        viewModelScope.launch {
            personalFinanceDataSource.saveSavingsGoal(uid, goal)
                .onSuccess { saved ->
                    _uiState.update { it.copy(statusMessage = "Savings goal \"${saved.name}\" saved") }
                }
                .onFailure { err ->
                    refreshKeyStatus()
                    _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to save savings goal.") }
                }
        }
    }

    fun contributeToSavingsGoal(goal: SavingsGoal, deltaCents: Long) {
        viewModelScope.launch {
            personalFinanceDataSource.contributeToSavingsGoal(uid, goal, deltaCents)
                .onSuccess { updated ->
                    val currency = _uiState.value.profile?.currencyCode ?: "USD"
                    _uiState.update {
                        it.copy(
                            statusMessage = "Added ${LedgerFormatting.formatCents(deltaCents, currency)} to \"${updated.name}\""
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to update goal.") }
                }
        }
    }

    fun deleteSavingsGoal(goal: SavingsGoal) {
        viewModelScope.launch {
            personalFinanceDataSource.deleteSavingsGoal(uid, goal.id)
                .onSuccess {
                    _uiState.update { it.copy(statusMessage = "Deleted goal \"${goal.name}\"") }
                }
                .onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to delete goal.") }
                }
        }
    }

    fun selectGroupSpace(groupId: String?) {
        selectedGroupIdFlow.value = groupId
        _uiState.update { it.copy(selectedGroupId = groupId) }
    }

    fun createGroupSpace(
        name: String,
        description: String,
        members: Map<String, String>,
        memberUpiIds: Map<String, String> = emptyMap()
    ) {
        val currency = _uiState.value.profile?.currencyCode ?: "INR"
        val myUpi = _uiState.value.defaultUpiId
        viewModelScope.launch {
            groupSpaceDataSource.createGroupSpace(
                creatorUid = uid,
                creatorName = displayName,
                creatorUpiId = myUpi,
                name = name,
                description = description,
                currencyCode = currency,
                members = members,
                memberUpiIds = memberUpiIds
            ).onSuccess { created ->
                selectedGroupIdFlow.value = created.id
                _uiState.update {
                    it.copy(
                        selectedGroupId = created.id,
                        statusMessage = "Group space \"${created.name}\" created"
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to create group space.") }
            }
        }
    }

    fun addGroupExpense(
        group: GroupSpace,
        paidByUid: String,
        paidByName: String,
        title: String,
        amountCents: Long,
        shareByUid: Map<String, Long>,
        isSettlement: Boolean,
        note: String,
        settlementStatus: String? = null
    ) {
        val resolvedStatus = when {
            !isSettlement -> GroupSettlementStatus.CONFIRMED
            settlementStatus != null -> settlementStatus
            uid in shareByUid.keys && uid != paidByUid -> GroupSettlementStatus.CONFIRMED
            else -> GroupSettlementStatus.PENDING_CONFIRMATION
        }
        viewModelScope.launch {
            groupSpaceDataSource.addGroupExpense(
                group = group,
                paidByUid = paidByUid,
                paidByName = paidByName,
                title = title,
                amountCents = amountCents,
                shareByUid = shareByUid,
                isSettlement = isSettlement,
                note = note,
                createdByUid = uid,
                settlementStatus = resolvedStatus
            ).onSuccess {
                _uiState.update {
                    it.copy(
                        statusMessage = when {
                            isSettlement && resolvedStatus == GroupSettlementStatus.PENDING_CONFIRMATION ->
                                "Payment marked pending confirmation in \"${group.name}\""
                            isSettlement ->
                                "Group settlement confirmed in \"${group.name}\""
                            else ->
                                "Shared expense \"$title\" added to \"${group.name}\""
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to record group expense.") }
            }
        }
    }

    fun updateGroupMetadata(
        groupId: String,
        name: String,
        description: String,
        archived: Boolean
    ) {
        viewModelScope.launch {
            groupSpaceDataSource.updateGroupMetadata(
                groupId = groupId,
                name = name,
                description = description,
                archived = archived
            ).onSuccess {
                val msg = if (archived) "Group \"$name\" archived" else "Updated group \"$name\""
                _uiState.update { it.copy(statusMessage = msg) }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to update group details.") }
            }
        }
    }

    fun updateGroupMembers(
        groupId: String,
        memberUids: List<String>,
        memberNames: Map<String, String>,
        memberUpiIds: Map<String, String>
    ) {
        viewModelScope.launch {
            groupSpaceDataSource.updateGroupMembers(
                groupId = groupId,
                memberUids = memberUids,
                memberNames = memberNames,
                memberUpiIds = memberUpiIds
            ).onSuccess {
                _uiState.update { it.copy(statusMessage = "Group members updated") }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to update group members.") }
            }
        }
    }

    fun leaveGroupSpace(group: GroupSpace) {
        viewModelScope.launch {
            groupSpaceDataSource.leaveGroupSpace(
                groupId = group.id,
                memberUid = uid
            ).onSuccess {
                if (selectedGroupIdFlow.value == group.id) {
                    selectedGroupIdFlow.value = null
                }
                _uiState.update {
                    it.copy(
                        selectedGroupId = if (it.selectedGroupId == group.id) null else it.selectedGroupId,
                        statusMessage = "Left \"${group.name}\""
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to leave group.") }
            }
        }
    }

    fun decideGroupSettlement(
        group: GroupSpace,
        expense: GroupSpaceExpense,
        accept: Boolean
    ) {
        viewModelScope.launch {
            groupSpaceDataSource.decideGroupSettlement(
                groupId = group.id,
                expenseId = expense.id,
                confirmerUid = uid,
                accept = accept
            ).onSuccess {
                _uiState.update {
                    it.copy(
                        statusMessage = if (accept) {
                            "Settlement confirmed in \"${group.name}\""
                        } else {
                            "Settlement declined in \"${group.name}\""
                        }
                    )
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to update settlement.") }
            }
        }
    }

    fun reverseGroupExpense(
        group: GroupSpace,
        expense: GroupSpaceExpense,
        note: String = ""
    ) {
        viewModelScope.launch {
            groupSpaceDataSource.reverseGroupExpense(
                group = group,
                originalExpense = expense,
                reversedByUid = uid,
                reversedByName = displayName,
                note = note
            ).onSuccess {
                _uiState.update {
                    it.copy(statusMessage = "Reversed \"${expense.title}\" in \"${group.name}\"")
                }
            }.onFailure { err ->
                _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to reverse entry.") }
            }
        }
    }

    fun parseNaturalLanguageEntry(rawText: String) {
        if (!isCloudAiEnabled) {
            _uiState.update {
                it.copy(
                    isParsingNlEntry = false,
                    nlEntryDraft = null,
                    nlEntryError = VaultAiFeatureConfig.TEMPORARILY_UNAVAILABLE_MESSAGE
                )
            }
            return
        }
        val state = _uiState.value
        if (state.isParsingNlEntry) return
        val currency = state.profile?.currencyCode ?: "USD"
        viewModelScope.launch {
            _uiState.update { it.copy(isParsingNlEntry = true, nlEntryError = null) }
            aiAdvisor.parseNaturalLanguageEntry(
                userText = rawText,
                homeCurrencyCode = currency,
                categoryNames = state.categories.map { it.name },
                accountNames = state.accounts.filter { !it.archived }.map { it.name }
            ).onSuccess { draft ->
                _uiState.update { it.copy(isParsingNlEntry = false, nlEntryDraft = draft, nlEntryError = null) }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isParsingNlEntry = false,
                        nlEntryError = VaultAiFeatureConfig.sanitizeCloudAiError(
                            err.localizedMessage,
                            "Unable to parse entry with AI."
                        )
                    )
                }
            }
        }
    }

    fun dismissNaturalLanguageDraft() {
        _uiState.update { it.copy(nlEntryDraft = null, nlEntryError = null) }
    }

    fun confirmNaturalLanguageDraft(draft: NaturalLanguageEntryDraft) {
        val state = _uiState.value
        val homeCurrency = state.profile?.currencyCode ?: "USD"
        val origCurrency = draft.currencyCode.ifBlank { homeCurrency }.uppercase()
        val origDigits = LedgerFormatting.fractionDigitsFor(origCurrency)
        val origMinor = BigDecimal.valueOf(draft.amountDecimal)
            .movePointRight(origDigits)
            .setScale(0, java.math.RoundingMode.HALF_UP)
            .toLong()
            .coerceAtLeast(1L)
        val convertedMinor = CurrencyConverter.convertMinorUnits(
            amountMinorUnits = origMinor,
            fromCurrency = origCurrency,
            toCurrency = homeCurrency,
            customOverrides = state.customFxRates
        )
        val matchedAccountId = state.accounts
            .firstOrNull { !it.archived && it.name.equals(draft.suggestedAccountName, ignoreCase = true) }
            ?.id.orEmpty()

        _uiState.update { it.copy(nlEntryDraft = null, nlEntryError = null) }

        if (draft.entryKind.equals("INCOME", ignoreCase = true)) {
            saveIncome(
                IncomeEntry(
                    title = draft.titleOrMerchant,
                    source = IncomeSource.fromWire(draft.suggestedIncomeSource),
                    amountCents = convertedMinor,
                    accountId = matchedAccountId,
                    note = draft.note,
                    occurredAtMs = System.currentTimeMillis(),
                    originalCurrencyCode = if (origCurrency != homeCurrency) origCurrency else "",
                    originalAmountCents = if (origCurrency != homeCurrency) origMinor else 0L
                )
            )
        } else {
            val matchedCategoryId = state.categories
                .firstOrNull { it.name.equals(draft.suggestedCategoryName, ignoreCase = true) }
                ?.id ?: state.categories.firstOrNull()?.id ?: com.example.data.DefaultCategories.UNCATEGORIZED_ID
            viewModelScope.launch {
                repository.addExpenseWithMetadata(
                    uid = uid,
                    categoryId = matchedCategoryId,
                    merchant = draft.titleOrMerchant,
                    amountCents = convertedMinor,
                    note = draft.note,
                    paymentMethod = draft.suggestedAccountName.ifBlank { "Card" },
                    occurredAtMs = System.currentTimeMillis(),
                    receiptScanned = false,
                    receiptItems = emptyList(),
                    accountId = matchedAccountId,
                    originalCurrencyCode = if (origCurrency != homeCurrency) origCurrency else "",
                    originalAmountCents = if (origCurrency != homeCurrency) origMinor else 0L
                ).onSuccess {
                    _uiState.update { it.copy(statusMessage = "Smart entry saved to ledger") }
                }.onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to save AI entry.") }
                }
            }
        }
    }

    fun analyzeFinancesWithAi(isAutomatic: Boolean = false) {
        if (!isCloudAiEnabled) {
            _uiState.update {
                it.copy(
                    isLoadingAiCoach = false,
                    aiCoachError = if (isAutomatic) null
                    else VaultAiFeatureConfig.TEMPORARILY_UNAVAILABLE_MESSAGE
                )
            }
            return
        }
        val state = _uiState.value
        if (state.isLoadingAiCoach) return
        val currency = state.profile?.currencyCode ?: "USD"
        val summary = state.monthlyAnalytics
        val cashflow = state.cashflowSummary
        val snapshot = FinancialCoachSnapshot(
            monthLabel = LedgerFormatting.formatMonthLabel(summary.monthKey),
            currencyCode = currency,
            totalIncomeFormatted = LedgerFormatting.formatCents(cashflow.monthlyIncomeCents, currency),
            totalExpenseFormatted = LedgerFormatting.formatCents(summary.totalSpentCents, currency),
            netCashflowFormatted = LedgerFormatting.formatSignedCents(cashflow.netCashflowCents, currency),
            savingsRatePct = cashflow.savingsRatePct,
            monthlyBudgetFormatted = LedgerFormatting.formatCents(state.profile?.monthlyBudgetCents ?: 0L, currency),
            topCategorySummaries = summary.categoryBreakdown
                .filter { it.spentCents > 0L }
                .take(6)
                .map { cat ->
                    "${cat.category.name}: ${LedgerFormatting.formatCents(cat.spentCents, currency)} " +
                        "(${(cat.shareFraction * 100f).roundToInt()}% of spend, budget ${LedgerFormatting.formatCents(cat.category.monthlyBudgetCents, currency)})"
                },
            activeGoalsCount = state.savingsGoals.size,
            upcomingBillsCount = state.recurringBills.count { it.active }
        )
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingAiCoach = true, aiCoachError = null) }
            aiAdvisor.generateFinancialInsights(snapshot)
                .onSuccess { report ->
                    _uiState.update { it.copy(isLoadingAiCoach = false, aiCoachReport = report, aiCoachError = null) }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            isLoadingAiCoach = false,
                            aiCoachError = if (isAutomatic) null
                            else VaultAiFeatureConfig.sanitizeCloudAiError(
                                err.localizedMessage,
                                "Unable to fetch AI financial insights right now."
                            )
                        )
                    }
                }
        }
    }

    fun loadCsvPreview(rawCsv: String) {
        val currency = _uiState.value.profile?.currencyCode ?: "INR"
        val preview = CsvStatementImporter.parseCsv(rawCsv = rawCsv, currencyCode = currency)
        _uiState.update { it.copy(csvImportPreview = preview) }
    }

    fun dismissCsvPreview() {
        _uiState.update { it.copy(csvImportPreview = null) }
    }

    fun confirmCsvImport(defaultCategoryId: String, defaultAccountId: String) {
        val preview = _uiState.value.csvImportPreview ?: return
        if (_uiState.value.isImportingCsv || preview.transactions.isEmpty()) return
        val fallbackCat = defaultCategoryId.ifBlank {
            _uiState.value.categories.firstOrNull()?.id ?: com.example.data.DefaultCategories.UNCATEGORIZED_ID
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isImportingCsv = true, errorMessage = null) }
            var importedExpenses = 0
            var importedIncomes = 0
            try {
                preview.transactions.forEach { tx ->
                    if (tx.isIncome) {
                        val res = personalFinanceDataSource.saveIncome(
                            uid = uid,
                            income = IncomeEntry(
                                title = tx.titleOrMerchant,
                                source = IncomeSource.OTHER,
                                amountCents = tx.amountCents,
                                accountId = defaultAccountId,
                                note = tx.note.ifBlank { "Imported from CSV" },
                                occurredAtMs = tx.occurredAtMs
                            )
                        )
                        if (res.isSuccess) importedIncomes++
                    } else {
                        val matchedCat = _uiState.value.categories
                            .firstOrNull { it.name.equals(tx.categoryHint, ignoreCase = true) }
                            ?.id ?: fallbackCat
                        val res = repository.addExpenseWithMetadata(
                            uid = uid,
                            categoryId = matchedCat,
                            merchant = tx.titleOrMerchant,
                            amountCents = tx.amountCents,
                            note = tx.note.ifBlank { "Imported from CSV" },
                            paymentMethod = "Bank Import",
                            occurredAtMs = tx.occurredAtMs,
                            receiptScanned = false,
                            receiptItems = emptyList(),
                            accountId = defaultAccountId
                        )
                        if (res.isSuccess) importedExpenses++
                    }
                }
                _uiState.update {
                    it.copy(
                        csvImportPreview = null,
                        statusMessage = "Imported $importedExpenses expenses & $importedIncomes credits"
                    )
                }
            } finally {
                _uiState.update { it.copy(isImportingCsv = false) }
            }
        }
    }

    fun saveCustomFxRate(currencyCode: String, unitsPerUsd: BigDecimal) {
        if (unitsPerUsd <= BigDecimal.ZERO) return
        val updated = LinkedHashMap(_uiState.value.customFxRates)
        updated[currencyCode.uppercase()] = unitsPerUsd
        val serialized = CurrencyConverter.serializeCustomRates(updated)
        viewModelScope.launch {
            prefsStore.setCustomFxRatesRaw(serialized)
            _uiState.update {
                it.copy(
                    customFxRates = updated,
                    statusMessage = "Saved custom FX rate: 1 USD = ${unitsPerUsd.stripTrailingZeros().toPlainString()} ${currencyCode.uppercase()}"
                )
            }
        }
    }

    fun setWidgetShowAmounts(show: Boolean) {
        viewModelScope.launch {
            prefsStore.setWidgetShowAmounts(show)
            _uiState.update {
                it.copy(
                    widgetShowAmounts = show,
                    statusMessage = if (show) "Home widget amounts visible" else "Home widget balances hidden for privacy"
                )
            }
        }
    }

    fun logChatPaymentToLedger(
        amountCents: Long,
        description: String,
        isIncoming: Boolean,
        friendName: String
    ) {
        if (amountCents <= 0L) return
        val cleanDesc = description.trim().ifBlank { "Payment with $friendName" }
        if (isIncoming) {
            saveIncome(
                IncomeEntry(
                    title = "Received from $friendName",
                    source = IncomeSource.REFUND,
                    amountCents = amountCents,
                    note = cleanDesc,
                    occurredAtMs = System.currentTimeMillis()
                )
            )
        } else {
            val catId = _uiState.value.categories.firstOrNull()?.id ?: com.example.data.DefaultCategories.UNCATEGORIZED_ID
            viewModelScope.launch {
                repository.addExpenseWithMetadata(
                    uid = uid,
                    categoryId = catId,
                    merchant = "Paid $friendName",
                    amountCents = amountCents,
                    note = cleanDesc,
                    paymentMethod = "UPI Chat Transfer",
                    occurredAtMs = System.currentTimeMillis(),
                    receiptScanned = false,
                    receiptItems = emptyList()
                ).onSuccess {
                    _uiState.update { it.copy(statusMessage = "Logged chat settlement to your personal ledger") }
                }.onFailure { err ->
                    _uiState.update { it.copy(errorMessage = err.localizedMessage ?: "Unable to log chat payment.") }
                }
            }
        }
    }

    fun consumeSignOutAndStopSync() {
        bootstrapJob?.cancel()
        syncJob?.cancel()
        _uiState.update { it.copy(pendingSignOutConfirmed = false) }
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
            val scanner = ReceiptScannerService(appCtx, crypto)
            val notifier = BudgetAlertNotifier(appCtx)
            val prefs = LocalPreferencesStore(appCtx)
            val network = AndroidNetworkSyncMonitor(appCtx)
            val splitRepo = SplitExpenseRepository(appCtx)
            val recurringRepo = RecurringBillsRepository(appCtx, crypto)
            val personalFinanceRepo = FirestorePersonalFinanceRepository(appCtx, crypto)
            val groupSpaceRepo = FirestoreGroupSpaceRepository(appCtx)
            val aiService = FirebaseVaultAiService()
            val appConfigRepo = FirestoreAppConfigRepository(FirestoreProvider.getInstance(appCtx))
            val scheduler = WorkManagerSplitReminderScheduler(appCtx)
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
                networkMonitor = network,
                splitExpenseDataSource = splitRepo,
                resumeFirestoreNetwork = {
                    runCatching { FirestoreProvider.getInstance(appCtx).enableNetwork() }
                },
                reminderScheduler = scheduler,
                recurringBillsDataSource = recurringRepo,
                personalFinanceDataSource = personalFinanceRepo,
                groupSpaceDataSource = groupSpaceRepo,
                aiAdvisor = aiService,
                appConfigDataSource = appConfigRepo,
                onWidgetSnapshotUpdated = { snapshot ->
                    WidgetSnapshotStore.saveAndRefresh(appCtx, snapshot)
                }
            ) as T
        }
    }
}
