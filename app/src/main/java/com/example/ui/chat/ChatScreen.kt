package com.example.ui.chat

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.chat.ActiveChatUiState
import com.example.chat.ChatHubUiState
import com.example.chat.ChatMessage
import com.example.chat.ChatMessageType
import com.example.chat.DecryptedChatPayload
import com.example.data.LedgerFormatting
import com.example.data.SharedLendingLedger
import com.example.friends.FriendRecord
import com.example.splits.FriendNetBalanceSummary
import com.example.splits.SharedExpenseSplit
import com.example.splits.SplitType
import com.example.ui.components.VaultAvatar
import com.example.ui.components.VaultInputShape
import com.example.ui.components.VaultMotionSnackbar
import com.example.ui.components.vaultTextFieldColors
import com.example.ui.theme.VaultTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * Full-screen premium fintech 1:1 Encrypted Friends Chat with embedded UPI payments,
 * payment requests, equal/custom bill splits, live net balance bar, and Conversation Activity View.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    viewerUid: String,
    activeState: ActiveChatUiState,
    hubState: ChatHubUiState,
    currencyCode: String,
    defaultUpiId: String,
    allRegisteredFriends: List<FriendRecord>,
    allSplits: List<SharedExpenseSplit>,
    friendNetBalance: FriendNetBalanceSummary?,
    matchingLedgers: List<SharedLendingLedger>,
    onBack: () -> Unit,
    onComposerTextChanged: (String) -> Unit,
    onSendText: (String) -> Unit,
    onReply: (ChatMessage) -> Unit,
    onEditMessage: (ChatMessage) -> Unit,
    onDeleteMessage: (ChatMessage) -> Unit,
    onTogglePin: (ChatMessage) -> Unit,
    onCancelReplyOrEdit: () -> Unit,
    onSetSearchOpen: (Boolean) -> Unit,
    onSetSearchQuery: (String) -> Unit,
    onLoadMoreMessages: () -> Unit,
    onToggleMute: () -> Unit,
    onRotateKey: () -> Unit,
    onToggleOnlineStatus: (Boolean) -> Unit,
    onToggleLastSeen: (Boolean) -> Unit,
    onToggleChatNotifications: (Boolean) -> Unit,
    onLaunchUpiPayment: (amountCents: Long, currency: String, recipientUpiId: String, note: String, splitId: String) -> Unit,
    onSendPaymentRequest: (amountCents: Long, description: String, dueAtMs: Long, payerUpiId: String) -> Unit,
    onCreateSplitFromChat: (
        title: String,
        note: String,
        totalAmountCents: Long,
        selectedFriends: List<FriendRecord>,
        splitType: SplitType,
        payerShareCents: Long?,
        customFriendShares: Map<String, Long>,
        payerUpiId: String
    ) -> Unit,
    onClaimPaid: (splitId: String) -> Unit,
    onConfirmPaid: (splitId: String, debtorUid: String, amountCents: Long, currency: String, description: String) -> Unit,
    onDeclineClaim: (splitId: String, debtorUid: String) -> Unit,
    onDeclineRequest: (ChatMessage) -> Unit,
    onSettleAll: (FriendNetBalanceSummary) -> Unit,
    onClaimAllPaid: (FriendNetBalanceSummary) -> Unit,
    onViewSplitDetails: (splitId: String) -> Unit,
    onOpenLendingLedger: (ledgerId: String) -> Unit,
    onClearMessages: () -> Unit,
    onSendImage: (fullResBytes: ByteArray, thumbnailBytes: ByteArray, caption: String) -> Unit = { _, _, _ -> },
    onLoadImageBytes: suspend (DecryptedChatPayload) -> Result<ByteArray> = {
        Result.failure(UnsupportedOperationException("Image storage unavailable."))
    },
    onScanReceiptImage: (jpegBytes: ByteArray) -> Unit = {},
    onToggleReaction: (ChatMessage, String) -> Unit = { _, _ -> },
    onLogPaymentToLedger: ((message: ChatMessage, amountCents: Long, description: String, isIncoming: Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val vaultColors = VaultTheme.colors
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    var showActivityScreen by remember { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }
    var showSendUpiDialog by remember { mutableStateOf(false) }
    var upiPrefillAmount by remember { mutableStateOf(0L) }
    var upiPrefillVpa by remember { mutableStateOf("") }
    var upiPrefillNote by remember { mutableStateOf("") }
    var upiPrefillSplitId by remember { mutableStateOf("") }
    var showPaymentRequestDialog by remember { mutableStateOf(false) }
    var showSplitBillDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }
    var showSafetyNumberDialog by remember { mutableStateOf(false) }
    var viewingImageMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var composerText by remember { mutableStateOf("") }
    var hasPerformedInitialScroll by remember(activeState.conversationId) { mutableStateOf(false) }
    var lastSeenMessageCount by remember(activeState.conversationId) { mutableIntStateOf(0) }
    var newIncomingCountWhileScrolledUp by remember(activeState.conversationId) { mutableIntStateOf(0) }

    // Zero-permission Android Photo Picker for HD encrypted receipt/photo sharing
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val prepared = withContext(Dispatchers.IO) {
                    compressUriForEncryptedChat(context, uri)
                }
                if (prepared != null) {
                    val cap = composerText.trim()
                    composerText = ""
                    onSendImage(prepared.fullResBytes, prepared.thumbnailBytes, cap)
                } else {
                    snackbarHostState.showSnackbar("Unable to read selected image.")
                }
            }
        }
    }

    val friendSavedUpi = activeState.peerProfile?.savedUpiId.orEmpty()
        .ifBlank { friendNetBalance?.preferredFriendUpiId.orEmpty() }

    // Pre-fill composer when entering edit mode
    LaunchedEffect(activeState.editingMessage?.messageId) {
        val editing = activeState.editingMessage
        if (editing != null) {
            composerText = editing.decryptedPayload?.text.orEmpty()
        }
    }

    // Status & error snackbars
    LaunchedEffect(activeState.statusMessage, activeState.errorMessage) {
        val msg = activeState.errorMessage ?: activeState.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            onClearMessages()
        }
    }

    val splitsById = remember(allSplits) { allSplits.associateBy { it.id } }
    val friendSplits = remember(allSplits, activeState.friendUid) {
        allSplits.filter {
            activeState.friendUid.isNotBlank() &&
                (activeState.friendUid in it.participantUids) &&
                (viewerUid in it.participantUids)
        }
    }

    val displayedMessages = activeState.filteredMessages
    val isScrolledUp by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible < total - 2
        }
    }

    // Clear unread scroll badge once user reaches the bottom
    LaunchedEffect(isScrolledUp) {
        if (!isScrolledUp) {
            newIncomingCountWhileScrolledUp = 0
        }
    }

    // Compute unread divider position from captured session read watermark
    val unreadWatermarkMs = activeState.initialLastReadAtMs
    val firstUnreadIndex = remember(displayedMessages, unreadWatermarkMs, viewerUid, activeState.isSearchOpen) {
        if (activeState.isSearchOpen || unreadWatermarkMs <= 0L) {
            -1
        } else {
            displayedMessages.indexOfFirst { !it.isMine(viewerUid) && it.createdAtMs > unreadWatermarkMs }
        }
    }
    val unreadIncomingCount = remember(displayedMessages, firstUnreadIndex, unreadWatermarkMs, viewerUid) {
        if (firstUnreadIndex < 0) 0
        else displayedMessages.drop(firstUnreadIndex).count { !it.isMine(viewerUid) && it.createdAtMs > unreadWatermarkMs }
    }

    // Smart auto-scroll: initial jump -> bottom; subsequent updates only scroll when near bottom or own message
    LaunchedEffect(displayedMessages.size, activeState.isSearchOpen) {
        if (activeState.isSearchOpen || displayedMessages.isEmpty()) return@LaunchedEffect
        val latestMsg = displayedMessages.last()
        val addedCount = (displayedMessages.size - lastSeenMessageCount).coerceAtLeast(0)
        if (!hasPerformedInitialScroll) {
            hasPerformedInitialScroll = true
            lastSeenMessageCount = displayedMessages.size
            val scrollTarget = if (firstUnreadIndex >= 0) firstUnreadIndex else displayedMessages.lastIndex
            listState.scrollToItem(scrollTarget)
        } else if (addedCount > 0) {
            lastSeenMessageCount = displayedMessages.size
            if (!isScrolledUp || latestMsg.isMine(viewerUid)) {
                newIncomingCountWhileScrolledUp = 0
                listState.animateScrollToItem(displayedMessages.lastIndex)
            } else {
                val addedIncoming = displayedMessages.takeLast(addedCount).count { !it.isMine(viewerUid) }
                newIncomingCountWhileScrolledUp += addedIncoming.coerceAtLeast(1)
            }
        }
    }

    // Navigate back smoothly: Activity -> Search -> Friends Hub
    BackHandler {
        when {
            showActivityScreen -> showActivityScreen = false
            activeState.isSearchOpen -> onSetSearchOpen(false)
            else -> onBack()
        }
    }

    if (showActivityScreen) {
        ConversationActivityScreen(
            viewerUid = viewerUid,
            friendUid = activeState.friendUid,
            friendName = activeState.friendName,
            currencyCode = currencyCode,
            netBalanceSummary = friendNetBalance,
            friendSplits = friendSplits,
            matchingLedgers = matchingLedgers,
            onBack = { showActivityScreen = false },
            onSettleAll = onSettleAll,
            onClaimAllPaid = onClaimAllPaid,
            onPayNetViaUpi = { summary ->
                upiPrefillAmount = summary.absNetCents
                upiPrefillVpa = summary.preferredFriendUpiId
                upiPrefillNote = "Settle All (${summary.totalOpenBillCount} bills)"
                upiPrefillSplitId = ""
                showActivityScreen = false
                showSendUpiDialog = true
            },
            onConfirmSplitPaid = onConfirmPaid,
            onClaimSplitPaid = onClaimPaid,
            onPaySplitViaUpi = { split, amt ->
                upiPrefillAmount = amt
                upiPrefillVpa = split.payerUpiId
                upiPrefillNote = split.title
                upiPrefillSplitId = split.id
                showActivityScreen = false
                showSendUpiDialog = true
            },
            onOpenLendingLedger = { ledgerId ->
                showActivityScreen = false
                onOpenLendingLedger(ledgerId)
            },
            modifier = modifier
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                VaultMotionSnackbar(snackbarData = data)
            }
        },
        topBar = {
            Column {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("chat_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box {
                                VaultAvatar(
                                    name = activeState.friendName.ifBlank { "Friend" },
                                    size = 38.dp,
                                    accentColor = MaterialTheme.colorScheme.primary
                                )
                                if (activeState.peerPresence.isOnlineDotVisible) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .size(11.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surface)
                                            .padding(1.5.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primary)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Text(
                                    text = activeState.friendName.ifBlank { "Friend" },
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = when {
                                    activeState.isPeerTyping -> "Typing..."
                                    else -> buildString {
                                        append(activeState.peerPresence.displayLabel)
                                        if (!activeState.friendUsername.isNullOrBlank()) {
                                            append(" · @${activeState.friendUsername}")
                                        }
                                    }
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (activeState.isPeerTyping || activeState.peerPresence.isOnlineDotVisible) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showActivityScreen = true },
                            modifier = Modifier.testTag("chat_open_activity_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ReceiptLong,
                                contentDescription = "Payment activity",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        IconButton(
                            onClick = { onSetSearchOpen(!activeState.isSearchOpen) },
                            modifier = Modifier.testTag("chat_search_toggle_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "Search messages"
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { showOverflowMenu = true },
                                modifier = Modifier.testTag("chat_overflow_menu_button")
                            ) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Conversation options")
                            }
                            DropdownMenu(
                                expanded = showOverflowMenu,
                                onDismissRequest = { showOverflowMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Payment Activity") },
                                    leadingIcon = { Icon(Icons.Filled.AccountBalanceWallet, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showActivityScreen = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (activeState.isMuted) "Unmute Conversation" else "Mute Conversation") },
                                    leadingIcon = {
                                        Icon(
                                            if (activeState.isMuted) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsOff,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        showOverflowMenu = false
                                        onToggleMute()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Verify Security Code") },
                                    leadingIcon = { Icon(Icons.Filled.VerifiedUser, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showSafetyNumberDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Chat Privacy & Security") },
                                    leadingIcon = { Icon(Icons.Filled.Security, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        showPrivacyDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Refresh Security Key") },
                                    leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                                    onClick = {
                                        showOverflowMenu = false
                                        onRotateKey()
                                    }
                                )
                            }
                        }
                    }
                )
                HorizontalDivider(color = vaultColors.borderSubtle)

                // Live Net Balance quick strip whenever there's an open balance
                if (friendNetBalance != null && !friendNetBalance.isEvenNet) {
                    val amt = LedgerFormatting.formatCents(
                        friendNetBalance.absNetCents,
                        friendNetBalance.currencyCode
                    )
                    val isOwedToMe = friendNetBalance.friendOwesMeNet
                    Surface(
                        color = if (isOwedToMe) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            vaultColors.warningContainer.copy(alpha = 0.45f)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showActivityScreen = true }
                            .testTag("chat_net_balance_strip")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (isOwedToMe) {
                                    "${activeState.friendName} owes you $amt (${friendNetBalance.totalOpenBillCount})"
                                } else {
                                    "You owe ${activeState.friendName} $amt (${friendNetBalance.totalOpenBillCount})"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = if (isOwedToMe) "Settle →" else "Pay →",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    HorizontalDivider(color = vaultColors.borderSubtle.copy(alpha = 0.7f))
                }

                // In-chat Search bar (decrypted local search)
                if (activeState.isSearchOpen) {
                    Surface(color = MaterialTheme.colorScheme.surface) {
                        OutlinedTextField(
                            value = activeState.searchQuery,
                            onValueChange = onSetSearchQuery,
                            placeholder = { Text("Search messages & payments...") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            trailingIcon = {
                                IconButton(onClick = { onSetSearchOpen(false) }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Close search")
                                }
                            },
                            singleLine = true,
                            shape = VaultInputShape,
                            colors = vaultTextFieldColors(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("chat_search_input")
                        )
                    }
                    HorizontalDivider(color = vaultColors.borderSubtle)
                }

                // Pinned message bar
                activeState.pinnedMessage?.let { pinned ->
                    Surface(
                        color = vaultColors.surfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_pinned_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.PushPin,
                                contentDescription = "Pinned",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = pinned.decryptedPayload?.toPreviewSnippet(pinned.messageType)
                                    ?: "Pinned message",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { onTogglePin(pinned) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Unpin",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = vaultColors.borderSubtle.copy(alpha = 0.6f))
                }
            }
        },
        bottomBar = {
            ChatComposer(
                text = composerText,
                onTextChange = { next ->
                    composerText = next
                    onComposerTextChanged(next)
                },
                onSend = {
                    val toSend = composerText.trim()
                    if (toSend.isNotEmpty()) {
                        composerText = ""
                        onSendText(toSend)
                    }
                },
                replyingTo = activeState.replyingTo,
                editingMessage = activeState.editingMessage,
                viewerUid = viewerUid,
                friendName = activeState.friendName,
                isSending = activeState.isSending,
                isEncryptionReady = activeState.isEncryptionReady,
                onCancelReplyOrEdit = {
                    composerText = ""
                    onCancelReplyOrEdit()
                },
                onOpenSendUpi = {
                    upiPrefillAmount = friendNetBalance?.takeIf { it.iOweFriendNet }?.absNetCents ?: 0L
                    upiPrefillVpa = friendSavedUpi
                    upiPrefillNote = "Payment to ${activeState.friendName}"
                    upiPrefillSplitId = ""
                    showSendUpiDialog = true
                },
                onOpenPaymentRequest = { showPaymentRequestDialog = true },
                onOpenSplitBill = { showSplitBillDialog = true },
                onAttachPhoto = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                }
            )
        },
        modifier = modifier
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (activeState.isLoading && displayedMessages.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // E2EE Transparency Banner
                    item(key = "e2ee_security_banner") {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = vaultColors.surfaceElevated,
                            border = BorderStroke(1.dp, vaultColors.borderSubtle),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = if (activeState.isWaitingForPeerKey) {
                                        "Private chat. Waiting for ${activeState.friendName}'s device to finish setup — your messages still stay private."
                                    } else {
                                        "Private chat. Only you and ${activeState.friendName} can read these messages."
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Pagination button for older message history
                    if (activeState.hasMoreHistory && !activeState.isSearchOpen) {
                        item(key = "load_older_messages") {
                            Box(
                                modifier = Modifier.fillMaxWidth(),
                                contentAlignment = Alignment.Center
                            ) {
                                TextButton(
                                    onClick = onLoadMoreMessages,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("chat_load_older_button")
                                ) {
                                    Text("Load older messages")
                                }
                            }
                        }
                    }

                    if (displayedMessages.isEmpty()) {
                        item(key = "empty_chat_prompt") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 36.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (activeState.searchQuery.isNotBlank()) {
                                        "No messages match \"${activeState.searchQuery}\"."
                                    } else {
                                        "Say hello to ${activeState.friendName}, request money, or split a bill right here."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    itemsIndexed(
                        items = displayedMessages,
                        key = { _, msg -> msg.messageId }
                    ) { index, message ->
                        if (index == firstUnreadIndex && unreadIncomingCount > 0) {
                            UnreadMessagesDivider(unreadCount = unreadIncomingCount)
                        }

                        val prevMsg = displayedMessages.getOrNull(index - 1)
                        val showDateHeader = prevMsg == null ||
                            dayBucketKey(prevMsg.createdAtMs) != dayBucketKey(message.createdAtMs)
                        if (showDateHeader && message.createdAtMs > 0L) {
                            ChatDateDivider(timestampMs = message.createdAtMs)
                        }

                        if (message.messageType == ChatMessageType.TEXT || message.messageType == ChatMessageType.IMAGE) {
                            ChatMessageBubble(
                                message = message,
                                viewerUid = viewerUid,
                                friendName = activeState.friendName,
                                peerParticipantState = activeState.peerParticipantState,
                                onReply = onReply,
                                onEdit = onEditMessage,
                                onDelete = onDeleteMessage,
                                onTogglePin = onTogglePin,
                                onToggleReaction = onToggleReaction,
                                onOpenImageViewer = { viewingImageMessage = it },
                                onLoadImageBytes = onLoadImageBytes
                            )
                        } else {
                            val linkedSplitId = message.referenceId.ifBlank {
                                message.decryptedPayload?.splitId.orEmpty()
                            }
                            PaymentMessageCard(
                                message = message,
                                viewerUid = viewerUid,
                                friendUid = activeState.friendUid,
                                friendName = activeState.friendName,
                                linkedSplit = splitsById[linkedSplitId],
                                peerParticipantState = activeState.peerParticipantState,
                                onPayViaUpi = { amt, cur, upi, desc, splitId ->
                                    if (upi.isNotBlank()) {
                                        onLaunchUpiPayment(amt, cur, upi, desc, splitId)
                                    } else {
                                        upiPrefillAmount = amt
                                        upiPrefillVpa = friendSavedUpi
                                        upiPrefillNote = desc
                                        upiPrefillSplitId = splitId
                                        showSendUpiDialog = true
                                    }
                                },
                                onClaimPaid = onClaimPaid,
                                onConfirmPaid = onConfirmPaid,
                                onDeclineClaim = onDeclineClaim,
                                onDeclineRequest = onDeclineRequest,
                                onViewSplitDetails = onViewSplitDetails,
                                onReply = onReply,
                                onTogglePin = onTogglePin,
                                isLoggedToLedger = message.messageId in activeState.loggedToLedgerMessageIds,
                                onLogToLedger = onLogPaymentToLedger
                            )
                        }
                    }

                    if (activeState.isPeerTyping) {
                        item(key = "peer_typing_indicator") {
                            TypingIndicatorBubble(friendName = activeState.friendName)
                        }
                    }
                }

                // Jump to Bottom / Unread floating button
                AnimatedVisibility(
                    visible = isScrolledUp && displayedMessages.isNotEmpty() && !activeState.isSearchOpen,
                    enter = fadeIn() + scaleIn(),
                    exit = fadeOut() + scaleOut(),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = 14.dp)
                ) {
                    Box {
                        SmallFloatingActionButton(
                            onClick = {
                                newIncomingCountWhileScrolledUp = 0
                                scope.launch {
                                    listState.animateScrollToItem(displayedMessages.lastIndex)
                                }
                            },
                            containerColor = vaultColors.surfaceElevated,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            shape = CircleShape,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("chat_jump_to_bottom_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = "Jump to latest message"
                            )
                        }
                        if (newIncomingCountWhileScrolledUp > 0) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(top = 0.dp, end = 0.dp)
                            ) {
                                Text(
                                    text = if (newIncomingCountWhileScrolledUp > 99) "99+" else "$newIncomingCountWhileScrolledUp",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialogs
    if (showSendUpiDialog) {
        ChatSendUpiDialog(
            friendName = activeState.friendName,
            currencyCode = currencyCode,
            prefillUpiId = upiPrefillVpa,
            prefillAmountCents = upiPrefillAmount,
            prefillNote = upiPrefillNote,
            onDismiss = { showSendUpiDialog = false },
            onLaunchUpi = { amountCents, vpa, note ->
                onLaunchUpiPayment(amountCents, currencyCode, vpa, note, upiPrefillSplitId)
            }
        )
    }

    if (showPaymentRequestDialog) {
        ChatPaymentRequestDialog(
            friendName = activeState.friendName,
            currencyCode = currencyCode,
            defaultUpiId = defaultUpiId,
            onDismiss = { showPaymentRequestDialog = false },
            onSubmitRequest = onSendPaymentRequest
        )
    }

    if (showSplitBillDialog) {
        ChatSplitBillDialog(
            chatFriendUid = activeState.friendUid,
            chatFriendName = activeState.friendName,
            allRegisteredFriends = allRegisteredFriends,
            currencyCode = currencyCode,
            defaultUpiId = defaultUpiId,
            onDismiss = { showSplitBillDialog = false },
            onCreateSplit = onCreateSplitFromChat
        )
    }

    if (showPrivacyDialog) {
        ChatPrivacySettingsDialog(
            keyVersion = activeState.conversation?.keyVersion ?: 1,
            showOnlineStatus = hubState.showOnlineStatus,
            showLastSeen = hubState.showLastSeen,
            chatNotificationsEnabled = hubState.chatNotificationsEnabled,
            onToggleOnlineStatus = onToggleOnlineStatus,
            onToggleLastSeen = onToggleLastSeen,
            onToggleNotifications = onToggleChatNotifications,
            onRotateKey = onRotateKey,
            onDismiss = { showPrivacyDialog = false }
        )
    }

    if (showSafetyNumberDialog) {
        val code = activeState.safetyNumber
        AlertDialog(
            onDismissRequest = { showSafetyNumberDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Filled.VerifiedUser,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text("Security Code", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Compare this 60-digit security code with ${activeState.friendName} in person or on a call to confirm your private chat.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = vaultColors.surfaceElevated,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("chat_safety_number_box")
                    ) {
                        Text(
                            text = code ?: "Waiting for ${activeState.friendName} to open chat so we can generate your shared security code...",
                            style = MaterialTheme.typography.bodyLarge,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                    if (!activeState.peerProfile?.savedUpiId.isNullOrBlank()) {
                        Text(
                            text = "Friend's saved UPI: ${activeState.peerProfile?.savedUpiId}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                if (code != null) {
                    TextButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(code))
                            showSafetyNumberDialog = false
                        }
                    ) {
                        Text("Copy Code")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showSafetyNumberDialog = false }) { Text("Close") }
            }
        )
    }
    viewingImageMessage?.let { msg ->
        val payload = msg.decryptedPayload
        if (payload != null && payload.hasAnyImage) {
            ChatImageViewerDialog(
                payload = payload,
                senderLabel = if (msg.isMine(viewerUid)) "You" else activeState.friendName,
                timestampMs = msg.createdAtMs,
                onLoadFullResBytes = onLoadImageBytes,
                onScanReceipt = { bytes ->
                    viewingImageMessage = null
                    onScanReceiptImage(bytes)
                },
                onDismiss = { viewingImageMessage = null }
            )
        } else {
            viewingImageMessage = null
        }
    }
}

private data class PreparedChatImage(
    val fullResBytes: ByteArray,
    val thumbnailBytes: ByteArray
)

private fun compressUriForEncryptedChat(
    context: android.content.Context,
    uri: android.net.Uri
): PreparedChatImage? {
    return runCatching {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        var sampleSize = 1
        while (bounds.outWidth / sampleSize > 1920 || bounds.outHeight / sampleSize > 1920) {
            sampleSize *= 2
        }
        val decoded = BitmapFactory.decodeByteArray(
            rawBytes,
            0,
            rawBytes.size,
            BitmapFactory.Options().apply { inSampleSize = sampleSize }
        ) ?: return null

        fun encodeScaled(maxDim: Int, startQuality: Int, minQuality: Int, targetBytes: Int): ByteArray {
            val scaled = if (decoded.width > maxDim || decoded.height > maxDim) {
                val ratio = minOf(maxDim.toFloat() / decoded.width, maxDim.toFloat() / decoded.height)
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * ratio).toInt().coerceAtLeast(1),
                    (decoded.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                decoded
            }
            var quality = startQuality
            var bytes: ByteArray
            do {
                val out = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
                bytes = out.toByteArray()
                quality -= 8
            } while (bytes.size > targetBytes && quality >= minQuality)
            if (scaled !== decoded) scaled.recycle()
            return bytes
        }

        val fullRes = encodeScaled(
            maxDim = 1440,
            startQuality = 82,
            minQuality = 52,
            targetBytes = 550_000
        )
        val thumb = encodeScaled(
            maxDim = 360,
            startQuality = 62,
            minQuality = 28,
            targetBytes = 18_000
        )
        decoded.recycle()
        if (fullRes.size > 1_200_000) return null
        PreparedChatImage(fullResBytes = fullRes, thumbnailBytes = thumb)
    }.getOrNull()
}

