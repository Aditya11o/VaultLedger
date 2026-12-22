package com.example.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.firebase.AndroidNetworkSyncMonitor
import com.example.firebase.AuthAndAppCheckReadiness
import com.example.firebase.NetworkConnectivityObserver
import com.example.firebase.StreamSyncState
import com.example.firebase.SyncAuthState
import com.example.firebase.SyncFailureKind
import com.example.firebase.SyncStatusAggregator
import com.example.firebase.SyncStreamEvent
import com.example.firebase.VaultSyncStatus
import com.example.firebase.ensureAuthAndAppCheckReady
import com.example.friends.ContactDataSource
import com.example.friends.ContactRepository
import com.example.friends.FriendDiscoveryDataSource
import com.example.friends.FriendDiscoveryRepository
import com.example.friends.FriendRecord
import com.example.friends.FriendRequest
import com.example.friends.FriendRequestDataSource
import com.example.friends.FriendRequestIdHelper
import com.example.friends.FriendRequestRepository
import com.example.friends.FriendRequestStatus
import com.example.friends.FriendsHubSection
import com.example.friends.PhoneNumberNormalizer
import com.example.friends.PublicUserProfile
import com.example.friends.RelationshipStatus
import com.example.friends.SmsInviteDraft
import com.example.friends.UsernameValidator
import com.example.security.VaultCryptoManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

import com.example.firebase.FirestoreProvider
import com.example.friends.EmailSearchHelper

enum class DiscoverySearchMode {
    NAME,
    EMAIL,
    USERNAME
}

