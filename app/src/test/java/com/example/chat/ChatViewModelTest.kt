package com.example.chat

import com.example.firebase.SyncSnapshot
import com.example.firebase.SyncStreamEvent
import com.example.friends.FriendRecord
import com.example.notifications.ChatNotificationSink
import com.example.splits.FriendNetBalanceAggregator
import com.example.splits.SharedExpenseSplit
import com.example.splits.SplitExpenseDataSource
import com.example.splits.SplitParticipantShare
import com.example.splits.SplitShareStatus
import com.example.splits.SplitType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

private class FakeChatStore : ChatKeyLocalStore {
    private val map = LinkedHashMap<String, String>()
    override fun getString(key: String): String? = map[key]
    override fun putString(key: String, value: String) { map[key] = value }
    override fun remove(key: String) { map.remove(key) }
}

private class FakeVaultProtector : VaultIdentitySecretProtector {
    private val keys = LinkedHashMap<String, SecretKeySpec>()
    private val rng = SecureRandom()
    private fun key(uid: String) = keys.getOrPut(uid) {
        SecretKeySpec(ByteArray(32).also { rng.nextBytes(it) }, "AES")
    }
    override fun encryptForOwner(uid: String, plaintextUtf8: String): String {
        val iv = ByteArray(12).also { rng.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(uid), GCMParameterSpec(128, iv))
        val ct = c.doFinal(plaintextUtf8.toByteArray(StandardCharsets.UTF_8))
        return "v1:${ChatBase64.encode(iv)}:${ChatBase64.encode(ct)}"
    }
    override fun decryptForOwner(uid: String, ciphertextV1: String): String {
        val p = ciphertextV1.removePrefix("v1:").split(':')
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(uid), GCMParameterSpec(128, ChatBase64.decode(p[0])))
        return String(c.doFinal(ChatBase64.decode(p[1])), StandardCharsets.UTF_8)
    }
}

private class InMemoryChatBackend : ChatDataSource {
    val backups = LinkedHashMap<String, Pair<CloudIdentityKeyBackup, Long>>()
    val publicProfiles = MutableStateFlow<Map<String, UserChatPublicKeyProfile>>(emptyMap())
    val conversations = MutableStateFlow<Map<String, ChatConversation>>(emptyMap())
    val participants = MutableStateFlow<Map<String, Map<String, ConversationParticipantState>>>(emptyMap())
    val messages = MutableStateFlow<Map<String, List<ChatMessage>>>(emptyMap())

    override suspend fun fetchIdentityBackup(uid: String) = Result.success(backups[uid])

    override suspend fun saveIdentityBackup(
        uid: String,
        backup: CloudIdentityKeyBackup,
        createdAtMs: Long,
        updatedAtMs: Long
    ): Result<Unit> {
        backups[uid] = backup to createdAtMs
        return Result.success(Unit)
    }

    override suspend fun publishPublicChatProfile(profile: UserChatPublicKeyProfile): Result<Unit> {
        publicProfiles.value = publicProfiles.value + (profile.uid to profile)
        return Result.success(Unit)
    }

    override suspend fun fetchUserChatProfile(targetUid: String) =
        Result.success(publicProfiles.value[targetUid])

    override fun observeUserChatProfile(targetUid: String): Flow<UserChatPublicKeyProfile?> =
        publicProfiles.map { it[targetUid] }

    override fun observeConversationsWithSync(uid: String): Flow<SyncStreamEvent<List<ChatConversation>>> =
        conversations.map { all ->
            val list = all.values
                .filter { uid in it.participantUids }
                .sortedByDescending { maxOf(it.lastMessageAtMs, it.updatedAtMs) }
            SyncStreamEvent.Data(SyncSnapshot(list, isFromCache = false, hasPendingWrites = false))
        }

    override fun observeParticipants(conversationId: String): Flow<List<ConversationParticipantState>> =
        participants.map { it[conversationId]?.values?.toList().orEmpty() }

    override fun observeMessagesWithSync(
        conversationId: String,
        limit: Int
    ): Flow<SyncStreamEvent<List<ChatMessage>>> =
        messages.map { all ->
            val list = all[conversationId].orEmpty()
                .sortedByDescending { it.createdAtMs }
                .take(limit)
                .sortedBy { it.createdAtMs }
            SyncStreamEvent.Data(SyncSnapshot(list, isFromCache = false, hasPendingWrites = false))
        }

