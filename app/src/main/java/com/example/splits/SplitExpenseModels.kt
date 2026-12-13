package com.example.splits

import com.example.data.LedgerFormatting
import com.example.friends.FriendRecord

enum class SplitType(val wireValue: String) {
    EQUAL("EQUAL"),
    CUSTOM("CUSTOM");

    companion object {
        fun fromWire(value: String?): SplitType =
            entries.firstOrNull { it.wireValue == value } ?: EQUAL
    }
}

enum class SplitShareStatus(val wireValue: String) {
    UNPAID("UNPAID"),
    PAYMENT_CLAIMED("PAYMENT_CLAIMED"),
    PAID("PAID");

    companion object {
        fun fromWire(value: String?): SplitShareStatus =
            entries.firstOrNull { it.wireValue == value } ?: UNPAID
    }
}

/**
 * Individual participant's share inside a [SharedExpenseSplit].
 * The payer's own share starts as [SplitShareStatus.PAID], while every selected friend starts as
 * [SplitShareStatus.UNPAID]. Friends can tap "I've Paid" to move their own share to
 * [SplitShareStatus.PAYMENT_CLAIMED], sending a confirmation nudge to the payer until the payer
 * marks it [SplitShareStatus.PAID] (or resets it to [SplitShareStatus.UNPAID] if not received).
 */
data class SplitParticipantShare(
    val uid: String = "",
    val displayName: String = "",
    val shareCents: Long = 0L,
    val status: SplitShareStatus = SplitShareStatus.UNPAID,
    val paidAtMs: Long = 0L,
    val lastRemindedAtMs: Long = 0L,
    val claimedPaidAtMs: Long = 0L,
    val claimNote: String = ""
) {
    val isPaid: Boolean get() = status == SplitShareStatus.PAID
    val isClaimedPaid: Boolean get() = status == SplitShareStatus.PAYMENT_CLAIMED
    val isUnpaid: Boolean get() = status != SplitShareStatus.PAID
    val needsDebtorReminder: Boolean get() = status == SplitShareStatus.UNPAID

    fun toFirestoreMap(): Map<String, Any> = buildMap {
        put("uid", uid)
        put("displayName", displayName.trim().ifBlank { "Vault Member" }.take(80))
        put("shareCents", shareCents)
        put("status", status.wireValue)
        put("paidAtMs", paidAtMs)
        put("lastRemindedAtMs", lastRemindedAtMs)
        if (claimedPaidAtMs > 0L) {
            put("claimedPaidAtMs", claimedPaidAtMs)
        }
        val cleanClaimNote = claimNote.trim().take(80)
        if (cleanClaimNote.isNotEmpty()) {
            put("claimNote", cleanClaimNote)
        }
    }
}

/**
 * Real-time shared group expense stored at `/shared_expenses/{splitId}`.
 * Supports both equal splits (e.g., ₹100 ÷ 5) and unequal/custom splits (e.g., snacks + tea ₹40,
 * others ₹15 each), plus debtor "I've Paid" claims and optional payer UPI ID for 1-tap UPI pay.
 */
