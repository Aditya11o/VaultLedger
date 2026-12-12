package com.example.ui

import android.app.Activity
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.auth.PhoneLinkResult
import com.example.auth.PhoneVerificationCallbacks
import com.example.auth.PhoneVerificationHelper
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
import com.example.friends.PhoneLookupResult
import com.example.friends.PhoneNumberNormalizer
import com.example.friends.PublicUserProfile
import com.example.friends.RelationshipStatus
import com.example.friends.SmsInviteDraft
import com.example.security.VaultCryptoManager
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class DiscoverySearchMode {
    NAME,
    MOBILE
}

data class PhoneVerificationUiState(
    val isSendingCode: Boolean = false,
    val isVerifyingCode: Boolean = false,
    val awaitingOtpCode: Boolean = false,
    val verificationId: String? = null,
    val pendingPhoneE164: String? = null,
    val errorMessage: String? = null
)

data class FriendsUiState(
    val uid: String = "",
    val displayName: String = "",
    val selectedSection: FriendsHubSection = FriendsHubSection.FRIENDS,
    val myDirectoryProfile: PublicUserProfile? = null,
    val linkedVerifiedPhoneE164: String? = null,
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
    val phoneVerification: PhoneVerificationUiState = PhoneVerificationUiState(),
    val pendingSmsDraft: SmsInviteDraft? = null,
    val syncStatus: VaultSyncStatus = VaultSyncStatus(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val isLoading: Boolean = true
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
    private val readLinkedAuthPhone: () -> String? = { PhoneVerificationHelper.currentVerifiedPhoneE164() },
    private val searchDebounceMs: Long = 300L,
    private val checkAuthAndAppCheckReadiness: suspend (expectedUid: String, forceRefreshToken: Boolean) -> AuthAndAppCheckReadiness = { _, _ ->
        AuthAndAppCheckReadiness(
            authState = SyncAuthState.AUTHENTICATED,
            idTokenValid = true,
            appCheckAvailable = true
        )
    }
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        FriendsUiState(
            uid = uid,
            displayName = displayName,
            linkedVerifiedPhoneE164 = runCatching { readLinkedAuthPhone() }.getOrNull(),
            syncStatus = VaultSyncStatus(isNetworkAvailable = networkMonitor.isCurrentlyOnline())
        )
    )
    val uiState: StateFlow<FriendsUiState> = _uiState.asStateFlow()

    private val streamStates = mutableMapOf<String, StreamSyncState>()
    private var isNetworkOnline: Boolean = networkMonitor.isCurrentlyOnline()
    private var syncJob: Job? = null
    private var searchJob: Job? = null
    private var lastResendToken: PhoneAuthProvider.ForceResendingToken? = null

    init {
        observeNetworkConnectivity()
        startSyncListeners(isManualRetry = false)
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
        if (state.searchMode == DiscoverySearchMode.NAME) {
            searchJob?.cancel()
            val normalized = PhoneNumberNormalizer.normalizeDisplayName(query)
            if (normalized.length < FriendDiscoveryRepository.MIN_NAME_SEARCH_LENGTH) {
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

    fun submitMobileSearch() {
        val state = _uiState.value
        val normalized = PhoneNumberNormalizer.normalizeToE164(
            rawInput = state.searchQuery,
            defaultDialCode = state.selectedDialCode
        )
        if (normalized == null) {
            _uiState.update {
                it.copy(
                    searchError = "Enter a valid mobile number for ${state.selectedDialCode}.",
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
            when (val res = discoveryDataSource.searchByVerifiedPhone(normalized)) {
                is PhoneLookupResult.Found -> {
                    val profiles = if (res.profile.uid == uid) emptyList() else listOf(res.profile)
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            searchResults = profiles
                        )
                    }
                }

                PhoneLookupResult.NotFound -> {
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            searchResults = emptyList()
                        )
                    }
                }

                is PhoneLookupResult.RateLimited -> {
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            searchResults = emptyList(),
                            searchError = res.message
                        )
                    }
                }

                is PhoneLookupResult.BackendUnavailable -> {
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            searchResults = emptyList(),
                            searchInfoNotice = res.message
                        )
                    }
                }

                is PhoneLookupResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isSearching = false,
                            searchResults = emptyList(),
                            searchError = res.message
                        )
                    }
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
        val result = discoveryDataSource.searchByDisplayName(query = query, excludeUid = uid)
        result.fold(
            onSuccess = { list ->
                val deduped = list.distinctBy { it.uid }.filter { it.uid != uid }
                _uiState.update {
                    it.copy(
                        isSearching = false,
                        searchResults = deduped,
                        searchError = null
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

    fun updateDiscoverySettings(
        discoverabilityEnabled: Boolean,
        phoneDiscoverabilityEnabled: Boolean
    ) {
        if (_uiState.value.isMutating) return
        val currentState = _uiState.value
        val verifiedPhone = runCatching { readLinkedAuthPhone() }.getOrNull()
            ?: currentState.linkedVerifiedPhoneE164
        val phoneVerified = !verifiedPhone.isNullOrBlank() ||
            (currentState.myDirectoryProfile?.phoneVerified == true)

        if (phoneDiscoverabilityEnabled && !phoneVerified) {
            _uiState.update {
                it.copy(errorMessage = "Verify and link your mobile number before enabling phone discovery.")
            }
            return
        }

        val effectivePhoneDiscoverable = discoverabilityEnabled && phoneVerified && phoneDiscoverabilityEnabled
        val last4 = verifiedPhone?.let { PhoneNumberNormalizer.last4(it) }

        viewModelScope.launch {
            _uiState.update { it.copy(isMutating = true, errorMessage = null) }
            val result = discoveryDataSource.updateDiscoverySettings(
                uid = uid,
                displayName = currentState.displayName.ifBlank { displayName },
                discoverabilityEnabled = discoverabilityEnabled,
                phoneDiscoverabilityEnabled = effectivePhoneDiscoverable,
                phoneVerified = phoneVerified,
                phoneLast4 = last4
            )
            result.fold(
                onSuccess = { updated ->
                    val baseMsg = if (discoverabilityEnabled) {
                        "Discovery settings updated."
                    } else {
                        "You are now hidden from registered user search."
                    }
                    val fullMsg = if (!updated.phoneIndexWarning.isNullOrBlank() && effectivePhoneDiscoverable) {
                        "$baseMsg Note: ${updated.phoneIndexWarning}"
                    } else {
                        baseMsg
                    }
                    _uiState.update {
                        it.copy(
                            isMutating = false,
                            myDirectoryProfile = updated.profile,
                            statusMessage = fullMsg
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

    fun startPhoneVerification(activity: Activity, rawPhone: String, dialCode: String) {
        val e164 = PhoneNumberNormalizer.normalizeToE164(rawPhone, dialCode)
        if (e164 == null) {
            _uiState.update {
                it.copy(
                    phoneVerification = it.phoneVerification.copy(
                        errorMessage = "Enter a valid mobile number for $dialCode."
                    )
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                phoneVerification = PhoneVerificationUiState(
                    isSendingCode = true,
                    pendingPhoneE164 = e164
                )
            )
        }

        PhoneVerificationHelper.startPhoneVerification(
            activity = activity,
            e164Phone = e164,
            resendToken = lastResendToken,
            callbacks = object : PhoneVerificationCallbacks {
                override fun onCodeSent(
                    verificationId: String,
                    resendToken: PhoneAuthProvider.ForceResendingToken
                ) {
                    lastResendToken = resendToken
                    _uiState.update {
                        it.copy(
                            phoneVerification = it.phoneVerification.copy(
                                isSendingCode = false,
                                awaitingOtpCode = true,
                                verificationId = verificationId,
                                errorMessage = null
                            ),
                            statusMessage = "Verification code sent via SMS."
                        )
                    }
                }

                override fun onInstantCredential(credential: PhoneAuthCredential) {
                    viewModelScope.launch {
                        completePhoneCredentialLink(credential)
                    }
                }

                override fun onVerificationFailed(message: String) {
                    _uiState.update {
                        it.copy(
                            phoneVerification = it.phoneVerification.copy(
                                isSendingCode = false,
                                isVerifyingCode = false,
                                errorMessage = message
                            )
                        )
                    }
                }
            }
        )
    }

    fun submitPhoneOtpCode(code: String) {
        val verificationId = _uiState.value.phoneVerification.verificationId
        if (verificationId.isNullOrBlank()) {
            _uiState.update {
                it.copy(
                    phoneVerification = it.phoneVerification.copy(
                        errorMessage = "Request an SMS verification code first."
                    )
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    phoneVerification = it.phoneVerification.copy(
                        isVerifyingCode = true,
                        errorMessage = null
                    )
                )
            }
            val result = PhoneVerificationHelper.verifyOtpAndLink(
                verificationId = verificationId,
                smsCode = code,
                expectedUid = uid
            )
            handlePhoneLinkResult(result)
        }
    }

    private suspend fun completePhoneCredentialLink(credential: PhoneAuthCredential) {
        _uiState.update {
            it.copy(
                phoneVerification = it.phoneVerification.copy(
                    isSendingCode = false,
                    isVerifyingCode = true,
                    errorMessage = null
                )
            )
        }
        val result = PhoneVerificationHelper.linkCredentialToCurrentUser(credential, expectedUid = uid)
        handlePhoneLinkResult(result)
    }

    private suspend fun handlePhoneLinkResult(result: PhoneLinkResult) {
        when (result) {
            is PhoneLinkResult.Linked -> {
                val currentDir = _uiState.value.myDirectoryProfile
                val syncRes = discoveryDataSource.updateDiscoverySettings(
                    uid = uid,
                    displayName = _uiState.value.displayName.ifBlank { displayName },
                    discoverabilityEnabled = currentDir?.discoverabilityEnabled ?: true,
                    phoneDiscoverabilityEnabled = currentDir?.phoneDiscoverabilityEnabled ?: false,
                    phoneVerified = true,
                    phoneLast4 = result.last4
                )
                val warning = syncRes.getOrNull()?.phoneIndexWarning
                _uiState.update {
                    it.copy(
                        linkedVerifiedPhoneE164 = result.verifiedPhoneE164,
                        myDirectoryProfile = syncRes.getOrNull()?.profile ?: it.myDirectoryProfile,
                        phoneVerification = PhoneVerificationUiState(),
                        statusMessage = if (warning.isNullOrBlank()) {
                            "Mobile number ending in ${result.last4} verified and linked to your Google account."
                        } else {
                            "Mobile ending in ${result.last4} linked to your account. $warning"
                        }
                    )
                }
            }

            is PhoneLinkResult.Error -> {
                _uiState.update {
                    it.copy(
                        phoneVerification = it.phoneVerification.copy(
                            isSendingCode = false,
                            isVerifyingCode = false,
                            errorMessage = result.message
                        )
                    )
                }
            }
        }
    }

    fun resetPhoneVerificationFlow() {
        _uiState.update { it.copy(phoneVerification = PhoneVerificationUiState()) }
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
                            statusMessage = "Encrypted contact \"$cleanName\" saved."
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
                            statusMessage = "Updated encrypted contact \"$cleanName\"."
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
        startSyncListeners(isManualRetry = true)
    }

    fun onAppForegrounded() {
        val currentStatus = _uiState.value.syncStatus
        if (currentStatus.errorMessage != null || currentStatus.retryingStreamCount > 0) {
            retrySync()
        }
    }

    fun clearMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    private fun observeNetworkConnectivity() {
        viewModelScope.launch {
            var wasOnline = isNetworkOnline
            networkMonitor.isOnlineFlow.collect { online ->
                isNetworkOnline = online
                recomputeSyncStatus()
                if (online && !wasOnline) {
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
        private val sharedKeyRevisionFlow: StateFlow<Int>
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
                }
            ) as T
        }
    }
}