    override suspend fun getOrCreateConversation(
        myUid: String,
        friendUid: String,
        initialWrappedKeys: Map<String, String>,
        nowMs: Long
    ): Result<ChatConversation> {
        val id = ConversationIdHelper.deterministicId(myUid, friendUid)
        conversations.value[id]?.let { return Result.success(it) }
        val conv = ChatConversation(
            conversationId = id,
            participantUids = ConversationIdHelper.sortedParticipants(myUid, friendUid),
            keyVersion = 1,
            wrappedKeys = initialWrappedKeys,
            createdByUid = myUid,
            createdAtMs = nowMs,
            updatedAtMs = nowMs
        )
        conversations.value = conversations.value + (id to conv)
        return Result.success(conv)
    }

    override suspend fun updateConversationKeys(
        conversation: ChatConversation,
        newKeyVersion: Int,
        newWrappedKeys: Map<String, String>,
        newKeyHistory: Map<String, Map<String, String>>,
        updatedAtMs: Long
    ): Result<ChatConversation> {
        val next = conversation.copy(
            keyVersion = newKeyVersion,
            wrappedKeys = newWrappedKeys,
            keyHistory = newKeyHistory,
            updatedAtMs = updatedAtMs
        )
        conversations.value = conversations.value + (next.conversationId to next)
        return Result.success(next)
    }

    override suspend fun sendMessage(
        conversation: ChatConversation,
        message: ChatMessage,
        encryptedPreview: String,
        previewKeyVersion: Int
    ): Result<ChatMessage> {
        // Strip client-side decryptedPayload just like Firestore does!
        val stored = message.copy(decryptedPayload = null)
        val cur = messages.value[conversation.conversationId].orEmpty()
        messages.value = messages.value + (conversation.conversationId to (cur + stored))
        val updatedConv = (conversations.value[conversation.conversationId] ?: conversation).copy(
            lastMessageId = message.messageId,
            lastMessageSenderUid = message.senderUid,
            lastMessageType = message.messageType,
            lastMessageAtMs = message.createdAtMs,
            lastMessageEncryptedPreview = encryptedPreview,
            lastMessagePreviewKeyVersion = previewKeyVersion,
            updatedAtMs = message.createdAtMs
        )
        conversations.value = conversations.value + (conversation.conversationId to updatedConv)
        return Result.success(stored)
    }

    override suspend fun editMessage(
        conversation: ChatConversation,
        message: ChatMessage,
        newEncryptedPayload: String,
        editedAtMs: Long,
        updatedEncryptedPreview: String?
    ): Result<Unit> {
        val cur = messages.value[conversation.conversationId].orEmpty().map {
            if (it.messageId == message.messageId) {
                it.copy(
                    encryptedPayload = newEncryptedPayload,
                    isEdited = true,
                    editedAtMs = editedAtMs,
                    updatedAtMs = editedAtMs,
                    decryptedPayload = null
                )
            } else it
        }
        messages.value = messages.value + (conversation.conversationId to cur)
        return Result.success(Unit)
    }

    override suspend fun deleteMessage(
        conversation: ChatConversation,
        message: ChatMessage,
        tombstoneCiphertext: String,
        deletedAtMs: Long,
        updatedEncryptedPreview: String?
    ): Result<Unit> {
        val cur = messages.value[conversation.conversationId].orEmpty().map {
            if (it.messageId == message.messageId) {
                it.copy(
                    encryptedPayload = tombstoneCiphertext,
                    isDeleted = true,
                    deletedAtMs = deletedAtMs,
                    isPinned = false,
                    pinnedByUid = "",
                    updatedAtMs = deletedAtMs,
                    decryptedPayload = null
                )
            } else it
        }
        messages.value = messages.value + (conversation.conversationId to cur)
        return Result.success(Unit)
    }

