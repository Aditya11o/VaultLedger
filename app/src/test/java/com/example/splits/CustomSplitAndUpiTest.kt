package com.example.splits

import com.example.friends.ContactType
import com.example.friends.FriendInviteStatus
import com.example.friends.FriendRecord
import com.example.notifications.SplitReminderEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

class CustomSplitAndUpiTest {

    private fun registeredFriend(uid: String, name: String) = FriendRecord(
        friendId = "reg_$uid",
        contactType = ContactType.REGISTERED,
        linkedUid = uid,
        displayName = name,
        inviteStatus = FriendInviteStatus.LINKED
    )

    private fun parseQueryParams(uriString: String): Map<String, String> {
        val uri = URI(uriString)
        return uri.rawQuery.orEmpty().split("&").associate { pair ->
            val idx = pair.indexOf('=')
            val key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8.name())
            val value = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8.name())
            key to value
        }
    }

    @Test
    fun `custom unequal split assigns exact amounts per friend and preserves sum`() {
        val friends = listOf(
            registeredFriend("u_f1", "Rohan"),
            registeredFriend("u_f2", "Meera"),
            registeredFriend("u_f3", "Kabir"),
            registeredFriend("u_f4", "Sneha")
        )
        // ₹100.00 = 10_000 paise -> Payer ₹15, Rohan ₹40 (snacks + tea), others ₹15 each
        val result = SplitMath.computeCustomSplit(
            totalAmountCents = 10_000L,
            payerUid = "u_payer",
            payerName = "Aditya",
            payerShareCents = 1_500L,
            selectedFriends = friends,
            customFriendSharesCents = mapOf(
                "u_f1" to 4_000L,
                "u_f2" to 1_500L,
                "u_f3" to 1_500L,
                "u_f4" to 1_500L
            ),
            nowMs = 1_700_000_000_000L
        )

        assertEquals(SplitType.CUSTOM, result.splitType)
        assertEquals(5, result.totalPeople)
        assertEquals(1_500L, result.shares["u_payer"]?.shareCents)
        assertEquals(SplitShareStatus.PAID, result.shares["u_payer"]?.status)
        assertEquals(4_000L, result.shares["u_f1"]?.shareCents)
        assertEquals(SplitShareStatus.UNPAID, result.shares["u_f1"]?.status)
        assertEquals(1_500L, result.shares["u_f2"]?.shareCents)
        assertEquals(10_000L, result.shares.values.sumOf { it.shareCents })
    }

    @Test
    fun `custom split allows zero payer share when payer paid strictly for friends`() {
        val friends = listOf(
            registeredFriend("u_f1", "Rohan"),
            registeredFriend("u_f2", "Meera")
        )
        val result = SplitMath.computeCustomSplit(
            totalAmountCents = 10_000L,
            payerUid = "u_payer",
            payerName = "Aditya",
            payerShareCents = 0L,
            selectedFriends = friends,
            customFriendSharesCents = mapOf("u_f1" to 4_000L, "u_f2" to 6_000L),
            nowMs = 1_700_000_000_000L
        )

        assertEquals(0L, result.shares["u_payer"]?.shareCents)
        assertEquals(4_000L, result.shares["u_f1"]?.shareCents)
        assertEquals(6_000L, result.shares["u_f2"]?.shareCents)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `custom split rejects mismatched sum`() {
        val friends = listOf(registeredFriend("u_f1", "Rohan"))
        SplitMath.computeCustomSplit(
            totalAmountCents = 10_000L,
            payerUid = "u_payer",
            payerName = "Aditya",
            payerShareCents = 4_000L,
            selectedFriends = friends,
            customFriendSharesCents = mapOf("u_f1" to 5_000L) // sums to 9_000 != 10_000
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `custom split rejects zero friend share`() {
        val friends = listOf(registeredFriend("u_f1", "Rohan"))
        SplitMath.computeCustomSplit(
            totalAmountCents = 10_000L,
            payerUid = "u_payer",
            payerName = "Aditya",
            payerShareCents = 10_000L,
            selectedFriends = friends,
            customFriendSharesCents = mapOf("u_f1" to 0L)
        )
    }

    @Test
    fun `custom split balance tracks remaining, exact match, and over-allocation`() {
        val under = SplitMath.computeCustomSplitBalance(10_000L, 1_500L, listOf(4_000L, 1_500L))
        assertFalse(under.isExactMatch)
        assertEquals(3_000L, under.remainingCents)

        val exact = SplitMath.computeCustomSplitBalance(10_000L, 1_500L, listOf(4_000L, 1_500L, 1_500L, 1_500L))
        assertTrue(exact.isExactMatch)
        assertEquals(0L, exact.remainingCents)

        val over = SplitMath.computeCustomSplitBalance(10_000L, 5_000L, listOf(6_000L))
        assertFalse(over.isExactMatch)
        assertEquals(-1_000L, over.remainingCents)
    }

    @Test
    fun `UPI validation and deep-link URI builder format exact due amount cleanly`() {
        assertTrue(UpiPaymentHelper.isValidUpiId("Aditya.H@OKICICI"))
        assertTrue(UpiPaymentHelper.isValidUpiId("9876543210@ybl"))
        assertFalse(UpiPaymentHelper.isValidUpiId("invalid-upi"))
        assertFalse(UpiPaymentHelper.isValidUpiId("@okaxis"))
        assertFalse(UpiPaymentHelper.isValidUpiId("user@"))

        val uriStr = UpiPaymentHelper.buildUpiPayUriString(
            payerUpiId = "Aditya@OkAxis",
            payerName = "Aditya Halder",
            amountMinorUnits = 4_050L,
            currencyCode = "INR",
            transactionNote = "Tea & Snacks!"
        )
        assertNotNull(uriStr)
        assertTrue(uriStr!!.startsWith("upi://pay?"))
        val params = parseQueryParams(uriStr)
        assertEquals("aditya@okaxis", params["pa"])
        assertEquals("Aditya Halder", params["pn"])
        assertEquals("40.50", params["am"])
        assertEquals("INR", params["cu"])
        assertEquals("Tea Snacks", params["tn"])

        assertNull(
            UpiPaymentHelper.buildUpiPayUriString(
                payerUpiId = "bad_vpa",
                payerName = "Aditya",
                amountMinorUnits = 4_000L,
                currencyCode = "INR",
                transactionNote = "Tea"
            )
        )
        assertNull(
            UpiPaymentHelper.buildUpiPayUriString(
                payerUpiId = "aditya@okaxis",
                payerName = "Aditya",
                amountMinorUnits = 0L,
                currencyCode = "INR",
                transactionNote = "Tea"
            )
        )
    }

    @Test
    fun `PAYMENT_CLAIMED pauses debtor reminders and sends confirmation nudge to payer`() {
        val now = TimeUnit.HOURS.toMillis(12)
        val claimedSplit = SharedExpenseSplit(
            id = "split_snacks_1",
            title = "Tea & Snacks",
            currencyCode = "INR",
            totalAmountCents = 10_000L,
            payerUid = "u_payer",
            payerName = "Aditya",
            participantUids = listOf("u_payer", "u_friend"),
            shares = mapOf(
                "u_payer" to SplitParticipantShare(
                    uid = "u_payer",
                    displayName = "Aditya",
                    shareCents = 6_000L,
                    status = SplitShareStatus.PAID,
                    paidAtMs = now - 10_000L
                ),
                "u_friend" to SplitParticipantShare(
                    uid = "u_friend",
                    displayName = "Rohan",
                    shareCents = 4_000L,
                    status = SplitShareStatus.PAYMENT_CLAIMED,
                    claimedPaidAtMs = now - 5_000L,
                    claimNote = "Paid via UPI"
                )
            ),
            splitType = SplitType.CUSTOM,
            payerUpiId = "aditya@okicici",
            createdAtMs = now - 20_000L,
            updatedAtMs = now - 5_000L
        )

        // 1) Debtor side: active reminder is cancelled while awaiting confirmation
        val debtorEval = SplitReminderEvaluator.evaluate(
            uid = "u_friend",
            splits = listOf(claimedSplit),
            nowMs = now,
            lastNotifiedBySplitId = mapOf("split_snacks_1" to (now - 15_000L)),
            cooldownMs = TimeUnit.HOURS.toMillis(6),
            forceNotifyUnpaid = true
        )
        assertTrue(debtorEval.remindersToPost.isEmpty())
        assertEquals(listOf("split_snacks_1"), debtorEval.splitIdsToCancel)
        assertFalse(debtorEval.updatedNotifiedTimestamps.containsKey("split_snacks_1"))

        // 2) Payer side: receives confirmation nudge notification for Rohan's claim
        val claimKey = SplitReminderEvaluator.claimNotificationKey("split_snacks_1", "u_friend")
        val payerEval = SplitReminderEvaluator.evaluate(
            uid = "u_payer",
            splits = listOf(claimedSplit),
            nowMs = now,
            lastNotifiedBySplitId = emptyMap(),
            cooldownMs = TimeUnit.HOURS.toMillis(6)
        )
        assertEquals(1, payerEval.remindersToPost.size)
        assertEquals(claimKey, payerEval.remindersToPost.first().splitId)
        assertTrue(payerEval.remindersToPost.first().message.contains("Rohan"))
        assertTrue(payerEval.remindersToPost.first().message.contains("Paid via UPI"))

        // 3) Once payer confirms Paid, payer's confirmation notification is cancelled
        val settledSplit = claimedSplit.copy(
            status = SharedExpenseSplit.STATUS_SETTLED,
            shares = claimedSplit.shares + (
                "u_friend" to claimedSplit.shares["u_friend"]!!.copy(
                    status = SplitShareStatus.PAID,
                    paidAtMs = now + 1_000L
                )
            )
        )
        val payerAfterConfirm = SplitReminderEvaluator.evaluate(
            uid = "u_payer",
            splits = listOf(settledSplit),
            nowMs = now + 2_000L,
            lastNotifiedBySplitId = payerEval.updatedNotifiedTimestamps,
            cooldownMs = TimeUnit.HOURS.toMillis(6)
        )
        assertTrue(payerAfterConfirm.remindersToPost.isEmpty())
        assertEquals(listOf(claimKey), payerAfterConfirm.splitIdsToCancel)
        assertFalse(payerAfterConfirm.updatedNotifiedTimestamps.containsKey(claimKey))
    }

    @Test
    fun `SharedExpenseSplit toFirestoreMap serializes custom splitType, payerUpiId, and claim fields`() {
        val split = SharedExpenseSplit(
            id = "split_123",
            title = "Snacks",
            currencyCode = "INR",
            totalAmountCents = 5_000L,
            payerUid = "u_payer",
            payerName = "Aditya",
            participantUids = listOf("u_payer", "u_friend"),
            shares = mapOf(
                "u_payer" to SplitParticipantShare(
                    uid = "u_payer",
                    displayName = "Aditya",
                    shareCents = 1_000L,
                    status = SplitShareStatus.PAID,
                    paidAtMs = 100L
                ),
                "u_friend" to SplitParticipantShare(
                    uid = "u_friend",
                    displayName = "Rohan",
                    shareCents = 4_000L,
                    status = SplitShareStatus.PAYMENT_CLAIMED,
                    claimedPaidAtMs = 200L,
                    claimNote = "Paid via GPay"
                )
            ),
            splitType = SplitType.CUSTOM,
            payerUpiId = "Aditya@OKICICI",
            createdAtMs = 100L,
            updatedAtMs = 200L
        )
        val map = split.toFirestoreMap()
        assertEquals("CUSTOM", map["splitType"])
        assertEquals("aditya@okicici", map["payerUpiId"])
        @Suppress("UNCHECKED_CAST")
        val sharesMap = map["shares"] as Map<String, Map<String, Any>>
        assertEquals("PAYMENT_CLAIMED", sharesMap["u_friend"]?.get("status"))
        assertEquals(200L, sharesMap["u_friend"]?.get("claimedPaidAtMs"))
        assertEquals("Paid via GPay", sharesMap["u_friend"]?.get("claimNote"))
    }
}
