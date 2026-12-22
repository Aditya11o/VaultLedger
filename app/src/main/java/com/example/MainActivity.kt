package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailDefaults
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.auth.AuthSessionState
import com.example.auth.AuthViewModel
import com.example.chat.ChatViewModel
import com.example.data.ExpenseItem
import com.example.data.FinancialAccount
import com.example.data.IncomeEntry
import com.example.data.RecurringBill
import com.example.data.SavingsGoal
import com.example.data.SpendingCategory
import com.example.data.StatementExportFormat
import com.example.data.StatementExportManager
import com.example.firebase.configureAppCheck
import com.example.friends.FriendsHubSection
import com.example.friends.SmsInvitationHelper
import com.example.notifications.BudgetAlertNotifier
import com.example.notifications.WorkManagerSplitReminderScheduler
import com.example.security.BiometricAuthHelper
import com.example.security.LocalPreferencesStore
import com.example.ui.FriendsViewModel
import com.example.ui.SensitiveAction
import com.example.ui.VaultTab
import com.example.ui.VaultViewModel
import com.example.ui.chat.ChatScreen
import com.example.ui.components.CsvImportPreviewDialog
import com.example.ui.components.MultiCurrencyConverterDialog
import com.example.ui.components.RecurringBillEditorDialog
import com.example.ui.components.SyncStatusBanner
import com.example.ui.components.TwoFactorChallengeDialog
import com.example.ui.components.VaultMotionSnackbar
import com.example.ui.components.VaultScreenLoadingSkeleton
import com.example.ui.screens.AccountEditorDialog
import com.example.ui.screens.AnalyticsScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BiometricLockScreen
import com.example.ui.screens.BudgetSettingsDialog
import com.example.ui.screens.CategoryEditorDialog
import com.example.ui.screens.ContributeToGoalDialog
import com.example.ui.screens.ExpenseEntryBottomSheet
import com.example.ui.screens.FriendsHubScreen
import com.example.ui.screens.IncomeEditorDialog
import com.example.ui.screens.OverviewScreen
import com.example.ui.screens.SavingsGoalEditorDialog
import com.example.ui.screens.VaultSecurityScreen
import com.example.ui.theme.LocalVaultResponsiveMetrics
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.VaultLedgerTheme
import com.example.ui.theme.VaultResponsiveMetrics
import com.example.ui.theme.VaultTheme
import com.example.widget.WidgetSnapshotStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private data class VaultNavItem(
    val tab: VaultTab,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

class MainActivity : FragmentActivity() {

    private var openSplitsSignal by mutableStateOf(0)
    private var openChatFriendUid by mutableStateOf<String?>(null)
    private var pendingQuickAction by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Must run before setContent, ViewModels, or Firebase API calls
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        extractIntentActions(intent)

        setContent {
            VaultLedgerRoot(
                activity = this,
                openSplitsSignal = openSplitsSignal,
                openChatFriendUid = openChatFriendUid,
                pendingQuickAction = pendingQuickAction,
                onConsumeOpenChatFriendUid = { openChatFriendUid = null },
                onConsumeQuickAction = { pendingQuickAction = null }
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractIntentActions(intent)
    }

    private fun extractIntentActions(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(BudgetAlertNotifier.EXTRA_OPEN_SPLITS_TAB, false)) {
            openSplitsSignal += 1
        }
        intent.getStringExtra(BudgetAlertNotifier.EXTRA_OPEN_CHAT_FRIEND_UID)
            ?.takeIf { it.isNotBlank() }
            ?.let { openChatFriendUid = it }
        intent.getStringExtra(WidgetSnapshotStore.EXTRA_QUICK_ACTION)
            ?.takeIf { it.isNotBlank() }
            ?.let { pendingQuickAction = it }
    }
}

@Composable
private fun VaultLedgerRoot(
    activity: FragmentActivity,
    openSplitsSignal: Int,
    openChatFriendUid: String?,
    pendingQuickAction: String?,
    onConsumeOpenChatFriendUid: () -> Unit,
    onConsumeQuickAction: () -> Unit
) {
    val context = LocalContext.current
    val prefsStore = remember { LocalPreferencesStore(context.applicationContext) }
    val globalThemeMode by prefsStore.themeModeFlow.collectAsStateWithLifecycle(initialValue = ThemeMode.DARK)

    val authViewModel: AuthViewModel = viewModel(
        key = "vault_google_auth",
        factory = AuthViewModel.factory(context.applicationContext)
    )
    val authState by authViewModel.uiState.collectAsStateWithLifecycle()

    VaultLedgerTheme(themeMode = globalThemeMode) {
        val density = LocalDensity.current
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val metrics = remember(maxWidth, maxHeight, density.fontScale) {
                VaultResponsiveMetrics.fromConstraints(
                    maxWidth = maxWidth,
                    maxHeight = maxHeight,
                    fontScale = density.fontScale
                )
            }
            CompositionLocalProvider(LocalVaultResponsiveMetrics provides metrics) {
                when (val session = authState.sessionState) {
                    AuthSessionState.Loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                                .windowInsetsPadding(WindowInsets.safeDrawing),
                            contentAlignment = Alignment.TopCenter
                        ) {
                            VaultScreenLoadingSkeleton(
                                cardCount = 3,
                                modifier = Modifier
                                    .widthIn(max = metrics.maxContentWidth)
                                    .fillMaxSize()
                            )
                        }
                    }

                    is AuthSessionState.Unauthenticated -> {
                AuthScreen(
                    isSigningIn = authState.isSigningIn,
                    errorMessage = authState.errorMessage,
                    infoMessage = authState.infoMessage ?: session.noticeMessage,
                    onContinueWithGoogle = {
                        authViewModel.signInWithGoogle(activity)
                    },
                    onClearMessages = { authViewModel.clearMessages() }
                )
            }

            is AuthSessionState.AuthenticatedVerified -> {
                // Recreate ViewModels & Firestore listeners cleanly on every authenticated sign-in session
                // (even when signing out and immediately signing back in with the same account).
                val sessionScopeKey = "${session.uid}_${session.sessionId}"
                key(sessionScopeKey) {
                    val vm: VaultViewModel = viewModel(
                        key = "vault_$sessionScopeKey",
                        factory = VaultViewModel.Factory(
                            context = context.applicationContext,
                            uid = session.uid,
                            displayName = session.displayName.ifBlank { "Vault Member" },
                            email = session.email
                        )
                    )
                    val vaultState by vm.uiState.collectAsStateWithLifecycle()
                    val remoteConfig = vaultState.appReleaseConfig
                    if (!vaultState.remoteConfigChecked) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator()
                        }
                    } else if (remoteConfig != null && vaultState.appUpdateStatus == com.example.version.AppUpdateStatus.MAINTENANCE) {
                        com.example.ui.components.MaintenanceLockScreen(
                            config = remoteConfig,
                            isChecking = vaultState.isCheckingForUpdate,
                            onRetryCheck = { vm.checkForAppUpdate() }
                        )
                    } else if (remoteConfig != null && vaultState.appUpdateStatus == com.example.version.AppUpdateStatus.FORCE_UPDATE) {
                        com.example.ui.components.ForceUpdateScreen(
                            currentVersionName = com.example.BuildConfig.VERSION_NAME,
                            currentVersionCode = com.example.BuildConfig.VERSION_CODE,
                            config = remoteConfig,
                            isChecking = vaultState.isCheckingForUpdate,
                            onOpenUpdateUrl = {
                                com.example.version.AppReleaseNotesCatalog.launchUpdateUrl(context, remoteConfig.updateUrl)
                            },
                            onRetryCheck = { vm.checkForAppUpdate() }
                        )
                    } else {
                        val friendsVm: FriendsViewModel = viewModel(
                            key = "friends_$sessionScopeKey",
                            factory = FriendsViewModel.Factory(
                                context = context.applicationContext,
                                uid = session.uid,
                                displayName = session.displayName.ifBlank { "Vault Member" },
                                sharedKeyRevisionFlow = vm.keyRevisionState,
                                email = session.email,
                                remoteGateBlockedFlow = vm.remoteGateBlockedState
                            )
                        )
                        val chatVm: ChatViewModel = viewModel(
                            key = "chat_$sessionScopeKey",
                            factory = ChatViewModel.Factory(
                                context = context.applicationContext,
                                uid = session.uid,
                                displayName = session.displayName.ifBlank { "Vault Member" },
                                vaultCryptoManager = vm.cryptoManager,
                                sharedKeyRevisionFlow = vm.keyRevisionState,
                                remoteGateBlockedFlow = vm.remoteGateBlockedState
                            )
                        )
                        AuthenticatedVaultShell(
                            activity = activity,
                            viewModel = vm,
                            friendsViewModel = friendsVm,
                            chatViewModel = chatVm,
                            openSplitsSignal = openSplitsSignal,
                            openChatFriendUid = openChatFriendUid,
                            pendingQuickAction = pendingQuickAction,
                            onConsumeOpenChatFriendUid = onConsumeOpenChatFriendUid,
                            onConsumeQuickAction = onConsumeQuickAction,
                            onSignedOut = {
                                vm.consumeSignOutAndStopSync()
                                friendsVm.stopSyncForSignOut()
                                chatVm.stopSyncForSignOut()
                                WorkManagerSplitReminderScheduler(context.applicationContext)
                                    .cancelPeriodicReminders()
                                authViewModel.signOut("Signed out cleanly.")
                            }
                        )
                    }
                }
            }
        }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedVaultShell(
    activity: FragmentActivity,
    viewModel: VaultViewModel,
    friendsViewModel: FriendsViewModel,
    chatViewModel: ChatViewModel,
    openSplitsSignal: Int,
    openChatFriendUid: String?,
    pendingQuickAction: String?,
    onConsumeOpenChatFriendUid: () -> Unit,
    onConsumeQuickAction: () -> Unit,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val friendsState by friendsViewModel.uiState.collectAsStateWithLifecycle()
    val chatHubState by chatViewModel.hubState.collectAsStateWithLifecycle()
    val activeChatState by chatViewModel.activeChatState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(friendsState.registeredFriends) {
        chatViewModel.syncKnownFriends(friendsState.registeredFriends)
    }

    LaunchedEffect(openSplitsSignal) {
        if (openSplitsSignal > 0) {
            friendsViewModel.selectSection(FriendsHubSection.SPLITS)
            viewModel.selectTab(VaultTab.FRIENDS)
        }
    }

    LaunchedEffect(openChatFriendUid, friendsState.registeredFriends) {
        val targetUid = openChatFriendUid?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        val matchedFriend = friendsState.registeredFriends.firstOrNull { it.linkedUid == targetUid }
        if (matchedFriend != null) {
            chatViewModel.openConversationWithFriend(
                friendUid = targetUid,
                friendName = matchedFriend.displayName
            )
            onConsumeOpenChatFriendUid()
        }
    }

    DisposableEffect(lifecycleOwner, activity, viewModel, friendsViewModel, chatViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    viewModel.onAppBackgrounded(activity.isChangingConfigurations)
                    chatViewModel.onAppBackgrounded(activity.isChangingConfigurations)
                }
                Lifecycle.Event.ON_START -> {
                    viewModel.onAppForegrounded()
                    friendsViewModel.onAppForegrounded()
                    chatViewModel.onAppForegrounded()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showExpenseSheet by remember { mutableStateOf(false) }
    var editingExpense by remember { mutableStateOf<ExpenseItem?>(null) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<SpendingCategory?>(null) }
    var showNewCategoryDialog by remember { mutableStateOf(false) }
    var showRecurringBillDialog by remember { mutableStateOf(false) }
    var editingRecurringBill by remember { mutableStateOf<RecurringBill?>(null) }
    var showAccountDialog by remember { mutableStateOf(false) }
    var editingAccount by remember { mutableStateOf<FinancialAccount?>(null) }
    var showIncomeDialog by remember { mutableStateOf(false) }
    var editingIncome by remember { mutableStateOf<IncomeEntry?>(null) }
    var showGoalDialog by remember { mutableStateOf(false) }
    var editingGoal by remember { mutableStateOf<SavingsGoal?>(null) }
    var contributingGoal by remember { mutableStateOf<SavingsGoal?>(null) }
    var showFxConverterDialog by remember { mutableStateOf(false) }
    var biometricError by remember { mutableStateOf<String?>(null) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else true
        )
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
    }

    val takePictureLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (success && uri != null) {
            showExpenseSheet = true
            viewModel.scanReceiptImage(uri)
        } else if (uri != null) {
            // Immediately remove cancelled/unused temporary plaintext camera file
            viewModel.cleanupTempReceiptUri(uri)
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val uri = createTempReceiptUri(context)
            pendingCameraUri = uri
            viewModel.suppressNextAutoLock()
            takePictureLauncher.launch(uri)
        } else {
            viewModel.reportCameraPermissionDenied()
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            showExpenseSheet = true
            viewModel.scanReceiptImage(uri)
        }
    }

    val csvDocumentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val raw = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                if (!raw.isNullOrBlank()) {
                    viewModel.loadCsvPreview(raw)
                } else {
                    viewModel.reportSplitPaymentFeedback(
                        message = "Unable to read the selected CSV file.",
                        isError = true
                    )
                }
            }
        }
    }

    fun launchCsvImportPicker() {
        viewModel.suppressNextAutoLock()
        csvDocumentLauncher.launch(arrayOf("text/*", "application/csv", "application/vnd.ms-excel"))
    }

    fun launchCameraScan() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            val uri = createTempReceiptUri(context)
            pendingCameraUri = uri
            viewModel.suppressNextAutoLock()
            takePictureLauncher.launch(uri)
        } else {
            viewModel.suppressNextAutoLock()
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    fun launchPhotoPickerScan() {
        viewModel.suppressNextAutoLock()
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    LaunchedEffect(pendingQuickAction) {
        val action = pendingQuickAction ?: return@LaunchedEffect
        viewModel.selectTab(VaultTab.OVERVIEW)
        when (action) {
            WidgetSnapshotStore.ACTION_ADD_EXPENSE -> {
                editingExpense = null
                showExpenseSheet = true
            }
            WidgetSnapshotStore.ACTION_SCAN_RECEIPT -> {
                editingExpense = null
                showExpenseSheet = true
                launchPhotoPickerScan()
            }
            WidgetSnapshotStore.ACTION_LOG_INCOME -> {
                editingIncome = null
                showIncomeDialog = true
            }
        }
        onConsumeQuickAction()
    }

    fun sharePlainText(text: String) {
        viewModel.suppressNextAutoLock()
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, text)
            type = "text/plain"
        }
        context.startActivity(Intent.createChooser(sendIntent, "Share from VaultLedger"))
    }

    // Handle status/error snackbars
    LaunchedEffect(state.statusMessage, state.errorMessage) {
        val msg = state.errorMessage ?: state.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessages()
        }
    }

    LaunchedEffect(friendsState.statusMessage, friendsState.errorMessage) {
        val msg = friendsState.errorMessage ?: friendsState.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            friendsViewModel.clearMessages()
        }
    }

    // Launch native SMS composer via ACTION_SENDTO (zero SEND_SMS permission)
    LaunchedEffect(friendsState.pendingSmsDraft) {
        val draft = friendsState.pendingSmsDraft ?: return@LaunchedEffect
        viewModel.suppressNextAutoLock()
        val smsIntent = SmsInvitationHelper.buildSmsIntent(draft)
        val launched = runCatching {
            context.startActivity(smsIntent)
            true
        }.getOrDefault(false)
        if (!launched) {
            sharePlainText(draft.message)
        }
        friendsViewModel.consumePendingSmsDraft()
    }

    // Handle 2FA-approved sign-out
    LaunchedEffect(state.pendingSignOutConfirmed) {
        if (state.pendingSignOutConfirmed) {
            onSignedOut()
        }
    }

    // Handle 2FA-approved monthly report export (PDF, CSV, or Plain Text)
    LaunchedEffect(state.pendingStatementExportFormat, state.exportReportText) {
        val format = state.pendingStatementExportFormat ?: return@LaunchedEffect
        val monthKey = state.monthlyAnalytics.monthKey
        val currency = state.profile?.currencyCode ?: "USD"
        val monthExpenses = state.expenses.filter { it.monthKey == monthKey && !it.decryptionError }
        when (format) {
            StatementExportFormat.TEXT -> {
                val report = state.exportReportText ?: return@LaunchedEffect
                sharePlainText(report)
                viewModel.consumeExportReport()
            }
            StatementExportFormat.CSV -> {
                val result = withContext(Dispatchers.IO) {
                    StatementExportManager.exportCsvToCache(
                        context = context,
                        monthKey = monthKey,
                        currencyCode = currency,
                        summary = state.monthlyAnalytics,
                        expenses = monthExpenses,
                        categories = state.categories
                    )
                }
                viewModel.consumeExportReport()
                result.onSuccess { exported ->
                    viewModel.suppressNextAutoLock()
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        exported.file
                    )
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = exported.mimeType
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, exported.displayTitle)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, exported.displayTitle))
                }.onFailure { err ->
                    viewModel.reportSplitPaymentFeedback(
                        message = err.localizedMessage ?: "Failed to generate CSV statement.",
                        isError = true
                    )
                }
            }
            StatementExportFormat.PDF -> {
                val result = withContext(Dispatchers.IO) {
                    StatementExportManager.exportPdfToCache(
                        context = context,
                        monthKey = monthKey,
                        currencyCode = currency,
                        monthlyBudgetCents = state.profile?.monthlyBudgetCents ?: 0L,
                        summary = state.monthlyAnalytics,
                        expenses = monthExpenses,
                        categories = state.categories
                    )
                }
                viewModel.consumeExportReport()
                result.onSuccess { exported ->
                    viewModel.suppressNextAutoLock()
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        exported.file
                    )
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = exported.mimeType
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, exported.displayTitle)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, exported.displayTitle))
                }.onFailure { err ->
                    viewModel.reportSplitPaymentFeedback(
                        message = err.localizedMessage ?: "Failed to generate PDF statement.",
                        isError = true
                    )
                }
            }
        }
    }

    // Remote Maintenance & Force Update Gates
    val releaseConfig = state.appReleaseConfig
    if (releaseConfig != null && state.appUpdateStatus == com.example.version.AppUpdateStatus.MAINTENANCE) {
        com.example.ui.components.MaintenanceLockScreen(
            config = releaseConfig,
            isChecking = state.isCheckingForUpdate,
            onRetryCheck = { viewModel.checkForAppUpdate() }
        )
        return
    }
    if (releaseConfig != null && state.appUpdateStatus == com.example.version.AppUpdateStatus.FORCE_UPDATE) {
        com.example.ui.components.ForceUpdateScreen(
            currentVersionName = com.example.BuildConfig.VERSION_NAME,
            currentVersionCode = com.example.BuildConfig.VERSION_CODE,
            config = releaseConfig,
            isChecking = state.isCheckingForUpdate,
            onOpenUpdateUrl = {
                com.example.version.AppReleaseNotesCatalog.launchUpdateUrl(context, releaseConfig.updateUrl)
            },
            onRetryCheck = { viewModel.checkForAppUpdate() }
        )
        return
    }

    // Biometric lock gate
    if (state.isAppLockedByBiometric) {
        LaunchedEffect(Unit) {
            BiometricAuthHelper.authenticate(
                activity = activity,
                title = "Unlock VaultLedger",
                subtitle = "Verify your identity to unlock your private finances",
                onSuccess = {
                    biometricError = null
                    viewModel.unlockBiometricSession()
                },
                onError = { msg -> biometricError = msg }
            )
        }
        BiometricLockScreen(
            displayName = state.displayName,
            errorMessage = biometricError,
            onUnlockClick = {
                BiometricAuthHelper.authenticate(
                    activity = activity,
                    title = "Unlock VaultLedger",
                    subtitle = "Verify your identity to unlock your private finances",
                    onSuccess = {
                        biometricError = null
                        viewModel.unlockBiometricSession()
                    },
                    onError = { msg -> biometricError = msg }
                )
            },
            onSignOutClick = onSignedOut
        )
        return
    }

    // Full-screen Real-Time E2EE Friend Chat overlay
    if (activeChatState.isOpen) {
        val activeCurrency = state.profile?.currencyCode ?: "INR"
        val friendBalance = state.friendNetBalances.firstOrNull {
            it.friendUid == activeChatState.friendUid
        }
        val matchingLedgers = state.sharedLedgers.filter {
            activeChatState.friendUid in it.memberUids
        }
        ChatScreen(
            viewerUid = state.uid,
            activeState = activeChatState,
            hubState = chatHubState,
            currencyCode = activeCurrency,
            defaultUpiId = state.defaultUpiId,
            allRegisteredFriends = friendsState.registeredFriends,
            allSplits = state.splitExpenses,
            friendNetBalance = friendBalance,
            matchingLedgers = matchingLedgers,
            onBack = { chatViewModel.closeActiveConversation() },
            onComposerTextChanged = { chatViewModel.onComposerTextChanged(it) },
            onSendText = { chatViewModel.sendTextMessage(it) },
            onReply = { chatViewModel.startReplyingTo(it) },
            onEditMessage = { chatViewModel.startEditingMessage(it) },
            onDeleteMessage = { chatViewModel.deleteOwnMessage(it) },
            onTogglePin = { chatViewModel.togglePinMessage(it) },
            onCancelReplyOrEdit = { chatViewModel.cancelReplyOrEdit() },
            onSetSearchOpen = { chatViewModel.setSearchOpen(it) },
            onSetSearchQuery = { chatViewModel.setSearchQuery(it) },
            onLoadMoreMessages = { chatViewModel.loadMoreMessages() },
            onToggleMute = { chatViewModel.toggleMuteConversation() },
            onRotateKey = { chatViewModel.rotateConversationKey() },
            onToggleOnlineStatus = { chatViewModel.setShowOnlineStatus(it) },
            onToggleLastSeen = { chatViewModel.setShowLastSeen(it) },
            onToggleChatNotifications = { chatViewModel.setChatNotificationsEnabled(it) },
            onLaunchUpiPayment = { amountCents, currency, recipientUpiId, note, splitId ->
                viewModel.suppressNextAutoLock()
                val launchResult = com.example.splits.UpiPaymentHelper.launchUpiPayment(
                    context = context,
                    payerUpiId = recipientUpiId,
                    payerName = activeChatState.friendName,
                    amountMinorUnits = amountCents,
                    currencyCode = currency,
                    transactionNote = note.ifBlank { "VaultLedger Payment" }
                )
                launchResult.onSuccess {
                    chatViewModel.recordUpiPaymentIntentLaunched(
                        amountCents = amountCents,
                        currencyCode = currency,
                        recipientUpiId = recipientUpiId,
                        note = note,
                        referenceSplitId = splitId
                    )
                }.onFailure { err ->
                    viewModel.reportSplitPaymentFeedback(
                        message = err.localizedMessage ?: "Unable to open UPI app.",
                        isError = true
                    )
                }
            },
            onSendPaymentRequest = { amountCents, description, dueAtMs, payerUpiId ->
                chatViewModel.sendPaymentRequest(
                    amountCents = amountCents,
                    currencyCode = activeCurrency,
                    description = description,
                    dueAtMs = dueAtMs,
                    payerUpiId = payerUpiId
                )
            },
            onCreateSplitFromChat = { title, note, totalCents, selectedFriends, splitType, payerShare, customShares, payerUpi ->
                chatViewModel.createBillSplitFromChat(
                    title = title,
                    note = note,
                    categoryId = "other",
                    currencyCode = activeCurrency,
                    totalAmountCents = totalCents,
                    selectedFriends = selectedFriends,
                    splitType = splitType,
                    payerShareCents = payerShare,
                    customFriendSharesCents = customShares,
                    payerUpiId = payerUpi
                )
            },
            onClaimPaid = { splitId -> chatViewModel.claimPaymentPaid(splitId) },
            onConfirmPaid = { splitId, debtorUid, amountCents, currency, description ->
                chatViewModel.confirmPaymentReceived(splitId, debtorUid, amountCents, currency, description)
            },
            onDeclineClaim = { splitId, debtorUid -> chatViewModel.declinePaymentClaim(splitId, debtorUid) },
            onDeclineRequest = { msg -> chatViewModel.declinePaymentRequestMessage(msg) },
            onSettleAll = { summary -> chatViewModel.settleAllWithFriend(summary) },
            onClaimAllPaid = { summary -> chatViewModel.claimAllWithFriend(summary) },
            onViewSplitDetails = {
                chatViewModel.closeActiveConversation()
                friendsViewModel.selectSection(FriendsHubSection.SPLITS)
                viewModel.selectTab(VaultTab.FRIENDS)
            },
            onOpenLendingLedger = { ledgerId ->
                chatViewModel.closeActiveConversation()
                friendsViewModel.selectSection(FriendsHubSection.LENDING)
                viewModel.selectTab(VaultTab.FRIENDS)
                viewModel.selectLedger(ledgerId)
            },
            onClearMessages = { chatViewModel.clearMessages() },
            onSendImage = { fullBytes, thumbBytes, caption ->
                chatViewModel.sendEncryptedImageMessage(fullBytes, caption, thumbBytes)
            },
            onLoadImageBytes = { payload ->
                chatViewModel.loadDecryptedImageBytes(payload)
            },
            onScanReceiptImage = { jpegBytes ->
                val receiptsDir = File(context.cacheDir, "receipts").apply { mkdirs() }
                val tempFile = File(receiptsDir, "chat_receipt_${System.currentTimeMillis()}.jpg")
                runCatching { tempFile.writeBytes(jpegBytes) }
                    .onSuccess {
                        val tempUri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            tempFile
                        )
                        chatViewModel.closeActiveConversation()
                        viewModel.selectTab(VaultTab.OVERVIEW)
                        viewModel.scanReceiptImage(tempUri)
                    }
                    .onFailure {
                        viewModel.reportSplitPaymentFeedback(
                            message = "Unable to prepare receipt image for scanning.",
                            isError = true
                        )
                    }
            },
            onToggleReaction = { message, emoji ->
                chatViewModel.toggleReaction(message, emoji)
            },
            onLogPaymentToLedger = { message, amountCents, description, isIncoming ->
                viewModel.logChatPaymentToLedger(
                    amountCents = amountCents,
                    description = description,
                    isIncoming = isIncoming,
                    friendName = activeChatState.friendName
                )
                chatViewModel.markMessageLoggedToLedger(message.messageId)
            }
        )
        return
    }

    // Return to Overview tab on Back press from secondary tabs
    if (state.currentTab != VaultTab.OVERVIEW) {
        BackHandler { viewModel.selectTab(VaultTab.OVERVIEW) }
    }

    val navItems = remember {
        listOf(
            VaultNavItem(
                tab = VaultTab.OVERVIEW,
                label = "Overview",
                selectedIcon = Icons.Filled.AccountBalanceWallet,
                unselectedIcon = Icons.Outlined.AccountBalanceWallet
            ),
            VaultNavItem(
                tab = VaultTab.ANALYTICS,
                label = "Analytics",
                selectedIcon = Icons.Filled.PieChart,
                unselectedIcon = Icons.Outlined.PieChart
            ),
            VaultNavItem(
                tab = VaultTab.FRIENDS,
                label = "Friends",
                selectedIcon = Icons.Filled.Group,
                unselectedIcon = Icons.Outlined.Group
            ),
            VaultNavItem(
                tab = VaultTab.VAULT,
                label = "Vault",
                selectedIcon = Icons.Filled.Shield,
                unselectedIcon = Icons.Outlined.Shield
            )
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val shellMetrics = remember(maxWidth, maxHeight, density.fontScale) {
            VaultResponsiveMetrics.fromConstraints(
                maxWidth = maxWidth,
                maxHeight = maxHeight,
                fontScale = density.fontScale
            )
        }
        val useNavRail = shellMetrics.useNavigationRail
        val vaultColors = VaultTheme.colors

        CompositionLocalProvider(LocalVaultResponsiveMetrics provides shellMetrics) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing.only(
                    if (useNavRail) {
                        WindowInsetsSides.Top + WindowInsetsSides.Bottom
                    } else {
                        WindowInsetsSides.Horizontal + WindowInsetsSides.Top + WindowInsetsSides.Bottom
                    }
                ),
                topBar = {
                    Column {
                        CenterAlignedTopAppBar(
                            windowInsets = TopAppBarDefaults.windowInsets.union(
                                WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)
                            ),
                            colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background,
                                scrolledContainerColor = MaterialTheme.colorScheme.surface
                            ),
                            title = {
                                if (state.currentTab == VaultTab.OVERVIEW) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Surface(
                                            modifier = Modifier.size(28.dp),
                                            shape = RoundedCornerShape(9.dp),
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            border = BorderStroke(
                                                1.dp,
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                            )
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    imageVector = Icons.Filled.Shield,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        Text(
                                            text = "VaultLedger",
                                            style = MaterialTheme.typography.titleLarge,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                } else {
                                    Text(
                                        text = when (state.currentTab) {
                                            VaultTab.OVERVIEW -> "VaultLedger"
                                            VaultTab.ANALYTICS -> "Analytics"
                                            VaultTab.FRIENDS -> "Friends & Splits"
                                            VaultTab.VAULT -> "Vault & Security"
                                        },
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        )
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = vaultColors.borderSubtle.copy(alpha = 0.7f)
                        )
                    }
                },
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    VaultMotionSnackbar(snackbarData = data)
                }
            },
            floatingActionButton = {
                if (state.currentTab == VaultTab.OVERVIEW) {
                    FloatingActionButton(
                        onClick = { showExpenseSheet = true },
                        shape = RoundedCornerShape(16.dp),
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        elevation = FloatingActionButtonDefaults.elevation(
                            defaultElevation = 4.dp,
                            pressedElevation = 6.dp
                        ),
                        modifier = Modifier.testTag("fab_add_expense")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Log new expense")
                    }
                }
            },
            bottomBar = {
                if (!useNavRail) {
                    Column {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = vaultColors.borderSubtle
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            windowInsets = NavigationBarDefaults.windowInsets
                        ) {
                            val friendsAlertBadgeCount = friendsState.incomingPendingCount +
                                state.splitsIOwe.size +
                                chatHubState.totalUnreadCount
                            val navItemColors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            navItems.forEach { item ->
                                val isSelected = state.currentTab == item.tab
                                NavigationBarItem(
                                    selected = isSelected,
                                    onClick = {
                                        viewModel.selectTab(item.tab)
                                        if (item.tab == VaultTab.FRIENDS) {
                                            friendsViewModel.onAppForegrounded()
                                        }
                                    },
                                    alwaysShowLabel = true,
                                    colors = navItemColors,
                                    icon = {
                                        if (item.tab == VaultTab.FRIENDS && friendsAlertBadgeCount > 0) {
                                            BadgedBox(
                                                badge = {
                                                    Badge(
                                                        containerColor = MaterialTheme.colorScheme.error,
                                                        contentColor = MaterialTheme.colorScheme.onError
                                                    ) {
                                                        Text(friendsAlertBadgeCount.coerceAtMost(99).toString())
                                                    }
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                                    contentDescription = item.label
                                                )
                                            }
                                        } else {
                                            Icon(
                                                imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                                contentDescription = item.label
                                            )
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = item.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag("nav_tab_${item.tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    val friendsAlertBadgeCount = friendsState.incomingPendingCount +
                        state.splitsIOwe.size +
                        chatHubState.totalUnreadCount
                    val railColors = NavigationRailItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = NavigationRailDefaults.windowInsets.union(
                            WindowInsets.displayCutout.only(WindowInsetsSides.Start)
                        ),
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            navItems.forEach { item ->
                                val isSelected = state.currentTab == item.tab
                                NavigationRailItem(
                                    selected = isSelected,
                                    onClick = {
                                        viewModel.selectTab(item.tab)
                                        if (item.tab == VaultTab.FRIENDS) {
                                            friendsViewModel.onAppForegrounded()
                                        }
                                    },
                                    alwaysShowLabel = true,
                                    colors = railColors,
                                    icon = {
                                        if (item.tab == VaultTab.FRIENDS && friendsAlertBadgeCount > 0) {
                                            BadgedBox(
                                                badge = {
                                                    Badge(
                                                        containerColor = MaterialTheme.colorScheme.error,
                                                        contentColor = MaterialTheme.colorScheme.onError
                                                    ) {
                                                        Text(friendsAlertBadgeCount.coerceAtMost(99).toString())
                                                    }
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                                    contentDescription = item.label
                                                )
                                            }
                                        } else {
                                            Icon(
                                                imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                                contentDescription = item.label
                                            )
                                        }
                                    },
                                    label = {
                                        Text(
                                            text = item.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    },
                                    modifier = Modifier.testTag("nav_tab_${item.tab.name.lowercase()}")
                                )
                            }
                        }
                    }
                    VerticalDivider(
                        thickness = 1.dp,
                        color = vaultColors.borderSubtle
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(
                            if (useNavRail) {
                                Modifier.windowInsetsPadding(
                                    WindowInsets.displayCutout.only(WindowInsetsSides.End)
                                )
                            } else {
                                Modifier
                            }
                        )
                        .imePadding(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = shellMetrics.maxContentWidth)
                            .fillMaxSize()
                    ) {
                        SyncStatusBanner(
                            syncStatus = if (state.currentTab == VaultTab.FRIENDS) {
                                friendsState.syncStatus
                            } else {
                                state.syncStatus
                            },
                            onRetryClick = {
                                viewModel.retrySync()
                                friendsViewModel.retrySync()
                            },
                            onRefreshSessionClick = {
                                viewModel.refreshSessionAndRetrySync()
                                friendsViewModel.retrySync()
                            },
                            onSignOutAndReauthClick = {
                                onSignedOut()
                            }
                        )
                        AnimatedContent(
                            targetState = state.currentTab,
                            transitionSpec = {
                                fadeIn(animationSpec = tween(180)) togetherWith
                                    fadeOut(animationSpec = tween(120))
                            },
                            label = "vault_tab_transition",
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                        ) { activeTab ->
                            when (activeTab) {
                                VaultTab.OVERVIEW -> OverviewScreen(
                                    state = state,
                                    onAddExpenseClick = {
                                        editingExpense = null
                                        showExpenseSheet = true
                                    },
                                    onScanReceiptClick = {
                                        editingExpense = null
                                        showExpenseSheet = true
                                        launchPhotoPickerScan()
                                    },
                                    onEditBudgetClick = { showBudgetDialog = true },
                                    onSelectCategoryFilter = { viewModel.selectCategoryFilter(it) },
                                    onSearchQueryChange = { viewModel.setTransactionSearchQuery(it) },
                                    onEditExpense = { exp ->
                                        editingExpense = exp
                                        showExpenseSheet = true
                                    },
                                    onDeleteExpense = { exp ->
                                        viewModel.requestSensitiveAction(SensitiveAction.DeleteExpense(exp))
                                    },
                                    onAddRecurringBill = {
                                        editingRecurringBill = null
                                        showRecurringBillDialog = true
                                    },
                                    onEditRecurringBill = { bill ->
                                        editingRecurringBill = bill
                                        showRecurringBillDialog = true
                                    },
                                    onLogRecurringBillNow = { bill ->
                                        viewModel.logRecurringBillNow(bill)
                                    },
                                    onToggleRecurringBillActive = { bill, active ->
                                        viewModel.toggleRecurringBillActive(bill, active)
                                    },
                                    onDeleteRecurringBill = { bill ->
                                        viewModel.deleteRecurringBill(bill)
                                    },
                                    onOpenFriendsTab = { viewModel.selectTab(VaultTab.FRIENDS) },
                                    onOpenSplitsTab = {
                                        friendsViewModel.selectSection(FriendsHubSection.SPLITS)
                                        viewModel.selectTab(VaultTab.FRIENDS)
                                    },
                                    onOpenVaultTab = { viewModel.selectTab(VaultTab.VAULT) },
                                    onRetrySync = { viewModel.retrySync() },
                                    onLoadMoreExpenses = { viewModel.loadMoreExpenses() },
                                    onLogIncomeClick = {
                                        editingIncome = null
                                        showIncomeDialog = true
                                    },
                                    onAddAccountClick = {
                                        editingAccount = null
                                        showAccountDialog = true
                                    },
                                    onEditAccount = { acc ->
                                        editingAccount = acc
                                        showAccountDialog = true
                                    },
                                    onEditIncome = { inc ->
                                        editingIncome = inc
                                        showIncomeDialog = true
                                    },
                                    onDeleteIncome = { inc -> viewModel.deleteIncome(inc) },
                                    onAddGoalClick = {
                                        editingGoal = null
                                        showGoalDialog = true
                                    },
                                    onContributeGoal = { goal -> contributingGoal = goal },
                                    onEditGoal = { goal ->
                                        editingGoal = goal
                                        showGoalDialog = true
                                    },
                                    onDeleteGoal = { goal -> viewModel.deleteSavingsGoal(goal) },
                                    onParseNlEntry = { rawText -> viewModel.parseNaturalLanguageEntry(rawText) },
                                    onConfirmNlDraft = { draft -> viewModel.confirmNaturalLanguageDraft(draft) },
                                    onDismissNlDraft = { viewModel.dismissNaturalLanguageDraft() },
                                    onOpenCsvImport = { launchCsvImportPicker() },
                                    onOpenFxConverter = { showFxConverterDialog = true }
                                )

                            VaultTab.ANALYTICS -> AnalyticsScreen(
                                state = state,
                                onPreviousMonth = { viewModel.shiftMonth(-1) },
                                onNextMonth = { viewModel.shiftMonth(1) },
                                onExportReport = { format ->
                                    viewModel.requestSensitiveAction(SensitiveAction.ExportMonthlyReport(format))
                                },
                                onAddCategory = { showNewCategoryDialog = true },
                                onEditCategory = { cat -> editingCategory = cat },
                                onDeleteCategory = { cat ->
                                    viewModel.requestSensitiveAction(SensitiveAction.DeleteCategory(cat))
                                },
                                onAnalyzeWithAi = { viewModel.analyzeFinancesWithAi() },
                                onOpenCsvImport = { launchCsvImportPicker() },
                                onOpenFxConverter = { showFxConverterDialog = true },
                                onEditExpense = { exp ->
                                    editingExpense = exp
                                    showExpenseSheet = true
                                },
                                onConfirmRecurringBill = { bill ->
                                    viewModel.logRecurringBillNow(bill)
                                }
                            )

                            VaultTab.FRIENDS -> FriendsHubScreen(
                                friendsState = friendsState,
                                vaultState = state,
                                onSelectSection = { friendsViewModel.selectSection(it) },
                                onSetSearchMode = { friendsViewModel.setSearchMode(it) },
                                onSearchQueryChange = { friendsViewModel.onSearchQueryChanged(it) },
                                onClearSearch = { friendsViewModel.clearSearch() },
                                onSubmitUsernameSearch = { friendsViewModel.submitUsernameSearch() },
                                onSubmitEmailSearch = { friendsViewModel.submitEmailSearch() },
                                onSendFriendRequest = { friendsViewModel.sendFriendRequest(it) },
                                onAcceptFriendRequest = { friendsViewModel.acceptFriendRequest(it) },
                                onRejectFriendRequest = { friendsViewModel.rejectFriendRequest(it) },
                                onCancelFriendRequest = { friendsViewModel.cancelFriendRequest(it) },
                                onRemoveFriend = { friendsViewModel.removeFriend(it) },
                                onAddManualContact = { name, phone, dial, note ->
                                    friendsViewModel.addManualContact(name, phone, dial, note)
                                },
                                onEditManualContact = { id, name, phone, dial, note ->
                                    friendsViewModel.editManualContact(id, name, phone, dial, note)
                                },
                                onDeleteManualContact = { friendsViewModel.deleteManualContact(it) },
                                onInviteContactViaSms = { friendsViewModel.prepareSmsInvitation(it) },
                                onRedeemInviteLink = { friendsViewModel.redeemInviteLink(it) },
                                onLinkManualContact = { contact, target ->
                                    friendsViewModel.linkManualContactToRegisteredAccount(contact, target)
                                },
                                onSaveDiscoverySettings = { discoverable ->
                                    friendsViewModel.updateDiscoverySettings(discoverable)
                                },
                                onClaimUsername = { friendsViewModel.claimOrRenameUsername(it) },
                                onReleaseUsername = { friendsViewModel.releaseUsername() },
                                onMarkSplitPaid = { splitId, targetUid ->
                                    viewModel.markSplitParticipantPaid(splitId, targetUid)
                                },
                                onRemindSplitParticipant = { splitId, targetUid ->
                                    viewModel.remindSplitParticipant(splitId, targetUid)
                                },
                                onClaimSplitPaid = { splitId, claimNote ->
                                    viewModel.claimSplitPaid(splitId, claimNote)
                                },
                                onDeclineSplitClaim = { splitId, targetUid ->
                                    viewModel.declineSplitPaymentClaim(splitId, targetUid)
                                },
                                onPayViaUpi = { split, amountCents, overrideUpiId ->
                                    viewModel.suppressNextAutoLock()
                                    val launchResult = com.example.splits.UpiPaymentHelper.launchUpiPayment(
                                        context = context,
                                        payerUpiId = overrideUpiId,
                                        payerName = split.payerName,
                                        amountMinorUnits = amountCents,
                                        currencyCode = split.currencyCode,
                                        transactionNote = "VaultLedger ${split.title}"
                                    )
                                    launchResult.onFailure { err ->
                                        viewModel.reportSplitPaymentFeedback(
                                            message = err.localizedMessage ?: "Unable to open UPI app.",
                                            isError = true
                                        )
                                    }
                                },
                                onSettleAllForFriend = { summary ->
                                    viewModel.settleAllSplitsForFriend(summary)
                                },
                                onClaimAllForFriend = { summary, claimNote ->
                                    viewModel.claimAllSplitsPaidForFriend(summary, claimNote)
                                },
                                onPayFriendNetViaUpi = { summary, amountCents, overrideUpiId ->
                                    viewModel.suppressNextAutoLock()
                                    val launchResult = com.example.splits.UpiPaymentHelper.launchUpiPayment(
                                        context = context,
                                        payerUpiId = overrideUpiId,
                                        payerName = summary.friendName,
                                        amountMinorUnits = amountCents,
                                        currencyCode = summary.currencyCode,
                                        transactionNote = "VaultLedger Settle All (${summary.totalOpenBillCount} bills)"
                                    )
                                    launchResult.onFailure { err ->
                                        viewModel.reportSplitPaymentFeedback(
                                            message = err.localizedMessage ?: "Unable to open UPI app.",
                                            isError = true
                                        )
                                    }
                                },
                                onSelectLedger = { viewModel.selectLedger(it) },
                                onCreateLedger = { title, friend, days ->
                                    viewModel.createSharedLedger(title, friend, days)
                                },
                                onJoinLedger = { code -> viewModel.joinSharedLedger(code) },
                                onRecordActivity = { ledger, type, cents, note ->
                                    viewModel.recordLendOrBorrow(ledger, type, cents, note)
                                },
                                onRequestSettle = { ledger, cents, note ->
                                    viewModel.requestSensitiveAction(
                                        SensitiveAction.SettleLedger(ledger, cents, note)
                                    )
                                },
                                onUpdateReminderCadence = { ledger, days ->
                                    viewModel.updateReminderCadence(ledger, days)
                                },
                                onArchiveLedger = { ledger ->
                                    viewModel.requestSensitiveAction(SensitiveAction.ArchiveLedger(ledger))
                                },
                                onShareText = { sharePlainText(it) },
                                chatHubState = chatHubState,
                                onOpenChat = { friendUid, friendName, friendUsername ->
                                    chatViewModel.openConversationWithFriend(
                                        friendUid = friendUid,
                                        friendName = friendName,
                                        friendUsername = friendUsername
                                    )
                                },
                                onSelectGroupSpace = { groupId -> viewModel.selectGroupSpace(groupId) },
                                onCreateGroupSpace = { name, desc, members ->
                                    viewModel.createGroupSpace(
                                        name = name,
                                        description = desc,
                                        members = members,
                                        memberUpiIds = chatHubState.upiIdsByFriendUid
                                    )
                                },
                                onAddGroupExpense = { group, paidByUid, paidByName, title, cents, shareByUid, isSettlement, note, settlementStatus ->
                                    viewModel.addGroupExpense(
                                        group = group,
                                        paidByUid = paidByUid,
                                        paidByName = paidByName,
                                        title = title,
                                        amountCents = cents,
                                        shareByUid = shareByUid,
                                        isSettlement = isSettlement,
                                        note = note,
                                        settlementStatus = settlementStatus
                                    )
                                },
                                onUpdateGroupMetadata = { groupId, name, desc, archived ->
                                    viewModel.updateGroupMetadata(groupId, name, desc, archived)
                                },
                                onUpdateGroupMembers = { groupId, uids, names, upis ->
                                    viewModel.updateGroupMembers(groupId, uids, names, upis)
                                },
                                onLeaveGroupSpace = { group ->
                                    viewModel.leaveGroupSpace(group)
                                },
                                onDecideGroupSettlement = { group, expense, accept ->
                                    viewModel.decideGroupSettlement(group, expense, accept)
                                },
                                onReverseGroupExpense = { group, expense, note ->
                                    viewModel.reverseGroupExpense(group, expense, note)
                                },
                                onHydrateFriendProfile = { friendUid ->
                                    friendsViewModel.hydrateFriendProfile(friendUid, forceRefresh = true)
                                },
                                onLaunchGroupTransferUpi = { group, transfer ->
                                    val payeeUpi = group.memberUpiIds[transfer.toUid]
                                        ?: chatHubState.upiIdsByFriendUid[transfer.toUid].orEmpty()
                                    if (payeeUpi.isBlank()) {
                                        viewModel.reportSplitPaymentFeedback(
                                            message = "No saved UPI ID for ${transfer.toName}. Ask them to save their UPI ID in Vault settings, or pay via Chat.",
                                            isError = true
                                        )
                                    } else {
                                        viewModel.suppressNextAutoLock()
                                        com.example.splits.UpiPaymentHelper.launchUpiPayment(
                                            context = context,
                                            payerUpiId = payeeUpi,
                                            payerName = transfer.toName,
                                            amountMinorUnits = transfer.amountCents,
                                            currencyCode = group.currencyCode,
                                            transactionNote = "VaultLedger Group: ${group.name}"
                                        ).onFailure { err ->
                                            viewModel.reportSplitPaymentFeedback(
                                                message = err.localizedMessage ?: "Unable to open UPI app.",
                                                isError = true
                                            )
                                        }
                                    }
                                }
                            )

                            VaultTab.VAULT -> VaultSecurityScreen(
                                state = state,
                                totpManager = viewModel.totpManager,
                                biometricCapability = BiometricAuthHelper.checkCapability(context),
                                notificationsEnabled = hasNotificationPermission,
                                onSetThemeMode = { viewModel.setThemeMode(it) },
                                onToggleBiometric = { wantEnable ->
                                    val profile = state.profile ?: return@VaultSecurityScreen
                                    if (wantEnable) {
                                        viewModel.suppressNextAutoLock()
                                        BiometricAuthHelper.authenticate(
                                            activity = activity,
                                            title = "Enable Biometric Vault Lock",
                                            subtitle = "Verify your identity to protect VaultLedger",
                                            onSuccess = { viewModel.enableBiometricLock() },
                                            onError = { msg -> viewModel.reportBiometricError(msg) }
                                        )
                                    } else {
                                        viewModel.requestSensitiveAction(
                                            SensitiveAction.DisableBiometricLock(profile)
                                        )
                                    }
                                },
                                onLockVaultNow = { viewModel.lockVaultNow() },
                                onEnableTwoFactor = { code -> viewModel.enableTwoFactorWithCode(code) },
                                onRequestDisableTwoFactor = {
                                    state.profile?.let { profile ->
                                        viewModel.requestSensitiveAction(
                                            SensitiveAction.DisableTwoFactor(profile)
                                        )
                                    }
                                },
                                onBackupKeyWithPassphrase = { viewModel.backupVaultKeyWithPassphrase(it) },
                                onRestoreKeyWithPassphrase = { viewModel.restoreVaultKeyWithPassphrase(it) },
                                onRequestRevealRecoveryKey = {
                                    viewModel.requestSensitiveAction(SensitiveAction.RevealRecoveryKey)
                                },
                                onDismissRecoveryKey = { viewModel.dismissRecoveryKey() },
                                onImportRecoveryKey = { viewModel.importHexRecoveryKey(it) },
                                onRequestNotificationPermission = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        viewModel.suppressNextAutoLock()
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                },
                                onToggleBackgroundReminders = { enabled ->
                                    if (enabled && !hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        viewModel.suppressNextAutoLock()
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    viewModel.setBackgroundRemindersEnabled(enabled)
                                },
                                onSetReminderIntervalHours = { hours ->
                                    viewModel.setBackgroundReminderIntervalHours(hours)
                                },
                                onCheckRemindersNow = {
                                    if (!hasNotificationPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        viewModel.suppressNextAutoLock()
                                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                    viewModel.checkDueRemindersNow()
                                },
                                onSaveDefaultUpiId = { upi ->
                                    viewModel.saveDefaultUpiId(upi)
                                },
                                onToggleWidgetShowAmounts = { show ->
                                    viewModel.setWidgetShowAmounts(show)
                                },
                                onCheckForUpdates = {
                                    viewModel.checkForAppUpdate()
                                },
                                onOpenUpdateUrl = {
                                    val url = state.appReleaseConfig?.updateUrl
                                        ?: com.example.version.AppReleaseConfig.DEFAULT_UPDATE_URL
                                    com.example.version.AppReleaseNotesCatalog.launchUpdateUrl(context, url)
                                },
                                onShowWhatsNew = {
                                    viewModel.openWhatsNewDialog()
                                },
                                onRequestSignOut = {
                                    viewModel.requestSensitiveAction(SensitiveAction.SignOut)
                                }
                            )
                            }
                        }
                    }
                }
            }
        }
        }
    }

    val activeCurrency = state.profile?.currencyCode ?: "USD"

    if (showExpenseSheet) {
        ExpenseEntryBottomSheet(
            categories = state.categories,
            currencyCode = activeCurrency,
            isScanningReceipt = state.isScanningReceipt,
            isSubmitting = state.isSubmittingExpense,
            scannedDraft = state.scannedReceiptDraft,
            editingExpense = editingExpense,
            registeredFriends = friendsState.registeredFriends,
            defaultUpiId = state.defaultUpiId,
            onDismiss = {
                showExpenseSheet = false
                editingExpense = null
                viewModel.clearScannedDraft()
            },
            onCaptureReceiptCamera = { launchCameraScan() },
            onPickReceiptPhoto = { launchPhotoPickerScan() },
            onUpdateExpense = { existing, catId, merchant, cents, note, method, occurredAt ->
                showExpenseSheet = false
                editingExpense = null
                viewModel.updateExpense(
                    existing = existing,
                    categoryId = catId,
                    merchant = merchant,
                    amountCents = cents,
                    note = note,
                    paymentMethod = method,
                    occurredAtMs = occurredAt
                )
            },
            onSaveExpense = { catId, merchant, cents, note, method, occurredAt, scanned, items, splitFriends, splitType, payerShareCents, customFriendShares, payerUpiId ->
                showExpenseSheet = false
                editingExpense = null
                viewModel.addExpense(
                    categoryId = catId,
                    merchant = merchant,
                    amountCents = cents,
                    note = note,
                    paymentMethod = method,
                    occurredAtMs = occurredAt,
                    receiptScanned = scanned,
                    receiptItems = items,
                    splitWithFriends = splitFriends,
                    splitType = splitType,
                    payerShareCents = payerShareCents,
                    customFriendSharesCents = customFriendShares,
                    payerUpiId = payerUpiId
                )
            }
        )
    }

    if (showRecurringBillDialog || editingRecurringBill != null) {
        RecurringBillEditorDialog(
            initial = editingRecurringBill,
            categories = state.categories,
            currencyCode = activeCurrency,
            onDismiss = {
                showRecurringBillDialog = false
                editingRecurringBill = null
            },
            onSave = { bill ->
                showRecurringBillDialog = false
                editingRecurringBill = null
                viewModel.saveRecurringBill(bill)
            }
        )
    }

    if (showBudgetDialog) {
        BudgetSettingsDialog(
            currentBudgetCents = state.profile?.monthlyBudgetCents ?: 250_000L,
            currentThresholdPct = state.profile?.budgetAlertThresholdPct ?: 80,
            currentCurrency = activeCurrency,
            onDismiss = { showBudgetDialog = false },
            onSave = { budgetCents, thresholdPct, currency ->
                showBudgetDialog = false
                viewModel.updateBudgetSettings(budgetCents, thresholdPct, currency)
            }
        )
    }

    if (showNewCategoryDialog || editingCategory != null) {
        CategoryEditorDialog(
            initial = editingCategory,
            currencyCode = activeCurrency,
            onDismiss = {
                showNewCategoryDialog = false
                editingCategory = null
            },
            onSave = { cat ->
                showNewCategoryDialog = false
                editingCategory = null
                viewModel.saveCategory(cat)
            }
        )
    }

    if (showAccountDialog || editingAccount != null) {
        AccountEditorDialog(
            initial = editingAccount,
            currencyCode = activeCurrency,
            onDismiss = {
                showAccountDialog = false
                editingAccount = null
            },
            onSave = { account ->
                showAccountDialog = false
                editingAccount = null
                viewModel.saveAccount(account)
            },
            onDelete = { account ->
                showAccountDialog = false
                editingAccount = null
                viewModel.deleteAccount(account)
            }
        )
    }

    if (showIncomeDialog || editingIncome != null) {
        IncomeEditorDialog(
            initial = editingIncome,
            accounts = state.accounts,
            currencyCode = activeCurrency,
            onDismiss = {
                showIncomeDialog = false
                editingIncome = null
            },
            onSave = { income ->
                showIncomeDialog = false
                editingIncome = null
                viewModel.saveIncome(income)
            }
        )
    }

    if (showGoalDialog || editingGoal != null) {
        SavingsGoalEditorDialog(
            initial = editingGoal,
            currencyCode = activeCurrency,
            onDismiss = {
                showGoalDialog = false
                editingGoal = null
            },
            onSave = { goal ->
                showGoalDialog = false
                editingGoal = null
                viewModel.saveSavingsGoal(goal)
            }
        )
    }

    contributingGoal?.let { goal ->
        ContributeToGoalDialog(
            goal = goal,
            currencyCode = activeCurrency,
            onDismiss = { contributingGoal = null },
            onContribute = { delta ->
                contributingGoal = null
                viewModel.contributeToSavingsGoal(goal, delta)
            }
        )
    }

    state.csvImportPreview?.let { preview ->
        CsvImportPreviewDialog(
            preview = preview,
            categories = state.categories,
            accounts = state.accounts,
            currencyCode = activeCurrency,
            isImporting = state.isImportingCsv,
            onDismiss = { viewModel.dismissCsvPreview() },
            onConfirmImport = { catId, accId ->
                viewModel.confirmCsvImport(catId, accId)
            }
        )
    }

    if (showFxConverterDialog) {
        MultiCurrencyConverterDialog(
            homeCurrencyCode = activeCurrency,
            customFxRates = state.customFxRates,
            onSaveCustomRate = { code, rate -> viewModel.saveCustomFxRate(code, rate) },
            onDismiss = { showFxConverterDialog = false }
        )
    }

    state.pendingSensitiveAction?.let { action ->
        TwoFactorChallengeDialog(
            action = action,
            uid = state.uid,
            totpManager = viewModel.totpManager,
            onDismiss = { viewModel.cancelSensitiveAction() },
            onVerify = { code -> viewModel.verifyAndExecuteSensitiveAction(code) }
        )
    }

    if (state.shouldShowBackupOnboarding && !showExpenseSheet && state.pendingSensitiveAction == null) {
        com.example.ui.components.KeyBackupOnboardingDialog(
            onSaveBackup = { passphrase ->
                viewModel.backupVaultKeyWithPassphrase(passphrase)
                viewModel.dismissBackupOnboarding()
            },
            onDismissForNow = {
                viewModel.dismissBackupOnboarding()
            }
        )
    } else if (state.showWhatsNewDialog && !showExpenseSheet && state.pendingSensitiveAction == null) {
        com.example.ui.components.WhatsNewDialog(
            versionName = com.example.BuildConfig.VERSION_NAME,
            versionCode = com.example.BuildConfig.VERSION_CODE,
            notes = com.example.version.AppReleaseNotesCatalog.highlightsFor(com.example.BuildConfig.VERSION_NAME),
            onDismiss = { viewModel.dismissWhatsNewDialog() }
        )
    } else if (state.shouldShowOptionalUpdateDialog && !showExpenseSheet && state.pendingSensitiveAction == null) {
        val cfg = state.appReleaseConfig
        if (cfg != null) {
            com.example.ui.components.OptionalUpdateDialog(
                currentVersionName = com.example.BuildConfig.VERSION_NAME,
                config = cfg,
                onUpdateNow = {
                    com.example.version.AppReleaseNotesCatalog.launchUpdateUrl(context, cfg.updateUrl)
                    viewModel.dismissOptionalUpdate()
                },
                onLater = { viewModel.dismissOptionalUpdate() }
            )
        }
    }
}

private fun createTempReceiptUri(context: android.content.Context): Uri {
    val receiptsDir = File(context.cacheDir, "receipts").apply { mkdirs() }
    val imageFile = File(receiptsDir, "receipt_${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(
        context,
        "${context.packageName}.fileprovider",
        imageFile
    )
}
