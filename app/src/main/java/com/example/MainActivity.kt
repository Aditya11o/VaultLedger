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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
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
import com.example.data.ExpenseItem
import com.example.data.RecurringBill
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
import com.example.ui.components.RecurringBillEditorDialog
import com.example.ui.components.SyncStatusBanner
import com.example.ui.components.TwoFactorChallengeDialog
import com.example.ui.components.VaultScreenLoadingSkeleton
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.example.ui.theme.VaultLedgerTheme
import com.example.ui.theme.VaultTheme
import java.io.File

private data class VaultNavItem(
    val tab: VaultTab,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

class MainActivity : FragmentActivity() {

    private var openSplitsSignal by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Must run before setContent, ViewModels, or Firebase API calls
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        if (intent?.getBooleanExtra(BudgetAlertNotifier.EXTRA_OPEN_SPLITS_TAB, false) == true) {
            openSplitsSignal += 1
        }

        setContent {
            VaultLedgerRoot(
                activity = this,
                openSplitsSignal = openSplitsSignal
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(BudgetAlertNotifier.EXTRA_OPEN_SPLITS_TAB, false)) {
            openSplitsSignal += 1
        }
    }
}

@Composable
private fun VaultLedgerRoot(
    activity: FragmentActivity,
    openSplitsSignal: Int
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
        when (val session = authState.sessionState) {
            AuthSessionState.Loading -> {
                VaultScreenLoadingSkeleton(
                    cardCount = 3,
                    modifier = Modifier.fillMaxSize()
                )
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
                // Recreate ViewModel & Firestore listeners cleanly whenever authenticated verified UID changes.
                key(session.uid) {
                    val vm: VaultViewModel = viewModel(
                        key = session.uid,
                        factory = VaultViewModel.Factory(
                            context = context.applicationContext,
                            uid = session.uid,
                            displayName = session.displayName.ifBlank { "Vault Member" },
                            email = session.email
                        )
                    )
                    val friendsVm: FriendsViewModel = viewModel(
                        key = "friends_${session.uid}",
                        factory = FriendsViewModel.Factory(
                            context = context.applicationContext,
                            uid = session.uid,
                            displayName = session.displayName.ifBlank { "Vault Member" },
                            sharedKeyRevisionFlow = vm.keyRevisionState,
                            email = session.email
                        )
                    )
                    AuthenticatedVaultShell(
                        activity = activity,
                        viewModel = vm,
                        friendsViewModel = friendsVm,
                        openSplitsSignal = openSplitsSignal,
                        onSignedOut = {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedVaultShell(
    activity: FragmentActivity,
    viewModel: VaultViewModel,
    friendsViewModel: FriendsViewModel,
    openSplitsSignal: Int,
    onSignedOut: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val friendsState by friendsViewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(openSplitsSignal) {
        if (openSplitsSignal > 0) {
            friendsViewModel.selectSection(FriendsHubSection.SPLITS)
            viewModel.selectTab(VaultTab.FRIENDS)
        }
    }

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
    var editingExpense by remember { mutableStateOf<ExpenseItem?>(null) }
    var showBudgetDialog by remember { mutableStateOf(false) }
    var editingCategory by remember { mutableStateOf<SpendingCategory?>(null) }
    var showNewCategoryDialog by remember { mutableStateOf(false) }
    var showRecurringBillDialog by remember { mutableStateOf(false) }
    var editingRecurringBill by remember { mutableStateOf<RecurringBill?>(null) }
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

        val vaultColors = VaultTheme.colors

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                Column {
                    CenterAlignedTopAppBar(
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
                    Snackbar(
                        snackbarData = data,
                        shape = RoundedCornerShape(14.dp),
                        containerColor = vaultColors.surfaceElevated,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        actionColor = MaterialTheme.colorScheme.primary
                    )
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
                            val friendsAlertBadgeCount = friendsState.incomingPendingCount + state.splitsIOwe.size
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
                    val friendsAlertBadgeCount = friendsState.incomingPendingCount + state.splitsIOwe.size
                    val railColors = NavigationRailItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                        modifier = Modifier.fillMaxHeight()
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
                    VerticalDivider(
                        thickness = 1.dp,
                        color = vaultColors.borderSubtle
                    )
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
                                    onLoadMoreExpenses = { viewModel.loadMoreExpenses() }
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
