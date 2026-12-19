package com.example.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ChatModelsAndFlowTest {

    @Test
    fun deterministicConversationId_isSymmetricAndRejectsSelfChat() {
        val id1 = ConversationIdHelper.deterministicId("uid_zara", "uid_alex")
        val id2 = ConversationIdHelper.deterministicId("uid_alex", "uid_zara")
        assertEquals("conv_uid_alex_uid_zara", id1)
        assertEquals(id1, id2)
        assertTrue(ConversationIdHelper.isValidIdForPair(id1, "uid_zara", "uid_alex"))

        try {
            ConversationIdHelper.deterministicId("uid_alex", "uid_alex")
            fail("Self conversation must be rejected")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }

    @Test
    fun presenceStatus_enforcesHeartbeatStaleCutoffAndPrivacyControls() {
        val now = 1_700_000_000_000L
        val freshOnline = UserChatPublicKeyProfile(
            uid = "u1",
            showOnlineStatus = true,
            showLastSeen = true,
            isOnline = true,
            lastActiveAtMs = now - 30_000L
        )
        assertEquals(PresenceDisplayStatus.Online, freshOnline.toPresenceStatus(now))

        val staleOnline = freshOnline.copy(lastActiveAtMs = now - 300_000L)
        assertTrue(staleOnline.toPresenceStatus(now) is PresenceDisplayStatus.LastSeen)

        val onlineHidden = freshOnline.copy(showOnlineStatus = false, showLastSeen = true)
        assertTrue(onlineHidden.toPresenceStatus(now) is PresenceDisplayStatus.LastSeen)

        val fullyHidden = freshOnline.copy(showOnlineStatus = false, showLastSeen = false)
        assertEquals(PresenceDisplayStatus.Hidden, fullyHidden.toPresenceStatus(now))
    }

    @Test
    fun typingIndicator_expiresAfterTtlWindow() {
        val now = 1_700_000_000_000L
        val activeTyping = ConversationParticipantState(
            uid = "u2",
            isTyping = true,
            typingUpdatedAtMs = now - 3_000L
        )
        assertTrue(activeTyping.isActivelyTyping(now))

        val expiredTyping = activeTyping.copy(typingUpdatedAtMs = now - 15_000L)
        assertFalse(expiredTyping.isActivelyTyping(now))
    }

    @Test
    fun payloadCodec_roundtripsSpecialCharactersAndPaymentFields() {
        val original = DecryptedChatPayload(
            text = "Line 1\n\"Quoted\" \\ path 🚀",
            replyToMessageId = "msg_01",
            replyToSenderUid = "uid_bob",
            replyPreviewSnippet = "See you at 8",
            paymentDescription = "Goa Trip Dinner",
            amountCents = 42500L,
            currencyCode = "INR",
            dueAtMs = 1_700_100_000_000L,
            upiId = "alice@okicici",
            splitId = "split_99",
            note = "Equal split"
        )
        val encoded = ChatPayloadCodec.encode(original)
        val decoded = ChatPayloadCodec.decode(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun deliveryState_andLocalSearchFilter_behaveAccurately() {
        val msg = ChatMessage(
            messageId = "m1",
            senderUid = "alice",
            createdAtMs = 1000L,
            decryptedPayload = DecryptedChatPayload(text = "Lunch at Cafe Mocha ₹250")
        )
        assertEquals(ChatDeliveryState.SENT, msg.deliveryState("alice", null))

        val peerDelivered = ConversationParticipantState(uid = "bob", lastDeliveredAtMs = 1200L)
        assertEquals(ChatDeliveryState.DELIVERED, msg.deliveryState("alice", peerDelivered))

        val peerRead = ConversationParticipantState(uid = "bob", lastDeliveredAtMs = 1200L, lastReadAtMs = 1500L)
        assertEquals(ChatDeliveryState.READ, msg.deliveryState("alice", peerRead))

        val pending = msg.copy(hasPendingWrites = true)
        assertEquals(ChatDeliveryState.SENDING, pending.deliveryState("alice", peerRead))

        assertTrue(msg.matchesSearchQuery("mocha"))
        assertFalse(msg.matchesSearchQuery("uber"))
        assertFalse(msg.copy(isDeleted = true).matchesSearchQuery("mocha"))
    }
}
