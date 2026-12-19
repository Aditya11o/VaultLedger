package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.chat.ChatConversationSummary
import com.example.chat.ChatHubUiState
import com.example.chat.PresenceDisplayStatus
import com.example.data.SharedLendingLedger
import com.example.friends.FriendInviteStatus
import com.example.friends.FriendRecord
import com.example.friends.FriendRequest
import com.example.friends.FriendsHubSection
import com.example.friends.PhoneNumberNormalizer
import com.example.friends.PublicUserProfile
import com.example.friends.RelationshipStatus
import androidx.compose.material.icons.filled.Groups
import com.example.splits.FriendNetBalanceSummary
import com.example.splits.GroupSpace
import com.example.splits.SharedExpenseSplit
import com.example.splits.SimplifiedTransfer
import com.example.ui.DiscoverySearchMode
import com.example.ui.FriendsUiState
import com.example.ui.VaultUiState
import com.example.ui.animation.VaultLottieAsset
import com.example.ui.components.EmptySplitsPlaceholder
import com.example.ui.components.GroupSpacesSection
import com.example.ui.components.NetBalancesPerFriendSection
import com.example.ui.components.ResponsiveButtonPair
import com.example.ui.components.SharedExpenseSplitCard
import com.example.ui.components.SplitSummaryStrip
import com.example.ui.components.VaultAvatar
import com.example.ui.components.VaultCard
import com.example.ui.components.VaultEmptyStateCard
import com.example.ui.components.VaultFilterChip
import com.example.ui.components.VaultInputShape
import com.example.ui.components.VaultOutlinedButton
import com.example.ui.components.VaultPrimaryButton
import com.example.ui.components.VaultSectionHeader
import com.example.ui.components.VaultSpacing
import com.example.ui.components.VaultStatusBadge
import com.example.ui.components.vaultTextFieldColors
import com.example.ui.theme.VaultTheme