data class SharedExpenseSplit(
    val id: String = "",
    val title: String = "",
    val note: String = "",
    val categoryId: String = "cat_dining",
    val currencyCode: String = "USD",
    val totalAmountCents: Long = 0L,
    val payerUid: String = "",
    val payerName: String = "",
    val participantUids: List<String> = emptyList(),
    val shares: Map<String, SplitParticipantShare> = emptyMap(),
    val status: String = STATUS_ACTIVE,
    val splitType: SplitType = SplitType.EQUAL,
    val payerUpiId: String = "",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
) {
    val isSettled: Boolean
        get() = status == STATUS_SETTLED || nonPayerShares.all { it.isPaid }

    val nonPayerShares: List<SplitParticipantShare>
        get() = shares.values
            .filter { it.uid != payerUid }
            .sortedWith(
                compareBy<SplitParticipantShare> {
                    when (it.status) {
                        SplitShareStatus.PAYMENT_CLAIMED -> 0
                        SplitShareStatus.UNPAID -> 1
                        SplitShareStatus.PAID -> 2
                    }
                }.thenBy { it.displayName.lowercase() }
            )

    val unpaidFriendShares: List<SplitParticipantShare>
        get() = nonPayerShares.filter { it.isUnpaid }

    val claimedFriendShares: List<SplitParticipantShare>
        get() = nonPayerShares.filter { it.isClaimedPaid }

    val paidFriendShares: List<SplitParticipantShare>
        get() = nonPayerShares.filter { it.isPaid }

    val totalParticipantCount: Int
        get() = participantUids.distinct().size.coerceAtLeast(shares.size)

    fun shareFor(uid: String): SplitParticipantShare? = shares[uid]

    fun isOwedBy(uid: String): Boolean {
        if (uid == payerUid) return false
        return shares[uid]?.isUnpaid == true
    }

    fun amountOwedBy(uid: String): Long =
        if (isOwedBy(uid)) shares[uid]?.shareCents ?: 0L else 0L

    fun amountOwedTo(uid: String): Long =
        if (uid == payerUid) unpaidFriendShares.sumOf { it.shareCents } else 0L

    fun formatDebtorReminderMessage(debtorUid: String): String {
        val share = shares[debtorUid] ?: return "You have a pending split expense for $title."
        val formattedShare = LedgerFormatting.formatCents(share.shareCents, currencyCode)
        val formattedTotal = LedgerFormatting.formatCents(totalAmountCents, currencyCode)
        val modeLabel = if (splitType == SplitType.CUSTOM) "custom split" else "split"
        return "Reminder: You owe $payerName $formattedShare for \"$title\" ($modeLabel of $formattedTotal across $totalParticipantCount people)."
    }

    fun formatPayerConfirmationMessage(debtorUid: String): String {
        val share = shares[debtorUid] ?: return "A friend marked their share as paid for \"$title\"."
        val formattedShare = LedgerFormatting.formatCents(share.shareCents, currencyCode)
        val noteSuffix = if (share.claimNote.isNotBlank()) " (${share.claimNote})" else ""
        return "${share.displayName} says they paid $formattedShare for \"$title\"$noteSuffix. Tap to confirm Paid."
    }

    fun formatShareNudgeText(targetShare: SplitParticipantShare): String {
        val formattedShare = LedgerFormatting.formatCents(targetShare.shareCents, currencyCode)
        val formattedTotal = LedgerFormatting.formatCents(totalAmountCents, currencyCode)
        val upiSuffix = if (UpiPaymentHelper.isValidUpiId(payerUpiId)) " You can pay via UPI to $payerUpiId." else ""
        return "Hi ${targetShare.displayName}, quick reminder from VaultLedger: your share for \"$title\" is $formattedShare (total $formattedTotal split among $totalParticipantCount people).$upiSuffix Once you pay, tap \"I've Paid\" or let me know so reminders stop."
    }

    fun toFirestoreMap(): Map<String, Any> = buildMap {
        put("id", id)
        put("title", title.trim().take(80))
        put("note", note.trim().take(240))
        put("categoryId", categoryId.trim().ifBlank { "cat_dining" }.take(64))
        put("currencyCode", currencyCode.trim().ifBlank { "USD" }.take(8))
        put("totalAmountCents", totalAmountCents)
        put("payerUid", payerUid)
        put("payerName", payerName.trim().ifBlank { "Vault Member" }.take(80))
        put("participantUids", participantUids)
        put("shares", shares.mapValues { (_, share) -> share.toFirestoreMap() })
        put("status", status)
        put("splitType", splitType.wireValue)
        val cleanUpi = UpiPaymentHelper.normalizeUpiId(payerUpiId)
        if (cleanUpi.isNotEmpty()) {
            put("payerUpiId", cleanUpi)
        }
        put("createdAtMs", createdAtMs)
        put("updatedAtMs", updatedAtMs)
    }

    companion object {
        const val STATUS_ACTIVE = "ACTIVE"
        const val STATUS_SETTLED = "SETTLED"
        const val MAX_PARTICIPANTS = 20
    }
}

/**
 * Pure equal and custom/unequal split calculator ensuring participant shares always sum to the
 * exact total amount in integer minor units without floating-point drift.
 */
object SplitMath {
    data class EqualSplitComputation(
        val participantUids: List<String>,
        val shares: Map<String, SplitParticipantShare>,
        val perFriendShareCents: Long,
        val payerShareCents: Long,
        val totalPeople: Int,
        val splitType: SplitType = SplitType.EQUAL
    )

    data class CustomSplitBalance(
        val totalAmountCents: Long,
        val assignedCents: Long,
        val remainingCents: Long,
        val isExactMatch: Boolean
    )

    fun computeEqualSplit(
        totalAmountCents: Long,
        payerUid: String,
        payerName: String,
        selectedFriends: List<FriendRecord>,
        nowMs: Long = System.currentTimeMillis()
    ): EqualSplitComputation {
        require(totalAmountCents > 0L) { "Total amount must be greater than zero." }
        require(payerUid.isNotBlank()) { "Payer UID is required." }

        val validFriends = selectedFriends
            .filter { it.isRegistered && !it.linkedUid.isNullOrBlank() && it.linkedUid != payerUid }
            .distinctBy { it.linkedUid }
            .take(SharedExpenseSplit.MAX_PARTICIPANTS - 1)

        require(validFriends.isNotEmpty()) {
            "Select at least one registered friend to split this expense."
        }

        val totalPeople = validFriends.size + 1
        val baseShare = totalAmountCents / totalPeople
        val remainder = totalAmountCents % totalPeople
        val payerShare = baseShare + remainder

        val participantUids = buildList {
            add(payerUid)
            validFriends.forEach { friend -> add(friend.linkedUid!!) }
        }

        val shares = LinkedHashMap<String, SplitParticipantShare>(totalPeople)
        shares[payerUid] = SplitParticipantShare(
            uid = payerUid,
            displayName = payerName.trim().ifBlank { "Vault Member" }.take(80),
            shareCents = payerShare,
            status = SplitShareStatus.PAID,
            paidAtMs = nowMs,
            lastRemindedAtMs = 0L
        )
        validFriends.forEach { friend ->
            val friendUid = friend.linkedUid!!
            shares[friendUid] = SplitParticipantShare(
                uid = friendUid,
                displayName = friend.displayName.trim().ifBlank { "Friend" }.take(80),
                shareCents = baseShare,
                status = SplitShareStatus.UNPAID,
                paidAtMs = 0L,
                lastRemindedAtMs = nowMs
            )
        }

        return EqualSplitComputation(
            participantUids = participantUids,
            shares = shares,
            perFriendShareCents = baseShare,
            payerShareCents = payerShare,
            totalPeople = totalPeople,
            splitType = SplitType.EQUAL
        )
    }

