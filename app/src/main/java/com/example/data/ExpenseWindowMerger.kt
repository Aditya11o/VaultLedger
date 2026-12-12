package com.example.data

/**
 * Pure deterministic helpers for merging real-time recent expenses, paginated historical pages,
 * and month-scoped analytics windows without silent truncation or duplicate entries.
 */
object ExpenseWindowMerger {

    /**
     * Merges expenses across three layers:
     * 1. [recentWindow] — real-time head window (highest freshness priority for overlapping IDs)
     * 2. [monthWindows] — real-time or fetched month-scoped collections (authoritative per monthKey)
     * 3. [paginatedPages] — older cursor-paginated history loaded on demand
     *
     * Records present in [recentWindow] or [monthWindows] supersede stale paginated copies, and
     * items deleted from an active [monthWindows] month are excluded even if they existed in an
     * earlier paginated snapshot.
     */
    fun merge(
        recentWindow: List<ExpenseItem>,
        monthWindows: Map<String, List<ExpenseItem>>,
        paginatedPages: List<ExpenseItem>
    ): List<ExpenseItem> {
        val byId = LinkedHashMap<String, ExpenseItem>()
        val authoritativeMonthIds: Map<String, Set<String>> = monthWindows.mapValues { (_, items) ->
            items.mapTo(HashSet()) { it.id }
        }

        // 1. Add older paginated records only if their month isn't already authoritatively tracked,
        // or if they still exist in that authoritative month snapshot.
        paginatedPages.forEach { item ->
            val monthAuthIds = authoritativeMonthIds[item.monthKey]
            if (monthAuthIds == null || item.id in monthAuthIds) {
                byId[item.id] = item
            }
        }

        // 2. Overlay authoritative month windows (ensures deleted records in observed months vanish).
        monthWindows.values.forEach { monthItems ->
            monthItems.forEach { item ->
                byId[item.id] = item
            }
        }

        // 3. Overlay real-time recent head window (freshest state for newest records).
        recentWindow.forEach { item ->
            byId[item.id] = item
        }

        return byId.values.sortedWith(
            compareByDescending<ExpenseItem> { it.occurredAtMs }
                .thenByDescending { it.createdAtMs }
                .thenBy { it.id }
        )
    }

    /**
     * Decides whether [currentSelectedId] should be preserved or cleared when a shared-ledger
     * snapshot arrives. Cached or pending snapshots never wipe a valid selection; only a
     * server-confirmed snapshot absent both the selection and any in-flight [pendingSelectedId]
     * clears it.
     */
    fun resolveSelectedLedgerId(
        currentSelectedId: String?,
        pendingSelectedId: String?,
        ledgers: List<SharedLendingLedger>,
        isFromCache: Boolean,
        hasPendingWrites: Boolean
    ): Pair<String?, String?> {
        val targetId = currentSelectedId ?: pendingSelectedId
        if (targetId == null) return null to null

        val presentInSnapshot = ledgers.any { it.id == targetId }
        if (presentInSnapshot) {
            // Once present in snapshot, pending selection is satisfied.
            val nextPending = if (pendingSelectedId == targetId && !isFromCache && !hasPendingWrites) {
                null
            } else {
                pendingSelectedId
            }
            return targetId to nextPending
        }

        // Preserve selection while snapshot is from cache, has pending writes, or matches pending creation/join.
        if (isFromCache || hasPendingWrites || targetId == pendingSelectedId) {
            return targetId to pendingSelectedId
        }

        // Server-confirmed snapshot shows the ledger no longer exists / user is no longer a member.
        return null to null
    }
}