data class FriendsUiState(
    val uid: String = "",
    val displayName: String = "",
    val selectedSection: FriendsHubSection = FriendsHubSection.FRIENDS,
    val myDirectoryProfile: PublicUserProfile? = null,
    val allFriendRecords: List<FriendRecord> = emptyList(),
    val friendRequests: List<FriendRequest> = emptyList(),
    val searchMode: DiscoverySearchMode = DiscoverySearchMode.NAME,
    val searchQuery: String = "",
    val selectedDialCode: String = PhoneNumberNormalizer.DEFAULT_INDIA_DIAL_CODE,
    val isSearching: Boolean = false,
    val hasExecutedSearch: Boolean = false,
    val searchResults: List<PublicUserProfile> = emptyList(),
    val searchError: String? = null,
    val searchInfoNotice: String? = null,
    val isMutating: Boolean = false,
    val pendingSmsDraft: SmsInviteDraft? = null,
    val syncStatus: VaultSyncStatus = VaultSyncStatus(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val isLoading: Boolean = true,
    val directoryProfilesByUid: Map<String, PublicUserProfile> = emptyMap(),
    val hydratingProfileUids: Set<String> = emptySet()
) {
    val registeredFriends: List<FriendRecord>
        get() = allFriendRecords.filter { it.isRegistered }

    val manualContacts: List<FriendRecord>
        get() = allFriendRecords.filter { it.isManualContact }

    val incomingPendingRequests: List<FriendRequest>
        get() = friendRequests.filter {
            it.status == FriendRequestStatus.PENDING && it.toUid == uid
        }

    val outgoingPendingRequests: List<FriendRequest>
        get() = friendRequests.filter {
            it.status == FriendRequestStatus.PENDING && it.fromUid == uid
        }

    val incomingPendingCount: Int
        get() = incomingPendingRequests.size

    fun relationshipWith(targetUid: String): RelationshipStatus =
        FriendRequestIdHelper.resolveRelationship(
            viewerUid = uid,
            targetUid = targetUid,
            friends = allFriendRecords,
            requests = friendRequests
        )
}

/**
 * ViewModel powering Phase F2: Identity & Friends Graph.
 *
 * Reuses F1 `resilientSyncFlow`, `MetadataChanges.INCLUDE`, `SyncStatusAggregator`,
 * `NetworkConnectivityObserver`, single-generation `syncJob` lifecycle management,
 * and shared `keyRevisionFlow` for instant E2EE contact re-decryption upon vault key restore.
 */
class FriendsViewModel(
    private val uid: String,
    private val displayName: String,
    private val discoveryDataSource: FriendDiscoveryDataSource,
    private val requestDataSource: FriendRequestDataSource,
    private val contactDataSource: ContactDataSource,
    private val networkMonitor: NetworkConnectivityObserver,
    private val sharedKeyRevisionFlow: StateFlow<Int>,
    private val searchDebounceMs: Long = 300L,
    private val checkAuthAndAppCheckReadiness: suspend (expectedUid: String, forceRefreshToken: Boolean) -> AuthAndAppCheckReadiness = { _, _ ->
        AuthAndAppCheckReadiness(
            authState = SyncAuthState.AUTHENTICATED,
            idTokenValid = true,
            appCheckAvailable = true
        )
    },
    private val email: String = "",
    private val resumeFirestoreNetwork: () -> Unit = {},
    private val remoteGateBlockedFlow: StateFlow<Boolean> = MutableStateFlow(false)
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        FriendsUiState(
            uid = uid,
            displayName = displayName,
            syncStatus = VaultSyncStatus(isNetworkAvailable = networkMonitor.isCurrentlyOnline())
        )
    )
    val uiState: StateFlow<FriendsUiState> = _uiState.asStateFlow()

    private val streamStates = mutableMapOf<String, StreamSyncState>()
    private var isNetworkOnline: Boolean = networkMonitor.isCurrentlyOnline()
    private var syncJob: Job? = null
    private var searchJob: Job? = null
    private var isPausedByRemoteGate: Boolean = remoteGateBlockedFlow.value
    private var hasStartedInitialSync: Boolean = false

    init {
        observeNetworkConnectivity()
        observeRemoteGate()
    }

    private fun observeRemoteGate() {
        viewModelScope.launch {
            remoteGateBlockedFlow.collect { blocked ->
                isPausedByRemoteGate = blocked
                if (blocked) {
                    syncJob?.cancel()
                    searchJob?.cancel()
                } else if (!hasStartedInitialSync || syncJob?.isActive != true) {
                    hasStartedInitialSync = true
                    startSyncListeners(isManualRetry = false)
                }
            }
        }
    }

    fun selectSection(section: FriendsHubSection) {
        _uiState.update { it.copy(selectedSection = section) }
    }

    fun setSearchMode(mode: DiscoverySearchMode) {
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                searchMode = mode,
                searchQuery = "",
                isSearching = false,
                hasExecutedSearch = false,
                searchResults = emptyList(),
                searchError = null,
                searchInfoNotice = null
            )
        }
    }

    fun setDialCode(dialCode: String) {
        _uiState.update { it.copy(selectedDialCode = dialCode, searchError = null) }
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update {
            it.copy(
                searchQuery = query,
                searchError = null,
                searchInfoNotice = null
            )
        }
        val state = _uiState.value
        when (state.searchMode) {
            DiscoverySearchMode.NAME -> {
                searchJob?.cancel()
                val trimmed = query.trim()
                val normalized = PhoneNumberNormalizer.normalizeDisplayName(trimmed)
                val normalizedEmail = EmailSearchHelper.normalizeEmail(trimmed)
                if (normalized.length < FriendDiscoveryRepository.MIN_NAME_SEARCH_LENGTH &&
                    normalizedEmail.length < FriendDiscoveryRepository.MIN_NAME_SEARCH_LENGTH
                ) {
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            hasExecutedSearch = false,
                            searchResults = emptyList()
                        )
                    }
                    return
                }
                searchJob = viewModelScope.launch {
                    if (searchDebounceMs > 0L) delay(searchDebounceMs)
                    executeNameSearch(query)
                }
            }

            DiscoverySearchMode.EMAIL -> {
                searchJob?.cancel()
                val trimmed = query.trim()
                if (trimmed.isBlank()) {
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            hasExecutedSearch = false,
                            searchResults = emptyList()
                        )
                    }
                    return
                }
                if (EmailSearchHelper.isValidEmail(trimmed)) {
                    searchJob = viewModelScope.launch {
                        if (searchDebounceMs > 0L) delay(searchDebounceMs)
                        executeEmailSearch(trimmed)
                    }
                }
            }

            DiscoverySearchMode.USERNAME -> Unit
        }
    }

    fun submitEmailSearch() {
        val raw = _uiState.value.searchQuery.trim()
        if (!EmailSearchHelper.isValidEmail(raw)) {
            _uiState.update {
                it.copy(
                    searchError = "Enter a valid registered email address (e.g. friend@gmail.com).",
                    searchResults = emptyList(),
                    hasExecutedSearch = false
                )
            }
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            executeEmailSearch(raw)
        }
    }

    private suspend fun executeEmailSearch(rawEmail: String) {
        _uiState.update {
            it.copy(
                isSearching = true,
                hasExecutedSearch = true,
                searchError = null,
                searchInfoNotice = null,
                searchResults = emptyList()
            )
        }
        discoveryDataSource.searchByEmail(rawEmail, excludeUid = uid)
            .onSuccess { matches ->
                val deduped = matches.distinctBy { it.uid }.filter { it.uid != uid }
                _uiState.update { state ->
                    state.copy(
                        isSearching = false,
                        searchResults = deduped,
                        searchError = null,
                        directoryProfilesByUid = state.directoryProfilesByUid + deduped.associateBy { it.uid }
                    )
                }
            }
            .onFailure { err ->
                if (err is CancellationException) throw err
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        searchResults = emptyList(),
                        searchError = err.localizedMessage ?: "Unable to search by email."
                    )
                }
            }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _uiState.update {
            it.copy(
                searchQuery = "",
                isSearching = false,
                hasExecutedSearch = false,
                searchResults = emptyList(),
                searchError = null,
                searchInfoNotice = null
            )
        }
    }

    fun submitUsernameSearch() {
        val raw = _uiState.value.searchQuery.trim()
        val validationError = UsernameValidator.validate(raw)
        if (validationError != null) {
            _uiState.update {
                it.copy(
                    searchError = validationError,
                    searchResults = emptyList(),
                    hasExecutedSearch = false
                )
            }
            return
        }

        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSearching = true,
                    hasExecutedSearch = true,
                    searchError = null,
                    searchInfoNotice = null,
                    searchResults = emptyList()
                )
            }
            discoveryDataSource.searchByUsername(raw, excludeUid = uid)
                .onSuccess { match ->
                    val filtered = listOfNotNull(match?.takeIf { p -> p.uid != uid })
                    _uiState.update { state ->
                        state.copy(
                            isSearching = false,
                            searchResults = filtered,
                            searchError = null,
                            directoryProfilesByUid = state.directoryProfilesByUid + filtered.associateBy { it.uid }
                        )
                    }
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            searchResults = emptyList(),
                            searchError = err.localizedMessage ?: "Unable to search username."
                        )
                    }
                }
        }
    }

    private suspend fun executeNameSearch(query: String) {
        _uiState.update {
            it.copy(
                isSearching = true,
                hasExecutedSearch = true,
                searchError = null,
                searchInfoNotice = null
            )
        }
        val trimmed = query.trim()
        val emailMatches = if (EmailSearchHelper.isValidEmail(trimmed)) {
            discoveryDataSource.searchByEmail(trimmed, excludeUid = uid).getOrNull().orEmpty()
        } else {
            emptyList()
        }
        val usernameMatch = if (trimmed.startsWith("@") || UsernameValidator.isValid(trimmed)) {
            discoveryDataSource.searchByUsername(trimmed, excludeUid = uid).getOrNull()
        } else {
            null
        }

        val result = if (trimmed.startsWith("@")) {
            Result.success(listOfNotNull(usernameMatch))
        } else {
            discoveryDataSource.searchByDisplayName(query = query, excludeUid = uid).map { list ->
                buildList {
                    addAll(emailMatches)
                    if (usernameMatch != null) add(usernameMatch)
                    addAll(list)
                }
            }
        }

        result.fold(
            onSuccess = { list ->
                val deduped = list.distinctBy { it.uid }.filter { it.uid != uid }
                _uiState.update { state ->
                    state.copy(
                        isSearching = false,
                        searchResults = deduped,
                        searchError = null,
                        directoryProfilesByUid = state.directoryProfilesByUid + deduped.associateBy { it.uid }
                    )
                }
            },
            onFailure = { err ->
                if (err is CancellationException) throw err
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        searchResults = emptyList(),
                        searchError = err.localizedMessage ?: "Unable to search registered users."
                    )
                }
            }
        )
    }

    fun claimOrRenameUsername(rawUsername: String) {
        if (_uiState.value.isMutating) return
        val validationError = UsernameValidator.validate(rawUsername)
        if (validationError != null) {
            _uiState.update { it.copy(errorMessage = validationError) }
            return
        }
        val discoverable = _uiState.value.myDirectoryProfile?.discoverabilityEnabled ?: false
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            try {
                discoveryDataSource.claimOrRenameUsername(
                    uid = uid,
                    displayName = displayName,
                    rawUsername = rawUsername,
                    discoverabilityEnabled = discoverable
                ).onSuccess { updated ->
                    _uiState.update {
                        it.copy(
                            myDirectoryProfile = updated,
                            statusMessage = "Username @${updated.username} saved."
                        )
                    }
                }.onFailure { err ->
                    _uiState.update {
                        it.copy(errorMessage = err.localizedMessage ?: "Unable to update username.")
                    }
                }
            } finally {
                _uiState.update { it.copy(isMutating = false) }
            }
        }
    }

    fun releaseUsername() {
        if (_uiState.value.isMutating) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            try {
                discoveryDataSource.releaseUsername(uid)
                    .onSuccess { updated ->
                        _uiState.update {
                            it.copy(
                                myDirectoryProfile = updated,
                                statusMessage = "Username removed."
                            )
                        }
                    }
                    .onFailure { err ->
                        _uiState.update {
                            it.copy(errorMessage = err.localizedMessage ?: "Unable to remove username.")
                        }
                    }
            } finally {
                _uiState.update { it.copy(isMutating = false) }
            }
        }
    }

    fun updateDiscoverySettings(discoverabilityEnabled: Boolean) {
        if (_uiState.value.isMutating) return
        val currentState = _uiState.value

        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            val result = discoveryDataSource.updateDiscoverySettings(
                uid = uid,
                displayName = currentState.displayName.ifBlank { displayName },
                discoverabilityEnabled = discoverabilityEnabled,
                phoneDiscoverabilityEnabled = false,
                phoneVerified = false,
                phoneLast4 = null
            )
            result.fold(
                onSuccess = { updated ->
                    val msg = if (discoverabilityEnabled) {
                        "Discovery settings updated."
                    } else {
                        "You are now hidden from registered user search."
                    }
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            myDirectoryProfile = updated.profile,
                            statusMessage = msg
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Failed to update discovery settings."
                        )
                    }
                }
            )
        }
    }

    fun sendFriendRequest(targetProfile: PublicUserProfile) {
        if (_uiState.value.isMutating) return
        val relationship = _uiState.value.relationshipWith(targetProfile.uid)
        when (relationship) {
            RelationshipStatus.SELF -> {
                _uiState.update { it.copy(errorMessage = "You cannot send a friend request to yourself.") }
                return
            }

            RelationshipStatus.FRIEND -> {
                _uiState.update { it.copy(statusMessage = "${targetProfile.displayName} is already your friend.") }
                return
            }

            RelationshipStatus.OUTGOING_PENDING -> {
                _uiState.update { it.copy(statusMessage = "Friend request already sent to ${targetProfile.displayName}.") }
                return
            }

            RelationshipStatus.INCOMING_PENDING -> {
                _uiState.update {
                    it.copy(statusMessage = "${targetProfile.displayName} already requested you. Accept in Requests.")
                }
                return
            }

            RelationshipStatus.NONE -> Unit
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            val result = requestDataSource.sendFriendRequest(
                fromUid = uid,
                fromDisplayName = _uiState.value.displayName.ifBlank { displayName },
                targetProfile = targetProfile
            )
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            statusMessage = "Friend request sent to ${targetProfile.displayName}."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Failed to send friend request."
                        )
                    }
                }
            )
        }
    }

    fun acceptFriendRequest(request: FriendRequest) {
        if (_uiState.value.isMutating) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            val result = requestDataSource.acceptFriendRequest(
                requestId = request.requestId,
                recipientUid = uid,
                recipientDisplayName = _uiState.value.displayName.ifBlank { displayName }
            )
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            statusMessage = "You and ${request.fromDisplayName} are now connected."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Failed to accept friend request."
                        )
                    }
                }
            )
        }
    }

    fun rejectFriendRequest(request: FriendRequest) {
        if (_uiState.value.isMutating) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            val result = requestDataSource.rejectFriendRequest(
                requestId = request.requestId,
                recipientUid = uid
            )
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            statusMessage = "Declined request from ${request.fromDisplayName}."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Failed to decline friend request."
                        )
                    }
                }
            )
        }
    }

    fun cancelFriendRequest(request: FriendRequest) {
        if (_uiState.value.isMutating) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            val result = requestDataSource.cancelFriendRequest(
                requestId = request.requestId,
                senderUid = uid
            )
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            statusMessage = "Cancelled request to ${request.toDisplayName}."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Failed to cancel friend request."
                        )
                    }
                }
            )
        }
    }

    fun removeFriend(friend: FriendRecord) {
        val targetUid = friend.linkedUid ?: return
        if (_uiState.value.isMutating) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            val result = requestDataSource.removeFriend(currentUid = uid, friendUid = targetUid)
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            statusMessage = "Removed ${friend.displayName} from your friends."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Failed to remove friend."
                        )
                    }
                }
            )
        }
    }

    fun addManualContact(
        name: String,
        rawPhone: String,
        dialCode: String,
        note: String
    ) {
        if (_uiState.value.isMutating) return
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Contact name is required.") }
            return
        }
        val normalizedPhone = PhoneNumberNormalizer.normalizeToE164(rawPhone, dialCode)
        if (normalizedPhone == null) {
            _uiState.update { it.copy(errorMessage = "Enter a valid mobile number for $dialCode.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            val result = contactDataSource.addManualContact(
                uid = uid,
                displayName = cleanName,
                phoneE164 = normalizedPhone,
                note = note.trim()
            )
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            statusMessage = "Contact \"$cleanName\" saved."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Unable to save contact."
                        )
                    }
                }
            )
        }
    }

    fun editManualContact(
        contactId: String,
        name: String,
        rawPhone: String,
        dialCode: String,
        note: String
    ) {
        if (_uiState.value.isMutating) return
        val cleanName = name.trim()
        if (cleanName.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Contact name is required.") }
            return
        }
        val normalizedPhone = PhoneNumberNormalizer.normalizeToE164(rawPhone, dialCode)
        if (normalizedPhone == null) {
            _uiState.update { it.copy(errorMessage = "Enter a valid mobile number for $dialCode.") }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            val result = contactDataSource.editManualContact(
                uid = uid,
                contactId = contactId,
                displayName = cleanName,
                phoneE164 = normalizedPhone,
                note = note.trim()
            )
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            statusMessage = "Updated contact \"$cleanName\"."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Unable to update contact."
                        )
                    }
                }
            )
        }
    }

    fun deleteManualContact(contact: FriendRecord) {
        if (_uiState.value.isMutating) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            val result = contactDataSource.deleteManualContact(uid = uid, contactId = contact.friendId)
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            statusMessage = "Deleted contact \"${contact.displayName}\"."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Unable to delete contact."
                        )
                    }
                }
            )
        }
    }

    fun prepareSmsInvitation(contact: FriendRecord) {
        if (_uiState.value.isMutating) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            val result = contactDataSource.createSmsInviteDraft(
                uid = uid,
                ownerDisplayName = _uiState.value.displayName.ifBlank { displayName },
                contact = contact
            )
            result.fold(
                onSuccess = { draft ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            pendingSmsDraft = draft,
                            statusMessage = "SMS invite drafted. Review and send in your messaging app."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Unable to prepare SMS invitation."
                        )
                    }
                }
            )
        }
    }

    fun consumePendingSmsDraft() {
        _uiState.update { it.copy(pendingSmsDraft = null) }
    }

    fun redeemInviteLink(rawLinkOrToken: String) {
        if (_uiState.value.isMutating) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            val result = contactDataSource.redeemInviteToken(
                rawTokenOrLink = rawLinkOrToken,
                redeemerUid = uid,
                redeemerDisplayName = _uiState.value.displayName.ifBlank { displayName }
            )
            result.fold(
                onSuccess = { redeemed ->
                    val message = when {
                        redeemed.alreadyFriends ->
                            "You are already connected with ${redeemed.ownerDisplayName}."
                        redeemed.requestSent ->
                            "Invite verified! Friend request sent to ${redeemed.ownerDisplayName} for confirmation."
                        else ->
                            "Invite verified! A friend request with ${redeemed.ownerDisplayName} is already pending."
                    }
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            statusMessage = message
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Invalid or expired invitation link."
                        )
                    }
                }
            )
        }
    }

    fun linkManualContactToRegisteredAccount(
        contact: FriendRecord,
        targetProfile: PublicUserProfile
    ) {
        if (_uiState.value.isMutating) return
        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            val result = contactDataSource.linkManualContactToRegisteredAccount(
                uid = uid,
                contactId = contact.friendId,
                targetProfile = targetProfile
            )
            result.fold(
                onSuccess = {
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            statusMessage = "Linked \"${contact.displayName}\" to ${targetProfile.displayName} while preserving history."
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            errorMessage = err.localizedMessage ?: "Unable to link contact."
                        )
                    }
                }
            )
        }
    }

    fun retrySync() {
        if (isPausedByRemoteGate) return
        resumeFirestoreNetwork()
        startSyncListeners(isManualRetry = true)
    }

    fun onAppForegrounded() {
        val onlineNow = networkMonitor.isCurrentlyOnline()
        if (onlineNow != isNetworkOnline) {
            isNetworkOnline = onlineNow
            recomputeSyncStatus()
        }
        if (isPausedByRemoteGate) return
        if (onlineNow) {
            resumeFirestoreNetwork()
        }
        val currentStatus = _uiState.value.syncStatus
        if (currentStatus.errorMessage != null ||
            currentStatus.retryingStreamCount > 0 ||
            syncJob?.isActive != true
        ) {
            startSyncListeners(isManualRetry = false)
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    private val attemptedHydrationUids = mutableSetOf<String>()

    fun hydrateFriendProfile(friendUid: String, forceRefresh: Boolean = false) {
        val cleanUid = friendUid.trim()
        if (cleanUid.isBlank() || cleanUid == uid) return
        val currentState = _uiState.value
        if (cleanUid in currentState.hydratingProfileUids) return
        if (!forceRefresh && cleanUid in currentState.directoryProfilesByUid) return
        attemptedHydrationUids.add(cleanUid)
        _uiState.update { it.copy(hydratingProfileUids = it.hydratingProfileUids + cleanUid) }
        viewModelScope.launch {
            discoveryDataSource.getDirectoryProfileByUid(cleanUid)
                .onSuccess { profile ->
                    _uiState.update { state ->
                        val nextProfiles = if (profile != null) {
                            state.directoryProfilesByUid + (cleanUid to profile)
                        } else {
                            state.directoryProfilesByUid
                        }
                        state.copy(
                            directoryProfilesByUid = nextProfiles,
                            hydratingProfileUids = state.hydratingProfileUids - cleanUid
                        )
                    }
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    _uiState.update { it.copy(hydratingProfileUids = it.hydratingProfileUids - cleanUid) }
                }
        }
    }

    private fun prefetchFriendProfiles(records: List<FriendRecord>) {
        records
            .asSequence()
            .filter { it.isRegistered }
            .mapNotNull { it.linkedUid?.trim()?.takeIf { id -> id.isNotBlank() && id != uid } }
            .distinct()
            .filter { it !in attemptedHydrationUids && it !in _uiState.value.directoryProfilesByUid }
            .take(20)
            .forEach { friendUid ->
                hydrateFriendProfile(friendUid, forceRefresh = false)
            }
    }

    private fun observeNetworkConnectivity() {
        viewModelScope.launch {
            var wasOnline = isNetworkOnline
            networkMonitor.isOnlineFlow.collect { online ->
                isNetworkOnline = online
                recomputeSyncStatus()
                if (online && !wasOnline && !isPausedByRemoteGate) {
                    val hasFailedOrStale = streamStates.values.any {
                        it is StreamSyncState.Error || it is StreamSyncState.Retrying
                    }
                    if (hasFailedOrStale) {
                        retrySync()
                    }
                }
                wasOnline = online
            }
        }
    }

    private fun startSyncListeners(isManualRetry: Boolean = false) {
        if (isPausedByRemoteGate) return
        // Single-generation cancellable syncJob prevents duplicate listeners across retries/reconnects
        syncJob?.cancel()
        streamStates.clear()
        streamStates[STREAM_DIRECTORY] = StreamSyncState.Syncing
        streamStates[STREAM_FRIENDS] = StreamSyncState.Syncing
        streamStates[STREAM_REQUESTS] = StreamSyncState.Syncing
        recomputeSyncStatus()

        syncJob = viewModelScope.launch {
            val readiness = checkAuthAndAppCheckReadiness(uid, isManualRetry)
            if (readiness.authState == SyncAuthState.SIGNED_OUT ||
                readiness.authState == SyncAuthState.UID_MISMATCH
            ) {
                streamStates.clear()
                streamStates[STREAM_FRIENDS] = StreamSyncState.Error(
                    kind = SyncFailureKind.PERMANENT_PERMISSION,
                    message = if (readiness.authState == SyncAuthState.UID_MISMATCH) {
                        "Active sign-in account changed. Tap Retry or sign in again to sync friends."
                    } else {
                        "Your sign-in session could not be verified. Tap Retry or sign in again."
                    },
                    failedOperation = "auth/session",
                    diagnosticCode = readiness.authState.name
                )
                _uiState.update { it.copy(isLoading = false) }
                recomputeSyncStatus()
                return@launch
            }

            // Ensure this registered Google user has a searchable /user_directory/{uid} profile
            // with displayName + normalizedEmail so friends can find them immediately by Name or Email.
            launch {
                discoveryDataSource.ensureDirectoryProfileInitialized(
                    uid = uid,
                    displayName = displayName,
                    email = email
                ).onSuccess { initialized ->
                    if (initialized != null && _uiState.value.myDirectoryProfile == null) {
                        _uiState.update { it.copy(myDirectoryProfile = initialized) }
                    }
                }
            }

            launch {
                discoveryDataSource.observeMyDirectoryProfileWithSync(uid).collect { event ->
                    applyStreamEvent(STREAM_DIRECTORY, event) { profile ->
                        _uiState.update { it.copy(myDirectoryProfile = profile) }
                    }
                }
            }
            launch {
                contactDataSource.observeFriendsAndContactsWithSync(uid, sharedKeyRevisionFlow).collect { event ->
                    applyStreamEvent(STREAM_FRIENDS, event) { records ->
                        _uiState.update {
                            it.copy(
                                allFriendRecords = records,
                                isLoading = false
                            )
                        }
                        prefetchFriendProfiles(records)
                    }
                }
            }
            launch {
                requestDataSource.observeFriendRequestsWithSync(uid).collect { event ->
                    applyStreamEvent(STREAM_REQUESTS, event) { requests ->
                        _uiState.update {
                            it.copy(
                                friendRequests = requests,
                                isLoading = false
                            )
                        }
                    }
                }
            }
        }
    }

    private fun <T> applyStreamEvent(
        streamKey: String,
        event: SyncStreamEvent<T>,
        onData: (T) -> Unit
    ) {
        when (event) {
            SyncStreamEvent.Connecting -> {
                streamStates[streamKey] = StreamSyncState.Syncing
            }

            is SyncStreamEvent.Data -> {
                streamStates[streamKey] = StreamSyncState.Synced(
                    isFromCache = event.snapshot.isFromCache,
                    hasPendingWrites = event.snapshot.hasPendingWrites,
                    syncedAtMs = event.snapshot.syncedAtMs
                )
                onData(event.snapshot.data)
            }

            is SyncStreamEvent.Retrying -> {
                streamStates[streamKey] = StreamSyncState.Retrying(
                    attempt = event.attempt,
                    maxAttempts = event.maxAttempts,
                    nextDelayMs = event.nextDelayMs,
                    message = event.message
                )
            }

            is SyncStreamEvent.Failed -> {
                streamStates[streamKey] = StreamSyncState.Error(
                    kind = event.kind,
                    message = event.message,
                    failedOperation = event.failedOperation ?: streamKey,
                    diagnosticCode = event.diagnosticCode
                )
                _uiState.update { it.copy(isLoading = false) }
            }
        }
        recomputeSyncStatus()
    }

    private fun recomputeSyncStatus() {
        val aggregated = SyncStatusAggregator.aggregate(
            streams = streamStates,
            isNetworkAvailable = isNetworkOnline
        )
        _uiState.update { it.copy(syncStatus = aggregated) }
    }

    fun stopSyncForSignOut() {
        syncJob?.cancel()
        searchJob?.cancel()
    }

    override fun onCleared() {
        syncJob?.cancel()
        searchJob?.cancel()
        super.onCleared()
    }

    companion object {
        private const val STREAM_DIRECTORY = "directory"
        private const val STREAM_FRIENDS = "friends"
        private const val STREAM_REQUESTS = "requests"
    }

    class Factory(
        private val context: Context,
        private val uid: String,
        private val displayName: String,
        private val sharedKeyRevisionFlow: StateFlow<Int>,
        private val email: String = "",
        private val remoteGateBlockedFlow: StateFlow<Boolean> = MutableStateFlow(false)
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val appCtx = context.applicationContext
            val crypto = VaultCryptoManager(appCtx)
            val discoveryRepo = FriendDiscoveryRepository(appCtx)
            val requestRepo = FriendRequestRepository(appCtx)
            val contactRepo = ContactRepository(appCtx, crypto)
            val network = AndroidNetworkSyncMonitor(appCtx)
            return FriendsViewModel(
                uid = uid,
                displayName = displayName,
                discoveryDataSource = discoveryRepo,
                requestDataSource = requestRepo,
                contactDataSource = contactRepo,
                networkMonitor = network,
                sharedKeyRevisionFlow = sharedKeyRevisionFlow,
                checkAuthAndAppCheckReadiness = { expectedUid, forceRefresh ->
                    ensureAuthAndAppCheckReady(
                        expectedUid = expectedUid,
                        forceRefreshIdToken = forceRefresh,
                        forceRefreshAppCheck = forceRefresh
                    )
                },
                email = email,
                resumeFirestoreNetwork = {
                    runCatching { FirestoreProvider.getInstance(appCtx).enableNetwork() }
                },
                remoteGateBlockedFlow = remoteGateBlockedFlow
            ) as T
        }
    }
}
