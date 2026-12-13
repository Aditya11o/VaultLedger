package com.example.splits

import com.example.firebase.NetworkConnectivityObserver
import com.example.firebase.SyncSnapshot
import com.example.firebase.SyncStreamEvent
import com.example.friends.ContactDataSource
import com.example.friends.ContactType
import com.example.friends.DiscoveryUpdateResult
import com.example.friends.EmailSearchHelper
import com.example.friends.FriendDiscoveryDataSource
import com.example.friends.FriendInviteStatus
import com.example.friends.FriendRecord
import com.example.friends.FriendRequest
import com.example.friends.FriendRequestDataSource
import com.example.friends.PublicUserProfile
import com.example.friends.RedeemInviteResult
import com.example.friends.SmsInviteDraft
import com.example.ui.DiscoverySearchMode
import com.example.ui.FriendsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SplitExpenseAndEmailSearchTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun registeredFriend(uid: String, name: String): FriendRecord = FriendRecord(
        friendId = "reg_$uid",
        contactType = ContactType.REGISTERED,
        linkedUid = uid,
        displayName = name,
        inviteStatus = FriendInviteStatus.LINKED
    )

    @Test
    fun equalSplit_fiveFriendsTeaBill_assignsExactSharesAndActiveReminders() {
        val friends = listOf(
            registeredFriend("u2", "Rahul"),
            registeredFriend("u3", "Sourav"),
            registeredFriend("u4", "Priya"),
            registeredFriend("u5", "Ankit")
        )
        // ₹100.00 = 10_000 paise split among 5 people = ₹20.00 (2_000 paise) each
        val computed = SplitMath.computeEqualSplit(
            totalAmountCents = 10_000L,
            payerUid = "u1",
            payerName = "Aditya",
            selectedFriends = friends,
            nowMs = 1_700_000_000_000L
        )

        assertEquals(5, computed.totalPeople)
        assertEquals(2_000L, computed.perFriendShareCents)
        assertEquals(2_000L, computed.payerShareCents)
        assertEquals(10_000L, computed.shares.values.sumOf { it.shareCents })
        assertTrue(computed.shares["u1"]!!.isPaid)
        friends.forEach { f ->
            val share = computed.shares[f.linkedUid]!!
            assertTrue(share.isUnpaid)
            assertEquals(2_000L, share.shareCents)
            assertEquals(1_700_000_000_000L, share.lastRemindedAtMs)
        }
    }

    @Test
    fun equalSplit_withRemainderCents_preservesExactTotalWithoutDrift() {
        val friends = listOf(
            registeredFriend("u2", "Rahul"),
            registeredFriend("u3", "Sourav")
        )
        // ₹100.00 = 10_000 paise / 3 = 3_333 per friend, 3_334 for payer
        val computed = SplitMath.computeEqualSplit(
            totalAmountCents = 10_000L,
            payerUid = "u1",
            payerName = "Aditya",
            selectedFriends = friends,
            nowMs = 1_700_000_000_000L
        )

        assertEquals(3, computed.totalPeople)
        assertEquals(3_333L, computed.perFriendShareCents)
        assertEquals(3_334L, computed.payerShareCents)
        assertEquals(10_000L, computed.shares.values.sumOf { it.shareCents })
    }

    @Test
    fun markingFriendPaid_stopsTheirReminderWhileOthersRemainActive() {
        val computed = SplitMath.computeEqualSplit(
            totalAmountCents = 6_000L,
            payerUid = "u1",
            payerName = "Aditya",
            selectedFriends = listOf(
                registeredFriend("u2", "Rahul"),
                registeredFriend("u3", "Sourav")
            ),
            nowMs = 1000L
        )
        val activeSplit = SharedExpenseSplit(
            id = "split_tea_1",
            title = "Evening Tea",
            currencyCode = "INR",
            totalAmountCents = 6_000L,
            payerUid = "u1",
            payerName = "Aditya",
            participantUids = computed.participantUids,
            shares = computed.shares,
            status = SharedExpenseSplit.STATUS_ACTIVE,
            createdAtMs = 1000L,
            updatedAtMs = 1000L
        )

        assertFalse(activeSplit.isSettled)
        assertTrue(activeSplit.isOwedBy("u2"))
        assertTrue(activeSplit.isOwedBy("u3"))
        assertEquals(4_000L, activeSplit.amountOwedTo("u1"))

        // Rahul pays his ₹20 share
        val afterRahulPaid = activeSplit.copy(
            shares = activeSplit.shares.toMutableMap().apply {
                this["u2"] = this["u2"]!!.copy(status = SplitShareStatus.PAID, paidAtMs = 2000L)
            }
        )
        assertFalse(afterRahulPaid.isSettled)
        assertFalse(afterRahulPaid.isOwedBy("u2"))
        assertTrue(afterRahulPaid.isOwedBy("u3"))
        assertEquals(0L, afterRahulPaid.amountOwedBy("u2"))
        assertEquals(2_000L, afterRahulPaid.amountOwedBy("u3"))
        assertEquals(2_000L, afterRahulPaid.amountOwedTo("u1"))

        // Sourav also pays -> split is fully settled
        val fullySettled = afterRahulPaid.copy(
            shares = afterRahulPaid.shares.toMutableMap().apply {
                this["u3"] = this["u3"]!!.copy(status = SplitShareStatus.PAID, paidAtMs = 3000L)
            },
            status = SharedExpenseSplit.STATUS_SETTLED
        )
        assertTrue(fullySettled.isSettled)
        assertEquals(0L, fullySettled.amountOwedTo("u1"))
    }

    @Test
    fun emailSearchHelper_normalizesAndValidatesEmails() {
        assertEquals("rahul.das@gmail.com", EmailSearchHelper.normalizeEmail("  Rahul.Das@Gmail.COM  "))
        assertTrue(EmailSearchHelper.isValidEmail("Rahul.Das@Gmail.COM"))
        assertFalse(EmailSearchHelper.isValidEmail("not-an-email"))
        assertFalse(EmailSearchHelper.isValidEmail("abc@"))
    }

    @Test
    fun friendsViewModel_autoInitializesDirectoryAndSearchesByEmail() = runTest(testDispatcher) {
        val initializedEmails = mutableListOf<String>()
        val directoryFlow = MutableStateFlow<SyncStreamEvent<PublicUserProfile?>>(
            SyncStreamEvent.Data(SyncSnapshot(null, isFromCache = false, hasPendingWrites = false))
        )
        val targetUser = PublicUserProfile(
            uid = "u_rahul",
            displayName = "Rahul Das",
            normalizedDisplayName = "rahul das",
            discoverabilityEnabled = true,
            email = "rahul@gmail.com",
            normalizedEmail = "rahul@gmail.com"
        )

        val fakeDiscovery = object : FriendDiscoveryDataSource {
            override fun observeMyDirectoryProfileWithSync(uid: String): Flow<SyncStreamEvent<PublicUserProfile?>> =
                directoryFlow

            override suspend fun ensureDirectoryProfileInitialized(
                uid: String,
                displayName: String,
                email: String
            ): Result<PublicUserProfile?> {
                initializedEmails.add(email)
                val created = PublicUserProfile(
                    uid = uid,
                    displayName = displayName,
                    normalizedDisplayName = displayName.lowercase(),
                    discoverabilityEnabled = true,
                    email = email,
                    normalizedEmail = email.lowercase()
                )
                directoryFlow.value = SyncStreamEvent.Data(
                    SyncSnapshot(created, isFromCache = false, hasPendingWrites = false)
                )
                return Result.success(created)
            }

            override suspend fun updateDiscoverySettings(
                uid: String,
                displayName: String,
                discoverabilityEnabled: Boolean,
                phoneDiscoverabilityEnabled: Boolean,
                phoneVerified: Boolean,
                phoneLast4: String?
            ): Result<DiscoveryUpdateResult> = Result.failure(UnsupportedOperationException())

            override suspend fun searchByDisplayName(
                query: String,
                excludeUid: String
            ): Result<List<PublicUserProfile>> = Result.success(
                listOf(targetUser).filter {
                    it.normalizedDisplayName.contains(query.lowercase()) ||
                        it.normalizedEmail.contains(query.lowercase())
                }
            )

            override suspend fun searchByEmail(
                rawEmail: String,
                excludeUid: String
            ): Result<List<PublicUserProfile>> = Result.success(
                listOf(targetUser).filter { it.normalizedEmail == EmailSearchHelper.normalizeEmail(rawEmail) }
            )
        }

        val fakeRequests = object : FriendRequestDataSource {
            override fun observeFriendRequestsWithSync(uid: String) =
                flowOf(SyncStreamEvent.Data(SyncSnapshot(emptyList<FriendRequest>(), false, false)))
            override suspend fun sendFriendRequest(fromUid: String, fromDisplayName: String, targetProfile: PublicUserProfile) =
                Result.failure<FriendRequest>(UnsupportedOperationException())
            override suspend fun acceptFriendRequest(requestId: String, recipientUid: String, recipientDisplayName: String) =
                Result.success(Unit)
            override suspend fun rejectFriendRequest(requestId: String, recipientUid: String) = Result.success(Unit)
            override suspend fun cancelFriendRequest(requestId: String, senderUid: String) = Result.success(Unit)
            override suspend fun removeFriend(currentUid: String, friendUid: String) = Result.success(Unit)
        }

        val fakeContacts = object : ContactDataSource {
            override fun observeFriendsAndContactsWithSync(uid: String, keyRevision: Flow<Int>) =
                flowOf(SyncStreamEvent.Data(SyncSnapshot(emptyList<FriendRecord>(), false, false)))
            override suspend fun addManualContact(uid: String, displayName: String, phoneE164: String, note: String) =
                Result.failure<FriendRecord>(UnsupportedOperationException())
            override suspend fun editManualContact(uid: String, contactId: String, displayName: String, phoneE164: String, note: String) =
                Result.failure<FriendRecord>(UnsupportedOperationException())
            override suspend fun deleteManualContact(uid: String, contactId: String) = Result.success(Unit)
            override suspend fun createSmsInviteDraft(uid: String, ownerDisplayName: String, contact: FriendRecord) =
                Result.failure<SmsInviteDraft>(UnsupportedOperationException())
            override suspend fun redeemInviteToken(rawTokenOrLink: String, redeemerUid: String, redeemerDisplayName: String) =
                Result.failure<RedeemInviteResult>(UnsupportedOperationException())
            override suspend fun linkManualContactToRegisteredAccount(uid: String, contactId: String, targetProfile: PublicUserProfile) =
                Result.success(Unit)
        }

        val fakeNetwork = object : NetworkConnectivityObserver {
            override val isOnlineFlow: Flow<Boolean> = MutableStateFlow(true)
            override fun isCurrentlyOnline(): Boolean = true
        }

        val vm = FriendsViewModel(
            uid = "u_me",
            displayName = "Aditya",
            discoveryDataSource = fakeDiscovery,
            requestDataSource = fakeRequests,
            contactDataSource = fakeContacts,
            networkMonitor = fakeNetwork,
            sharedKeyRevisionFlow = MutableStateFlow(0),
            searchDebounceMs = 0L,
            email = "aditya@gmail.com"
        )
        advanceUntilIdle()

        assertEquals(listOf("aditya@gmail.com"), initializedEmails)
        assertTrue(vm.uiState.value.myDirectoryProfile?.discoverabilityEnabled == true)

        // Search by Email mode
        vm.setSearchMode(DiscoverySearchMode.EMAIL)
        vm.onSearchQueryChanged("Rahul@Gmail.com")
        vm.submitEmailSearch()
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.searchResults.size)
        assertEquals("u_rahul", vm.uiState.value.searchResults.first().uid)
    }
}