    override suspend fun setMessagePinned(
        conversation: ChatConversation,
        message: ChatMessage,
        pinned: Boolean,
        actorUid: String,
        updatedAtMs: Long
    ): Result<Unit> {
        val cur = messages.value[conversation.conversationId].orEmpty().map {
            if (it.messageId == message.messageId) {
                it.copy(isPinned = pinned, pinnedByUid = if (pinned) actorUid else "", updatedAtMs = updatedAtMs)
            } else it
        }
        messages.value = messages.value + (conversation.conversationId to cur)
        val c = conversations.value[conversation.conversationId] ?: conversation
        conversations.value = conversations.value + (
            conversation.conversationId to c.copy(
                pinnedMessageId = if (pinned) message.messageId else null,
                updatedAtMs = updatedAtMs
            )
            )
        return Result.success(Unit)
    }

    override suspend fun declinePaymentRequest(
        conversationId: String,
        message: ChatMessage,
        declinedAtMs: Long
    ): Result<Unit> {
        val cur = messages.value[conversationId].orEmpty().map {
            if (it.messageId == message.messageId) {
                it.copy(requestDeclined = true, declinedAtMs = declinedAtMs, updatedAtMs = declinedAtMs)
            } else it
        }
        messages.value = messages.value + (conversationId to cur)
        return Result.success(Unit)
    }

    override suspend fun markMessagesReceipt(
        conversationId: String,
        messages: List<ChatMessage>,
        deliveredAtMs: Long,
        readAtMs: Long
    ): Result<Unit> {
        val ids = messages.map { it.messageId }.toSet()
        val cur = this.messages.value[conversationId].orEmpty().map {
            if (it.messageId in ids) {
                it.copy(
                    deliveredAtMs = maxOf(it.deliveredAtMs, deliveredAtMs),
                    readAtMs = maxOf(it.readAtMs, readAtMs)
                )
            } else it
        }
        this.messages.value = this.messages.value + (conversationId to cur)
        return Result.success(Unit)
    }

    override suspend fun upsertParticipantState(
        conversationId: String,
        state: ConversationParticipantState
    ): Result<Unit> {
        val cur = participants.value[conversationId].orEmpty()
        participants.value = participants.value + (conversationId to (cur + (state.uid to state)))
        return Result.success(Unit)
    }
}

private class InMemorySplitBackend : SplitExpenseDataSource {
    val splits = MutableStateFlow<Map<String, SharedExpenseSplit>>(emptyMap())
    private var seq = 1

    override fun observeSplitExpensesWithSync(uid: String): Flow<SyncStreamEvent<List<SharedExpenseSplit>>> =
        splits.map { all ->
            SyncStreamEvent.Data(
                SyncSnapshot(
                    data = all.values.filter { uid in it.participantUids },
                    isFromCache = false,
                    hasPendingWrites = false
                )
            )
        }

    override suspend fun createSplitExpense(
        payerUid: String,
        payerName: String,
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
    ): Result<SharedExpenseSplit> {
        val id = "split_${seq++}"
        val participants = listOf(payerUid) + selectedFriends.mapNotNull { it.linkedUid }
        val shares = LinkedHashMap<String, SplitParticipantShare>()
        val pShare = payerShareCents ?: (totalAmountCents / participants.size)
        shares[payerUid] = SplitParticipantShare(payerUid, payerName, pShare, SplitShareStatus.PAID, 1000L)
        selectedFriends.forEach { f ->
            val fUid = f.linkedUid ?: return@forEach
            val amt = customFriendSharesCents[fUid] ?: (totalAmountCents / participants.size)
            shares[fUid] = SplitParticipantShare(fUid, f.displayName, amt, SplitShareStatus.UNPAID, 0L)
        }
        val split = SharedExpenseSplit(
            id = id,
            title = title,
            note = note,
            categoryId = categoryId,
            currencyCode = currencyCode,
            totalAmountCents = totalAmountCents,
            payerUid = payerUid,
            payerName = payerName,
            participantUids = participants,
            shares = shares,
            status = SharedExpenseSplit.STATUS_ACTIVE,
            splitType = splitType,
            payerUpiId = payerUpiId,
            createdAtMs = 1000L,
            updatedAtMs = 1000L
        )
        splits.value = splits.value + (id to split)
        return Result.success(split)
    }

