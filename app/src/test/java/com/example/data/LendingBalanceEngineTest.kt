package com.example.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LendingBalanceEngineTest {

    private val ownerUid = "alice_uid"
    private val friendUid = "bob_uid"

    private fun baseLedger(): SharedLendingLedger = SharedLendingLedger(
        id = "led_1",
        ownerUid = ownerUid,
        title = "Tokyo Trip",
        friendName = "Bob",
        inviteCode = "VL-ABC123",
        currencyCode = "USD",
        memberUids = listOf(ownerUid, friendUid),
        memberNames = mapOf(ownerUid to "Alice", friendUid to "Bob"),
        reminderIntervalDays = 7,
        status = "active",
        createdAtMs = 1_000L,
        updatedAtMs = 1_000L
    )

    @Test
    fun `owner lend and friend lend reconcile directionally for both viewers`() {
        // 1. Alice (owner) lends $50.00 to Bob -> canonical net = +5000 (Bob owes Alice $50)
        val afterAliceLends = LendingBalanceEngine.applyActivity(
            ledger = baseLedger(),
            actorUid = ownerUid,
            entryType = "lend",
            amountCents = 5000L,
            nowMs = 2_000L
        )
        assertEquals(5000L, afterAliceLends.netBalanceCents)
        assertEquals(1, afterAliceLends.lendCount)
        assertEquals(0, afterAliceLends.borrowCount)

        // From Alice's perspective: Bob owes you $50, Lent 1x, Borrowed 0x
        val aliceView1 = LendingBalanceEngine.viewerPerspective(afterAliceLends, ownerUid)
        assertEquals(5000L, aliceView1.viewerNetBalanceCents)
        assertEquals("Bob owes you", aliceView1.directionLabel)
        assertEquals(1, aliceView1.viewerLendCount)
        assertEquals(0, aliceView1.viewerBorrowCount)

        // From Bob's perspective: You owe Alice $50, Lent 0x, Borrowed 1x
        val bobView1 = LendingBalanceEngine.viewerPerspective(afterAliceLends, friendUid)
        assertEquals(-5000L, bobView1.viewerNetBalanceCents)
        assertEquals("You owe Alice", bobView1.directionLabel)
        assertEquals(0, bobView1.viewerLendCount)
        assertEquals(1, bobView1.viewerBorrowCount)

        // 2. Bob (friend) lends $80.00 to Alice -> canonical net = 5000 - 8000 = -3000 (Alice owes Bob $30)
        val afterBobLends = LendingBalanceEngine.applyActivity(
            ledger = afterAliceLends,
            actorUid = friendUid,
            entryType = "lend",
            amountCents = 8000L,
            nowMs = 3_000L
        )
        assertEquals(-3000L, afterBobLends.netBalanceCents)
        assertEquals(1, afterBobLends.lendCount)
        assertEquals(1, afterBobLends.borrowCount)

        // From Alice's view: You owe Bob $30
        val aliceView2 = LendingBalanceEngine.viewerPerspective(afterBobLends, ownerUid)
        assertEquals(-3000L, aliceView2.viewerNetBalanceCents)
        assertEquals("You owe Bob", aliceView2.directionLabel)
        assertEquals(1, aliceView2.viewerLendCount)
        assertEquals(1, aliceView2.viewerBorrowCount)

        // From Bob's view: Alice owes you $30
        val bobView2 = LendingBalanceEngine.viewerPerspective(afterBobLends, friendUid)
        assertEquals(3000L, bobView2.viewerNetBalanceCents)
        assertEquals("Alice owes you", bobView2.directionLabel)
        assertEquals(1, bobView2.viewerLendCount)
        assertEquals(1, bobView2.viewerBorrowCount)
    }

    @Test
    fun `settlement clamps at zero and pauses nextReminderAtMs`() {
        val indebted = LendingBalanceEngine.applyActivity(
            ledger = baseLedger(),
            actorUid = ownerUid,
            entryType = "lend",
            amountCents = 4000L,
            nowMs = 2_000L
        )
        assertTrue(indebted.nextReminderAtMs > 2_000L)

        // Over-settlement of $50 against $40 debt clamps cleanly to $0 rather than flipping sign
        val settled = LendingBalanceEngine.applyActivity(
            ledger = indebted,
            actorUid = friendUid,
            entryType = "settlement",
            amountCents = 5000L,
            nowMs = 3_000L
        )
        assertEquals(0L, settled.netBalanceCents)
        assertEquals(1, settled.settledCount)
        assertEquals(0L, settled.nextReminderAtMs)
        assertEquals("All settled up", LendingBalanceEngine.viewerPerspective(settled, ownerUid).directionLabel)
        assertEquals("All settled up", LendingBalanceEngine.viewerPerspective(settled, friendUid).directionLabel)
    }

    @Test
    fun `reconcileFromEntries reproduces exact running totals regardless of input order`() {
        val entries = listOf(
            LendingEntry(
                id = "e3",
                ledgerId = "led_1",
                createdByUid = friendUid,
                createdByName = "Bob",
                entryType = "settlement",
                amountCents = 1500L,
                occurredAtMs = 4_000L
            ),
            LendingEntry(
                id = "e1",
                ledgerId = "led_1",
                createdByUid = ownerUid,
                createdByName = "Alice",
                entryType = "lend",
                amountCents = 6000L,
                occurredAtMs = 2_000L
            ),
            LendingEntry(
                id = "e2",
                ledgerId = "led_1",
                createdByUid = friendUid,
                createdByName = "Bob",
                entryType = "lend",
                amountCents = 2000L,
                occurredAtMs = 3_000L
            )
        )

        val reconciled = LendingBalanceEngine.reconcileFromEntries(baseLedger(), entries)
        // +6000 - 2000 = +4000, then -1500 settlement = +2500
        assertEquals(2500L, reconciled.netBalanceCents)
        assertEquals(1, reconciled.lendCount)
        assertEquals(1, reconciled.borrowCount)
        assertEquals(1, reconciled.settledCount)
        assertEquals(6000L, reconciled.totalLentCents)
        assertEquals(2000L, reconciled.totalBorrowedCents)
    }

    @Test
    fun `entryActorLabel attributes entries accurately using createdByUid`() {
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