/**
 * Institutional Friends, Splits, Contacts & Lending Hub.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FriendsHubScreen(
    friendsState: FriendsUiState,
    vaultState: VaultUiState,
    onSelectSection: (FriendsHubSection) -> Unit,
    onSetSearchMode: (DiscoverySearchMode) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSubmitUsernameSearch: () -> Unit,
    onSubmitEmailSearch: () -> Unit = {},
    onSendFriendRequest: (PublicUserProfile) -> Unit,
    onAcceptFriendRequest: (FriendRequest) -> Unit,
    onRejectFriendRequest: (FriendRequest) -> Unit,
    onCancelFriendRequest: (FriendRequest) -> Unit,
    onRemoveFriend: (FriendRecord) -> Unit,
    onAddManualContact: (name: String, rawPhone: String, dialCode: String, note: String) -> Unit,
    onEditManualContact: (contactId: String, name: String, rawPhone: String, dialCode: String, note: String) -> Unit,
    onDeleteManualContact: (FriendRecord) -> Unit,
    onInviteContactViaSms: (FriendRecord) -> Unit,
    onRedeemInviteLink: (String) -> Unit,
    onLinkManualContact: (FriendRecord, PublicUserProfile) -> Unit,
    onSaveDiscoverySettings: (discoverable: Boolean) -> Unit,
    onClaimUsername: (String) -> Unit,
    onReleaseUsername: () -> Unit,
    onMarkSplitPaid: (splitId: String, targetUid: String) -> Unit = { _, _ -> },
    onRemindSplitParticipant: (splitId: String, targetUid: String) -> Unit = { _, _ -> },
    onClaimSplitPaid: (splitId: String, claimNote: String) -> Unit = { _, _ -> },
    onDeclineSplitClaim: (splitId: String, targetUid: String) -> Unit = { _, _ -> },
    onPayViaUpi: (split: SharedExpenseSplit, amountCents: Long, overrideUpiId: String) -> Unit = { _, _, _ -> },
    onSettleAllForFriend: (FriendNetBalanceSummary) -> Unit = {},
    onClaimAllForFriend: (summary: FriendNetBalanceSummary, claimNote: String) -> Unit = { _, _ -> },
    onPayFriendNetViaUpi: (summary: FriendNetBalanceSummary, amountCents: Long, overrideUpiId: String) -> Unit = { _, _, _ -> },
    onSelectLedger: (String?) -> Unit,
    onCreateLedger: (title: String, friendName: String, reminderDays: Int) -> Unit,
    onJoinLedger: (inviteCode: String) -> Unit,
    onRecordActivity: (ledger: SharedLendingLedger, entryType: String, amountCents: Long, note: String) -> Unit,
    onRequestSettle: (ledger: SharedLendingLedger, amountCents: Long, note: String) -> Unit,
    onUpdateReminderCadence: (ledger: SharedLendingLedger, days: Int) -> Unit,
    onArchiveLedger: (SharedLendingLedger) -> Unit,
    onShareText: (String) -> Unit,
    chatHubState: ChatHubUiState = ChatHubUiState(),
    onOpenChat: (friendUid: String, friendName: String, friendUsername: String?) -> Unit = { _, _, _ -> },
    onSelectGroupSpace: (String?) -> Unit = {},
    onCreateGroupSpace: (name: String, description: String, members: Map<String, String>) -> Unit = { _, _, _ -> },
    onAddGroupExpense: (
        group: GroupSpace,
        paidByUid: String,
        paidByName: String,
        title: String,
        amountCents: Long,
        shareByUid: Map<String, Long>,
        isSettlement: Boolean,
        note: String,
        settlementStatus: String?
    ) -> Unit = { _, _, _, _, _, _, _, _, _ -> },
    onLaunchGroupTransferUpi: (group: GroupSpace, transfer: SimplifiedTransfer) -> Unit = { _, _ -> },
    onUpdateGroupMetadata: (groupId: String, name: String, description: String, archived: Boolean) -> Unit = { _, _, _, _ -> },
    onUpdateGroupMembers: (
        groupId: String,
        memberUids: List<String>,
        memberNames: Map<String, String>,
        memberUpiIds: Map<String, String>
    ) -> Unit = { _, _, _, _ -> },
    onLeaveGroupSpace: (GroupSpace) -> Unit = {},
    onDecideGroupSettlement: (group: GroupSpace, expense: com.example.splits.GroupSpaceExpense, accept: Boolean) -> Unit = { _, _, _ -> },
    onReverseGroupExpense: (group: GroupSpace, expense: com.example.splits.GroupSpaceExpense, note: String) -> Unit = { _, _, _ -> },
    onHydrateFriendProfile: (String) -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (vaultState.selectedLedgerId != null) {
        FriendsLendingScreen(
            state = vaultState,
            onSelectLedger = onSelectLedger,
            onCreateLedger = onCreateLedger,
            onJoinLedger = onJoinLedger,
            onRecordActivity = onRecordActivity,
            onRequestSettle = onRequestSettle,
            onUpdateReminderCadence = onUpdateReminderCadence,
            onArchiveLedger = onArchiveLedger,
            onShareText = onShareText,
            modifier = modifier
        )
        return
    }

    val vaultColors = VaultTheme.colors
    val metrics = VaultTheme.metrics
    var showDiscoveryDialog by remember { mutableStateOf(false) }
    var showAddContactDialog by remember { mutableStateOf(false) }
    var editingContact by remember { mutableStateOf<FriendRecord?>(null) }
    var linkingContact by remember { mutableStateOf<FriendRecord?>(null) }
    var showRedeemInviteDialog by remember { mutableStateOf(false) }
    var inspectedProfile by remember { mutableStateOf<PublicUserProfile?>(null) }
    var selectedFriendForDetail by remember { mutableStateOf<FriendRecord?>(null) }
    var pendingRemoveFriend by remember { mutableStateOf<FriendRecord?>(null) }
    var pendingDeleteContact by remember { mutableStateOf<FriendRecord?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        // Sleek Single-Line Horizontal Sub-Tab Bar
        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = metrics.screenHorizontalPadding, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                VaultFilterChip(
                    selected = friendsState.selectedSection == FriendsHubSection.FRIENDS,
                    onClick = { onSelectSection(FriendsHubSection.FRIENDS) },
                    leadingIcon = { Icon(Icons.Filled.Group, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = "Friends (${friendsState.registeredFriends.size})",
                    modifier = Modifier.testTag("friends_subtab_friends")
                )
            }
            item {
                val activeCount = vaultState.activeSplits.size
                VaultFilterChip(
                    selected = friendsState.selectedSection == FriendsHubSection.SPLITS,
                    onClick = { onSelectSection(FriendsHubSection.SPLITS) },
                    leadingIcon = { Icon(Icons.Filled.ReceiptLong, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = if (activeCount > 0) "Splits ($activeCount)" else "Splits",
                    modifier = Modifier.testTag("friends_subtab_splits")
                )
            }
            item {
                val groupCount = vaultState.groupSpaces.size
                VaultFilterChip(
                    selected = friendsState.selectedSection == FriendsHubSection.GROUPS,
                    onClick = { onSelectSection(FriendsHubSection.GROUPS) },
                    leadingIcon = { Icon(Icons.Filled.Groups, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = if (groupCount > 0) "Groups ($groupCount)" else "Groups",
                    modifier = Modifier.testTag("friends_subtab_groups")
                )
            }
            item {
                val badge = friendsState.incomingPendingCount
                VaultFilterChip(
                    selected = friendsState.selectedSection == FriendsHubSection.REQUESTS,
                    onClick = { onSelectSection(FriendsHubSection.REQUESTS) },
                    leadingIcon = { Icon(Icons.Filled.MarkEmailUnread, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = if (badge > 0) "Requests ($badge)" else "Requests",
                    modifier = Modifier.testTag("friends_subtab_requests")
                )
            }
            item {
                VaultFilterChip(
                    selected = friendsState.selectedSection == FriendsHubSection.CONTACTS,
                    onClick = { onSelectSection(FriendsHubSection.CONTACTS) },
                    leadingIcon = { Icon(Icons.Filled.Contacts, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = "Contacts (${friendsState.manualContacts.size})",
                    modifier = Modifier.testTag("friends_subtab_contacts")
                )
            }
            item {
                VaultFilterChip(
                    selected = friendsState.selectedSection == FriendsHubSection.LENDING,
                    onClick = { onSelectSection(FriendsHubSection.LENDING) },
                    leadingIcon = { Icon(Icons.Filled.AccountBalance, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    label = "Lending (${vaultState.sharedLedgers.size})",
                    modifier = Modifier.testTag("friends_subtab_lending")
                )
            }
        }
        HorizontalDivider(color = vaultColors.borderSubtle.copy(alpha = 0.7f))

        if (friendsState.selectedSection == FriendsHubSection.LENDING) {
            FriendsLendingScreen(
                state = vaultState,
                onSelectLedger = onSelectLedger,
                onCreateLedger = onCreateLedger,
                onJoinLedger = onJoinLedger,
                onRecordActivity = onRecordActivity,
                onRequestSettle = onRequestSettle,
                onUpdateReminderCadence = onUpdateReminderCadence,
                onArchiveLedger = onArchiveLedger,
                onShareText = onShareText,
                modifier = Modifier.weight(1f)
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(
                    start = metrics.screenHorizontalPadding,
                    end = metrics.screenHorizontalPadding,
                    top = 12.dp,
                    bottom = VaultSpacing.BottomClearance
                ),
                verticalArrangement = Arrangement.spacedBy(metrics.sectionGap)
            ) {
                item(key = "identity_banner") {
                    IdentityPrivacyHeaderCard(
                        friendsState = friendsState,
                        onOpenPrivacy = { showDiscoveryDialog = true },
                        onOpenRedeemInvite = { showRedeemInviteDialog = true }
                    )
                }

                when (friendsState.selectedSection) {
                    FriendsHubSection.FRIENDS -> {
                        item(key = "discovery_search_card") {
                            RegisteredUserDiscoveryCard(
                                state = friendsState,
                                onSetSearchMode = onSetSearchMode,
                                onQueryChange = onSearchQueryChange,
                                onClearSearch = onClearSearch,
                                onSubmitUsernameSearch = onSubmitUsernameSearch,
                                onSubmitEmailSearch = onSubmitEmailSearch,
                                onInspectProfile = { profile ->
                                    val existingFriend = friendsState.registeredFriends
                                        .firstOrNull { it.linkedUid == profile.uid }
                                    if (existingFriend != null) {
                                        selectedFriendForDetail = existingFriend
                                        onHydrateFriendProfile(profile.uid)
                                    } else {
                                        inspectedProfile = profile
                                    }
                                },
                                onSendRequest = onSendFriendRequest
                            )
                        }

                        item(key = "connected_friends_header") {
                            VaultSectionHeader(
                                title = "Connected Friends",
                                subtitle = "Available for live split reminders",
                                trailing = {
                                    TextButton(
                                        onClick = {
                                            onSelectSection(FriendsHubSection.CONTACTS)
                                            showAddContactDialog = true
                                        }
                                    ) {
                                        Text("Add Contact", fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            )
                        }

                        if (friendsState.registeredFriends.isEmpty()) {
                            item(key = "empty_registered_friends") {
                                VaultEmptyStateCard(
                                    icon = Icons.Filled.Group,
                                    title = "No Registered Friends Yet",
                                    subtitle = "Search by display name, email ID, or @username above, or invite someone from your private Contacts tab.",
                                    lottieAsset = VaultLottieAsset.EMPTY_LEDGER
                                )
                            }
                        } else {
                            items(
                                items = friendsState.registeredFriends,
                                key = { it.friendId }
                            ) { friend ->
                                val linkedUid = friend.linkedUid.orEmpty()
                                val summary = chatHubState.conversationsByFriendUid[linkedUid]
                                val presence = chatHubState.presenceByFriendUid[linkedUid]
                                    ?: summary?.peerPresence
                                val hydratedProfile = friendsState.directoryProfilesByUid[linkedUid]
                                RegisteredFriendRowCard(
                                    friend = friend,
                                    hydratedUsername = hydratedProfile?.username,
                                    chatSummary = summary,
                                    presenceStatus = presence,
                                    onInspect = {
                                        selectedFriendForDetail = friend
                                        friend.linkedUid?.let { uidKey ->
                                            onHydrateFriendProfile(uidKey)
                                        }
                                    },
                                    onOpenChatClick = {
                                        friend.linkedUid?.let { uidKey ->
                                            onOpenChat(
                                                uidKey,
                                                hydratedProfile?.displayName?.takeIf { it.isNotBlank() } ?: friend.displayName,
                                                hydratedProfile?.username
                                            )
                                        }
                                    },
                                    onRemoveClick = { pendingRemoveFriend = friend }
                                )
                            }
                        }
                    }

                    FriendsHubSection.SPLITS -> {
                        item(key = "splits_summary_strip") {
                            SplitSummaryStrip(vaultState = vaultState)
                        }

                        if (vaultState.friendNetBalances.isNotEmpty()) {
                            item(key = "net_balances_per_friend") {
                                NetBalancesPerFriendSection(
                                    summaries = vaultState.friendNetBalances,
                                    isMutating = vaultState.isMutatingSplit,
                                    onSettleAllForFriend = onSettleAllForFriend,
                                    onClaimAllForFriend = onClaimAllForFriend,
                                    onPayFriendNetViaUpi = onPayFriendNetViaUpi
                                )
                            }
                        }

                        if (vaultState.splitExpenses.isEmpty()) {
                            item(key = "empty_splits") {
                                EmptySplitsPlaceholder()
                            }
                        } else {
                            if (vaultState.activeSplits.isNotEmpty()) {
                                item(key = "active_splits_header") {
                                    VaultSectionHeader(
                                        title = "Active Splits",
                                        subtitle = "Live payment tracking & reminders",
                                        trailing = {
                                            VaultStatusBadge(
                                                label = "${vaultState.activeSplits.size}",
                                                tint = vaultColors.warning
                                            )
                                        }
                                    )
                                }
                                items(
                                    items = vaultState.activeSplits,
                                    key = { "active_split_${it.id}" }
                                ) { split ->
                                    SharedExpenseSplitCard(
                                        split = split,
                                        viewerUid = vaultState.uid,
                                        isMutating = vaultState.isMutatingSplit,
                                        onMarkPaid = onMarkSplitPaid,
                                        onSendReminderPing = onRemindSplitParticipant,
                                        onShareNudge = onShareText,
                                        onClaimPaid = onClaimSplitPaid,
                                        onDeclineClaim = onDeclineSplitClaim,
                                        onPayViaUpi = onPayViaUpi
                                    )
                                }
                            }
                            if (vaultState.settledSplits.isNotEmpty()) {
                                item(key = "settled_splits_header") {
                                    VaultSectionHeader(
                                        title = "Settled Splits",
                                        trailing = {
                                            VaultStatusBadge(
                                                label = "${vaultState.settledSplits.size}",
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    )
                                }
                                items(
                                    items = vaultState.settledSplits,
                                    key = { "settled_split_${it.id}" }
                                ) { split ->
                                    SharedExpenseSplitCard(
                                        split = split,
                                        viewerUid = vaultState.uid,
                                        isMutating = vaultState.isMutatingSplit,
                                        onMarkPaid = onMarkSplitPaid,
                                        onSendReminderPing = onRemindSplitParticipant,
                                        onShareNudge = onShareText,
                                        onClaimPaid = onClaimSplitPaid,
                                        onDeclineClaim = onDeclineSplitClaim,
                                        onPayViaUpi = onPayViaUpi
                                    )
                                }
                            }
                        }
                    }

                    FriendsHubSection.GROUPS -> {
                        item(key = "group_spaces_section") {
                            GroupSpacesSection(
                                viewerUid = vaultState.uid,
                                groups = vaultState.groupSpaces,
                                selectedGroupId = vaultState.selectedGroupId,
                                selectedGroupExpenses = vaultState.selectedGroupExpenses,
                                registeredFriends = friendsState.registeredFriends,
                                currencyCode = vaultState.profile?.currencyCode ?: "INR",
                                onSelectGroup = onSelectGroupSpace,
                                onCreateGroup = onCreateGroupSpace,
                                onAddGroupExpense = onAddGroupExpense,
                                onLaunchTransferUpi = onLaunchGroupTransferUpi,
                                onUpdateGroupMetadata = onUpdateGroupMetadata,
                                onUpdateGroupMembers = onUpdateGroupMembers,
                                onLeaveGroup = onLeaveGroupSpace,
                                onDecideSettlement = onDecideGroupSettlement,
                                onReverseGroupExpense = onReverseGroupExpense,
                                friendUpiIds = chatHubState.upiIdsByFriendUid
                            )
                        }
                    }

                    FriendsHubSection.REQUESTS -> {
                        item(key = "incoming_requests_header") {
                            VaultSectionHeader(
                                title = "Incoming Requests",
                                trailing = {
                                    VaultStatusBadge(
                                        label = "${friendsState.incomingPendingRequests.size}",
                                        tint = if (friendsState.incomingPendingRequests.isNotEmpty()) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            )
                        }

                        if (friendsState.incomingPendingRequests.isEmpty()) {
                            item(key = "empty_incoming_requests") {
                                VaultEmptyStateCard(
                                    icon = Icons.Filled.MarkEmailUnread,
                                    title = "No Incoming Requests",
                                    subtitle = "Enable opt-in discovery or share an invite link so friends can connect with you.",
                                    lottieAsset = VaultLottieAsset.EMPTY_LEDGER
                                )
                            }
                        } else {
                            items(
                                items = friendsState.incomingPendingRequests,
                                key = { "in_${it.requestId}" }
                            ) { req ->
                                IncomingRequestCard(
                                    request = req,
                                    isMutating = friendsState.isMutating,
                                    onAccept = { onAcceptFriendRequest(req) },
                                    onReject = { onRejectFriendRequest(req) }
                                )
                            }
                        }

                        item(key = "outgoing_requests_header") {
                            VaultSectionHeader(
                                title = "Sent Requests",
                                trailing = {
                                    VaultStatusBadge(
                                        label = "${friendsState.outgoingPendingRequests.size}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        containerColor = vaultColors.surfaceElevated
                                    )
                                }
                            )
                        }

                        if (friendsState.outgoingPendingRequests.isEmpty()) {
                            item(key = "empty_outgoing_requests") {
                                VaultEmptyStateCard(
                                    icon = Icons.Filled.PersonAdd,
                                    title = "No Pending Outgoing Requests",
                                    subtitle = "Requests you send to registered users appear here until accepted or declined."
                                )
                            }
                        } else {
                            items(
                                items = friendsState.outgoingPendingRequests,
                                key = { "out_${it.requestId}" }
                            ) { req ->
                                OutgoingRequestCard(
                                    request = req,
                                    isMutating = friendsState.isMutating,
                                    onCancel = { onCancelFriendRequest(req) }
                                )
                            }
                        }
                    }

                    FriendsHubSection.CONTACTS -> {
                        item(key = "contacts_actions_row") {
                            ResponsiveButtonPair(
                                first = { mod ->
                                    VaultPrimaryButton(
                                        text = "Add Contact",
                                        icon = Icons.Filled.Add,
                                        onClick = { showAddContactDialog = true },
                                        modifier = mod.testTag("add_manual_contact_button")
                                    )
                                },
                                second = { mod ->
                                    VaultOutlinedButton(
                                        text = "Redeem Invite",
                                        icon = Icons.Filled.Link,
                                        onClick = { showRedeemInviteDialog = true },
                                        modifier = mod.testTag("contacts_redeem_invite_button")
                                    )
                                }
                            )
                        }

                        item(key = "contacts_section_header") {
                            VaultSectionHeader(
                                title = "Private Contacts",
                                subtitle = "Phone numbers and notes stay private"
                            )
                        }

                        if (friendsState.manualContacts.isEmpty()) {
                            item(key = "empty_manual_contacts") {
                                VaultEmptyStateCard(
                                    icon = Icons.Filled.Contacts,
                                    title = "No Private Contacts Saved",
                                    subtitle = "Save contacts with private phone numbers and notes, and invite them via SMS anytime.",
                                    actionLabel = "Add Private Contact",
                                    onActionClick = { showAddContactDialog = true },
                                    lottieAsset = VaultLottieAsset.EMPTY_LEDGER
                                )
                            }
                        } else {
                            items(
                                items = friendsState.manualContacts,
                                key = { it.friendId }
                            ) { contact ->
                                ManualContactCard(
                                    contact = contact,
                                    isMutating = friendsState.isMutating,
                                    onEdit = { editingContact = contact },
                                    onDelete = { pendingDeleteContact = contact },
                                    onInviteSms = { onInviteContactViaSms(contact) },
                                    onLinkAccount = { linkingContact = contact }
                                )
                            }
                        }
                    }

                    FriendsHubSection.LENDING -> Unit
                }
            }
        }
    }

    if (showDiscoveryDialog) {
        DiscoveryPrivacySettingsDialog(
            myDirectoryProfile = friendsState.myDirectoryProfile,
            isMutating = friendsState.isMutating,
            onDismiss = { showDiscoveryDialog = false },
            onSaveDiscoverySettings = onSaveDiscoverySettings,
            onClaimUsername = onClaimUsername,
            onReleaseUsername = onReleaseUsername
        )
    }

    if (showAddContactDialog || editingContact != null) {
        ManualContactEditorDialog(
            initial = editingContact,
            defaultDialCode = friendsState.selectedDialCode,
            isSubmitting = friendsState.isMutating,
            onDismiss = {
                showAddContactDialog = false
                editingContact = null
            },
            onSave = { name, rawPhone, dialCode, note ->
                val editing = editingContact
                if (editing == null) {
                    onAddManualContact(name, rawPhone, dialCode, note)
                } else {
                    onEditManualContact(editing.friendId, name, rawPhone, dialCode, note)
                }
                showAddContactDialog = false
                editingContact = null
            }
        )
    }

    if (showRedeemInviteDialog) {
        RedeemInviteLinkDialog(
            isMutating = friendsState.isMutating,
            onDismiss = { showRedeemInviteDialog = false },
            onRedeem = { linkOrCode ->
                showRedeemInviteDialog = false
                onRedeemInviteLink(linkOrCode)
            }
        )
    }

    linkingContact?.let { contact ->
        LinkContactToFriendDialog(
            contact = contact,
            registeredFriends = friendsState.registeredFriends,
            isMutating = friendsState.isMutating,
            onDismiss = { linkingContact = null },
            onConfirmLink = { targetProfile ->
                linkingContact = null
                onLinkManualContact(contact, targetProfile)
            }
        )
    }

    selectedFriendForDetail?.let { friend ->
        val linkedUid = friend.linkedUid.orEmpty()
        val hydratedProfile = friendsState.directoryProfilesByUid[linkedUid]
        val isHydrating = linkedUid in friendsState.hydratingProfileUids
        val presence = chatHubState.presenceByFriendUid[linkedUid]
            ?: chatHubState.conversationsByFriendUid[linkedUid]?.peerPresence
        val savedUpiId = chatHubState.upiIdsByFriendUid[linkedUid]
        val friendBalance = vaultState.friendNetBalances.firstOrNull { it.friendUid == linkedUid }
        val sharedSplits = remember(vaultState.splitExpenses, linkedUid) {
            vaultState.splitExpenses
                .filter { linkedUid.isNotBlank() && linkedUid in it.participantUids }
                .sortedWith(compareBy<SharedExpenseSplit> { it.isSettled }.thenByDescending { it.createdAtMs })
        }
        val activeLedgers = remember(vaultState.sharedLedgers, linkedUid) {
            vaultState.sharedLedgers
                .filter { !it.isArchived && linkedUid.isNotBlank() && linkedUid in it.memberUids }
                .sortedByDescending { it.effectiveLastActivityMs }
        }
        FriendDetailBottomSheet(
            friend = friend,
            hydratedProfile = hydratedProfile,
            isHydrating = isHydrating,
            viewerUid = vaultState.uid,
            presenceStatus = presence,
            savedUpiId = savedUpiId,
            netBalanceSummary = friendBalance,
            sharedSplits = sharedSplits,
            activeLedgers = activeLedgers,
            isMutating = friendsState.isMutating,
            onDismiss = { selectedFriendForDetail = null },
            onOpenChat = {
                selectedFriendForDetail = null
                if (linkedUid.isNotBlank()) {
                    onOpenChat(
                        linkedUid,
                        hydratedProfile?.displayName?.takeIf { it.isNotBlank() } ?: friend.displayName,
                        hydratedProfile?.username
                    )
                }
            },
            onOpenSplitsSection = {
                selectedFriendForDetail = null
                onSelectSection(FriendsHubSection.SPLITS)
            },
            onOpenLedger = { ledgerId ->
                selectedFriendForDetail = null
                onSelectLedger(ledgerId)
            },
            onRemoveFriend = {
                selectedFriendForDetail = null
                pendingRemoveFriend = friend
            }
        )
    }

    inspectedProfile?.let { profile ->
        val rel = friendsState.relationshipWith(profile.uid)
        val matchingReq = friendsState.friendRequests.firstOrNull {
            it.status == com.example.friends.FriendRequestStatus.PENDING &&
                ((it.fromUid == friendsState.uid && it.toUid == profile.uid) ||
                    (it.fromUid == profile.uid && it.toUid == friendsState.uid))
        }
        val friendBalance = vaultState.friendNetBalances.firstOrNull { it.friendUid == profile.uid }
        val presence = chatHubState.presenceByFriendUid[profile.uid]
        PublicProfileDetailDialog(
            profile = profile,
            relationship = rel,
            matchingRequest = matchingReq,
            isMutating = friendsState.isMutating,
            onDismiss = { inspectedProfile = null },
            onSendRequest = {
                inspectedProfile = null
                onSendFriendRequest(profile)
            },
            onAcceptRequest = { req ->
                inspectedProfile = null
                onAcceptFriendRequest(req)
            },
            onRejectRequest = { req ->
                inspectedProfile = null
                onRejectFriendRequest(req)
            },
            onCancelRequest = { req ->
                inspectedProfile = null
                onCancelFriendRequest(req)
            },
            onRemoveFriend = {
                val friendRecord = friendsState.registeredFriends.firstOrNull { it.linkedUid == profile.uid }
                inspectedProfile = null
                if (friendRecord != null) pendingRemoveFriend = friendRecord
            },
            presenceStatus = presence,
            netBalanceSummary = friendBalance,
            onStartChat = if (rel == RelationshipStatus.FRIEND) {
                {
                    inspectedProfile = null
                    onOpenChat(profile.uid, profile.displayName, profile.username)
                }
            } else null
        )
    }

    pendingRemoveFriend?.let { friend ->
        ConfirmDestructiveFriendActionDialog(
            title = "Remove Friend?",
            message = "Remove ${friend.displayName} from your registered friends list? Existing shared lending history will not be deleted.",
            confirmLabel = "Remove",
            onDismiss = { pendingRemoveFriend = null },
            onConfirm = {
                pendingRemoveFriend = null
                onRemoveFriend(friend)
            }
        )
    }

    pendingDeleteContact?.let { contact ->
        ConfirmDestructiveFriendActionDialog(
            title = "Delete Private Contact?",
            message = "Delete \"${contact.displayName}\" and revoke any active invitation link?",
            confirmLabel = "Delete",
            onDismiss = { pendingDeleteContact = null },
            onConfirm = {
                pendingDeleteContact = null
                onDeleteManualContact(contact)
            }
        )
    }
}

@Composable
private fun IdentityPrivacyHeaderCard(
    friendsState: FriendsUiState,
    onOpenPrivacy: () -> Unit,
    onOpenRedeemInvite: () -> Unit
) {
    val vaultColors = VaultTheme.colors
    val isDiscoverable = friendsState.myDirectoryProfile?.discoverabilityEnabled == true
    val myUsername = friendsState.myDirectoryProfile?.username?.takeIf { it.isNotBlank() }

    VaultCard {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Discovery Privacy",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        VaultStatusBadge(
                            label = if (isDiscoverable) "Visible" else "Hidden",
                            tint = if (isDiscoverable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            containerColor = if (isDiscoverable) MaterialTheme.colorScheme.primaryContainer else vaultColors.surfaceElevated
                        )
                    }
                    Text(
                        text = if (isDiscoverable) {
                            if (myUsername != null) "Discoverable by Name, Email & @$myUsername" else "Discoverable by Name & Email"
                        } else {
                            "Hidden from registered user directory search"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onOpenPrivacy,
                    modifier = Modifier.testTag("open_discovery_privacy_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = "Configure discovery privacy and username",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            ResponsiveButtonPair(
                first = { mod ->
                    VaultOutlinedButton(
                        text = "Privacy & Handle",
                        icon = Icons.Filled.Tune,
                        minHeight = 44.dp,
                        onClick = onOpenPrivacy,
                        modifier = mod.testTag("friends_privacy_settings_cta")
                    )
                },
                second = { mod ->
                    VaultOutlinedButton(
                        text = "Redeem Invite",
                        icon = Icons.Filled.Link,
                        minHeight = 44.dp,
                        onClick = onOpenRedeemInvite,
                        modifier = mod.testTag("friends_redeem_invite_cta")
                    )
                }
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RegisteredUserDiscoveryCard(
    state: FriendsUiState,
    onSetSearchMode: (DiscoverySearchMode) -> Unit,
    onQueryChange: (String) -> Unit,
    onClearSearch: () -> Unit,
    onSubmitUsernameSearch: () -> Unit,
    onSubmitEmailSearch: () -> Unit,
    onInspectProfile: (PublicUserProfile) -> Unit,
    onSendRequest: (PublicUserProfile) -> Unit
) {
    val vaultColors = VaultTheme.colors

    VaultCard {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Find Registered Users",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Search people on VaultLedger to split bills and sync reminders.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                VaultFilterChip(
                    selected = state.searchMode == DiscoverySearchMode.NAME,
                    onClick = { onSetSearchMode(DiscoverySearchMode.NAME) },
                    label = "By Name",
                    modifier = Modifier.testTag("search_mode_name")
                )
                VaultFilterChip(
                    selected = state.searchMode == DiscoverySearchMode.EMAIL,
                    onClick = { onSetSearchMode(DiscoverySearchMode.EMAIL) },
                    label = "By Email",
                    modifier = Modifier.testTag("search_mode_email")
                )
                VaultFilterChip(
                    selected = state.searchMode == DiscoverySearchMode.USERNAME,
                    onClick = { onSetSearchMode(DiscoverySearchMode.USERNAME) },
                    label = "By @Username",
                    modifier = Modifier.testTag("search_mode_username")
                )
            }

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onQueryChange,
                label = {
                    Text(
                        when (state.searchMode) {
                            DiscoverySearchMode.NAME -> "Search by name or email"
                            DiscoverySearchMode.EMAIL -> "Enter registered email ID"
                            DiscoverySearchMode.USERNAME -> "Enter @username handle"
                        }
                    )
                },
                prefix = if (state.searchMode == DiscoverySearchMode.USERNAME) {
                    { Text("@") }
                } else null,
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = onClearSearch,
                            modifier = Modifier.testTag("clear_friend_search_button")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = VaultInputShape,
                colors = vaultTextFieldColors(),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (state.searchMode == DiscoverySearchMode.EMAIL) {
                        KeyboardType.Email
                    } else {
                        KeyboardType.Text
                    },
                    imeAction = ImeAction.Search
                ),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        when (state.searchMode) {
                            DiscoverySearchMode.USERNAME -> onSubmitUsernameSearch()
                            DiscoverySearchMode.EMAIL -> onSubmitEmailSearch()
                            DiscoverySearchMode.NAME -> Unit
                        }
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("friend_discovery_search_input")
            )

            if (state.searchMode == DiscoverySearchMode.EMAIL) {
                VaultPrimaryButton(
                    text = if (state.isSearching) "Searching..." else "Search by Email",
                    icon = Icons.Filled.Search,
                    enabled = !state.isSearching && state.searchQuery.isNotBlank(),
                    onClick = onSubmitEmailSearch,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("submit_email_search_button")
                )
            } else if (state.searchMode == DiscoverySearchMode.USERNAME) {
                VaultPrimaryButton(
                    text = if (state.isSearching) "Searching..." else "Search @Username",
                    icon = Icons.Filled.Search,
                    enabled = !state.isSearching && state.searchQuery.isNotBlank(),
                    onClick = onSubmitUsernameSearch,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("submit_username_search_button")
                )
            }

            if (state.isSearching) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(
                        text = "Searching registered VaultLedger users...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (!state.searchInfoNotice.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = vaultColors.infoContainer.copy(alpha = 0.55f),
                    border = BorderStroke(1.dp, vaultColors.info.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Info,
                            contentDescription = null,
                            tint = vaultColors.info,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = state.searchInfoNotice,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            if (!state.searchError.isNullOrBlank()) {
                Text(
                    text = state.searchError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            if (!state.isSearching &&
                state.hasExecutedSearch &&
                state.searchResults.isEmpty() &&
                state.searchError.isNullOrBlank() &&
                state.searchInfoNotice.isNullOrBlank()
            ) {
                Text(
                    text = "No matching registered VaultLedger user found. Make sure they have signed in to VaultLedger, or invite them from Contacts.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            state.searchResults.forEach { profile ->
                val rel = state.relationshipWith(profile.uid)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = vaultColors.surfaceElevated,
                    border = BorderStroke(1.dp, vaultColors.borderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onInspectProfile(profile) }
                        .testTag("search_result_${profile.uid}")
                ) {
                    val metrics = VaultTheme.metrics
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val stackAction = maxWidth < 292.dp || metrics.fontScale > 1.25f
                        val statusOrAction: @Composable (Modifier) -> Unit = { actionMod ->
                            when (rel) {
                                RelationshipStatus.NONE -> {
                                    VaultPrimaryButton(
                                        text = "Add",
                                        icon = Icons.Filled.PersonAdd,
                                        enabled = !state.isMutating,
                                        minHeight = 42.dp,
                                        onClick = { onSendRequest(profile) },
                                        modifier = actionMod
                                    )
                                }

                                RelationshipStatus.FRIEND -> {
                                    VaultStatusBadge(
                                        label = "Friends",
                                        icon = Icons.Filled.Check,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }

                                RelationshipStatus.OUTGOING_PENDING -> {
                                    VaultStatusBadge(
                                        label = "Pending",
                                        icon = Icons.Filled.Info,
                                        tint = vaultColors.info
                                    )
                                }

                                RelationshipStatus.INCOMING_PENDING -> {
                                    VaultStatusBadge(
                                        label = "Review",
                                        icon = Icons.Filled.MarkEmailUnread,
                                        tint = vaultColors.warning
                                    )
                                }

                                RelationshipStatus.SELF -> Unit
                            }
                        }

                        val subtitle = buildString {
                            if (!profile.username.isNullOrBlank()) append("@${profile.username}")
                            if (profile.email.isNotBlank()) {
                                if (isNotEmpty()) append(" · ")
                                append(profile.email)
                            }
                            if (isEmpty()) append("VaultLedger Member")
                        }

                        if (stackAction) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    VaultAvatar(name = profile.displayName, size = 38.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = profile.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                statusOrAction(Modifier.fillMaxWidth())
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    VaultAvatar(name = profile.displayName, size = 38.dp)
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = profile.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = subtitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                statusOrAction(Modifier)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RegisteredFriendRowCard(
    friend: FriendRecord,
    hydratedUsername: String? = null,
    chatSummary: ChatConversationSummary? = null,
    presenceStatus: PresenceDisplayStatus? = null,
    onInspect: () -> Unit,
    onOpenChatClick: () -> Unit = {},
    onRemoveClick: () -> Unit
) {
    val unreadCount = chatSummary?.unreadCount ?: 0
    val isOnline = presenceStatus?.isOnlineDotVisible == true

    VaultCard(
        modifier = Modifier
            .clickable(onClick = onInspect)
            .testTag("registered_friend_card_${friend.friendId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box {
                    VaultAvatar(
                        name = friend.displayName,
                        size = 42.dp,
                        accentColor = MaterialTheme.colorScheme.primary
                    )
                    if (isOnline) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(2.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = friend.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(
                            imageVector = Icons.Filled.VerifiedUser,
                            contentDescription = "Verified registered user",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        if (unreadCount > 0) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = unreadCount.coerceAtMost(99).toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }
                    val cleanHandle = hydratedUsername?.takeIf { it.isNotBlank() }?.let { "@$it" }
                    val subtitle = when {
                        chatSummary != null && chatSummary.lastMessageAtMs > 0L -> chatSummary.lastMessagePreview
                        cleanHandle != null && presenceStatus != null && presenceStatus != PresenceDisplayStatus.Offline ->
                            "$cleanHandle · ${presenceStatus.displayLabel}"
                        cleanHandle != null -> cleanHandle
                        presenceStatus != null && presenceStatus != PresenceDisplayStatus.Offline -> presenceStatus.displayLabel
                        !friend.legacyContactId.isNullOrBlank() -> "Registered Friend · Linked Contact History"
                        else -> "Tap to view profile or start a private chat"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (unreadCount > 0 || isOnline) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        fontWeight = if (unreadCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onOpenChatClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("chat_friend_${friend.friendId}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Chat,
                        contentDescription = "Chat with ${friend.displayName}",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = onRemoveClick,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("remove_friend_${friend.friendId}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.PersonRemove,
                        contentDescription = "Remove friend",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun IncomingRequestCard(
    request: FriendRequest,
    isMutating: Boolean,
    onAccept: () -> Unit,
    onReject: () -> Unit
) {
    VaultCard(
        accentBorder = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
        modifier = Modifier.testTag("incoming_request_${request.requestId}")
    ) {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                VaultAvatar(name = request.fromDisplayName, size = 40.dp)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = request.fromDisplayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Wants to connect with you on VaultLedger.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            ResponsiveButtonPair(
                first = { mod ->
                    VaultOutlinedButton(
                        text = "Decline",
                        enabled = !isMutating,
                        minHeight = 44.dp,
                        onClick = onReject,
                        modifier = mod.testTag("reject_request_${request.requestId}")
                    )
                },
                second = { mod ->
                    VaultPrimaryButton(
                        text = "Accept",
                        icon = Icons.Filled.Check,
                        enabled = !isMutating,
                        minHeight = 44.dp,
                        onClick = onAccept,
                        modifier = mod.testTag("accept_request_${request.requestId}")
                    )
                }
            )
        }
    }
}

@Composable
private fun OutgoingRequestCard(
    request: FriendRequest,
    isMutating: Boolean,
    onCancel: () -> Unit
) {
    val metrics = VaultTheme.metrics
    VaultCard(modifier = Modifier.testTag("outgoing_request_${request.requestId}")) {
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val stackAction = maxWidth < 296.dp || metrics.fontScale > 1.25f
            if (stackAction) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(VaultSpacing.CardPadding),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        VaultAvatar(name = request.toDisplayName, size = 40.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = request.toDisplayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Awaiting confirmation",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    VaultOutlinedButton(
                        text = "Cancel",
                        enabled = !isMutating,
                        minHeight = 44.dp,
                        onClick = onCancel,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cancel_request_${request.requestId}")
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(VaultSpacing.CardPadding),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        VaultAvatar(name = request.toDisplayName, size = 40.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = request.toDisplayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Awaiting confirmation",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    VaultOutlinedButton(
                        text = "Cancel",
                        enabled = !isMutating,
                        minHeight = 44.dp,
                        onClick = onCancel,
                        modifier = Modifier.testTag("cancel_request_${request.requestId}")
                    )
                }
            }
        }
    }
}

@Composable
private fun ManualContactCard(
    contact: FriendRecord,
    isMutating: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onInviteSms: () -> Unit,
    onLinkAccount: () -> Unit
) {
    val vaultColors = VaultTheme.colors

    VaultCard(modifier = Modifier.testTag("manual_contact_${contact.friendId}")) {
        Column(
            modifier = Modifier.padding(VaultSpacing.CardPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    VaultAvatar(name = contact.displayName, size = 40.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = contact.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                contact.decryptionError -> "Locked (Restore your security key to view)"
                                contact.phoneE164.isNotBlank() -> PhoneNumberNormalizer.maskForDisplay(contact.phoneE164)
                                else -> "Private Contact"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (contact.decryptionError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }

                Row {
                    IconButton(
                        onClick = onEdit,
                        enabled = !contact.decryptionError && !isMutating,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("edit_contact_${contact.friendId}")
                    ) {
                        Icon(
                            Icons.Filled.Edit,
                            contentDescription = "Edit contact",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDelete,
                        enabled = !isMutating,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("delete_contact_${contact.friendId}")
                    ) {
                        Icon(
                            Icons.Filled.Delete,
                            contentDescription = "Delete contact",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }

            if (!contact.decryptionError && contact.note.isNotBlank()) {
                Text(
                    text = contact.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val statusLabel = when {
                contact.isLinked -> "Linked to Registered Account"
                contact.inviteStatus == FriendInviteStatus.INVITE_DRAFTED -> "SMS Invite Drafted · Pending Sign-Up"
                else -> "Private Contact"
            }
            VaultStatusBadge(
                label = statusLabel,
                icon = if (contact.isLinked) Icons.Filled.VerifiedUser else Icons.Filled.Lock,
                tint = if (contact.isLinked) MaterialTheme.colorScheme.primary else vaultColors.info
            )

            if (!contact.isLinked) {
                ResponsiveButtonPair(
                    first = { mod ->
                        VaultPrimaryButton(
                            text = "Invite via SMS",
                            icon = Icons.Filled.Sms,
                            enabled = !contact.decryptionError && !isMutating,
                            minHeight = 44.dp,
                            onClick = onInviteSms,
                            modifier = mod.testTag("invite_sms_${contact.friendId}")
                        )
                    },
                    second = { mod ->
                        VaultOutlinedButton(
                            text = "Link Account",
                            icon = Icons.Filled.Link,
                            enabled = !isMutating,
                            minHeight = 44.dp,
                            onClick = onLinkAccount,
                            modifier = mod.testTag("link_contact_${contact.friendId}")
                        )
                    }
                )
            }
        }
    }
}