    override suspend fun markParticipantPaid(splitId: String, targetUid: String, actorUid: String): Result<SharedExpenseSplit> {
        val split = splits.value[splitId] ?: return Result.failure(IllegalArgumentException("Not found"))
        val updatedShares = split.shares.toMutableMap()
        val existing = updatedShares[targetUid] ?: return Result.failure(IllegalArgumentException("No share"))
        updatedShares[targetUid] = existing.copy(status = SplitShareStatus.PAID, paidAtMs = 2000L)
        val allPaid = updatedShares.values.all { it.isPaid }
        val next = split.copy(
            shares = updatedShares,
            status = if (allPaid) SharedExpenseSplit.STATUS_SETTLED else SharedExpenseSplit.STATUS_ACTIVE
        )
        splits.value = splits.value + (splitId to next)
        return Result.success(next)
    }

    override suspend fun claimParticipantPaid(splitId: String, actorUid: String, claimNote: String): Result<SharedExpenseSplit> {
        val split = splits.value[splitId] ?: return Result.failure(IllegalArgumentException("Not found"))
        val updatedShares = split.shares.toMutableMap()
        val existing = updatedShares[actorUid] ?: return Result.failure(IllegalArgumentException("No share"))
        updatedShares[actorUid] = existing.copy(
            status = SplitShareStatus.PAYMENT_CLAIMED,
            claimedPaidAtMs = 1500L,
            claimNote = claimNote
        )
        val next = split.copy(shares = updatedShares)
        splits.value = splits.value + (splitId to next)
        return Result.success(next)
    }

    override suspend fun settleAllForFriend(splitIds: List<String>, targetUid: String, actorUid: String): Result<Int> {
        var count = 0
        splitIds.forEach { id ->
            if (markParticipantPaid(id, targetUid, actorUid).isSuccess) count++
        }
        return Result.success(count)
    }

    override suspend fun sendReminderPing(splitId: String, targetUid: String, actorUid: String): Result<SharedExpenseSplit> =
        Result.success(splits.value[splitId]!!)
}

