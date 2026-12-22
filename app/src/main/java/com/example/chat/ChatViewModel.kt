package com.example.chat

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.LedgerFormatting
import com.example.firebase.SyncStreamEvent
import com.example.firebase.VaultSyncStatus
import com.example.friends.FriendRecord
import com.example.notifications.BudgetAlertNotifier
import com.example.notifications.ChatNotificationSink
import com.example.notifications.NoOpChatNotificationSink
import com.example.security.LocalPreferencesStore
import com.example.security.VaultCryptoManager
import com.example.splits.FriendNetBalanceSummary
import com.example.splits.SplitExpenseDataSource
import com.example.splits.SplitExpenseRepository
import com.example.splits.SplitType
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class ChatHubUiState(
    val uid: String = "",
    val identityReady: Boolean = false,
    val conversationsByFriendUid: Map<String, ChatConversationSummary> = emptyMap(),
    val presenceByFriendUid: Map<String, PresenceDisplayStatus> = emptyMap(),
    val upiIdsByFriendUid: Map<String, String> = emptyMap(),
    val totalUnreadCount: Int = 0,
    val showOnlineStatus: Boolean = true,
    val showLastSeen: Boolean = true,
    val chatNotificationsEnabled: Boolean = true,
    val savedUpiId: String = "",
    val statusMessage: String? = null,
    val errorMessage: String? = null
)

data class ActiveChatUiState(
    val isOpen: Boolean = false,
    val conversationId: String = "",
    val friendUid: String = "",
    val friendName: String = "",
    val friendUsername: String? = null,
    val myPublicKeyB64: String = "",
    val conversation: ChatConversation? = null,
    val messages: List<ChatMessage> = emptyList(),
    val myParticipantState: ConversationParticipantState? = null,
    val peerParticipantState: ConversationParticipantState? = null,
    val peerProfile: UserChatPublicKeyProfile? = null,
    val peerPresence: PresenceDisplayStatus = PresenceDisplayStatus.Offline,
    val isPeerTyping: Boolean = false,
    val isMuted: Boolean = false,
    val isEncryptionReady: Boolean = false,
    val isWaitingForPeerKey: Boolean = false,
    val pageSize: Int = DEFAULT_PAGE_SIZE,
    val hasMoreHistory: Boolean = false,
    val searchQuery: String = "",
    val isSearchOpen: Boolean = false,
    val replyingTo: ChatMessage? = null,
    val editingMessage: ChatMessage? = null,
    val loggedToLedgerMessageIds: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val isSending: Boolean = false,
    val initialLastReadAtMs: Long = 0L,
    val hasCapturedReadWatermark: Boolean = false,
    val syncStatus: VaultSyncStatus = VaultSyncStatus(),
    val statusMessage: String? = null,
    val errorMessage: String? = null
) {
    val safetyNumber: String?
        get() {
            val peerPub = peerProfile?.publicKeyB64.orEmpty()
            val myPub = myPublicKeyB64
            if (myPub.isBlank() || peerPub.isBlank() || friendUid.isBlank()) return null
            val viewerUid = conversation?.participantUids?.firstOrNull { it != friendUid }.orEmpty()
            if (viewerUid.isBlank()) return null
            return ChatCryptoManager.computeSafetyNumber(
                uidA = viewerUid,
                publicKeyB64A = myPub,
                uidB = friendUid,
                publicKeyB64B = peerPub
            )
        }
    val pinnedMessage: ChatMessage?
        get() {
            val pinnedId = conversation?.pinnedMessageId
            return if (!pinnedId.isNullOrBlank()) {
                messages.firstOrNull { it.messageId == pinnedId && !it.isDeleted }
            } else {
                messages.lastOrNull { it.isPinned && !it.isDeleted }
            }
        }

    val filteredMessages: List<ChatMessage>
        get() = if (searchQuery.isBlank()) {
            messages
        } else {
            messages.filter { it.matchesSearchQuery(searchQuery) }
        }

    companion object {
        const val DEFAULT_PAGE_SIZE = 40
        const val PAGE_INCREMENT = 40
    }
}

/**
 * Lifecycle-aware ViewModel powering VaultLedger's E2EE 1:1 Friends Chat & Integrated Payments.
 *
 * Reuses [SplitExpenseDataSource] directly for payment requests, bill splits, payment claims,
 * confirmations, and Settle All so chat payment cards and the Splits ledger share one single
 * source of truth.
 */
