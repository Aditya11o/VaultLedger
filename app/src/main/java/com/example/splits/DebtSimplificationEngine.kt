package com.example.splits

import kotlin.math.min

/**
 * Smart Debt Simplification Engine for Group Spaces.
 *
 * Computes each member's exact net position (`totalPaid - totalShare`) across all group expenses
 * and settlements, then applies a greedy min-cash-flow matching algorithm that pairs the largest
 * debtor with the largest creditor to eliminate cycles and minimize the total number of transfers.
 */
object DebtSimplificationEngine {

    /**
     * Splits [amountCents] equally across [participantUids], distributing any remainder pennies
     * deterministically to the first participants so the sum always equals [amountCents].
     */
    fun computeEqualShares(
        amountCents: Long,
        participantUids: List<String>
    ): Map<String, Long> {
        val unique = participantUids.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (unique.isEmpty() || amountCents <= 0L) return emptyMap()
        val base = amountCents / unique.size
        val remainder = (amountCents % unique.size).toInt()
        return unique.mapIndexed { index, uid ->
            uid to (base + if (index < remainder) 1L else 0L)
        }.toMap()
    }

    /**
     * Computes net balances and the minimal transfer plan for a [GroupSpace].
     */
    fun summarizeGroup(
        group: GroupSpace,
        expenses: List<GroupSpaceExpense>,
        viewerUid: String
    ): GroupSpaceSummary {
        val netByUid = LinkedHashMap<String, Long>()
        group.memberUids.forEach { uid -> netByUid[uid] = 0L }

        val reversedIds = expenses
            .asSequence()
            .filter { it.isReversal && it.reversesExpenseId.isNotBlank() }
            .map { it.reversesExpenseId }
            .toSet()

        var totalExpenseCents = 0L
        var pendingSettlementCount = 0

        expenses.forEach { expense ->
            if (expense.isReversal || expense.id in reversedIds) {
                return@forEach
            }
            if (expense.isPendingConfirmation) {
                pendingSettlementCount += 1
                return@forEach
            }
            if (expense.isDeclinedSettlement) {
                return@forEach
            }
            if (!expense.isSettlement) {
                totalExpenseCents += expense.amountCents.coerceAtLeast(0L)
            }
            if (expense.paidByUid.isNotBlank()) {
                netByUid[expense.paidByUid] = (netByUid[expense.paidByUid] ?: 0L) + expense.amountCents
            }
            expense.shareByUid.forEach { (uid, shareCents) ->
                netByUid[uid] = (netByUid[uid] ?: 0L) - shareCents
            }
        }

        val memberBalances = netByUid.entries
            .map { (uid, net) ->
                GroupMemberBalance(
                    uid = uid,
                    displayName = group.memberNames[uid]?.ifBlank { "Member" } ?: "Member",
                    netBalanceCents = net
                )
            }
            .sortedByDescending { it.netBalanceCents }

        val transfers = simplifyBalances(
            balances = memberBalances,
            upiIdsByUid = group.memberUpiIds
        )

        return GroupSpaceSummary(
            group = group,
            totalExpenseCents = totalExpenseCents,
            memberBalances = memberBalances,
            simplifiedTransfers = transfers,
            viewerNetBalanceCents = netByUid[viewerUid] ?: 0L,
            reversedExpenseIds = reversedIds,
            pendingSettlementCount = pendingSettlementCount
        )
    }

    /**
     * Greedy min-cash-flow simplification:
     * Repeatedly settles the largest debtor against the largest creditor until all balances reach 0.
     * Guarantees at most (N - 1) transfers for N members and eliminates transitive A -> B -> C cycles.
     */
    fun simplifyBalances(
        balances: List<GroupMemberBalance>,
        upiIdsByUid: Map<String, String> = emptyMap()
    ): List<SimplifiedTransfer> {
        data class MutableParticipant(val uid: String, val name: String, var amount: Long)

        val creditors = balances
            .filter { it.netBalanceCents > 0L }
            .map { MutableParticipant(it.uid, it.displayName, it.netBalanceCents) }
            .toMutableList()
        val debtors = balances
            .filter { it.netBalanceCents < 0L }
            .map { MutableParticipant(it.uid, it.displayName, -it.netBalanceCents) }
            .toMutableList()

        val transfers = mutableListOf<SimplifiedTransfer>()
        while (creditors.isNotEmpty() && debtors.isNotEmpty()) {
            creditors.sortByDescending { it.amount }
            debtors.sortByDescending { it.amount }

            val topCreditor = creditors.first()
            val topDebtor = debtors.first()
            val settleAmount = min(topCreditor.amount, topDebtor.amount)

            if (settleAmount > 0L) {
                transfers.add(
                    SimplifiedTransfer(
                        fromUid = topDebtor.uid,
                        fromName = topDebtor.name,
                        toUid = topCreditor.uid,
                        toName = topCreditor.name,
                        amountCents = settleAmount,
                        toUpiId = upiIdsByUid[topCreditor.uid].orEmpty()
                    )
                )
            }

            topCreditor.amount -= settleAmount
            topDebtor.amount -= settleAmount

            if (topCreditor.amount <= 0L) creditors.removeAt(0)
            if (topDebtor.amount <= 0L) debtors.removeAt(0)
        }
        return transfers
    }
}
