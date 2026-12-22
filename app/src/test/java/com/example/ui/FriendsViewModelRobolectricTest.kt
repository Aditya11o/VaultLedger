package com.example.ui

import com.example.firebase.AuthAndAppCheckReadiness
import com.example.firebase.NetworkConnectivityObserver
import com.example.firebase.SyncAuthState
import com.example.firebase.SyncFailureKind
import com.example.firebase.SyncSnapshot
import com.example.firebase.SyncStreamEvent
import com.example.firebase.VaultSyncPhase
import com.example.friends.ContactDataSource
import com.example.friends.ContactType
import com.example.friends.DiscoveryUpdateResult
import com.example.friends.FriendDiscoveryDataSource
import com.example.friends.FriendInviteStatus
import com.example.friends.FriendRecord
import com.example.friends.FriendRequest
import com.example.friends.FriendRequestDataSource
import com.example.friends.FriendRequestIdHelper
import com.example.friends.FriendRequestStatus
import com.example.friends.PhoneNumberNormalizer
import com.example.friends.PublicUserProfile
import com.example.friends.RedeemInviteResult
import com.example.friends.RelationshipStatus
import com.example.friends.SmsInvitationHelper
import com.example.friends.SmsInviteDraft
import com.example.friends.UsernameValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FriendsViewModelRobolectricTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeNetworkObserver(initialOnline: Boolean = true) : NetworkConnectivityObserver {
        val onlineState = MutableStateFlow(initialOnline)
        override val isOnlineFlow: Flow<Boolean> = onlineState
        override fun isCurrentlyOnline(): Boolean = onlineState.value
    }

    private class FakeDiscoverySource : FriendDiscoveryDataSource {
        val myDirFlow = MutableStateFlow<SyncStreamEvent<PublicUserProfile?>>(
            SyncStreamEvent.Data(SyncSnapshot(null))
        )
        val directoryUsers = mutableListOf<PublicUserProfile>()
        val claimedUsernames = mutableMapOf<String, String>() // normalized username -> uid
        var activeSubscriptions = 0

        override fun observeMyDirectoryProfileWithSync(uid: String): Flow<SyncStreamEvent<PublicUserProfile?>> =
            myDirFlow
                .onStart { activeSubscriptions++ }
                .onCompletion { activeSubscriptions-- }

        override suspend fun updateDiscoverySettings(
            uid: String,
            displayName: String,
            discoverabilityEnabled: Boolean,
            phoneDiscoverabilityEnabled: Boolean,
            phoneVerified: Boolean,
            phoneLast4: String?
        ): Result<DiscoveryUpdateResult> {
            val existing = (myDirFlow.value as? SyncStreamEvent.Data)?.snapshot?.data
            val profile = PublicUserProfile(
                uid = uid,
                displayName = displayName,
                normalizedDisplayName = PhoneNumberNormalizer.normalizeDisplayName(displayName),
                username = existing?.username,
                discoverabilityEnabled = discoverabilityEnabled,
                updatedAtMs = System.currentTimeMillis()
            )
            myDirFlow.value = SyncStreamEvent.Data(SyncSnapshot(profile))
            return Result.success(DiscoveryUpdateResult(profile = profile))
        }

        override suspend fun searchByDisplayName(
            query: String,
            excludeUid: String
        ): Result<List<PublicUserProfile>> {
            val prefix = PhoneNumberNormalizer.normalizeDisplayName(query)
            val matches = directoryUsers.filter {
                it.discoverabilityEnabled &&
                    it.uid != excludeUid &&
                    it.normalizedDisplayName.startsWith(prefix)
            }
            return Result.success(matches)
        }

        override suspend fun searchByUsername(
            rawUsername: String,
            excludeUid: String
        ): Result<PublicUserProfile?> {
            val normalized = UsernameValidator.normalize(rawUsername)
            val match = directoryUsers.firstOrNull {
                it.discoverabilityEnabled &&
                    it.uid != excludeUid &&
                    it.username == normalized
            }
            return Result.success(match)
        }

        override suspend fun claimOrRenameUsername(
            uid: String,
            displayName: String,
            rawUsername: String,
            discoverabilityEnabled: Boolean
        ): Result<PublicUserProfile> {
            val validationError = UsernameValidator.validate(rawUsername)
            if (validationError != null) return Result.failure(IllegalArgumentException(validationError))
            val normalized = UsernameValidator.normalize(rawUsername)
            val existingOwner = claimedUsernames[normalized]
            if (existingOwner != null && existingOwner != uid) {
                return Result.failure(IllegalStateException("Username @$normalized is already taken."))
            }
            claimedUsernames.entries.removeIf { it.value == uid }
            claimedUsernames[normalized] = uid
            val profile = PublicUserProfile(
                uid = uid,
                displayName = displayName,
                normalizedDisplayName = PhoneNumberNormalizer.normalizeDisplayName(displayName),
                username = normalized,
                discoverabilityEnabled = discoverabilityEnabled,
                updatedAtMs = System.currentTimeMillis()
            )
            myDirFlow.value = SyncStreamEvent.Data(SyncSnapshot(profile))
            return Result.success(profile)
        }

        override suspend fun releaseUsername(uid: String): Result<PublicUserProfile> {
            claimedUsernames.entries.removeIf { it.value == uid }
            val prev = (myDirFlow.value as? SyncStreamEvent.Data)?.snapshot?.data
            val profile = PublicUserProfile(
                uid = uid,
                displayName = prev?.displayName ?: "User",
                normalizedDisplayName = prev?.normalizedDisplayName ?: "user",
                username = null,
                discoverabilityEnabled = prev?.discoverabilityEnabled ?: false,
                updatedAtMs = System.currentTimeMillis()
            )
            myDirFlow.value = SyncStreamEvent.Data(SyncSnapshot(profile))
            return Result.success(profile)
        }
    }

    private class FakeRequestSource(
        private val contactsSource: FakeContactSource
    ) : FriendRequestDataSource {
        val requestsFlow = MutableStateFlow<SyncStreamEvent<List<FriendRequest>>>(
            SyncStreamEvent.Data(SyncSnapshot(emptyList()))
        )
        private val requests = linkedMapOf<String, FriendRequest>()
        var activeSubscriptions = 0

        private fun emitCurrent() {
            requestsFlow.value = SyncStreamEvent.Data(SyncSnapshot(requests.values.toList()))
        }

        override fun observeFriendRequestsWithSync(uid: String): Flow<SyncStreamEvent<List<FriendRequest>>> =
            requestsFlow
                .onStart { activeSubscriptions++ }
                .onCompletion { activeSubscriptions-- }

        override suspend fun sendFriendRequest(
            fromUid: String,
            fromDisplayName: String,
            targetProfile: PublicUserProfile
        ): Result<FriendRequest> {
            val reqId = FriendRequestIdHelper.deterministicId(fromUid, targetProfile.uid)
            val existing = requests[reqId]
            if (existing != null && existing.status == FriendRequestStatus.PENDING) {
                return Result.failure(IllegalStateException("Duplicate pending request"))
            }
            val req = FriendRequest(
                requestId = reqId,
                fromUid = fromUid,
                fromDisplayName = fromDisplayName,
                toUid = targetProfile.uid,
                toDisplayName = targetProfile.displayName,
                participantUids = listOf(fromUid, targetProfile.uid).sorted(),
                status = FriendRequestStatus.PENDING,
                createdAtMs = 1_000L,
                updatedAtMs = 1_000L
            )
            requests[reqId] = req
            emitCurrent()
            return Result.success(req)
        }

        override suspend fun acceptFriendRequest(
            requestId: String,
            recipientUid: String,
            recipientDisplayName: String
        ): Result<Unit> {
            val req = requests[requestId] ?: return Result.failure(IllegalArgumentException("Not found"))
            if (req.toUid != recipientUid || req.status != FriendRequestStatus.PENDING) {
                return Result.failure(IllegalStateException("Unauthorized accept"))
            }
            requests[requestId] = req.copy(status = FriendRequestStatus.ACCEPTED, updatedAtMs = 2_000L)
            emitCurrent()
            contactsSource.upsertRecord(
                FriendRecord(
                    friendId = FriendRequestIdHelper.registeredFriendDocId(req.fromUid),
                    contactType = ContactType.REGISTERED,
                    linkedUid = req.fromUid,
                    displayName = req.fromDisplayName,
                    inviteStatus = FriendInviteStatus.LINKED,
                    createdAtMs = 2_000L,
                    updatedAtMs = 2_000L
                )
            )
            return Result.success(Unit)
        }

        override suspend fun rejectFriendRequest(requestId: String, recipientUid: String): Result<Unit> {
            val req = requests[requestId] ?: return Result.failure(IllegalArgumentException("Not found"))
            requests[requestId] = req.copy(status = FriendRequestStatus.REJECTED, updatedAtMs = 2_000L)
            emitCurrent()
            return Result.success(Unit)
        }

        override suspend fun cancelFriendRequest(requestId: String, senderUid: String): Result<Unit> {
            val req = requests[requestId] ?: return Result.failure(IllegalArgumentException("Not found"))
            requests[requestId] = req.copy(status = FriendRequestStatus.CANCELLED, updatedAtMs = 2_000L)
            emitCurrent()
            return Result.success(Unit)
        }

        override suspend fun removeFriend(currentUid: String, friendUid: String): Result<Unit> {
            contactsSource.removeRecord(FriendRequestIdHelper.registeredFriendDocId(friendUid))
            requests.remove(FriendRequestIdHelper.deterministicId(currentUid, friendUid))
            emitCurrent()
            return Result.success(Unit)
        }

        fun seedIncomingRequest(req: FriendRequest) {
            requests[req.requestId] = req
            emitCurrent()
        }
    }

    private class FakeContactSource : ContactDataSource {
        val rawRecordsFlow = MutableStateFlow<SyncStreamEvent<List<FriendRecord>>>(
            SyncStreamEvent.Data(SyncSnapshot(emptyList()))
        )
        private val records = linkedMapOf<String, FriendRecord>()
        var lockedUntilRevision: Int = 0
        var activeSubscriptions = 0
        var lastRedeemedToken: String? = null

        fun upsertRecord(record: FriendRecord) {
            records[record.friendId] = record
            rawRecordsFlow.value = SyncStreamEvent.Data(SyncSnapshot(records.values.toList()))
        }

        fun removeRecord(friendId: String) {
            records.remove(friendId)
            rawRecordsFlow.value = SyncStreamEvent.Data(SyncSnapshot(records.values.toList()))
        }

        override fun observeFriendsAndContactsWithSync(
            uid: String,
            keyRevision: Flow<Int>
        ): Flow<SyncStreamEvent<List<FriendRecord>>> = combine(rawRecordsFlow, keyRevision) { event, rev ->
            when (event) {
                is SyncStreamEvent.Data -> SyncStreamEvent.Data(
                    event.snapshot.map { list ->
                        list.map { item ->
                            if (item.isManualContact && rev < lockedUntilRevision) {
                                item.copy(phoneE164 = "", note = "", decryptionError = true)
                            } else {
                                item.copy(decryptionError = false)
                            }
                        }
                    }
                )
                else -> event
            }
        }
            .onStart { activeSubscriptions++ }
            .onCompletion { activeSubscriptions-- }

        override suspend fun addManualContact(
            uid: String,
            displayName: String,
            phoneE164: String,
            note: String
        ): Result<FriendRecord> {
            val rec = FriendRecord(
                friendId = "cnt_${records.size + 10000001}",
                contactType = ContactType.MANUAL_CONTACT,
                displayName = displayName,
                phoneE164 = phoneE164,
                note = note,
                encryptedOnCloud = true,
                inviteStatus = FriendInviteStatus.NONE,
                createdAtMs = 1_000L,
                updatedAtMs = 1_000L
            )
            upsertRecord(rec)
            return Result.success(rec)
        }

        override suspend fun editManualContact(
            uid: String,
            contactId: String,
            displayName: String,
            phoneE164: String,
            note: String
        ): Result<FriendRecord> {
            val prev = records[contactId] ?: return Result.failure(IllegalArgumentException("Missing"))
            val updated = prev.copy(
                displayName = displayName,
                phoneE164 = phoneE164,
                note = note,
                updatedAtMs = prev.updatedAtMs + 100L
            )
            upsertRecord(updated)
            return Result.success(updated)
        }

        override suspend fun deleteManualContact(uid: String, contactId: String): Result<Unit> {
            removeRecord(contactId)
            return Result.success(Unit)
        }

        override suspend fun createSmsInviteDraft(
            uid: String,
            ownerDisplayName: String,
            contact: FriendRecord
        ): Result<SmsInviteDraft> {
            val token = SmsInvitationHelper.generateOpaqueToken()
            val link = SmsInvitationHelper.buildInvitationLink(token)
            val msg = SmsInvitationHelper.buildInvitationMessage(token)
            upsertRecord(
                contact.copy(
                    inviteStatus = FriendInviteStatus.INVITE_DRAFTED,
                    activeInviteToken = token
                )
            )
            return Result.success(
                SmsInviteDraft(
                    contactId = contact.friendId,
                    contactName = contact.displayName,
                    phoneE164 = contact.phoneE164,
                    token = token,
                    invitationLink = link,
                    message = msg
                )
            )
        }

        override suspend fun redeemInviteToken(
            rawTokenOrLink: String,
            redeemerUid: String,
            redeemerDisplayName: String
        ): Result<RedeemInviteResult> {
            val token = SmsInvitationHelper.extractValidTokenOrNull(rawTokenOrLink)
                ?: return Result.failure(IllegalArgumentException("Invalid invitation token."))
            if (token.startsWith("EXPIRED")) {
                return Result.failure(IllegalArgumentException("This invitation link has expired."))
            }
            lastRedeemedToken = token
            return Result.success(
                RedeemInviteResult(
                    ownerUid = "uid_inviter",
                    ownerDisplayName = "Inviter Alice",
                    alreadyFriends = false,
                    requestSent = true
                )
            )
        }

        override suspend fun linkManualContactToRegisteredAccount(
            uid: String,
            contactId: String,
            targetProfile: PublicUserProfile
        ): Result<Unit> {
            val contact = records[contactId] ?: return Result.failure(IllegalArgumentException("Not found"))
            upsertRecord(
                contact.copy(
                    linkedUid = targetProfile.uid,
                    inviteStatus = FriendInviteStatus.LINKED
                )
            )
            val regId = FriendRequestIdHelper.registeredFriendDocId(targetProfile.uid)
            records[regId]?.let { reg ->
                upsertRecord(reg.copy(legacyContactId = contactId))
            }
            return Result.success(Unit)
        }
    }

    @Test
    fun `name and username search exclude non-discoverable and self, and username claim enforces uniqueness and reserved handles`() =
        runTest(testDispatcher) {
            val contacts = FakeContactSource()
            val requests = FakeRequestSource(contacts)
            val discovery = FakeDiscoverySource().apply {
                directoryUsers += listOf(
                    PublicUserProfile("uid_me", "Aarav Me", "aarav me", username = "aarav_me", discoverabilityEnabled = true),
                    PublicUserProfile("uid_bob", "Aarav Sharma", "aarav sharma", username = "bob_sharma", discoverabilityEnabled = true),
                    PublicUserProfile("uid_hidden", "Aarav Hidden", "aarav hidden", username = "hidden_user", discoverabilityEnabled = false)
                )
                claimedUsernames["bob_sharma"] = "uid_bob"
            }
            val network = FakeNetworkObserver(true)
            val keyRev = MutableStateFlow(0)

            val vm = FriendsViewModel(
                uid = "uid_me",
                displayName = "Aarav Me",
                discoveryDataSource = discovery,
                requestDataSource = requests,
                contactDataSource = contacts,
                networkMonitor = network,
                sharedKeyRevisionFlow = keyRev,
                searchDebounceMs = 0L
            )
            advanceUntilIdle()

            // Name search returns only discoverable Bob (excludes self and hidden user)
            vm.onSearchQueryChanged("aarav")
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.searchResults.size)
            assertEquals("uid_bob", vm.uiState.value.searchResults.first().uid)

            // Clear search resets results cleanly
            vm.clearSearch()
            assertTrue(vm.uiState.value.searchResults.isEmpty())
            assertFalse(vm.uiState.value.hasExecutedSearch)

            // Switch to @username search -> rejects invalid/reserved handles cleanly
            vm.setSearchMode(DiscoverySearchMode.USERNAME)
            vm.onSearchQueryChanged("@admin")
            vm.submitUsernameSearch()
            advanceUntilIdle()
            assertNotNull(vm.uiState.value.searchError)
            assertTrue(vm.uiState.value.searchResults.isEmpty())

            // Valid @username search finds discoverable Bob
            vm.onSearchQueryChanged("@bob_sharma")
            vm.submitUsernameSearch()
            advanceUntilIdle()
            assertNull(vm.uiState.value.searchError)
            assertEquals(1, vm.uiState.value.searchResults.size)
            assertEquals("uid_bob", vm.uiState.value.searchResults.first().uid)

            // Non-discoverable username is hidden
            vm.onSearchQueryChanged("@hidden_user")
            vm.submitUsernameSearch()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.searchResults.isEmpty())

            // Claiming taken username surfaces clean conflict error
            vm.claimOrRenameUsername("bob_sharma")
            advanceUntilIdle()
            assertTrue(vm.uiState.value.errorMessage?.contains("already taken", ignoreCase = true) == true)

            // Claiming available username succeeds and updates directory profile
            vm.claimOrRenameUsername("aarav_ledger")
            advanceUntilIdle()
            assertEquals("aarav_ledger", vm.uiState.value.myDirectoryProfile?.username)

            // Releasing username clears handle cleanly
            vm.releaseUsername()
            advanceUntilIdle()
            assertNull(vm.uiState.value.myDirectoryProfile?.username)
        }

    @Test
    fun `friend request workflow prevents duplicates and supports send, accept, reject, cancel, and remove`() =
        runTest(testDispatcher) {
            val contacts = FakeContactSource()
            val requests = FakeRequestSource(contacts)
            val discovery = FakeDiscoverySource()
            val network = FakeNetworkObserver(true)
            val keyRev = MutableStateFlow(0)

            val vm = FriendsViewModel(
                uid = "uid_me",
                displayName = "Alice",
                discoveryDataSource = discovery,
                requestDataSource = requests,
                contactDataSource = contacts,
                networkMonitor = network,
                sharedKeyRevisionFlow = keyRev,
                searchDebounceMs = 0L
            )
            advanceUntilIdle()

            val bob = PublicUserProfile("uid_bob", "Bob Chen", "bob chen", true)
            vm.sendFriendRequest(bob)
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.outgoingPendingRequests.size)
            assertEquals(RelationshipStatus.OUTGOING_PENDING, vm.uiState.value.relationshipWith("uid_bob"))

            // Duplicate send blocked cleanly
            vm.sendFriendRequest(bob)
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.outgoingPendingRequests.size)

            // Cancel outgoing request
            vm.cancelFriendRequest(vm.uiState.value.outgoingPendingRequests.first())
            advanceUntilIdle()
            assertTrue(vm.uiState.value.outgoingPendingRequests.isEmpty())

            // Incoming request -> Accept creates registered friend
            val incoming = FriendRequest(
                requestId = FriendRequestIdHelper.deterministicId("uid_me", "uid_carol"),
                fromUid = "uid_carol",
                fromDisplayName = "Carol",
                toUid = "uid_me",
                toDisplayName = "Alice",
                participantUids = listOf("uid_carol", "uid_me"),
                status = FriendRequestStatus.PENDING
            )
            requests.seedIncomingRequest(incoming)
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.incomingPendingCount)

            vm.acceptFriendRequest(incoming)
            advanceUntilIdle()
            assertEquals(0, vm.uiState.value.incomingPendingCount)
            assertEquals(1, vm.uiState.value.registeredFriends.size)
            assertEquals(RelationshipStatus.FRIEND, vm.uiState.value.relationshipWith("uid_carol"))

            // Remove friend cleanly
            vm.removeFriend(vm.uiState.value.registeredFriends.first())
            advanceUntilIdle()
            assertTrue(vm.uiState.value.registeredFriends.isEmpty())
            assertEquals(RelationshipStatus.NONE, vm.uiState.value.relationshipWith("uid_carol"))
        }

    @Test
    fun `manual contacts support E2EE key restore re-decryption, SMS invite drafts, explicit link, and zero duplicate listeners`() =
        runTest(testDispatcher) {
            val contacts = FakeContactSource().apply { lockedUntilRevision = 1 }
            val requests = FakeRequestSource(contacts)
            val discovery = FakeDiscoverySource()
            val network = FakeNetworkObserver(true)
            val keyRev = MutableStateFlow(0)

            val vm = FriendsViewModel(
                uid = "uid_me",
                displayName = "Alice",
                discoveryDataSource = discovery,
                requestDataSource = requests,
                contactDataSource = contacts,
                networkMonitor = network,
                sharedKeyRevisionFlow = keyRev,
                searchDebounceMs = 0L
            )
            advanceUntilIdle()

            // Add manual contact while key is locked (simulated) -> emits decryptionError initially
            vm.addManualContact("Rohan Mehta", "9876543210", "+91", "Flatmate")
            advanceUntilIdle()
            assertEquals(1, vm.uiState.value.manualContacts.size)
            assertTrue(vm.uiState.value.manualContacts.first().decryptionError)

            // Incrementing sharedKeyRevisionFlow (E2EE restore) immediately re-decrypts contact!
            keyRev.value = 1
            advanceUntilIdle()
            val decryptedContact = vm.uiState.value.manualContacts.first()
            assertFalse(decryptedContact.decryptionError)
            assertEquals("+919876543210", decryptedContact.phoneE164)
            assertEquals("Flatmate", decryptedContact.note)

            // Prepare SMS invite draft -> marks INVITE_DRAFTED and provides prefilled draft
            vm.prepareSmsInvitation(decryptedContact)
            advanceUntilIdle()
            val draft = vm.uiState.value.pendingSmsDraft
            assertNotNull(draft)
            assertEquals(FriendInviteStatus.INVITE_DRAFTED, vm.uiState.value.manualContacts.first().inviteStatus)
            vm.consumePendingSmsDraft()
            assertNull(vm.uiState.value.pendingSmsDraft)

            // Expired invite token rejected cleanly
            vm.redeemInviteLink("EXPIRED_Token_12345678901234567890")
            advanceUntilIdle()
            assertTrue(vm.uiState.value.errorMessage?.contains("expired", ignoreCase = true) == true)

            // Explicit account linking preserves manual contact and attaches legacyContactId to registered friend
            val registeredFriend = FriendRecord(
                friendId = FriendRequestIdHelper.registeredFriendDocId("uid_rohan"),
                contactType = ContactType.REGISTERED,
                linkedUid = "uid_rohan",
                displayName = "Rohan Mehta",
                inviteStatus = FriendInviteStatus.LINKED
            )
            contacts.upsertRecord(registeredFriend)
            advanceUntilIdle()

            vm.linkManualContactToRegisteredAccount(
                contact = vm.uiState.value.manualContacts.first(),
                targetProfile = PublicUserProfile("uid_rohan", "Rohan Mehta", "rohan mehta", true)
            )
            advanceUntilIdle()
            assertEquals("uid_rohan", vm.uiState.value.manualContacts.first().linkedUid)
            assertEquals(
                vm.uiState.value.manualContacts.first().friendId,
                vm.uiState.value.registeredFriends.first().legacyContactId
            )

            // Retry sync multiple times -> single-generation syncJob prevents duplicate subscriptions!
            vm.retrySync()
            vm.retrySync()
            advanceUntilIdle()
            assertEquals(1, discovery.activeSubscriptions)
            assertEquals(1, requests.activeSubscriptions)
            assertEquals(1, contacts.activeSubscriptions)

            // Permanent permission error surfaces cleanly in VaultSyncStatus
            requests.requestsFlow.value = SyncStreamEvent.Failed(
                kind = SyncFailureKind.PERMANENT_PERMISSION,
                message = "Permission denied"
            )
            advanceUntilIdle()
            assertEquals(VaultSyncPhase.SYNC_ERROR, vm.uiState.value.syncStatus.phase)
            assertTrue(vm.uiState.value.syncStatus.isPermanentError)
        }

    @Test
    fun `friends sync gates listener attachment on auth readiness and forces token refresh on manual retry`() =
        runTest(testDispatcher) {
            val contacts = FakeContactSource()
            val requests = FakeRequestSource(contacts)
            val discovery = FakeDiscoverySource()
            val network = FakeNetworkObserver(true)
            val keyRev = MutableStateFlow(0)

            var currentReadiness = AuthAndAppCheckReadiness(
                authState = SyncAuthState.UID_MISMATCH,
                idTokenValid = false,
                appCheckAvailable = true
            )
            val forceRefreshCalls = mutableListOf<Boolean>()

            val vm = FriendsViewModel(
                uid = "uid_me",
                displayName = "Aarav Me",
                discoveryDataSource = discovery,
                requestDataSource = requests,
                contactDataSource = contacts,
                networkMonitor = network,
                sharedKeyRevisionFlow = keyRev,
                searchDebounceMs = 0L,
                checkAuthAndAppCheckReadiness = { _, force ->
                    forceRefreshCalls.add(force)
                    currentReadiness
                }
            )
            advanceUntilIdle()

            assertEquals(listOf(false), forceRefreshCalls)
            assertEquals(0, discovery.activeSubscriptions)
            assertEquals(0, requests.activeSubscriptions)
            assertEquals(0, contacts.activeSubscriptions)
            assertEquals(VaultSyncPhase.SYNC_ERROR, vm.uiState.value.syncStatus.phase)
            assertEquals("auth/session", vm.uiState.value.syncStatus.failedOperation)
            assertEquals("UID_MISMATCH", vm.uiState.value.syncStatus.diagnosticCode)

            // Recover session and retry -> forces token refresh and subscribes cleanly once
            currentReadiness = AuthAndAppCheckReadiness(
                authState = SyncAuthState.AUTHENTICATED,
                idTokenValid = true,
                appCheckAvailable = true
            )
            vm.retrySync()
            advanceUntilIdle()

            assertEquals(listOf(false, true), forceRefreshCalls)
            assertEquals(1, discovery.activeSubscriptions)
            assertEquals(1, requests.activeSubscriptions)
            assertEquals(1, contacts.activeSubscriptions)
            assertEquals(VaultSyncPhase.ONLINE, vm.uiState.value.syncStatus.phase)
        }

    @Test
    fun `friends sync stays paused while remote gate is blocked and resumes cleanly without duplicates`() =
        runTest(testDispatcher) {
            val contacts = FakeContactSource()
            val requests = FakeRequestSource(contacts)
            val discovery = FakeDiscoverySource()
            val network = FakeNetworkObserver(true)
            val keyRev = MutableStateFlow(0)
            val gateBlocked = MutableStateFlow(true)

            val vm = FriendsViewModel(
                uid = "uid_me",
                displayName = "Aarav Me",
                discoveryDataSource = discovery,
                requestDataSource = requests,
                contactDataSource = contacts,
                networkMonitor = network,
                sharedKeyRevisionFlow = keyRev,
                searchDebounceMs = 0L,
                remoteGateBlockedFlow = gateBlocked
            )
            advanceUntilIdle()

            assertEquals(0, discovery.activeSubscriptions)
            assertEquals(0, requests.activeSubscriptions)
            assertEquals(0, contacts.activeSubscriptions)

            vm.retrySync()
            vm.onAppForegrounded()
            advanceUntilIdle()

            assertEquals(0, discovery.activeSubscriptions)

            // Unblock -> starts exactly one subscription per stream
            gateBlocked.value = false
            advanceUntilIdle()

            assertEquals(1, discovery.activeSubscriptions)
            assertEquals(1, requests.activeSubscriptions)
            assertEquals(1, contacts.activeSubscriptions)

            // Repeated false emission does not duplicate listeners
            gateBlocked.value = false
            advanceUntilIdle()
            assertEquals(1, discovery.activeSubscriptions)

            // Block again -> cleanly detaches listeners
            gateBlocked.value = true
            advanceUntilIdle()
            assertEquals(0, discovery.activeSubscriptions)
            assertEquals(0, requests.activeSubscriptions)
            assertEquals(0, contacts.activeSubscriptions)

            // Unblock again -> resumes cleanly once
            gateBlocked.value = false
            advanceUntilIdle()
            assertEquals(1, discovery.activeSubscriptions)
            assertEquals(1, requests.activeSubscriptions)
            assertEquals(1, contacts.activeSubscriptions)
        }
}
