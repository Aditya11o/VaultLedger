package com.example.splits

import kotlin.math.abs

/**
 * Combined multi-bill balance between the current user and a specific registered friend
 * for a given currency (e.g., "Rahul owes you ₹185.00 across 4 bills").
 */
data class FriendNetBalanceSummary(
    val friendUid: String,
    val friendName: String,
    val currencyCode: String,
    val friendOwesMeCents: Long,
    val iOweFriendCents: Long,
    val netBalanceCents: Long,
    val totalOpenBillCount: Int,
    val settleableByMeSplitIds: List<String>,
    val claimableByMeSplitIds: List<String>,
    val pendingConfirmationCount: Int,
    val preferredFriendUpiId: String
) {
    val friendOwesMeNet: Boolean get() = netBalanceCents > 0L
    val iOweFriendNet: Boolean get() = netBalanceCents < 0L
    val isEvenNet: Boolean get() = netBalanceCents == 0L
    val absNetCents: Long get() = abs(netBalanceCents)
}

/**
 * Aggregates multiple open split expenses (tea, lunch, auto fare, etc.) into one unified
 * net balance card per friend, enabling one-tap "Settle All" or net UPI payment.
 */
object FriendNetBalanceAggregator {

    private data class MutableAccumulator(
        val friendUid: String,
        var friendName: String,
        val currencyCode: String,
        var friendOwesMeCents: Long = 0L,
        var iOweFriendCents: Long = 0L,
        val openSplitIds: LinkedHashSet<String> = linkedSetOf(),
        val settleableSplitIds: LinkedHashSet<String> = linkedSetOf(),
        val claimableSplitIds: LinkedHashSet<String> = linkedSetOf(),
        var pendingConfirmationCount: Int = 0,
        var latestUpiAtMs: Long = 0L,
        var preferredFriendUpiId: String = ""
    )

    fun aggregate(
        viewerUid: String,
        splits: List<SharedExpenseSplit>
    ): List<FriendNetBalanceSummary> {
        if (viewerUid.isBlank()) return emptyList()
        val buckets = LinkedHashMap<Pair<String, String>, MutableAccumulator>()

        splits.forEach { split ->
            if (split.isSettled) return@forEach
            val currency = split.currencyCode.ifBlank { "USD" }

            if (split.payerUid == viewerUid) {
                // Friends owe me on this split
                split.unpaidFriendShares.forEach { share ->
                    val key = share.uid to currency
                    val acc = buckets.getOrPut(key) {
                        MutableAccumulator(
                            friendUid = share.uid,
                            friendName = share.displayName.ifBlank { "Friend" },
                            currencyCode = currency
                        )
                    }
                    if (share.displayName.isNotBlank()) {
                        acc.friendName = share.displayName
                    }
                    acc.friendOwesMeCents += share.shareCents
                    acc.openSplitIds.add(split.id)
                    acc.settleableSplitIds.add(split.id)
                    if (share.isClaimedPaid) {
                        acc.pendingConfirmationCount += 1
                    }
                }
            } else {
                // I might owe the payer on this split
                val myShare = split.shareFor(viewerUid) ?: return@forEach
                if (myShare.isPaid) return@forEach
                val payerUid = split.payerUid
                if (payerUid.isBlank() || payerUid == viewerUid) return@forEach

                val key = payerUid to currency
                val acc = buckets.getOrPut(key) {
                    MutableAccumulator(
                        friendUid = payerUid,
                        friendName = split.payerName.ifBlank { "Friend" },
                        currencyCode = currency
                    )
                }
                if (split.payerName.isNotBlank()) {
                    acc.friendName = split.payerName
                }
                acc.iOweFriendCents += myShare.shareCents
                acc.openSplitIds.add(split.id)
                if (myShare.needsDebtorReminder) {
                    acc.claimableSplitIds.add(split.id)
                }
                if (UpiPaymentHelper.isValidUpiId(split.payerUpiId) && split.updatedAtMs >= acc.latestUpiAtMs) {
                    acc.latestUpiAtMs = split.updatedAtMs
                    acc.preferredFriendUpiId = UpiPaymentHelper.normalizeUpiId(split.payerUpiId)
                }
            }
        }

        return buckets.values
            .filter { it.openSplitIds.isNotEmpty() }
            .map { acc ->
                FriendNetBalanceSummary(
                    friendUid = acc.friendUid,
                    friendName = acc.friendName,
                    currencyCode = acc.currencyCode,
                    friendOwesMeCents = acc.friendOwesMeCents,
                    iOweFriendCents = acc.iOweFriendCents,
                    netBalanceCents = acc.friendOwesMeCents - acc.iOweFriendCents,
                    totalOpenBillCount = acc.openSplitIds.size,
                    settleableByMeSplitIds = acc.settleableSplitIds.toList(),
                    claimableByMeSplitIds = acc.claimableSplitIds.toList(),
                    pendingConfirmationCount = acc.pendingConfirmationCount,
                    preferredFriendUpiId = acc.preferredFriendUpiId
                )
            }
            .sortedWith(
                compareByDescending<FriendNetBalanceSummary> { it.pendingConfirmationCount > 0 }
                    .thenByDescending { it.absNetCents }
                    .thenBy { it.friendName.lowercase() }
            )
    }
}
