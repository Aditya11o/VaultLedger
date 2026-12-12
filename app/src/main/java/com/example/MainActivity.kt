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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
import com.example.auth.GoogleAuthHelper
import com.example.auth.GoogleSignInResult
import com.example.data.SpendingCategory
import com.example.firebase.configureAppCheck
import com.example.friends.SmsInvitationHelper
import com.example.security.BiometricAuthHelper
import com.example.security.LocalPreferencesStore
import com.example.ui.FriendsViewModel
import com.example.ui.SensitiveAction
import com.example.ui.VaultTab
import com.example.ui.VaultViewModel
import com.example.ui.components.SyncStatusBanner
import com.example.ui.components.TwoFactorChallengeDialog
import com.example.ui.screens.AnalyticsScreen
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.BiometricLockScreen
import com.example.ui.screens.BudgetSettingsDialog
import com.example.ui.screens.CategoryEditorDialog
import com.example.ui.screens.ExpenseEntryBottomSheet
import com.example.ui.screens.FriendsHubScreen
import com.example.ui.screens.OverviewScreen
import com.example.ui.screens.VaultSecurityScreen
import com.example.ui.theme.ThemeMode
import com.example.ui.theme.VaultLedgerTheme
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import kotlinx.coroutines.launch
import java.io.File

private data class VaultNavItem(
    val tab: VaultTab,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

class MainActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Must run before setContent, ViewModels, or Firebase API calls
        configureAppCheck(this, intent)
        enableEdgeToEdge()

        setContent {
            VaultLedgerRoot(activity = this)
        }
    }
}