    /**
     * Computes an unequal/custom split where the payer and each selected friend have exact
     * custom minor-unit amounts that sum to [totalAmountCents].
     * Payer's share may be 0 (e.g., paid entirely on behalf of friends), while each selected
     * friend must have a positive share (> 0).
     */
    fun computeCustomSplit(
        totalAmountCents: Long,
        payerUid: String,
        payerName: String,
        payerShareCents: Long,
        selectedFriends: List<FriendRecord>,
        customFriendSharesCents: Map<String, Long>,
        nowMs: Long = System.currentTimeMillis()
    ): EqualSplitComputation {
        require(totalAmountCents > 0L) { "Total amount must be greater than zero." }
        require(payerUid.isNotBlank()) { "Payer UID is required." }
        require(payerShareCents >= 0L) { "Your share cannot be negative." }

        val validFriends = selectedFriends
            .filter { it.isRegistered && !it.linkedUid.isNullOrBlank() && it.linkedUid != payerUid }
            .distinctBy { it.linkedUid }
            .take(SharedExpenseSplit.MAX_PARTICIPANTS - 1)

        require(validFriends.isNotEmpty()) {
            "Select at least one registered friend to split this expense."
        }

        var friendSum = 0L
        val resolvedFriendShares = LinkedHashMap<String, Long>(validFriends.size)
        validFriends.forEach { friend ->
            val friendUid = friend.linkedUid!!
            val friendCents = customFriendSharesCents[friendUid] ?: 0L
            require(friendCents > 0L) {
                "Enter a valid amount greater than zero for ${friend.displayName}."
            }
            friendSum += friendCents
            resolvedFriendShares[friendUid] = friendCents
        }

        val assignedTotal = payerShareCents + friendSum
        require(assignedTotal == totalAmountCents) {
            "Custom split shares must add up to the exact expense total."
        }

        val totalPeople = validFriends.size + 1
        val participantUids = buildList {
            add(payerUid)
            validFriends.forEach { friend -> add(friend.linkedUid!!) }
        }

        val shares = LinkedHashMap<String, SplitParticipantShare>(totalPeople)
        shares[payerUid] = SplitParticipantShare(
            uid = payerUid,
            displayName = payerName.trim().ifBlank { "Vault Member" }.take(80),
            shareCents = payerShareCents,
            status = SplitShareStatus.PAID,
            paidAtMs = nowMs,
            lastRemindedAtMs = 0L
        )
        validFriends.forEach { friend ->
            val friendUid = friend.linkedUid!!
            shares[friendUid] = SplitParticipantShare(
                uid = friendUid,
                displayName = friend.displayName.trim().ifBlank { "Friend" }.take(80),
                shareCents = resolvedFriendShares[friendUid]!!,
                status = SplitShareStatus.UNPAID,
                paidAtMs = 0L,
                lastRemindedAtMs = nowMs
            )
        }

        return EqualSplitComputation(
            participantUids = participantUids,
            shares = shares,
            perFriendShareCents = friendSum / validFriends.size,
            payerShareCents = payerShareCents,
            totalPeople = totalPeople,
            splitType = SplitType.CUSTOM
        )
    }

    /**
     * Live validation helper for the Custom Split form in the Expense Entry bottom sheet.
     */
    fun computeCustomSplitBalance(
        totalAmountCents: Long,
        payerShareCents: Long,
        friendSharesCents: Collection<Long>
    ): CustomSplitBalance {
        val safeTotal = totalAmountCents.coerceAtLeast(0L)
        val safePayer = payerShareCents.coerceAtLeast(0L)
        val assigned = safePayer + friendSharesCents.sumOf { it.coerceAtLeast(0L) }
        val remaining = safeTotal - assigned
        return CustomSplitBalance(
            totalAmountCents = safeTotal,
            assignedCents = assigned,
            remainingCents = remaining,
            isExactMatch = safeTotal > 0L && remaining == 0L
        )
    }

    /**
     * Lightweight preview helper used in the Expense Entry bottom sheet while typing.
     */
    fun previewPerFriendShareCents(totalAmountCents: Long, selectedFriendCount: Int): Long {
        if (totalAmountCents <= 0L || selectedFriendCount <= 0) return 0L
        return totalAmountCents / (selectedFriendCount + 1)
    }
}
