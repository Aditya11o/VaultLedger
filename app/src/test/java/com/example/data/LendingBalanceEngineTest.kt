package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LendingBalanceEngineTest {

    private val ownerUid = "alice_uid"
    private val friendUid = "bob_uid"
    private val thirdUid = "charlie_uid"

    private fun baseLedger(): SharedLendingLedger = SharedLendingLedger(
        id = "led_1",
        ownerUid = ownerUid,
        title = "Tokyo Trip",
        friendName = "Bob",
        inviteCode = "VL-ABC1234567",
        currencyCode = "USD",
        memberUids = listOf(ownerUid, friendUid),
        memberNames = mapOf(ownerUid to "Alice", friendUid to "Bob"),
        reminderIntervalDays = 7,
        status = "active",
        createdAtMs = 1_000L,
        updatedAtMs = 1_000L
    )

    @Test
    fun `owner lend and friend lend reconcile directionally and preserve closed-form invariant`() {
        val afterAliceLends = LendingBalanceEngine.applyActivity(
            ledger = baseLedger(),
            actorUid = ownerUid,
            entryType = "lend",
            amountCents = 5000L,
            nowMs = 2_000L,
            entryId = "ent_1"
        )
        assertEquals(5000L, afterAliceLends.netBalanceCents)
        assertEquals(5000L, afterAliceLends.totalLentCents)
        assertEquals(0L, afterAliceLends.totalBorrowedCents)
        assertEquals(0L, afterAliceLends.netSettlementDeltaCents)
        assertEquals(1, afterAliceLends.lendCount)
        assertEquals(0, afterAliceLends.borrowCount)
        assertEquals(1, afterAliceLends.entrySeq)
        assertEquals("ent_1", afterAliceLends.lastEntryId)

        val aliceView1 = LendingBalanceEngine.viewerPerspective(afterAliceLends, ownerUid)
        assertEquals(5000L, aliceView1.viewerNetBalanceCents)
        assertEquals("Bob owes you", aliceView1.directionLabel)
        assertEquals(1, aliceView1.viewerLendCount)
        assertEquals(0, aliceView1.viewerBorrowCount)

        val bobView1 = LendingBalanceEngine.viewerPerspective(afterAliceLends, friendUid)
        assertEquals(-5000L, bobView1.viewerNetBalanceCents)
        assertEquals("You owe Alice", bobView1.directionLabel)
        assertEquals(0, bobView1.viewerLendCount)
        assertEquals(1, bobView1.viewerBorrowCount)

        // Bob lends $80.00 to Alice -> canonical net = 5000 - 8000 = -3000
        val afterBobLends = LendingBalanceEngine.applyActivity(
            ledger = afterAliceLends,
            actorUid = friendUid,
            entryType = "lend",
            amountCents = 8000L,
            nowMs = 3_000L,
            entryId = "ent_2"
        )
        assertEquals(-3000L, afterBobLends.netBalanceCents)
        assertEquals(1, afterBobLends.lendCount)
        assertEquals(1, afterBobLends.borrowCount)
        assertEquals(2, afterBobLends.entrySeq)
        assertEquals("ent_2", afterBobLends.lastEntryId)
        assertEquals(
            afterBobLends.netBalanceCents,
            afterBobLends.totalLentCents - afterBobLends.totalBorrowedCents + afterBobLends.netSettlementDeltaCents
        )

        val aliceView2 = LendingBalanceEngine.viewerPerspective(afterBobLends, ownerUid)
        assertEquals(-3000L, aliceView2.viewerNetBalanceCents)
        assertEquals("You owe Bob", aliceView2.directionLabel)

        val bobView2 = LendingBalanceEngine.viewerPerspective(afterBobLends, friendUid)
        assertEquals(3000L, bobView2.viewerNetBalanceCents)
        assertEquals("Alice owes you", bobView2.directionLabel)
    }

    @Test
    fun `partial and full settlements track exact netSettlementDeltaCents and pause reminder at zero`() {
        val indebted = LendingBalanceEngine.applyActivity(
            ledger = baseLedger(),
            actorUid = ownerUid,
            entryType = "lend",
            amountCents = 4000L,
            nowMs = 2_000L,
            entryId = "ent_1"
        )
        assertTrue(indebted.nextReminderAtMs > 2_000L)

        // Partial settlement of $15 against $40 debt
        val partialDelta = LendingBalanceEngine.computeNormalNetDeltaCents(
            ledger = indebted,
            actorUid = friendUid,
            entryType = "settlement",
            amountCents = 1500L
        )
        assertEquals(-1500L, partialDelta)

        val afterPartial = LendingBalanceEngine.applyActivity(
            ledger = indebted,
            actorUid = friendUid,
            entryType = "settlement",
            amountCents = 1500L,
            nowMs = 3_000L,
            entryId = "ent_2"
        )
        assertEquals(2500L, afterPartial.netBalanceCents)
        assertEquals(-1500L, afterPartial.netSettlementDeltaCents)
        assertEquals(1, afterPartial.settledCount)
        assertTrue(afterPartial.nextReminderAtMs > 3_000L)

        // Full settlement of remaining $25 -> exact $0, reminder paused
        val settled = LendingBalanceEngine.applyActivity(
            ledger = afterPartial,
            actorUid = friendUid,
            entryType = "settlement",
            amountCents = 2500L,
            nowMs = 4_000L,
            entryId = "ent_3"
        )
        assertEquals(0L, settled.netBalanceCents)
        assertEquals(-4000L, settled.netSettlementDeltaCents)
        assertEquals(2, settled.settledCount)
        assertEquals(3, settled.entrySeq)
        assertEquals(0L, settled.nextReminderAtMs)
        assertEquals("All settled up", LendingBalanceEngine.viewerPerspective(settled, ownerUid).directionLabel)
        assertEquals("All settled up", LendingBalanceEngine.viewerPerspective(settled, friendUid).directionLabel)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `settlement rejects overpayment exceeding outstanding balance`() {
        val indebted = LendingBalanceEngine.applyActivity(
            ledger = baseLedger(),
            actorUid = ownerUid,
            entryType = "lend",
            amountCents = 4000L,
            nowMs = 2_000L
        )
        // $50 settlement against $40 debt must fail rather than silently clamping
        LendingBalanceEngine.applyActivity(
            ledger = indebted,
            actorUid = friendUid,
            entryType = "settlement",
            amountCents = 5000L,
            nowMs = 3_000L
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `settlement rejects zero-balance ledger`() {
        LendingBalanceEngine.applyActivity(
            ledger = baseLedger(),
            actorUid = ownerUid,
            entryType = "settlement",
            amountCents = 500L,
            nowMs = 2_000L
        )
    }

    @Test
    fun `applyReversal restores exact balances for lend, borrow, and post-sign-flip settlement`() {
        // 1. Alice lends $100 (+10000 -> net = +10000)
        val s1 = LendingBalanceEngine.applyActivity(
            ledger = baseLedger(),
            actorUid = ownerUid,
            entryType = "lend",
            amountCents = 10_000L,
            nowMs = 2_000L,
            entryId = "ent_1"
        )
        // 2. Bob settles $40 (-4000 -> net = +6000)
        val settleDelta = LendingBalanceEngine.computeNormalNetDeltaCents(s1, friendUid, "settlement", 4_000L)
        assertEquals(-4_000L, settleDelta)
        val settleEntry = LendingEntry(
            id = "ent_settle",
            ledgerId = "led_1",
            createdByUid = friendUid,
            createdByName = "Bob",
            entryType = "settlement",
            amountCents = 4_000L,
            netDeltaCents = settleDelta,
            occurredAtMs = 3_000L,
            createdAtMs = 3_000L
        )
        val s2 = LendingBalanceEngine.applyActivity(
            ledger = s1,
            actorUid = friendUid,
            entryType = "settlement",
            amountCents = 4_000L,
            nowMs = 3_000L,
            entryId = "ent_settle"
        )
        assertEquals(6_000L, s2.netBalanceCents)

        // 3. Bob lends $100 (-10000 -> net = -4000, SIGN FLIPPED!)
        val s3 = LendingBalanceEngine.applyActivity(
            ledger = s2,
            actorUid = friendUid,
            entryType = "lend",
            amountCents = 10_000L,
            nowMs = 4_000L,
            entryId = "ent_flip"
        )
        assertEquals(-4_000L, s3.netBalanceCents)

        // 4. Reverse original $40 settlement AFTER sign flip: net = -4000 - (-4000) = 0!
        val afterRev = LendingBalanceEngine.applyReversal(
            ledger = s3,
            originalEntry = settleEntry,
            actorUid = ownerUid,
            nowMs = 5_000L,
            reversalEntryId = "rev_1"
        )
        assertEquals(0L, afterRev.netBalanceCents)
        assertEquals(0L, afterRev.netSettlementDeltaCents)
        assertEquals(0, afterRev.settledCount)
        assertEquals(1, afterRev.reversalCount)
        assertEquals(4, afterRev.entrySeq)
        assertEquals("rev_1", afterRev.lastEntryId)
        assertFalse(afterRev.canDeleteEmpty)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `applyReversal rejects reversing a reversal entry`() {
        val ledger = LendingBalanceEngine.applyActivity(
            ledger = baseLedger(),
            actorUid = ownerUid,
            entryType = "lend",
            amountCents = 1000L,
            nowMs = 2_000L,
            entryId = "ent_1"
        )
        val revEntry = LendingEntry(
            id = "rev_1",
            ledgerId = "led_1",
            createdByUid = ownerUid,
            entryType = "reversal",
            amountCents = 1000L,
            netDeltaCents = -1000L,
            reversesEntryId = "ent_1"
        )
        LendingBalanceEngine.applyReversal(
            ledger = ledger,
            originalEntry = revEntry,
            actorUid = ownerUid,
            nowMs = 3_000L,
            reversalEntryId = "rev_2"
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `applyReversal rejects unauthorized third collaborator`() {
        val ledger = LendingBalanceEngine.applyActivity(
            ledger = baseLedger().copy(memberUids = listOf(ownerUid, friendUid, thirdUid)),
            actorUid = friendUid,
            entryType = "lend",
            amountCents = 2000L,
            nowMs = 2_000L,
            entryId = "ent_bob"
        )
        val bobEntry = LendingEntry(
            id = "ent_bob",
            ledgerId = "led_1",
            createdByUid = friendUid,
            entryType = "lend",
            amountCents = 2000L,
            netDeltaCents = -2000L
        )
        LendingBalanceEngine.applyReversal(
            ledger = ledger,
            originalEntry = bobEntry,
            actorUid = thirdUid,
            nowMs = 3_000L,
            reversalEntryId = "rev_bad"
        )
    }

    @Test
    fun `reconcileFromEntries reproduces exact running totals with reversals regardless of input order`() {
        val entries = listOf(
            LendingEntry(
                id = "rev_1",
                ledgerId = "led_1",
                createdByUid = ownerUid,
                createdByName = "Alice",
                entryType = "reversal",
                amountCents = 2000L,
                netDeltaCents = 2000L,
                reversesEntryId = "e2",
                occurredAtMs = 5_000L,
                createdAtMs = 5_000L
            ),
            LendingEntry(
                id = "e3",
                ledgerId = "led_1",
                createdByUid = friendUid,
                createdByName = "Bob",
                entryType = "settlement",
                amountCents = 1500L,
                netDeltaCents = -1500L,
                occurredAtMs = 4_000L,
                createdAtMs = 4_000L
            ),
            LendingEntry(
                id = "e1",
                ledgerId = "led_1",
                createdByUid = ownerUid,
                createdByName = "Alice",
                entryType = "lend",
                amountCents = 6000L,
                netDeltaCents = 6000L,
                occurredAtMs = 2_000L,
                createdAtMs = 2_000L
            ),
            LendingEntry(
                id = "e2",
                ledgerId = "led_1",
                createdByUid = friendUid,
                createdByName = "Bob",
                entryType = "lend",
                amountCents = 2000L,
                netDeltaCents = -2000L,
                occurredAtMs = 3_000L,
                createdAtMs = 3_000L
            )
        )

        val reconciled = LendingBalanceEngine.reconcileFromEntries(baseLedger(), entries)
        // +6000 (e1) - 2000 (e2) = +4000; -1500 (e3) = +2500; reverse e2 (+2000) = +4500
        assertEquals(4500L, reconciled.netBalanceCents)
        assertEquals(1, reconciled.lendCount)
        assertEquals(0, reconciled.borrowCount)
        assertEquals(1, reconciled.settledCount)
        assertEquals(1, reconciled.reversalCount)
        assertEquals(4, reconciled.entrySeq)
        assertEquals(6000L, reconciled.totalLentCents)
        assertEquals(0L, reconciled.totalBorrowedCents)
        assertEquals(-1500L, reconciled.netSettlementDeltaCents)
    }

    @Test
    fun `entryActorLabel attributes lend, borrow, settlement, and reversal entries accurately`() {
        val aliceEntry = LendingEntry(
            id = "e1",
            createdByUid = ownerUid,
            createdByName = "Alice",
            entryType = "lend",
            amountCents = 1000L
        )
        assertEquals("You lent", LendingBalanceEngine.entryActorLabel(aliceEntry, ownerUid))
        assertEquals("Alice lent", LendingBalanceEngine.entryActorLabel(aliceEntry, friendUid))

        val bobBorrow = LendingEntry(
            id = "e2",
            createdByUid = friendUid,
            createdByName = "Bob",
            entryType = "borrow",
            amountCents = 1000L
        )
        assertEquals("Bob borrowed", LendingBalanceEngine.entryActorLabel(bobBorrow, ownerUid))
        assertEquals("You borrowed", LendingBalanceEngine.entryActorLabel(bobBorrow, friendUid))

        val rev = LendingEntry(
            id = "rev_1",
            createdByUid = ownerUid,
            createdByName = "Alice",
            entryType = "reversal",
            amountCents = 1000L
        )
        assertEquals("You reversed", LendingBalanceEngine.entryActorLabel(rev, ownerUid))
        assertEquals("Alice reversed", LendingBalanceEngine.entryActorLabel(rev, friendUid))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `applyActivity rejects archived ledgers`() {
        LendingBalanceEngine.applyActivity(
            ledger = baseLedger().copy(status = "archived"),
            actorUid = ownerUid,
            entryType = "lend",
            amountCents = 1000L,
            nowMs = 5_000L
        )
    }
}
