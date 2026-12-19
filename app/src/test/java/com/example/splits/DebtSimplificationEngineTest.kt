package com.example.splits

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DebtSimplificationEngineTest {

    @Test
    fun computeEqualShares_distributesRemainderCentsDeterministically() {
        val shares = DebtSimplificationEngine.computeEqualShares(
            amountCents = 1000L,
            participantUids = listOf("u1", "u2", "u3")
        )
        assertEquals(3, shares.size)
        assertEquals(1000L, shares.values.sum())
        assertEquals(334L, shares["u1"])
        assertEquals(333L, shares["u2"])
        assertEquals(333L, shares["u3"])
    }

    @Test
    fun summarizeGroup_eliminatesTransitiveCyclesAndMinimizesTransfers() {
        val group = GroupSpace(
            id = "grp_goa",
            name = "Goa Trip",
            currencyCode = "INR",
            createdByUid = "alice",
            memberUids = listOf("alice", "bob", "charlie"),
            memberNames = mapOf("alice" to "Alice", "bob" to "Bob", "charlie" to "Charlie"),
            memberUpiIds = mapOf("alice" to "alice@upi", "bob" to "bob@upi")
        )
        // Alice paid 3000 for Bob (Bob owes Alice 3000)
        // Bob paid 3000 for Charlie (Charlie owes Bob 3000)
        // Simplified: Charlie pays Alice 3000 directly in 1 transfer instead of 2!
        val expenses = listOf(
            GroupSpaceExpense(
                id = "e1",
                groupId = group.id,
                memberUids = group.memberUids,
                title = "Hotel",
                paidByUid = "alice",
                paidByName = "Alice",
                amountCents = 300_000L,
                shareByUid = mapOf("bob" to 300_000L),
                isSettlement = false
            ),
            GroupSpaceExpense(
                id = "e2",
                groupId = group.id,
                memberUids = group.memberUids,
                title = "Scooters",
                paidByUid = "bob",
                paidByName = "Bob",
                amountCents = 300_000L,
                shareByUid = mapOf("charlie" to 300_000L),
                isSettlement = false
            )
        )

        val summary = DebtSimplificationEngine.summarizeGroup(group, expenses, viewerUid = "alice")
        assertEquals(600_000L, summary.totalExpenseCents)
        assertEquals(300_000L, summary.viewerNetBalanceCents)
        assertEquals(1, summary.simplifiedTransfers.size)
        val transfer = summary.simplifiedTransfers.first()
        assertEquals("charlie", transfer.fromUid)
        assertEquals("alice", transfer.toUid)
        assertEquals(300_000L, transfer.amountCents)
        assertEquals("alice@upi", transfer.toUpiId)
    }

    @Test
    fun summarizeGroup_settlementOffsetClearsAllTransfers() {
        val group = GroupSpace(
            id = "grp_flat",
            name = "Flatmates",
            currencyCode = "INR",
            createdByUid = "alice",
            memberUids = listOf("alice", "bob"),
            memberNames = mapOf("alice" to "Alice", "bob" to "Bob")
        )
        val expenses = listOf(
            GroupSpaceExpense(
                id = "e1",
                groupId = group.id,
                memberUids = group.memberUids,
                title = "Electricity",
                paidByUid = "alice",
                paidByName = "Alice",
                amountCents = 200_000L,
                shareByUid = mapOf("alice" to 100_000L, "bob" to 100_000L),
                isSettlement = false
            ),
            GroupSpaceExpense(
                id = "s1",
                groupId = group.id,
                memberUids = group.memberUids,
                title = "Settlement",
                paidByUid = "bob",
                paidByName = "Bob",
                amountCents = 100_000L,
                shareByUid = mapOf("alice" to 100_000L),
                isSettlement = true
            )
        )
        val summary = DebtSimplificationEngine.summarizeGroup(group, expenses, viewerUid = "alice")
        assertEquals(200_000L, summary.totalExpenseCents)
        assertEquals(0L, summary.viewerNetBalanceCents)
        assertTrue(summary.simplifiedTransfers.isEmpty())
    }

    @Test
    fun summarizeGroup_reversedExpenseAndReversalCancelOut() {
        val group = GroupSpace(
            id = "grp_trip",
            name = "Weekend Trip",
            currencyCode = "INR",
            createdByUid = "alice",
            memberUids = listOf("alice", "bob"),
            memberNames = mapOf("alice" to "Alice", "bob" to "Bob")
        )
        val expenses = listOf(
            GroupSpaceExpense(
                id = "e1",
                groupId = group.id,
                memberUids = group.memberUids,
                title = "Wrong Cab Bill",
                paidByUid = "alice",
                paidByName = "Alice",
                amountCents = 100_000L,
                shareByUid = mapOf("alice" to 50_000L, "bob" to 50_000L),
                isSettlement = false
            ),
            GroupSpaceExpense(
                id = "r1",
                groupId = group.id,
                memberUids = group.memberUids,
                title = "Reversal: Wrong Cab Bill",
                paidByUid = "alice",
                paidByName = "Alice",
                amountCents = 100_000L,
                shareByUid = mapOf("alice" to 50_000L, "bob" to 50_000L),
                isSettlement = false,
                isReversal = true,
                reversesExpenseId = "e1"
            ),
            GroupSpaceExpense(
                id = "e2",
                groupId = group.id,
                memberUids = group.memberUids,
                title = "Dinner",
                paidByUid = "alice",
                paidByName = "Alice",
                amountCents = 80_000L,
                shareByUid = mapOf("alice" to 40_000L, "bob" to 40_000L),
                isSettlement = false
            )
        )
        val summary = DebtSimplificationEngine.summarizeGroup(group, expenses, viewerUid = "alice")
        assertEquals(80_000L, summary.totalExpenseCents)
        assertEquals(40_000L, summary.viewerNetBalanceCents)
        assertEquals(setOf("e1"), summary.reversedExpenseIds)
        assertEquals(1, summary.simplifiedTransfers.size)
        assertEquals(40_000L, summary.simplifiedTransfers.first().amountCents)
    }

    @Test
    fun summarizeGroup_pendingAndDeclinedSettlementsDoNotOffsetBalances() {
        val group = GroupSpace(
            id = "grp_roomies",
            name = "Roommates",
            currencyCode = "INR",
            createdByUid = "alice",
            memberUids = listOf("alice", "bob"),
            memberNames = mapOf("alice" to "Alice", "bob" to "Bob")
        )
        val expenses = listOf(
            GroupSpaceExpense(
                id = "e1",
                groupId = group.id,
                memberUids = group.memberUids,
                title = "Wi-Fi",
                paidByUid = "alice",
                paidByName = "Alice",
                amountCents = 100_000L,
                shareByUid = mapOf("alice" to 50_000L, "bob" to 50_000L),
                isSettlement = false
            ),
            GroupSpaceExpense(
                id = "s_pending",
                groupId = group.id,
                memberUids = group.memberUids,
                title = "Settlement pending",
                paidByUid = "bob",
                paidByName = "Bob",
                amountCents = 50_000L,
                shareByUid = mapOf("alice" to 50_000L),
                isSettlement = true,
                settlementStatus = GroupSettlementStatus.PENDING_CONFIRMATION
            ),
            GroupSpaceExpense(
                id = "s_declined",
                groupId = group.id,
                memberUids = group.memberUids,
                title = "Settlement declined",
                paidByUid = "bob",
                paidByName = "Bob",
                amountCents = 50_000L,
                shareByUid = mapOf("alice" to 50_000L),
                isSettlement = true,
                settlementStatus = GroupSettlementStatus.DECLINED
            )
        )
        val summary = DebtSimplificationEngine.summarizeGroup(group, expenses, viewerUid = "alice")
        assertEquals(100_000L, summary.totalExpenseCents)
        assertEquals(50_000L, summary.viewerNetBalanceCents)
        assertEquals(1, summary.pendingSettlementCount)
        assertEquals(1, summary.simplifiedTransfers.size)
        assertEquals(50_000L, summary.simplifiedTransfers.first().amountCents)
    }
}
