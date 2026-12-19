package com.example.splits

/**
 * Settlement verification state for group space settlement entries.
 */
object GroupSettlementStatus {
    const val CONFIRMED = "CONFIRMED"
    const val PENDING_CONFIRMATION = "PENDING_CONFIRMATION"
    const val DECLINED = "DECLINED"
}

/**
 * Shared group space (e.g. "Goa Trip", "Flatmates") stored at `/group_spaces/{groupId}`.
 */
data class GroupSpace(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    val currencyCode: String = "INR",
    val createdByUid: String = "",
    val memberUids: List<String> = emptyList(),
    val memberNames: Map<String, String> = emptyMap(),
    val memberUpiIds: Map<String, String> = emptyMap(),
    val totalSpendCents: Long = 0L,
    val expenseCount: Int = 0,
    val archived: Boolean = false,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

/**
 * Expense, settlement, or reversal entry inside `/group_spaces/{groupId}/expenses/{expenseId}`.
 */
data class GroupSpaceExpense(
    val id: String = "",
    val groupId: String = "",
    val memberUids: List<String> = emptyList(),
    val title: String = "",
    val paidByUid: String = "",
    val paidByName: String = "",
    val amountCents: Long = 0L,
    val shareByUid: Map<String, Long> = emptyMap(),
    val isSettlement: Boolean = false,
    val settlementStatus: String = GroupSettlementStatus.CONFIRMED,
    val isReversal: Boolean = false,
    val reversesExpenseId: String = "",
    val createdByUid: String = "",
    val confirmedByUid: String = "",
    val confirmedAtMs: Long = 0L,
    val note: String = "",
    val occurredAtMs: Long = 0L,
    val createdAtMs: Long = 0L
) {
    val isPendingConfirmation: Boolean
        get() = isSettlement && !isReversal && settlementStatus == GroupSettlementStatus.PENDING_CONFIRMATION

    val isDeclinedSettlement: Boolean
        get() = isSettlement && !isReversal && settlementStatus == GroupSettlementStatus.DECLINED

    val isConfirmedSettlement: Boolean
        get() = isSettlement && !isReversal && settlementStatus == GroupSettlementStatus.CONFIRMED
}

data class GroupMemberBalance(
    val uid: String,
    val displayName: String,
    val netBalanceCents: Long // > 0 means member is owed money; < 0 means member owes money
)

data class SimplifiedTransfer(
    val fromUid: String,
    val fromName: String,
    val toUid: String,
    val toName: String,
    val amountCents: Long,
    val toUpiId: String = ""
)

data class GroupSpaceSummary(
    val group: GroupSpace,
    val totalExpenseCents: Long,
    val memberBalances: List<GroupMemberBalance>,
    val simplifiedTransfers: List<SimplifiedTransfer>,
    val viewerNetBalanceCents: Long,
    val reversedExpenseIds: Set<String> = emptySet(),
    val pendingSettlementCount: Int = 0
)