@Composable
private fun VaultLedgerRoot(activity: FragmentActivity) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefsStore = remember { LocalPreferencesStore(context.applicationContext) }
    val globalThemeMode by prefsStore.themeModeFlow.collectAsStateWithLifecycle(initialValue = ThemeMode.DARK)

    var firebaseUser by remember { mutableStateOf<FirebaseUser?>(FirebaseAuth.getInstance().currentUser) }
    var isSigningIn by remember { mutableStateOf(false) }
    var authError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            firebaseUser = auth.currentUser
        }
        FirebaseAuth.getInstance().addAuthStateListener(listener)
        onDispose { FirebaseAuth.getInstance().removeAuthStateListener(listener) }
    }

    LaunchedEffect(Unit) {
        if (firebaseUser == null) {
            GoogleAuthHelper.attemptSilentSignIn(activity)?.let { user ->
                firebaseUser = user
            }
        }
    }

    VaultLedgerTheme(themeMode = globalThemeMode) {
        val activeUser = firebaseUser
        if (activeUser == null) {
            AuthScreen(
                isSigningIn = isSigningIn,
                errorMessage = authError,
                onGoogleSignInClick = {
                    scope.launch {
                        isSigningIn = true
                        authError = null
                        when (val res = GoogleAuthHelper.signInInteractive(activity)) {
                            is GoogleSignInResult.Success -> firebaseUser = res.user
                            GoogleSignInResult.Cancelled -> Unit
                            is GoogleSignInResult.Error -> authError = res.message
                        }
                        isSigningIn = false
                    }
                }
            )
        } else {
            // Recreate ViewModel & Firestore listeners cleanly whenever authenticated UID changes
            key(activeUser.uid) {
                val vm: VaultViewModel = viewModel(
                    key = activeUser.uid,
                    factory = VaultViewModel.Factory(
                        context = context.applicationContext,
                        uid = activeUser.uid,
                        displayName = activeUser.displayName ?: "Vault Member",
                        email = activeUser.email ?: ""
                    )
                )
                val friendsVm: FriendsViewModel = viewModel(
                    key = "friends_${activeUser.uid}",
                    factory = FriendsViewModel.Factory(
                        context = context.applicationContext,
                        uid = activeUser.uid,
                        displayName = activeUser.displayName ?: "Vault Member",
                        sharedKeyRevisionFlow = vm.keyRevisionState
                    )
                )
                AuthenticatedVaultShell(
                    activity = activity,
                    viewModel = vm,
                    friendsViewModel = friendsVm,
                    onSignedOut = {
                        scope.launch {
                            GoogleAuthHelper.signOut(context)
                            firebaseUser = null
                        }
                    }
                )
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
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val friendsState by friendsViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    DisposableEffect(lifecycleOwner, activity, viewModel, friendsViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> viewModel.onAppBackgrounded(activity.isChangingConfigurations)
                Lifecycle.Event.ON_START -> {
                    viewModel.onAppForegrounded()
                    friendsViewModel.onAppForegrounded()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var showExpenseSheet by remember { mutableStateOf(false) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<SpendingCategory?>(null) }
    var showNewCategoryDialog by remember { mutableStateOf(false) }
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
        if (success && uri != null) {
            showExpenseSheet = true
            viewModel.scanReceiptImage(uri)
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

    // Handle 2FA-approved monthly report export
    LaunchedEffect(state.exportReportText) {
        state.exportReportText?.let { report ->
            sharePlainText(report)
            viewModel.consumeExportReport()
        }
    }

    // Biometric lock gate
    if (state.isAppLockedByBiometric) {
        LaunchedEffect(Unit) {
            BiometricAuthHelper.authenticate(
                activity = activity,
                title = "Unlock VaultLedger",
                subtitle = "Authenticate to access your encrypted financial ledger",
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
                    subtitle = "Authenticate to access your encrypted financial ledger",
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
        val useNavRail = maxWidth >= 600.dp

        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.surface
                    ),
                    title = {
                        Text(
                            text = when (state.currentTab) {
                                VaultTab.OVERVIEW -> "VaultLedger"
                                VaultTab.ANALYTICS -> "Monthly Analytics"
                                VaultTab.FRIENDS -> "Friends & Lending"
                                VaultTab.VAULT -> "Security & Vault"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
            floatingActionButton = {
                if (state.currentTab == VaultTab.OVERVIEW) {
                    FloatingActionButton(
                        onClick = { showExpenseSheet = true },
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.testTag("fab_add_expense")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Log new expense")
                    }
                }
            },
            bottomBar = {
                if (!useNavRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        windowInsets = NavigationBarDefaults.windowInsets
                    ) {
                        navItems.forEach { item ->
                            val isSelected = state.currentTab == item.tab
                            NavigationBarItem(
                                selected = isSelected,
                                onClick = { viewModel.selectTab(item.tab) },
                                alwaysShowLabel = true,
                                icon = {
                                    Icon(
                                        imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.labelSmall,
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
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
                    ) {
                        navItems.forEach { item ->
                            val isSelected = state.currentTab == item.tab
                            NavigationRailItem(
                                selected = isSelected,
                                onClick = { viewModel.selectTab(item.tab) },
                                alwaysShowLabel = true,
                                icon = {
                                    Icon(
                                        imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = item.label,
                                        style = MaterialTheme.typography.labelSmall,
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

                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 680.dp)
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
                            }
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                        ) {
                            when (state.currentTab) {
                                VaultTab.OVERVIEW -> OverviewScreen(
                                    state = state,
                                    onAddExpenseClick = { showExpenseSheet = true },
                                    onScanReceiptClick = {
                                        showExpenseSheet = true
                                        launchPhotoPickerScan()
                                    },
                                    onEditBudgetClick = { showBudgetDialog = true },
                                    onSelectCategoryFilter = { viewModel.selectCategoryFilter(it) },
                                    onDeleteExpense = { exp ->
                                        viewModel.requestSensitiveAction(SensitiveAction.DeleteExpense(exp))
                                    },
                                    onOpenFriendsTab = { viewModel.selectTab(VaultTab.FRIENDS) },
                                    onOpenVaultTab = { viewModel.selectTab(VaultTab.VAULT) },
                                    onRetrySync = { viewModel.retrySync() },
                                    onLoadMoreExpenses = { viewModel.loadMoreExpenses() }
                                )

                            VaultTab.ANALYTICS -> AnalyticsScreen(
                                state = state,
                                onPreviousMonth = { viewModel.shiftMonth(-1) },
                                onNextMonth = { viewModel.shiftMonth(1) },
                                onExportReport = {
                                    viewModel.requestSensitiveAction(SensitiveAction.ExportMonthlyReport)
                                },
                                onAddCategory = { showNewCategoryDialog = true },
                                onEditCategory = { cat -> editingCategory = cat },
                                onDeleteCategory = { cat ->
                                    viewModel.requestSensitiveAction(SensitiveAction.DeleteCategory(cat))
                                }
                            )

                            VaultTab.FRIENDS -> FriendsHubScreen(
                                friendsState = friendsState,
                                vaultState = state,
                                onSelectSection = { friendsViewModel.selectSection(it) },
                                onSetSearchMode = { friendsViewModel.setSearchMode(it) },
                                onSetDialCode = { friendsViewModel.setDialCode(it) },
                                onSearchQueryChange = { friendsViewModel.onSearchQueryChanged(it) },
                                onClearSearch = { friendsViewModel.clearSearch() },
                                onSubmitMobileSearch = { friendsViewModel.submitMobileSearch() },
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
                                onSaveDiscoverySettings = { discoverable, phoneDiscoverable ->
                                    friendsViewModel.updateDiscoverySettings(discoverable, phoneDiscoverable)
                                },
                                onStartPhoneVerification = { rawPhone, dialCode ->
                                    viewModel.suppressNextAutoLock()
                                    friendsViewModel.startPhoneVerification(activity, rawPhone, dialCode)
                                },
                                onSubmitPhoneOtp = { friendsViewModel.submitPhoneOtpCode(it) },
                                onResetPhoneVerification = { friendsViewModel.resetPhoneVerificationFlow() },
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
                                onShareText = { sharePlainText(it) }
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

    val activeCurrency = state.profile?.currencyCode ?: "USD"

    if (showExpenseSheet) {
        ExpenseEntryBottomSheet(
            categories = state.categories,
            currencyCode = activeCurrency,
            isScanningReceipt = state.isScanningReceipt,
            isSubmitting = state.isSubmittingExpense,
            scannedDraft = state.scannedReceiptDraft,
            onDismiss = {
                showExpenseSheet = false
                viewModel.clearScannedDraft()
            },
            onCaptureReceiptCamera = { launchCameraScan() },
            onPickReceiptPhoto = { launchPhotoPickerScan() },
            onSaveExpense = { catId, merchant, cents, note, method, occurredAt, scanned, items ->
                showExpenseSheet = false
                viewModel.addExpense(catId, merchant, cents, note, method, occurredAt, scanned, items)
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

    state.pendingSensitiveAction?.let { action ->
        TwoFactorChallengeDialog(
            action = action,
            uid = state.uid,
            totpManager = viewModel.totpManager,
            onDismiss = { viewModel.cancelSensitiveAction() },
            onVerify = { code -> viewModel.verifyAndExecuteSensitiveAction(code) }
        )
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