private class RecordingChatNotifications : ChatNotificationSink {
    val posted = mutableListOf<Pair<String, String>>()
    override fun postChatNotification(conversationId: String, friendUid: String, title: String, message: String) {
        posted.add(title to message)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class ChatViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun endToEndMessaging_encryptsInStore_decryptsOnPeer_supportsEditPinDeleteAndRotation() = runTest(testDispatcher) {
        val backend = InMemoryChatBackend()
        val splits = InMemorySplitBackend()
        val protector = FakeVaultProtector()
        var now = 1_700_000_000_000L
        val clock = { now += 100L; now }

        val aliceNotifs = RecordingChatNotifications()
        val bobNotifs = RecordingChatNotifications()

        val aliceVm = ChatViewModel(
            uid = "uid_alice",
            displayName = "Alice",
            chatRepository = backend,
            chatCryptoManager = ChatCryptoManager(FakeChatStore(), protector),
            splitExpenseDataSource = splits,
            notificationSink = aliceNotifs,
            clock = clock,
            enableBackgroundHeartbeats = false
        )
        val bobVm = ChatViewModel(
            uid = "uid_bob",
            displayName = "Bob",
            chatRepository = backend,
            chatCryptoManager = ChatCryptoManager(FakeChatStore(), protector),
            splitExpenseDataSource = splits,
            notificationSink = bobNotifs,
            clock = clock,
            enableBackgroundHeartbeats = false
        )
        advanceUntilIdle()

        // Alice opens deterministic conversation with Bob and sends an encrypted message
        aliceVm.openConversationWithFriend("uid_bob", "Bob", "bob_handle")
        advanceUntilIdle()
        aliceVm.sendTextMessage("Hey Bob, dinner tonight? 🍜")
        advanceUntilIdle()

        val convId = ConversationIdHelper.deterministicId("uid_alice", "uid_bob")
        val rawStored = backend.messages.value[convId].orEmpty()
        assertEquals(1, rawStored.size)
        // Verify zero plaintext stored in Firestore!
        assertTrue(rawStored.first().encryptedPayload.startsWith("v1:"))
        assertFalse(rawStored.first().encryptedPayload.contains("dinner"))

        // Bob receives notification since his chat screen is closed
        assertEquals(1, bobNotifs.posted.size)

        // Bob opens the conversation and decrypts Alice's message
        bobVm.openConversationWithFriend("uid_alice", "Alice", "alice_handle")
        advanceUntilIdle()
        val bobMessages = bobVm.activeChatState.value.messages
        assertEquals(1, bobMessages.size)
        assertEquals("Hey Bob, dinner tonight? 🍜", bobMessages.first().decryptedPayload?.text)

        // Alice edits and pins her own message
        val sentMsg = aliceVm.activeChatState.value.messages.first()
        aliceVm.startEditingMessage(sentMsg)
        aliceVm.sendTextMessage("Hey Bob, dinner at 8 PM? 🍜")
        advanceUntilIdle()
        assertEquals("Hey Bob, dinner at 8 PM? 🍜", bobVm.activeChatState.value.messages.first().decryptedPayload?.text)
        assertTrue(bobVm.activeChatState.value.messages.first().isEdited)

        aliceVm.togglePinMessage(aliceVm.activeChatState.value.messages.first())
        advanceUntilIdle()
        assertNotNull(bobVm.activeChatState.value.pinnedMessage)

        // Key rotation v1 -> v2 keeps old message readable and encrypts new message with v2
        aliceVm.rotateConversationKey()
        advanceUntilIdle()
        assertEquals(2, aliceVm.activeChatState.value.conversation?.keyVersion)
        aliceVm.sendTextMessage("Post-rotation secure message")
        advanceUntilIdle()
        assertEquals(2, bobVm.activeChatState.value.messages.size)
        assertEquals("Post-rotation secure message", bobVm.activeChatState.value.messages.last().decryptedPayload?.text)

        // Tombstone delete own message
        aliceVm.deleteOwnMessage(aliceVm.activeChatState.value.messages.first())
        advanceUntilIdle()
        assertTrue(bobVm.activeChatState.value.messages.first().isDeleted)

        aliceVm.stopSyncForSignOut()
        bobVm.stopSyncForSignOut()
    }

    @Test
    fun integratedPaymentRequest_upiIntent_claimAndConfirm_andSettleAll() = runTest(testDispatcher) {
        val backend = InMemoryChatBackend()
        val splits = InMemorySplitBackend()
        val protector = FakeVaultProtector()
        var now = 1_700_000_000_000L
        val clock = { now += 100L; now }

        val aliceVm = ChatViewModel(
            uid = "uid_alice",
            displayName = "Alice",
            chatRepository = backend,
            chatCryptoManager = ChatCryptoManager(FakeChatStore(), protector),
            splitExpenseDataSource = splits,
            clock = clock,
            enableBackgroundHeartbeats = false
        )
        val bobVm = ChatViewModel(
            uid = "uid_bob",
            displayName = "Bob",
            chatRepository = backend,
            chatCryptoManager = ChatCryptoManager(FakeChatStore(), protector),
            splitExpenseDataSource = splits,
            clock = clock,
            enableBackgroundHeartbeats = false
        )
        advanceUntilIdle()

        aliceVm.openConversationWithFriend("uid_bob", "Bob")
        bobVm.openConversationWithFriend("uid_alice", "Alice")
        advanceUntilIdle()

        // 1. Alice sends a Payment Request for ₹250.00 -> creates real SharedExpenseSplit!
        aliceVm.sendPaymentRequest(
            amountCents = 25000L,
            currencyCode = "INR",
            description = "Cab share",
            payerUpiId = "alice@okicici"
        )
        advanceUntilIdle()

        assertEquals(1, splits.splits.value.size)
        val createdSplit = splits.splits.value.values.first()
        assertEquals(25000L, createdSplit.shareFor("uid_bob")?.shareCents)
        assertEquals(0L, createdSplit.shareFor("uid_alice")?.shareCents)
        assertEquals(ChatMessageType.PAYMENT_REQUEST, bobVm.activeChatState.value.messages.first().messageType)
        assertEquals(createdSplit.id, bobVm.activeChatState.value.messages.first().referenceId)

        // 2. Bob launches UPI app -> logs transparent UPI_PAYMENT_INTENT, split remains UNPAID (never falsely marked paid!)
        bobVm.recordUpiPaymentIntentLaunched(
            amountCents = 25000L,
            currencyCode = "INR",
            recipientUpiId = "alice@okicici",
            note = "Cab share",
            referenceSplitId = createdSplit.id
        )
        advanceUntilIdle()
        assertEquals(SplitShareStatus.UNPAID, splits.splits.value[createdSplit.id]?.shareFor("uid_bob")?.status)

        // 3. Bob taps "I've Paid" -> status moves to PAYMENT_CLAIMED
        bobVm.claimPaymentPaid(createdSplit.id, "Paid on GPay")
        advanceUntilIdle()
        assertEquals(SplitShareStatus.PAYMENT_CLAIMED, splits.splits.value[createdSplit.id]?.shareFor("uid_bob")?.status)

        // 4. Alice confirms payment received -> marks split SETTLED and posts SETTLEMENT_EVENT card!
        aliceVm.confirmPaymentReceived(
            splitId = createdSplit.id,
            debtorUid = "uid_bob",
            amountCents = 25000L,
            currencyCode = "INR",
            description = "Cab share"
        )
        advanceUntilIdle()
        assertTrue(splits.splits.value[createdSplit.id]?.isSettled == true)
        assertEquals(ChatMessageType.SETTLEMENT_EVENT, bobVm.activeChatState.value.messages.last().messageType)

        // 5. Alice creates a Bill Split directly from chat & uses Settle All
        val bobFriend = FriendRecord(friendId = "reg_uid_bob", linkedUid = "uid_bob", displayName = "Bob")
        aliceVm.createBillSplitFromChat(
            title = "Team Lunch",
            note = "Unequal",
            categoryId = "food",
            currencyCode = "INR",
            totalAmountCents = 50000L,
            selectedFriends = listOf(bobFriend),
            splitType = SplitType.CUSTOM,
            payerShareCents = 20000L,
            customFriendSharesCents = mapOf("uid_bob" to 30000L),
            payerUpiId = "alice@okicici"
        )
        advanceUntilIdle()
        val summaries = FriendNetBalanceAggregator.aggregate("uid_alice", splits.splits.value.values.toList())
        assertEquals(1, summaries.size)
        assertEquals(30000L, summaries.first().friendOwesMeCents)

        aliceVm.settleAllWithFriend(summaries.first())
        advanceUntilIdle()
        val afterSettle = FriendNetBalanceAggregator.aggregate("uid_alice", splits.splits.value.values.toList())
        assertTrue(afterSettle.isEmpty())

        aliceVm.stopSyncForSignOut()
        bobVm.stopSyncForSignOut()
    }

    @Test
    fun `chat sync stays paused while remote gate is blocked and resumes without offline presence write`() =
        runTest(testDispatcher) {
            val backend = InMemoryChatBackend()
            val splits = InMemorySplitBackend()
            val protector = FakeVaultProtector()
            val gateBlocked = MutableStateFlow(true)
            val clock = { 1_700_000_000_000L }

            val vm = ChatViewModel(
                uid = "uid_alice",
                displayName = "Alice",
                chatRepository = backend,
                chatCryptoManager = ChatCryptoManager(FakeChatStore(), protector),
                splitExpenseDataSource = splits,
                clock = clock,
                enableBackgroundHeartbeats = false,
                remoteGateBlockedFlow = gateBlocked
            )
            advanceUntilIdle()

            assertTrue(backend.backups.isEmpty())
            assertTrue(backend.publicProfiles.value.isEmpty())
            assertFalse(vm.hubState.value.identityReady)

            // Unblock -> initializes identity backup and publishes online profile
            gateBlocked.value = false
            advanceUntilIdle()

            assertTrue(vm.hubState.value.identityReady)
            assertTrue(backend.backups.containsKey("uid_alice"))
            assertEquals(true, backend.publicProfiles.value["uid_alice"]?.isOnline)

            // Block -> pauses without overwriting profile to offline
            gateBlocked.value = true
            advanceUntilIdle()

            assertEquals(true, backend.publicProfiles.value["uid_alice"]?.isOnline)
            vm.stopSyncForSignOut()
        }
}