class ChatViewModel(
    private val uid: String,
    private val displayName: String,
    private val chatRepository: ChatDataSource,
    private val chatCryptoManager: ChatCryptoManager,
    private val splitExpenseDataSource: SplitExpenseDataSource,
    private val notificationSink: ChatNotificationSink = NoOpChatNotificationSink,
    private val prefsStore: LocalPreferencesStore? = null,
    private val sharedKeyRevisionFlow: StateFlow<Int>? = null,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val enableBackgroundHeartbeats: Boolean = true,
    private val chatMediaStore: ChatMediaDataSource = NoOpChatMediaStore,
    private val remoteGateBlockedFlow: StateFlow<Boolean> = MutableStateFlow(false)
) : ViewModel() {

    private val _hubState = MutableStateFlow(ChatHubUiState(uid = uid))
    val hubState: StateFlow<ChatHubUiState> = _hubState.asStateFlow()

    private val _activeChatState = MutableStateFlow(ActiveChatUiState())
    val activeChatState: StateFlow<ActiveChatUiState> = _activeChatState.asStateFlow()

    private var conversationsById = LinkedHashMap<String, ChatConversation>()
    private val localReadTimestamps = LinkedHashMap<String, Long>()
    private val mutedConversations = LinkedHashMap<String, Boolean>()
    private val friendDisplayNames = LinkedHashMap<String, String>()
    private val notifiedMessageIds = LinkedHashSet<String>()
    private var initialConversationsHydrated = false
    private var myIdentity: ChatIdentityKeyMaterial? = null
    private var myIdentityCreatedAtMs: Long = 0L

    private var bootstrapJob: Job? = null
    private var conversationsJob: Job? = null
    private var presenceHeartbeatJob: Job? = null
    private var activeMessagesJob: Job? = null
    private var activeParticipantsJob: Job? = null
    private var activePeerProfileJob: Job? = null
    private var typingIdleClearJob: Job? = null
    private var keyRevisionJob: Job? = null
    private var prefsJob: Job? = null
    private val peerPresenceJobs = LinkedHashMap<String, Job>()

    private var isStoppedForSignOut = false
    private var isPausedByRemoteGate = remoteGateBlockedFlow.value
    private var hasStartedInitialBootstrap = false

    init {
        if (uid.isNotBlank()) {
            observeLocalPreferences()
            observeVaultKeyRevision()
            observeRemoteGate()
        }
    }

    private fun observeRemoteGate() {
        viewModelScope.launch {
            remoteGateBlockedFlow.collect { blocked ->
                isPausedByRemoteGate = blocked
                if (blocked) {
                    pauseSyncForRemoteGate()
                } else if (!isStoppedForSignOut && (!hasStartedInitialBootstrap || conversationsJob?.isActive != true)) {
                    hasStartedInitialBootstrap = true
                    bootstrapChatIdentityAndSync()
                }
            }
        }
    }

    /**
     * Pauses chat Firestore listeners and presence heartbeats during MAINTENANCE / FORCE_UPDATE
     * without sending presence writes or clearing local E2EE caches.
     */
    private fun pauseSyncForRemoteGate() {
        bootstrapJob?.cancel()
        conversationsJob?.cancel()
        presenceHeartbeatJob?.cancel()
        activeMessagesJob?.cancel()
        activeParticipantsJob?.cancel()
        activePeerProfileJob?.cancel()
        typingIdleClearJob?.cancel()
        peerPresenceJobs.values.forEach { it.cancel() }
        peerPresenceJobs.clear()
    }

    private fun observeLocalPreferences() {
        val store = prefsStore ?: return
        prefsJob?.cancel()
        prefsJob = viewModelScope.launch {
            launch {
                store.showOnlineStatusFlow.collectLatest { enabled ->
                    _hubState.update { it.copy(showOnlineStatus = enabled) }
                    publishPresenceNow(isOnline = true)
                }
            }
            launch {
                store.showLastSeenFlow.collectLatest { enabled ->
                    _hubState.update { it.copy(showLastSeen = enabled) }
                    publishPresenceNow(isOnline = true)
                }
            }
            launch {
                store.chatNotificationsEnabledFlow.collectLatest { enabled ->
                    _hubState.update { it.copy(chatNotificationsEnabled = enabled) }
                }
            }
            launch {
                store.defaultUpiIdFlow.collectLatest { upi ->
                    val cleaned = upi.trim().take(80)
                    _hubState.update { it.copy(savedUpiId = cleaned) }
                    publishPresenceNow(isOnline = true)
                }
            }
        }
    }

    private fun observeVaultKeyRevision() {
        val revFlow = sharedKeyRevisionFlow ?: return
        keyRevisionJob?.cancel()
        keyRevisionJob = viewModelScope.launch {
            var lastRev = revFlow.value
            revFlow.collectLatest { rev ->
                if (rev != lastRev) {
                    lastRev = rev
                    // Vault DEK recovered/updated -> re-attempt identity restore or backup re-wrap
                    if (!isStoppedForSignOut && !isPausedByRemoteGate) {
                        bootstrapChatIdentityAndSync()
                    }
                }
            }
        }
    }

    private fun bootstrapChatIdentityAndSync() {
        if (isStoppedForSignOut || isPausedByRemoteGate) return
        bootstrapJob?.cancel()
        bootstrapJob = viewModelScope.launch {
            if (isStoppedForSignOut || isPausedByRemoteGate) return@launch
            val cloudBackupResult = chatRepository.fetchIdentityBackup(uid).getOrNull()
            val cloudBackup = cloudBackupResult?.first
            myIdentityCreatedAtMs = cloudBackupResult?.second ?: 0L

            val (identity, backupToSave) = runCatching {
                chatCryptoManager.getOrCreateIdentity(uid = uid, cloudBackup = cloudBackup)
            }.getOrElse { err ->
                _hubState.update {
                    it.copy(errorMessage = "Could not set up private chat: ${err.localizedMessage ?: "please try again"}")
                }
                return@launch
            }

            myIdentity = identity
            val now = clock()
            if (cloudBackup == null || cloudBackup.keyId != backupToSave.keyId) {
                val created = if (myIdentityCreatedAtMs > 0L) myIdentityCreatedAtMs else now
                myIdentityCreatedAtMs = created
                chatRepository.saveIdentityBackup(
                    uid = uid,
                    backup = backupToSave,
                    createdAtMs = created,
                    updatedAtMs = now
                )
            }
            publishPresenceNow(isOnline = true)
            _hubState.update { it.copy(identityReady = true) }

            startConversationsListener()
            if (enableBackgroundHeartbeats) {
                startPresenceHeartbeat()
            }
        }
    }

    private fun startConversationsListener() {
        conversationsJob?.cancel()
        conversationsJob = viewModelScope.launch {
            chatRepository.observeConversationsWithSync(uid).collectLatest { event ->
                when (event) {
                    is SyncStreamEvent.Data -> {
                        val list = event.snapshot.data
                        val previousLastMsgIds = conversationsById.mapValues { it.value.lastMessageId }
                        conversationsById = LinkedHashMap(list.associateBy { it.conversationId })

                        // Watch peer profiles for friends in active conversations & backfill missing keys
                        list.forEach { conv ->
                            val peerUid = conv.peerUid(uid)
                            if (peerUid.isNotBlank()) {
                                ensurePeerPresenceObserved(peerUid)
                            }
                            if (initialConversationsHydrated) {
                                maybeNotifyNewMessage(conv, previousLastMsgIds[conv.conversationId])
                            }
                        }
                        initialConversationsHydrated = true

                        // Update active conversation metadata if open
                        val activeId = _activeChatState.value.conversationId
                        if (activeId.isNotBlank()) {
                            conversationsById[activeId]?.let { updatedConv ->
                                onActiveConversationUpdated(updatedConv)
                            }
                        }

                        rebuildConversationSummaries()
                    }
                    is SyncStreamEvent.Failed -> {
                        _activeChatState.update {
                            it.copy(syncStatus = it.syncStatus.copy(errorMessage = event.message))
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun startPresenceHeartbeat() {
        presenceHeartbeatJob?.cancel()
        presenceHeartbeatJob = viewModelScope.launch {
            while (!isStoppedForSignOut && !isPausedByRemoteGate) {
                delay(PRESENCE_HEARTBEAT_MS)
                if (isPausedByRemoteGate || isStoppedForSignOut) break
                publishPresenceNow(isOnline = true)
                // Re-evaluate peer stale cutoffs locally
                rebuildConversationSummaries()
                refreshActivePeerPresence()
            }
        }
    }

    private suspend fun publishPresenceNow(isOnline: Boolean) {
        if (isPausedByRemoteGate || (isOnline && isStoppedForSignOut)) return
        val identity = myIdentity ?: return
        val now = clock()
        val hub = _hubState.value
        val profile = UserChatPublicKeyProfile(
            uid = uid,
            publicKeyB64 = identity.publicKeyB64,
            keyId = identity.keyId,
            showOnlineStatus = hub.showOnlineStatus,
            showLastSeen = hub.showLastSeen,
            isOnline = isOnline && hub.showOnlineStatus,
            lastActiveAtMs = if (hub.showOnlineStatus || hub.showLastSeen) now else 0L,
            updatedAtMs = now,
            savedUpiId = hub.savedUpiId
        )
        chatRepository.publishPublicChatProfile(profile)
    }

    fun syncKnownFriends(friends: List<FriendRecord>) {
        friends.forEach { friend ->
            val fUid = friend.linkedUid
            if (!fUid.isNullOrBlank()) {
                friendDisplayNames[fUid] = friend.displayName
                ensurePeerPresenceObserved(fUid)
            }
        }
        rebuildConversationSummaries()
    }

    private fun ensurePeerPresenceObserved(friendUid: String) {
        if (friendUid.isBlank() || friendUid == uid || peerPresenceJobs.containsKey(friendUid)) return
        peerPresenceJobs[friendUid] = viewModelScope.launch {
            chatRepository.observeUserChatProfile(friendUid).collectLatest { profile ->
                val presence = profile?.toPresenceStatus(clock()) ?: PresenceDisplayStatus.Offline
                val peerUpi = profile?.savedUpiId?.trim().orEmpty()
                _hubState.update { state ->
                    val nextUpis = if (peerUpi.isNotBlank()) {
                        state.upiIdsByFriendUid + (friendUid to peerUpi)
                    } else {
                        state.upiIdsByFriendUid - friendUid
                    }
                    state.copy(
                        presenceByFriendUid = state.presenceByFriendUid + (friendUid to presence),
                        upiIdsByFriendUid = nextUpis
                    )
                }
                if (_activeChatState.value.friendUid == friendUid) {
                    _activeChatState.update {
                        it.copy(
                            peerProfile = profile,
                            peerPresence = presence,
                            myPublicKeyB64 = myIdentity?.publicKeyB64.orEmpty()
                        )
                    }
                }
                // Automatic E2EE key backfill if this friend just published their public key!
                if (profile != null && profile.publicKeyB64.isNotBlank()) {
                    val convId = ConversationIdHelper.deterministicId(uid, friendUid)
                    conversationsById[convId]?.let { conv ->
                        if (!conv.hasWrappedKeyFor(friendUid) && conv.hasWrappedKeyFor(uid)) {
                            backfillPeerWrappedKey(conv, friendUid, profile.publicKeyB64)
                        }
                    }
                }
                rebuildConversationSummaries()
            }
        }
    }

    private suspend fun backfillPeerWrappedKey(
        conversation: ChatConversation,
        friendUid: String,
        friendPublicKeyB64: String
    ) {
        val cek = chatCryptoManager.resolveConversationKey(uid, conversation, conversation.keyVersion)
            ?: return
        val wrappedForPeer = runCatching {
            chatCryptoManager.wrapConversationKeyForRecipient(
                cek = cek,
                conversationId = conversation.conversationId,
                keyVersion = conversation.keyVersion,
                recipientUid = friendUid,
                recipientPublicKeyB64 = friendPublicKeyB64
            )
        }.getOrNull() ?: return

        val updatedWrapped = conversation.wrappedKeys + (friendUid to wrappedForPeer)
        chatRepository.updateConversationKeys(
            conversation = conversation,
            newKeyVersion = conversation.keyVersion,
            newWrappedKeys = updatedWrapped,
            newKeyHistory = conversation.keyHistory,
            updatedAtMs = clock()
        )
    }

    /**
     * Opens (or deterministically initializes) a 1:1 E2EE conversation with an authorized friend.
     */
    fun openConversationWithFriend(
        friendUid: String,
        friendName: String,
        friendUsername: String? = null
    ) {
        if (friendUid.isBlank() || friendUid == uid) return
        friendDisplayNames[friendUid] = friendName
        val convId = ConversationIdHelper.deterministicId(uid, friendUid)
        val existingConv = conversationsById[convId]

        val initialWatermark = localReadTimestamps[convId] ?: 0L
        _activeChatState.value = ActiveChatUiState(
            isOpen = true,
            conversationId = convId,
            friendUid = friendUid,
            friendName = friendName,
            friendUsername = friendUsername,
            myPublicKeyB64 = myIdentity?.publicKeyB64.orEmpty(),
            conversation = existingConv,
            isLoading = true,
            isEncryptionReady = existingConv?.hasWrappedKeyFor(uid) == true,
            initialLastReadAtMs = initialWatermark,
            hasCapturedReadWatermark = initialWatermark > 0L
        )

        viewModelScope.launch {
            val identity = myIdentity ?: run {
                val cloudBackup = chatRepository.fetchIdentityBackup(uid).getOrNull()?.first
                val (idMat, backup) = chatCryptoManager.getOrCreateIdentity(uid, cloudBackup)
                myIdentity = idMat
                if (cloudBackup == null) {
                    val now = clock()
                    chatRepository.saveIdentityBackup(uid, backup, now, now)
                }
                publishPresenceNow(isOnline = true)
                idMat
            }

            val peerProfile = chatRepository.fetchUserChatProfile(friendUid).getOrNull()
            val peerPresence = peerProfile?.toPresenceStatus(clock()) ?: PresenceDisplayStatus.Offline
            _activeChatState.update {
                it.copy(peerProfile = peerProfile, peerPresence = peerPresence)
            }

            val conversationResult = if (existingConv != null) {
                Result.success(existingConv)
            } else {
                val cek = chatCryptoManager.generateConversationKey()
                val wrapped = LinkedHashMap<String, String>()
                wrapped[uid] = chatCryptoManager.wrapConversationKeyForRecipient(
                    cek = cek,
                    conversationId = convId,
                    keyVersion = 1,
                    recipientUid = uid,
                    recipientPublicKeyB64 = identity.publicKeyB64
                )
                if (peerProfile != null && peerProfile.publicKeyB64.isNotBlank()) {
                    wrapped[friendUid] = chatCryptoManager.wrapConversationKeyForRecipient(
                        cek = cek,
                        conversationId = convId,
                        keyVersion = 1,
                        recipientUid = friendUid,
                        recipientPublicKeyB64 = peerProfile.publicKeyB64
                    )
                }
                chatCryptoManager.cacheConversationKey(uid, convId, 1, cek)
                chatRepository.getOrCreateConversation(
                    myUid = uid,
                    friendUid = friendUid,
                    initialWrappedKeys = wrapped,
                    nowMs = clock()
                )
            }

            conversationResult.onSuccess { conv ->
                conversationsById[conv.conversationId] = conv
                // If peer key wasn't wrapped yet but peer profile now exists, backfill immediately
                if (!conv.hasWrappedKeyFor(friendUid) && conv.hasWrappedKeyFor(uid) &&
                    peerProfile != null && peerProfile.publicKeyB64.isNotBlank()
                ) {
                    backfillPeerWrappedKey(conv, friendUid, peerProfile.publicKeyB64)
                }
                onActiveConversationUpdated(conv)
                startActiveConversationListeners(conv.conversationId, friendUid)
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = err.localizedMessage
                            ?: "Unable to start private chat. Make sure you are connected friends."
                    )
                }
            }
        }
    }

    fun closeActiveConversation() {
        val convId = _activeChatState.value.conversationId
        val wasTyping = _activeChatState.value.myParticipantState?.isTyping == true
        if (convId.isNotBlank() && wasTyping) {
            viewModelScope.launch { updateMyTypingFlag(convId, isTyping = false) }
        }
        activeMessagesJob?.cancel()
        activeParticipantsJob?.cancel()
        activePeerProfileJob?.cancel()
        typingIdleClearJob?.cancel()
        _activeChatState.value = ActiveChatUiState()
    }

    private fun startActiveConversationListeners(conversationId: String, friendUid: String) {
        observeActiveMessages(conversationId, _activeChatState.value.pageSize)

        activeParticipantsJob?.cancel()
        activeParticipantsJob = viewModelScope.launch {
            chatRepository.observeParticipants(conversationId).collectLatest { states ->
                val mine = states.firstOrNull { it.uid == uid }
                val peer = states.firstOrNull { it.uid == friendUid }
                if (mine != null) {
                    localReadTimestamps[conversationId] = maxOf(
                        localReadTimestamps[conversationId] ?: 0L,
                        mine.lastReadAtMs
                    )
                    mutedConversations[conversationId] = mine.muted
                }
                val now = clock()
                _activeChatState.update { state ->
                    val capturedWatermark = if (!state.hasCapturedReadWatermark && mine != null) {
                        true
                    } else {
                        state.hasCapturedReadWatermark
                    }
                    val nextInitialRead = if (!state.hasCapturedReadWatermark && mine != null) {
                        maxOf(state.initialLastReadAtMs, mine.lastReadAtMs)
                    } else {
                        state.initialLastReadAtMs
                    }
                    state.copy(
                        myParticipantState = mine,
                        peerParticipantState = peer,
                        isPeerTyping = peer?.isActivelyTyping(now) == true,
                        isMuted = mine?.muted == true,
                        initialLastReadAtMs = nextInitialRead,
                        hasCapturedReadWatermark = capturedWatermark
                    )
                }
                rebuildConversationSummaries()
            }
        }

        activePeerProfileJob?.cancel()
        activePeerProfileJob = viewModelScope.launch {
            chatRepository.observeUserChatProfile(friendUid).collectLatest { profile ->
                val presence = profile?.toPresenceStatus(clock()) ?: PresenceDisplayStatus.Offline
                _activeChatState.update {
                    it.copy(peerProfile = profile, peerPresence = presence)
                }
            }
        }
    }

    private fun observeActiveMessages(conversationId: String, limit: Int) {
        activeMessagesJob?.cancel()
        activeMessagesJob = viewModelScope.launch {
            chatRepository.observeMessagesWithSync(conversationId, limit).collectLatest { event ->
                when (event) {
                    is SyncStreamEvent.Data -> {
                        val conv = _activeChatState.value.conversation ?: conversationsById[conversationId]
                        val decrypted = event.snapshot.data.map { msg -> decryptMessage(conv, msg) }
                        val latestTimestamp = decrypted.maxOfOrNull { it.createdAtMs } ?: 0L

                        _activeChatState.update {
                            it.copy(
                                messages = decrypted,
                                isLoading = false,
                                hasMoreHistory = decrypted.size >= limit,
                                syncStatus = VaultSyncStatus(
                                    isFromCache = event.snapshot.isFromCache,
                                    hasPendingWrites = event.snapshot.hasPendingWrites
                                )
                            )
                        }

                        // Automatically mark incoming unread messages as delivered + read while open
                        val unreadIncoming = decrypted.filter {
                            !it.isMine(uid) && (it.readAtMs == 0L || it.deliveredAtMs == 0L)
                        }
                        if (unreadIncoming.isNotEmpty() || latestTimestamp > (localReadTimestamps[conversationId] ?: 0L)) {
                            markConversationRead(conversationId, unreadIncoming, latestTimestamp)
                        }
                    }
                    is SyncStreamEvent.Failed -> {
                        _activeChatState.update {
                            it.copy(
                                isLoading = false,
                                syncStatus = it.syncStatus.copy(errorMessage = event.message)
                            )
                        }
                    }
                    else -> Unit
                }
            }
        }
    }

    private fun onActiveConversationUpdated(conv: ChatConversation) {
        val currentMessages = _activeChatState.value.messages
        val reDecrypted = if (currentMessages.any { it.decryptionError }) {
            currentMessages.map { decryptMessage(conv, it) }
        } else {
            currentMessages
        }
        val myReady = conv.hasWrappedKeyFor(uid)
        val peerReady = conv.hasWrappedKeyFor(conv.peerUid(uid))
        _activeChatState.update {
            it.copy(
                conversation = conv,
                messages = reDecrypted,
                isEncryptionReady = myReady,
                isWaitingForPeerKey = !myReady || !peerReady
            )
        }
    }

    fun loadMoreMessages() {
        val active = _activeChatState.value
        if (!active.isOpen || active.conversationId.isBlank() || !active.hasMoreHistory) return
        val nextSize = active.pageSize + ActiveChatUiState.PAGE_INCREMENT
        _activeChatState.update { it.copy(pageSize = nextSize) }
        observeActiveMessages(active.conversationId, nextSize)
    }

    // -------------------------------------------------------------------------
    // Messaging Actions (Send, Reply, Edit, Delete, Pin, Search, Typing, Mute)
    // -------------------------------------------------------------------------

    fun onComposerTextChanged(text: String) {
        val convId = _activeChatState.value.conversationId
        if (convId.isBlank()) return
        val nowTyping = text.isNotBlank()
        typingIdleClearJob?.cancel()
        if (nowTyping) {
            val prevState = _activeChatState.value.myParticipantState
            val shouldPing = prevState?.isTyping != true ||
                (clock() - (prevState.typingUpdatedAtMs)) > 2_500L
            if (shouldPing) {
                viewModelScope.launch { updateMyTypingFlag(convId, isTyping = true) }
            }
            typingIdleClearJob = viewModelScope.launch {
                delay(ConversationParticipantState.TYPING_IDLE_DEBOUNCE_MS)
                updateMyTypingFlag(convId, isTyping = false)
            }
        } else {
            if (_activeChatState.value.myParticipantState?.isTyping == true) {
                viewModelScope.launch { updateMyTypingFlag(convId, isTyping = false) }
            }
        }
    }

    fun sendTextMessage(rawText: String) {
        val clean = rawText.trim()
        if (clean.isEmpty()) return
        val active = _activeChatState.value
        val editing = active.editingMessage
        if (editing != null) {
            submitEditMessage(editing, clean)
            return
        }

        val reply = active.replyingTo
        val payload = DecryptedChatPayload(
            text = clean.take(4000),
            replyToMessageId = reply?.messageId.orEmpty(),
            replyToSenderUid = reply?.senderUid.orEmpty(),
            replyPreviewSnippet = reply?.decryptedPayload?.toPreviewSnippet(reply.messageType).orEmpty()
        )
        sendEncryptedMessage(
            type = ChatMessageType.TEXT,
            payload = payload,
            referenceId = ""
        )
    }

    /**
     * Encrypts a high-resolution JPEG photo/receipt with a per-blob AES-256-GCM key and uploads
     * the ciphertext to Firebase Storage, storing only the key/IV/path + tiny thumbnail inside
     * the E2EE Firestore message envelope. Falls back cleanly to inline JPEG if Storage is
     * unavailable or offline.
     */
    fun sendEncryptedImageMessage(
        jpegBytes: ByteArray,
        caption: String = "",
        thumbnailBytes: ByteArray? = null
    ) {
        if (jpegBytes.isEmpty()) return
        val active = _activeChatState.value
        val convId = active.conversationId
        if (convId.isBlank()) return
        val reply = active.replyingTo
        val cleanCaption = caption.trim().take(240)
        val thumbB64 = thumbnailBytes
            ?.takeIf { it.isNotEmpty() && it.size <= MAX_INLINE_THUMB_BYTES }
            ?.let { java.util.Base64.getEncoder().encodeToString(it) }
            .orEmpty()

        viewModelScope.launch {
            _activeChatState.update { it.copy(isSending = true) }
            val mediaId = "img_${java.util.UUID.randomUUID().toString().replace("-", "").take(16)}"
            val uploadResult = if (jpegBytes.size <= FirebaseChatMediaStore.MAX_PLAIN_UPLOAD_BYTES) {
                chatMediaStore.uploadEncryptedImage(convId, mediaId, jpegBytes)
            } else {
                Result.failure(IllegalArgumentException("Image exceeds upload limit."))
            }

            uploadResult.onSuccess { uploaded ->
                val payload = DecryptedChatPayload(
                    imageJpegB64 = thumbB64,
                    imageCaption = cleanCaption,
                    imageStoragePath = uploaded.storagePath,
                    imageMediaKeyB64 = uploaded.keyB64,
                    imageMediaIvB64 = uploaded.ivB64,
                    imageByteSize = uploaded.plainByteSize,
                    replyToMessageId = reply?.messageId.orEmpty(),
                    replyToSenderUid = reply?.senderUid.orEmpty(),
                    replyPreviewSnippet = reply?.decryptedPayload?.toPreviewSnippet(reply.messageType).orEmpty()
                )
                sendEncryptedMessage(
                    type = ChatMessageType.IMAGE,
                    payload = payload,
                    referenceId = ""
                )
            }.onFailure {
                val fallbackBytes = when {
                    jpegBytes.size <= MAX_ENCRYPTED_IMAGE_BYTES -> jpegBytes
                    thumbnailBytes != null && thumbnailBytes.size <= MAX_ENCRYPTED_IMAGE_BYTES -> thumbnailBytes
                    else -> null
                }
                if (fallbackBytes != null) {
                    val b64 = java.util.Base64.getEncoder().encodeToString(fallbackBytes)
                    val payload = DecryptedChatPayload(
                        imageJpegB64 = b64,
                        imageCaption = cleanCaption,
                        replyToMessageId = reply?.messageId.orEmpty(),
                        replyToSenderUid = reply?.senderUid.orEmpty(),
                        replyPreviewSnippet = reply?.decryptedPayload?.toPreviewSnippet(reply.messageType).orEmpty()
                    )
                    sendEncryptedMessage(
                        type = ChatMessageType.IMAGE,
                        payload = payload,
                        referenceId = ""
                    )
                } else {
                    _activeChatState.update {
                        it.copy(
                            isSending = false,
                            errorMessage = "Unable to upload encrypted photo. Check your connection and try again."
                        )
                    }
                }
            }
        }
    }

    suspend fun loadDecryptedImageBytes(payload: DecryptedChatPayload): Result<ByteArray> {
        if (payload.hasRemoteEncryptedImage) {
            val remote = chatMediaStore.downloadAndDecryptImage(
                storagePath = payload.imageStoragePath,
                keyB64 = payload.imageMediaKeyB64,
                ivB64 = payload.imageMediaIvB64
            )
            if (remote.isSuccess) return remote
            if (payload.imageJpegB64.isNotBlank()) {
                return runCatching { java.util.Base64.getDecoder().decode(payload.imageJpegB64) }
            }
            return remote
        }
        return if (payload.imageJpegB64.isNotBlank()) {
            runCatching { java.util.Base64.getDecoder().decode(payload.imageJpegB64) }
        } else {
            Result.failure(IllegalArgumentException("No image data found."))
        }
    }

    fun toggleReaction(message: ChatMessage, emoji: String) {
        val convId = _activeChatState.value.conversationId
        if (convId.isBlank() || message.isDeleted) return
        viewModelScope.launch {
            chatRepository.toggleMessageReaction(
                conversationId = convId,
                message = message,
                actorUid = uid,
                emoji = emoji,
                updatedAtMs = clock()
            )
        }
    }

    fun markMessageLoggedToLedger(messageId: String) {
        if (messageId.isBlank()) return
        _activeChatState.update {
            it.copy(
                loggedToLedgerMessageIds = it.loggedToLedgerMessageIds + messageId,
                statusMessage = "Logged to your personal VaultLedger history."
            )
        }
    }

    private fun submitEditMessage(message: ChatMessage, newText: String) {
        val active = _activeChatState.value
        val conv = active.conversation ?: return
        if (!message.isMine(uid) || message.messageType != ChatMessageType.TEXT || message.isDeleted) return

        viewModelScope.launch {
            _activeChatState.update { it.copy(isSending = true, editingMessage = null) }
            val cek = chatCryptoManager.resolveConversationKey(uid, conv, message.keyVersion)
            if (cek == null) {
                _activeChatState.update {
                    it.copy(isSending = false, errorMessage = "Security key is not ready to edit this message.")
                }
                return@launch
            }
            val updatedPayload = (message.decryptedPayload ?: DecryptedChatPayload()).copy(text = newText.take(4000))
            val ciphertext = chatCryptoManager.encryptMessagePayload(
                cek = cek,
                conversationId = conv.conversationId,
                messageId = message.messageId,
                senderUid = uid,
                messageType = message.messageType,
                keyVersion = message.keyVersion,
                plaintextJson = ChatPayloadCodec.encode(updatedPayload)
            )
            val preview = if (conv.lastMessageId == message.messageId) {
                chatCryptoManager.encryptConversationPreview(
                    cek = cek,
                    conversationId = conv.conversationId,
                    keyVersion = message.keyVersion,
                    previewText = updatedPayload.toPreviewSnippet(message.messageType)
                )
            } else null

            chatRepository.editMessage(
                conversation = conv,
                message = message,
                newEncryptedPayload = ciphertext,
                editedAtMs = clock(),
                updatedEncryptedPreview = preview
            ).onSuccess {
                _activeChatState.update { it.copy(isSending = false, statusMessage = "Message edited.") }
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(isSending = false, errorMessage = err.localizedMessage ?: "Failed to edit message.")
                }
            }
        }
    }

    fun deleteOwnMessage(message: ChatMessage) {
        val conv = _activeChatState.value.conversation ?: return
        if (!message.isMine(uid) || message.isDeleted) return
        viewModelScope.launch {
            val cek = chatCryptoManager.resolveConversationKey(uid, conv, message.keyVersion)
            if (cek == null) {
                _activeChatState.update { it.copy(errorMessage = "Security key is not ready yet.") }
                return@launch
            }
            val tombstonePayload = DecryptedChatPayload(text = "")
            val tombstoneCipher = chatCryptoManager.encryptMessagePayload(
                cek = cek,
                conversationId = conv.conversationId,
                messageId = message.messageId,
                senderUid = uid,
                messageType = message.messageType,
                keyVersion = message.keyVersion,
                plaintextJson = ChatPayloadCodec.encode(tombstonePayload)
            )
            val preview = if (conv.lastMessageId == message.messageId) {
                chatCryptoManager.encryptConversationPreview(
                    cek = cek,
                    conversationId = conv.conversationId,
                    keyVersion = message.keyVersion,
                    previewText = "Message deleted"
                )
            } else null

            chatRepository.deleteMessage(
                conversation = conv,
                message = message,
                tombstoneCiphertext = tombstoneCipher,
                deletedAtMs = clock(),
                updatedEncryptedPreview = preview
            ).onSuccess {
                _activeChatState.update { it.copy(statusMessage = "Message deleted.") }
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Could not delete message.")
                }
            }
        }
    }

    fun togglePinMessage(message: ChatMessage) {
        val conv = _activeChatState.value.conversation ?: return
        if (message.isDeleted) return
        val nextPinned = !message.isPinned
        viewModelScope.launch {
            chatRepository.setMessagePinned(
                conversation = conv,
                message = message,
                pinned = nextPinned,
                actorUid = uid,
                updatedAtMs = clock()
            ).onSuccess {
                _activeChatState.update {
                    it.copy(statusMessage = if (nextPinned) "Message pinned." else "Message unpinned.")
                }
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Failed to update pin.")
                }
            }
        }
    }

    fun startReplyingTo(message: ChatMessage) {
        _activeChatState.update { it.copy(replyingTo = message, editingMessage = null) }
    }

    fun startEditingMessage(message: ChatMessage) {
        if (!message.isMine(uid) || message.messageType != ChatMessageType.TEXT || message.isDeleted) return
        _activeChatState.update { it.copy(editingMessage = message, replyingTo = null) }
    }

    fun cancelReplyOrEdit() {
        _activeChatState.update { it.copy(replyingTo = null, editingMessage = null) }
    }

    fun setSearchOpen(open: Boolean) {
        _activeChatState.update {
            it.copy(isSearchOpen = open, searchQuery = if (open) it.searchQuery else "")
        }
    }

    fun setSearchQuery(query: String) {
        _activeChatState.update { it.copy(searchQuery = query) }
    }

    fun toggleMuteConversation() {
        val active = _activeChatState.value
        val convId = active.conversationId
        if (convId.isBlank()) return
        val nextMuted = !active.isMuted
        val now = clock()
        val prev = active.myParticipantState
        val updated = ConversationParticipantState(
            uid = uid,
            lastReadAtMs = prev?.lastReadAtMs ?: now,
            lastDeliveredAtMs = prev?.lastDeliveredAtMs ?: now,
            isTyping = false,
            typingUpdatedAtMs = prev?.typingUpdatedAtMs ?: 0L,
            muted = nextMuted,
            updatedAtMs = now
        )
        mutedConversations[convId] = nextMuted
        viewModelScope.launch {
            chatRepository.upsertParticipantState(convId, updated).onSuccess {
                _activeChatState.update {
                    it.copy(
                        isMuted = nextMuted,
                        statusMessage = if (nextMuted) "Conversation muted." else "Notifications resumed."
                    )
                }
                rebuildConversationSummaries()
            }
        }
    }

    /**
     * Rotates the conversation's 256-bit CEK (`keyVersion + 1`), archiving the prior wrapped
     * key envelope in `keyHistory` so older messages stay decryptable while all new messages use
     * the freshly generated key.
     */
    fun rotateConversationKey() {
        val active = _activeChatState.value
        val conv = active.conversation ?: return
        val myId = myIdentity ?: return
        val peerUid = conv.peerUid(uid)
        val peerPub = active.peerProfile?.publicKeyB64
        if (peerPub.isNullOrBlank()) {
            _activeChatState.update {
                it.copy(errorMessage = "Security key can be refreshed once your friend opens chat at least once.")
            }
            return
        }

        viewModelScope.launch {
            val nextVersion = conv.keyVersion + 1
            val freshCek = chatCryptoManager.generateConversationKey()
            val newWrapped = mapOf(
                uid to chatCryptoManager.wrapConversationKeyForRecipient(
                    cek = freshCek,
                    conversationId = conv.conversationId,
                    keyVersion = nextVersion,
                    recipientUid = uid,
                    recipientPublicKeyB64 = myId.publicKeyB64
                ),
                peerUid to chatCryptoManager.wrapConversationKeyForRecipient(
                    cek = freshCek,
                    conversationId = conv.conversationId,
                    keyVersion = nextVersion,
                    recipientUid = peerUid,
                    recipientPublicKeyB64 = peerPub
                )
            )
            // Archive current wrappedKeys (cap at 7 history versions to keep document compact)
            val nextHistory = LinkedHashMap<String, Map<String, String>>(conv.keyHistory)
            nextHistory[conv.keyVersion.toString()] = conv.wrappedKeys
            val trimmedHistory = nextHistory.entries
                .sortedByDescending { it.key.toIntOrNull() ?: 0 }
                .take(7)
                .associate { it.key to it.value }

            chatCryptoManager.cacheConversationKey(uid, conv.conversationId, nextVersion, freshCek)
            chatRepository.updateConversationKeys(
                conversation = conv,
                newKeyVersion = nextVersion,
                newWrappedKeys = newWrapped,
                newKeyHistory = trimmedHistory,
                updatedAtMs = clock()
            ).onSuccess { updated ->
                conversationsById[updated.conversationId] = updated
                onActiveConversationUpdated(updated)
                _activeChatState.update {
                    it.copy(statusMessage = "Chat security key refreshed.")
                }
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Failed to refresh security key.")
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Integrated Financial Actions (Reusing /shared_expenses & UPI)
    // -------------------------------------------------------------------------

    /**
     * Creates a real `/shared_expenses/{splitId}` record (payerShare = 0, friendShare = amount)
     * and embeds an interactive `PAYMENT_REQUEST` card inside the encrypted conversation.
     */
    fun sendPaymentRequest(
        amountCents: Long,
        currencyCode: String,
        description: String,
        dueAtMs: Long = 0L,
        payerUpiId: String = ""
    ) {
        val active = _activeChatState.value
        if (amountCents <= 0L || active.friendUid.isBlank()) return
        val cleanDesc = description.trim().ifBlank { "Payment Request" }.take(80)
        val friendRecord = FriendRecord(
            friendId = "reg_${active.friendUid}",
            linkedUid = active.friendUid,
            displayName = active.friendName.ifBlank { "Friend" }
        )

        viewModelScope.launch {
            _activeChatState.update { it.copy(isSending = true) }
            val splitResult = splitExpenseDataSource.createSplitExpense(
                payerUid = uid,
                payerName = displayName,
                title = cleanDesc,
                note = "Requested via VaultLedger Chat",
                categoryId = "other",
                currencyCode = currencyCode,
                totalAmountCents = amountCents,
                selectedFriends = listOf(friendRecord),
                splitType = SplitType.CUSTOM,
                payerShareCents = 0L,
                customFriendSharesCents = mapOf(active.friendUid to amountCents),
                payerUpiId = payerUpiId
            )

            splitResult.onSuccess { createdSplit ->
                val payload = DecryptedChatPayload(
                    paymentDescription = cleanDesc,
                    amountCents = amountCents,
                    currencyCode = currencyCode,
                    dueAtMs = dueAtMs,
                    upiId = payerUpiId.trim(),
                    splitId = createdSplit.id
                )
                sendEncryptedMessage(
                    type = ChatMessageType.PAYMENT_REQUEST,
                    payload = payload,
                    referenceId = createdSplit.id
                )
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(
                        isSending = false,
                        errorMessage = err.localizedMessage ?: "Failed to create payment request."
                    )
                }
            }
        }
    }

    /**
     * Creates a real equal or custom bill split in `/shared_expenses/{splitId}` directly from chat
     * and posts a linked `SPLIT_EXPENSE` interactive card into the conversation.
     */
    fun createBillSplitFromChat(
        title: String,
        note: String,
        categoryId: String,
        currencyCode: String,
        totalAmountCents: Long,
        selectedFriends: List<FriendRecord>,
        splitType: SplitType,
        payerShareCents: Long?,
        customFriendSharesCents: Map<String, Long>,
        payerUpiId: String
    ) {
        if (totalAmountCents <= 0L || selectedFriends.isEmpty()) return
        val cleanTitle = title.trim().ifBlank { "Shared Split" }.take(80)

        viewModelScope.launch {
            _activeChatState.update { it.copy(isSending = true) }
            val splitResult = splitExpenseDataSource.createSplitExpense(
                payerUid = uid,
                payerName = displayName,
                title = cleanTitle,
                note = note.trim(),
                categoryId = categoryId.ifBlank { "other" },
                currencyCode = currencyCode,
                totalAmountCents = totalAmountCents,
                selectedFriends = selectedFriends,
                splitType = splitType,
                payerShareCents = payerShareCents,
                customFriendSharesCents = customFriendSharesCents,
                payerUpiId = payerUpiId
            )
            splitResult.onSuccess { split ->
                val payload = DecryptedChatPayload(
                    paymentDescription = split.title,
                    amountCents = split.totalAmountCents,
                    currencyCode = split.currencyCode,
                    upiId = split.payerUpiId,
                    splitId = split.id,
                    note = split.note
                )
                sendEncryptedMessage(
                    type = ChatMessageType.SPLIT_EXPENSE,
                    payload = payload,
                    referenceId = split.id
                )
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(
                        isSending = false,
                        errorMessage = err.localizedMessage ?: "Failed to create bill split."
                    )
                }
            }
        }
    }

    /**
     * Logs a transparent UPI intent launch event in chat.
     * IMPORTANT: Never claims the UPI transfer succeeded — clearly marks it as awaiting confirmation.
     */
    fun recordUpiPaymentIntentLaunched(
        amountCents: Long,
        currencyCode: String,
        recipientUpiId: String,
        note: String,
        referenceSplitId: String = ""
    ) {
        if (amountCents <= 0L) return
        val payload = DecryptedChatPayload(
            paymentDescription = note.trim().ifBlank { "UPI Payment" }.take(80),
            amountCents = amountCents,
            currencyCode = currencyCode,
            upiId = recipientUpiId.trim(),
            splitId = referenceSplitId,
            note = "UPI app opened · Awaiting confirmation"
        )
        sendEncryptedMessage(
            type = ChatMessageType.UPI_PAYMENT_INTENT,
            payload = payload,
            referenceId = referenceSplitId
        )
    }

    fun claimPaymentPaid(splitId: String, note: String = "") {
        viewModelScope.launch {
            splitExpenseDataSource.claimParticipantPaid(
                splitId = splitId,
                actorUid = uid,
                claimNote = note
            ).onSuccess {
                _activeChatState.update {
                    it.copy(statusMessage = "Marked as paid. Waiting for friend to confirm receipt.")
                }
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Unable to submit payment confirmation.")
                }
            }
        }
    }

    fun confirmPaymentReceived(
        splitId: String,
        debtorUid: String,
        amountCents: Long,
        currencyCode: String,
        description: String
    ) {
        viewModelScope.launch {
            splitExpenseDataSource.markParticipantPaid(
                splitId = splitId,
                targetUid = debtorUid,
                actorUid = uid
            ).onSuccess {
                val formatted = LedgerFormatting.formatCents(amountCents, currencyCode)
                val payload = DecryptedChatPayload(
                    paymentDescription = description.ifBlank { "Payment confirmed" },
                    amountCents = amountCents,
                    currencyCode = currencyCode,
                    splitId = splitId,
                    note = "Confirmed received ($formatted)"
                )
                sendEncryptedMessage(
                    type = ChatMessageType.SETTLEMENT_EVENT,
                    payload = payload,
                    referenceId = splitId
                )
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Failed to confirm payment.")
                }
            }
        }
    }

    fun declinePaymentClaim(splitId: String, debtorUid: String) {
        viewModelScope.launch {
            splitExpenseDataSource.declinePaymentClaim(
                splitId = splitId,
                targetUid = debtorUid,
                actorUid = uid
            ).onSuccess {
                _activeChatState.update {
                    it.copy(statusMessage = "Marked as not received. Balance remains unpaid.")
                }
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Unable to decline payment claim.")
                }
            }
        }
    }

    fun declinePaymentRequestMessage(message: ChatMessage) {
        val convId = _activeChatState.value.conversationId
        if (convId.isBlank() || message.isMine(uid) || message.messageType != ChatMessageType.PAYMENT_REQUEST) return
        viewModelScope.launch {
            chatRepository.declinePaymentRequest(convId, message, clock()).onSuccess {
                _activeChatState.update { it.copy(statusMessage = "Payment request declined.") }
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Unable to decline request.")
                }
            }
        }
    }

    fun settleAllWithFriend(summary: FriendNetBalanceSummary) {
        if (summary.settleableByMeSplitIds.isEmpty()) return
        viewModelScope.launch {
            splitExpenseDataSource.settleAllForFriend(
                splitIds = summary.settleableByMeSplitIds,
                targetUid = summary.friendUid,
                actorUid = uid
            ).onSuccess { settledCount ->
                val formatted = LedgerFormatting.formatCents(summary.friendOwesMeCents, summary.currencyCode)
                val payload = DecryptedChatPayload(
                    paymentDescription = "Settled $settledCount ${if (settledCount == 1) "bill" else "bills"}",
                    amountCents = summary.friendOwesMeCents,
                    currencyCode = summary.currencyCode,
                    note = "Settle All confirmed ($formatted)"
                )
                sendEncryptedMessage(
                    type = ChatMessageType.SETTLEMENT_EVENT,
                    payload = payload,
                    referenceId = ""
                )
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Failed to settle bills.")
                }
            }
        }
    }

    fun claimAllWithFriend(summary: FriendNetBalanceSummary, claimNote: String = "") {
        if (summary.claimableByMeSplitIds.isEmpty()) return
        viewModelScope.launch {
            splitExpenseDataSource.claimAllPaidForPayer(
                splitIds = summary.claimableByMeSplitIds,
                actorUid = uid,
                claimNote = claimNote
            ).onSuccess { count ->
                _activeChatState.update {
                    it.copy(statusMessage = "Sent payment confirmation nudge for $count ${if (count == 1) "bill" else "bills"}.")
                }
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(errorMessage = err.localizedMessage ?: "Failed to send confirmation nudge.")
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Privacy Preferences & Lifecycle Hooks
    // -------------------------------------------------------------------------

    fun setShowOnlineStatus(enabled: Boolean) {
        _hubState.update { it.copy(showOnlineStatus = enabled) }
        viewModelScope.launch {
            prefsStore?.setShowOnlineStatus(enabled)
            publishPresenceNow(isOnline = enabled)
        }
    }

    fun setShowLastSeen(enabled: Boolean) {
        _hubState.update { it.copy(showLastSeen = enabled) }
        viewModelScope.launch {
            prefsStore?.setShowLastSeen(enabled)
            publishPresenceNow(isOnline = _hubState.value.showOnlineStatus)
        }
    }

    fun setChatNotificationsEnabled(enabled: Boolean) {
        _hubState.update { it.copy(chatNotificationsEnabled = enabled) }
        viewModelScope.launch {
            prefsStore?.setChatNotificationsEnabled(enabled)
        }
    }

    fun onAppForegrounded() {
        if (isStoppedForSignOut) return
        viewModelScope.launch {
            publishPresenceNow(isOnline = true)
            refreshActivePeerPresence()
        }
    }

    fun onAppBackgrounded(isChangingConfigurations: Boolean) {
        if (isChangingConfigurations || isStoppedForSignOut) return
        val activeConvId = _activeChatState.value.conversationId
        viewModelScope.launch {
            if (activeConvId.isNotBlank() && _activeChatState.value.myParticipantState?.isTyping == true) {
                updateMyTypingFlag(activeConvId, isTyping = false)
            }
            publishPresenceNow(isOnline = false)
        }
    }

    fun clearMessages() {
        _activeChatState.update { it.copy(statusMessage = null, errorMessage = null) }
        _hubState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    fun stopSyncForSignOut() {
        isStoppedForSignOut = true
        val activeConvId = _activeChatState.value.conversationId
        if (activeConvId.isNotBlank()) {
            viewModelScope.launch {
                runCatching { updateMyTypingFlag(activeConvId, isTyping = false) }
            }
        }
        viewModelScope.launch {
            runCatching { publishPresenceNow(isOnline = false) }
        }
        bootstrapJob?.cancel()
        conversationsJob?.cancel()
        presenceHeartbeatJob?.cancel()
        activeMessagesJob?.cancel()
        activeParticipantsJob?.cancel()
        activePeerProfileJob?.cancel()
        typingIdleClearJob?.cancel()
        keyRevisionJob?.cancel()
        prefsJob?.cancel()
        peerPresenceJobs.values.forEach { it.cancel() }
        peerPresenceJobs.clear()
        chatCryptoManager.clearMemoryCaches()
    }

    override fun onCleared() {
        stopSyncForSignOut()
        super.onCleared()
    }

    // -------------------------------------------------------------------------
    // Internal Helpers
    // -------------------------------------------------------------------------

    private fun sendEncryptedMessage(
        type: ChatMessageType,
        payload: DecryptedChatPayload,
        referenceId: String
    ) {
        val active = _activeChatState.value
        val conv = active.conversation
        if (conv == null) {
            _activeChatState.update {
                it.copy(isSending = false, errorMessage = "Conversation is still initializing. Please try again.")
            }
            return
        }

        viewModelScope.launch {
            _activeChatState.update { it.copy(isSending = true) }
            val cek = chatCryptoManager.resolveConversationKey(uid, conv, conv.keyVersion)
            if (cek == null) {
                _activeChatState.update {
                    it.copy(
                        isSending = false,
                        errorMessage = "Private chat setup is still finishing. Please try again in a moment."
                    )
                }
                return@launch
            }

            val now = clock()
            val messageId = "msg_${now}_${UUID.randomUUID().toString().replace("-", "").take(12)}"
            val serializedJson = ChatPayloadCodec.encode(payload)
            val encryptedPayload = chatCryptoManager.encryptMessagePayload(
                cek = cek,
                conversationId = conv.conversationId,
                messageId = messageId,
                senderUid = uid,
                messageType = type,
                keyVersion = conv.keyVersion,
                plaintextJson = serializedJson
            )
            val encryptedPreview = chatCryptoManager.encryptConversationPreview(
                cek = cek,
                conversationId = conv.conversationId,
                keyVersion = conv.keyVersion,
                previewText = payload.toPreviewSnippet(type)
            )
            val message = ChatMessage(
                messageId = messageId,
                conversationId = conv.conversationId,
                participantUids = conv.participantUids,
                senderUid = uid,
                messageType = type,
                keyVersion = conv.keyVersion,
                encryptedPayload = encryptedPayload,
                referenceId = referenceId,
                createdAtMs = now,
                updatedAtMs = now,
                decryptedPayload = payload
            )

            chatRepository.sendMessage(
                conversation = conv,
                message = message,
                encryptedPreview = encryptedPreview,
                previewKeyVersion = conv.keyVersion
            ).onSuccess {
                localReadTimestamps[conv.conversationId] = now
                if (_activeChatState.value.myParticipantState?.isTyping == true) {
                    updateMyTypingFlag(conv.conversationId, isTyping = false)
                }
                _activeChatState.update {
                    it.copy(isSending = false, replyingTo = null, editingMessage = null)
                }
            }.onFailure { err ->
                _activeChatState.update {
                    it.copy(
                        isSending = false,
                        errorMessage = err.localizedMessage ?: "Unable to send message."
                    )
                }
            }
        }
    }

    private suspend fun updateMyTypingFlag(conversationId: String, isTyping: Boolean) {
        val now = clock()
        val prev = _activeChatState.value.myParticipantState
        val state = ConversationParticipantState(
            uid = uid,
            lastReadAtMs = prev?.lastReadAtMs ?: localReadTimestamps[conversationId] ?: 0L,
            lastDeliveredAtMs = prev?.lastDeliveredAtMs ?: 0L,
            isTyping = isTyping,
            typingUpdatedAtMs = if (isTyping) now else 0L,
            muted = prev?.muted ?: mutedConversations[conversationId] ?: false,
            updatedAtMs = now
        )
        chatRepository.upsertParticipantState(conversationId, state)
    }

    private fun markConversationRead(
        conversationId: String,
        unreadMessages: List<ChatMessage>,
        latestMessageAtMs: Long
    ) {
        val now = clock()
        val effectiveReadMs = maxOf(now, latestMessageAtMs)
        localReadTimestamps[conversationId] = maxOf(localReadTimestamps[conversationId] ?: 0L, effectiveReadMs)
        val prev = _activeChatState.value.myParticipantState
        val updatedState = ConversationParticipantState(
            uid = uid,
            lastReadAtMs = maxOf(prev?.lastReadAtMs ?: 0L, effectiveReadMs),
            lastDeliveredAtMs = maxOf(prev?.lastDeliveredAtMs ?: 0L, effectiveReadMs),
            isTyping = prev?.isTyping == true,
            typingUpdatedAtMs = prev?.typingUpdatedAtMs ?: 0L,
            muted = prev?.muted ?: mutedConversations[conversationId] ?: false,
            updatedAtMs = now
        )
        viewModelScope.launch {
            chatRepository.upsertParticipantState(conversationId, updatedState)
            if (unreadMessages.isNotEmpty()) {
                chatRepository.markMessagesReceipt(
                    conversationId = conversationId,
                    messages = unreadMessages,
                    deliveredAtMs = now,
                    readAtMs = now
                )
            }
            rebuildConversationSummaries()
        }
    }

    private fun decryptMessage(conv: ChatConversation?, msg: ChatMessage): ChatMessage {
        if (msg.isDeleted) {
            return msg.copy(decryptedPayload = DecryptedChatPayload(text = ""), decryptionError = false)
        }
        if (conv == null) return msg.copy(decryptionError = true)
        val cek = chatCryptoManager.resolveConversationKey(uid, conv, msg.keyVersion)
            ?: return msg.copy(decryptionError = true)

        return runCatching {
            val json = chatCryptoManager.decryptMessagePayload(
                cek = cek,
                conversationId = msg.conversationId,
                messageId = msg.messageId,
                senderUid = msg.senderUid,
                messageType = msg.messageType,
                keyVersion = msg.keyVersion,
                ciphertextV1 = msg.encryptedPayload
            )
            msg.copy(
                decryptedPayload = ChatPayloadCodec.decode(json),
                decryptionError = false
            )
        }.getOrElse {
            msg.copy(decryptedPayload = null, decryptionError = true)
        }
    }

    private fun decryptConversationPreview(conv: ChatConversation): String {
        if (conv.lastMessageEncryptedPreview.isBlank()) return "Start a private chat"
        val cek = chatCryptoManager.resolveConversationKey(uid, conv, conv.lastMessagePreviewKeyVersion)
            ?: return "Locked message"
        return runCatching {
            chatCryptoManager.decryptConversationPreview(
                cek = cek,
                conversationId = conv.conversationId,
                keyVersion = conv.lastMessagePreviewKeyVersion,
                ciphertextV1 = conv.lastMessageEncryptedPreview
            )
        }.getOrDefault("Locked message")
    }

    private fun maybeNotifyNewMessage(conv: ChatConversation, previousLastMsgId: String?) {
        if (!_hubState.value.chatNotificationsEnabled) return
        if (mutedConversations[conv.conversationId] == true) return
        if (conv.lastMessageId.isBlank() || conv.lastMessageId == previousLastMsgId) return
        if (conv.lastMessageSenderUid.isBlank() || conv.lastMessageSenderUid == uid) return
        if (_activeChatState.value.isOpen && _activeChatState.value.conversationId == conv.conversationId) return
        if (!notifiedMessageIds.add(conv.lastMessageId)) return

        val friendUid = conv.peerUid(uid)
        val friendName = friendDisplayNames[friendUid].orEmpty().ifBlank { "VaultLedger Friend" }
        val preview = decryptConversationPreview(conv)
        val title = when (conv.lastMessageType) {
            ChatMessageType.PAYMENT_REQUEST -> "Payment Request from $friendName"
            ChatMessageType.SPLIT_EXPENSE -> "New Bill Split with $friendName"
            ChatMessageType.SETTLEMENT_EVENT -> "Payment Settled · $friendName"
            ChatMessageType.UPI_PAYMENT_INTENT -> "Payment Update · $friendName"
            ChatMessageType.IMAGE -> "Photo · $friendName"
            ChatMessageType.TEXT -> friendName
        }
        notificationSink.postChatNotification(
            conversationId = conv.conversationId,
            friendUid = friendUid,
            title = title,
            message = preview
        )
    }

    private fun rebuildConversationSummaries() {
        val currentPresence = _hubState.value.presenceByFriendUid
        val summaries = LinkedHashMap<String, ChatConversationSummary>()
        var totalUnread = 0

        conversationsById.values.forEach { conv ->
            val friendUid = conv.peerUid(uid)
            if (friendUid.isBlank()) return@forEach
            val lastRead = localReadTimestamps[conv.conversationId] ?: 0L
            val isMuted = mutedConversations[conv.conversationId] ?: false
            val unread = if (
                conv.lastMessageSenderUid.isNotBlank() &&
                conv.lastMessageSenderUid != uid &&
                conv.lastMessageAtMs > lastRead
            ) 1 else 0
            if (!isMuted) {
                totalUnread += unread
            }
            summaries[friendUid] = ChatConversationSummary(
                conversationId = conv.conversationId,
                friendUid = friendUid,
                lastMessagePreview = decryptConversationPreview(conv),
                lastMessageAtMs = conv.lastMessageAtMs,
                lastMessageSenderUid = conv.lastMessageSenderUid,
                unreadCount = unread,
                isMuted = isMuted,
                isEncryptedReady = conv.hasWrappedKeyFor(uid),
                peerPresence = currentPresence[friendUid] ?: PresenceDisplayStatus.Offline
            )
        }

        _hubState.update {
            it.copy(
                conversationsByFriendUid = summaries,
                totalUnreadCount = totalUnread
            )
        }
    }

    private fun refreshActivePeerPresence() {
        val profile = _activeChatState.value.peerProfile ?: return
        val presence = profile.toPresenceStatus(clock())
        _activeChatState.update { state ->
            state.copy(
                peerPresence = presence,
                isPeerTyping = state.peerParticipantState?.isActivelyTyping(clock()) == true
            )
        }
    }

    companion object {
        private const val PRESENCE_HEARTBEAT_MS = 45_000L
        const val MAX_ENCRYPTED_IMAGE_BYTES = 52_000
        const val MAX_INLINE_THUMB_BYTES = 24_000
    }

    class Factory(
        private val context: Context,
        private val uid: String,
        private val displayName: String,
        private val vaultCryptoManager: VaultCryptoManager,
        private val sharedKeyRevisionFlow: StateFlow<Int>,
        private val remoteGateBlockedFlow: StateFlow<Boolean> = MutableStateFlow(false)
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val appCtx = context.applicationContext
            val chatCrypto = ChatCryptoManager(
                localStore = SharedPrefsChatKeyStore(appCtx),
                secretProtector = VaultCryptoIdentityProtector(vaultCryptoManager)
            )
            return ChatViewModel(
                uid = uid,
                displayName = displayName,
                chatRepository = FirestoreChatRepository(appCtx),
                chatCryptoManager = chatCrypto,
                splitExpenseDataSource = SplitExpenseRepository(appCtx),
                notificationSink = BudgetAlertNotifier(appCtx),
                prefsStore = LocalPreferencesStore(appCtx),
                sharedKeyRevisionFlow = sharedKeyRevisionFlow,
                chatMediaStore = FirebaseChatMediaStore(),
                remoteGateBlockedFlow = remoteGateBlockedFlow
            ) as T
        }
    }
}
