package com.example.data

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/**
 * Pure, deterministic financial analytics and budget alert calculation engine.
 * Guarantees exact BigDecimal projections without premature integer truncation
 * and reconciles deleted-category expenses under an Uncategorized fallback bucket.
 */
object FinancialAnalyticsEngine {

    fun computeMonthlyAnalytics(
        monthKey: String,
        expenses: List<ExpenseItem>,
        categories: List<SpendingCategory>,
        currentMonthKey: String = LedgerFormatting.currentMonthKey(),
        currentDayOfMonth: Int = LedgerFormatting.dayOfMonth(System.currentTimeMillis())
    ): MonthlyAnalyticsSummary {
        val prevMonthKey = LedgerFormatting.shiftMonthKey(monthKey, -1)
        val monthExpenses = expenses.filter { it.monthKey == monthKey && !it.decryptionError }
        val prevMonthExpenses = expenses.filter { it.monthKey == prevMonthKey && !it.decryptionError }

        val totalSpent = monthExpenses.sumOf { it.amountCents }
        val prevSpent = prevMonthExpenses.sumOf { it.amountCents }
        val momDelta = if (prevSpent > 0L) {
            BigDecimal.valueOf(totalSpent - prevSpent)
                .multiply(BigDecimal.valueOf(100L))
                .divide(BigDecimal.valueOf(prevSpent), 4, RoundingMode.HALF_UP)
                .toDouble()
        } else {
            null
        }

        val daysInMonth = LedgerFormatting.daysInMonth(monthKey).coerceAtLeast(1)
        val elapsedDays = if (monthKey == currentMonthKey) {
            currentDayOfMonth.coerceIn(1, daysInMonth)
        } else {
            daysInMonth
        }

        // Exact BigDecimal math prevents premature integer truncation before scaling to month length
        val dailyAvg = BigDecimal.valueOf(totalSpent)
            .divide(BigDecimal.valueOf(elapsedDays.toLong()), 0, RoundingMode.HALF_UP)
            .longValueExact()

        val projected = BigDecimal.valueOf(totalSpent)
            .multiply(BigDecimal.valueOf(daysInMonth.toLong()))
            .divide(BigDecimal.valueOf(elapsedDays.toLong()), 0, RoundingMode.HALF_UP)
            .longValueExact()

        val knownCategoryIds = categories.map { it.id }.toSet()
        val byCategory = monthExpenses.groupBy { it.categoryId }

        val knownBreakdown = categories.map { category ->
            val items = byCategory[category.id].orEmpty()
            val catSpent = items.sumOf { it.amountCents }
            val share = if (totalSpent > 0L) catSpent.toFloat() / totalSpent.toFloat() else 0f
            val util = if (category.monthlyBudgetCents > 0L) {
                catSpent.toFloat() / category.monthlyBudgetCents.toFloat()
            } else 0f
            CategoryAnalytics(
                category = category,
                spentCents = catSpent,
                transactionCount = items.size,
                shareFraction = share,
                budgetUtilization = util
            )
        }

        // Reconcile orphaned expenses (e.g., from deleted custom categories) into Uncategorized
        val uncategorizedItems = monthExpenses.filter { it.categoryId !in knownCategoryIds }
        val fullBreakdown = if (uncategorizedItems.isNotEmpty()) {
            val uncatSpent = uncategorizedItems.sumOf { it.amountCents }
            val share = if (totalSpent > 0L) uncatSpent.toFloat() / totalSpent.toFloat() else 0f
            knownBreakdown + CategoryAnalytics(
                category = SpendingCategory(
                    id = DefaultCategories.UNCATEGORIZED_ID,
                    name = "Uncategorized",
                    iconKey = "category",
                    colorHex = "#94A3B8",
                    monthlyBudgetCents = 0L,
                    customCategory = false
                ),
                spentCents = uncatSpent,
                transactionCount = uncategorizedItems.size,
                shareFraction = share,
                budgetUtilization = 0f
            )
        } else {
            knownBreakdown
        }.sortedByDescending { it.spentCents }

        val dailyTotals = monthExpenses
            .groupBy { LedgerFormatting.dayOfMonth(it.occurredAtMs) }
            .mapValues { (_, list) -> list.sumOf { it.amountCents } }

        val dailySeries = (1..daysInMonth).map { day ->
            DailySpendPoint(dayOfMonth = day, amountCents = dailyTotals[day] ?: 0L)
        }

        return MonthlyAnalyticsSummary(
            monthKey = monthKey,
            totalSpentCents = totalSpent,
            previousMonthSpentCents = prevSpent,
            momDeltaPct = momDelta,
            transactionCount = monthExpenses.size,
            dailyAverageCents = dailyAvg,
            projectedMonthCents = projected,
            categoryBreakdown = fullBreakdown,
            dailySeries = dailySeries
        )
    }

    fun computeBudgetAlerts(
        currentMonthKey: String,
        expenses: List<ExpenseItem>,
        categories: List<SpendingCategory>,
        globalBudgetCents: Long,
        thresholdPct: Int,
        currencyCode: String
    ): List<BudgetAlert> {
        val currentMonthExpenses = expenses.filter { it.monthKey == currentMonthKey && !it.decryptionError }
        val currentTotal = currentMonthExpenses.sumOf { it.amountCents }
        val alerts = mutableListOf<BudgetAlert>()

        if (globalBudgetCents > 0L) {
            val pct = percentUsed(currentTotal, globalBudgetCents)
            if (pct >= 100) {
                alerts.add(
                    BudgetAlert(
                        id = "global_exceeded_${currentMonthKey}_$pct",
                        title = "Monthly Budget Exceeded ($pct%)",
                        message = "Spent ${LedgerFormatting.formatCents(currentTotal, currencyCode)} of your ${LedgerFormatting.formatCents(globalBudgetCents, currencyCode)} monthly limit.",
                        severity = BudgetAlertSeverity.EXCEEDED,
                        percentUsed = pct
                    )
                )
            } else if (pct >= thresholdPct) {
                alerts.add(
                    BudgetAlert(
                        id = "global_warning_${currentMonthKey}_$pct",
                        title = "Approaching Monthly Budget ($pct%)",
                        message = "${LedgerFormatting.formatCents(globalBudgetCents - currentTotal, currencyCode)} remaining before hitting your cap.",
                        severity = BudgetAlertSeverity.WARNING,
                        percentUsed = pct
                    )
                )
            }
        }

        val currentByCat = currentMonthExpenses.groupBy { it.categoryId }
        categories.forEach { cat ->
            if (cat.monthlyBudgetCents > 0L) {
                val catTotal = currentByCat[cat.id].orEmpty().sumOf { it.amountCents }
                val pct = percentUsed(catTotal, cat.monthlyBudgetCents)
                if (pct >= 100) {
                    alerts.add(
                        BudgetAlert(
                            id = "cat_exceeded_${cat.id}_${currentMonthKey}_$pct",
                            title = "${cat.name} Over Budget ($pct%)",
                            message = "Spent ${LedgerFormatting.formatCents(catTotal, currencyCode)} vs ${LedgerFormatting.formatCents(cat.monthlyBudgetCents, currencyCode)} limit.",
                            severity = BudgetAlertSeverity.EXCEEDED,
                            percentUsed = pct,
                            categoryId = cat.id
                        )
                    )
                } else if (pct >= thresholdPct) {
                    alerts.add(
                        BudgetAlert(
                            id = "cat_warn_${cat.id}_${currentMonthKey}_$pct",
                            title = "${cat.name} At $pct% of Cap",
                            message = "${LedgerFormatting.formatCents(cat.monthlyBudgetCents - catTotal, currencyCode)} left in ${cat.name} this month.",
                            severity = BudgetAlertSeverity.WARNING,
                            percentUsed = pct,
                            categoryId = cat.id
                        )
                    )
                }
            }
        }

        return alerts.sortedByDescending { it.severity == BudgetAlertSeverity.EXCEEDED }
    }

    fun percentUsed(spentMinorUnits: Long, budgetMinorUnits: Long): Int {
        if (budgetMinorUnits <= 0L) return 0
        return BigDecimal.valueOf(spentMinorUnits)
            .multiply(BigDecimal.valueOf(100L))
            .divide(BigDecimal.valueOf(budgetMinorUnits), 0, RoundingMode.HALF_UP)
            .toInt()
    }

    /**
     * Computes a rolling [monthCount]-month Income vs. Expenses vs. Net Savings trend
     * series ending at [endMonthKey] (inclusive), ordered oldest -> newest.
     */
    fun computeSixMonthTrends(
        endMonthKey: String,
        expenses: List<ExpenseItem>,
        incomes: List<IncomeEntry>,
        monthCount: Int = 6
    ): List<MonthlyTrendPoint> {
        val count = monthCount.coerceIn(2, 12)
        val validExpenses = expenses.filter { !it.decryptionError }
        val validIncomes = incomes.filter { !it.decryptionError }
        val expenseByMonth = validExpenses.groupBy { it.monthKey }
            .mapValues { (_, list) -> list.sumOf { it.amountCents } }
        val incomeByMonth = validIncomes.groupBy { it.monthKey }
            .mapValues { (_, list) -> list.sumOf { it.amountCents } }

        return ((count - 1) downTo 0).map { offset ->
            val mk = LedgerFormatting.shiftMonthKey(endMonthKey, -offset)
            val income = incomeByMonth[mk] ?: 0L
            val expense = expenseByMonth[mk] ?: 0L
            val net = income - expense
            val savingsRate = if (income > 0L) {
                BigDecimal.valueOf(net)
                    .multiply(BigDecimal.valueOf(100L))
                    .divide(BigDecimal.valueOf(income), 0, RoundingMode.HALF_UP)
                    .toInt()
            } else {
                null
            }
            val shortLabel = LedgerFormatting.formatMonthLabel(mk)
                .substringBefore(' ')
                .take(3)
            MonthlyTrendPoint(
                monthKey = mk,
                shortLabel = shortLabel,
                incomeCents = income,
                expenseCents = expense,
                netSavingsCents = net,
                savingsRatePct = savingsRate
            )
        }
    }
}

/**
 * Directional view of a [SharedLendingLedger] computed relative to the signed-in viewer.
 */
data class ViewerLedgerPerspective(
    val viewerNetBalanceCents: Long,
    val viewerLendCount: Int,
    val viewerBorrowCount: Int,
    val settledCount: Int,
    val counterpartyName: String,
    val directionLabel: String,
    val detailDirectionLabel: String
)

/**
 * Deterministic lending balance reconciliation engine supporting both owner and invited
 * collaborator perspectives while preserving backward compatibility with canonical
 * owner-relative fields stored on [SharedLendingLedger].
 */
object LendingBalanceEngine {

    /**
     * Computes the exact canonical owner-relative signed delta (`netDeltaCents`) for a normal
     * lending entry (`lend`, `borrow`, or `settlement`).
     *
     * Rejects settlements when there is no outstanding balance (`netBalanceCents == 0`) or when
     * `amountCents > abs(netBalanceCents)` (overpayments must be split into a full settlement plus
     * a separate lend/borrow entry so aggregate balances remain exact and auditable).
     */
    fun computeNormalNetDeltaCents(
        ledger: SharedLendingLedger,
        actorUid: String,
        entryType: String,
        amountCents: Long
    ): Long {
        require(!ledger.isArchived) { "Archived dashboards are read-only." }
        require(amountCents > 0L) { "Amount must be greater than zero." }
        require(entryType in setOf("lend", "borrow", "settlement")) {
            "Unsupported entry type: $entryType"
        }

        val actorIsOwner = actorUid == ledger.ownerUid
        return when (entryType) {
            "lend" -> if (actorIsOwner) amountCents else -amountCents
            "borrow" -> if (actorIsOwner) -amountCents else amountCents
            "settlement" -> {
                val outstanding = abs(ledger.netBalanceCents)
                require(outstanding > 0L) { "There is no outstanding balance to settle." }
                require(amountCents <= outstanding) {
                    "Amount exceeds the outstanding balance. Record a full settlement and a separate lend/borrow entry for the remainder."
                }
                if (ledger.netBalanceCents > 0L) -amountCents else amountCents
            }
            else -> throw IllegalArgumentException("Unsupported entry type: $entryType")
        }
    }

    /**
     * Applies a lending activity (`lend`, `borrow`, or `settlement`) by [actorUid] to [ledger],
     * normalizing into the canonical owner-relative fields stored in Firestore and maintaining
     * the closed-form invariant `netBalanceCents == totalLentCents - totalBorrowedCents + netSettlementDeltaCents`.
     */
    fun applyActivity(
        ledger: SharedLendingLedger,
        actorUid: String,
        entryType: String,
        amountCents: Long,
        nowMs: Long,
        entryId: String? = null
    ): SharedLendingLedger {
        val netDelta = computeNormalNetDeltaCents(
            ledger = ledger,
            actorUid = actorUid,
            entryType = entryType,
            amountCents = amountCents
        )

        val actorIsOwner = actorUid == ledger.ownerUid
        // Canonical owner-relative direction:
        // - Owner lends OR Friend borrows => owner is owed more (+amount)
        // - Owner borrows OR Friend lends => owner owes more (-amount)
        val canonicalType = when (entryType) {
            "lend" -> if (actorIsOwner) "lend" else "borrow"
            "borrow" -> if (actorIsOwner) "borrow" else "lend"
            else -> "settlement"
        }

        val newLendCount = if (canonicalType == "lend") ledger.lendCount + 1 else ledger.lendCount
        val newBorrowCount = if (canonicalType == "borrow") ledger.borrowCount + 1 else ledger.borrowCount
        val newSettledCount = if (canonicalType == "settlement") ledger.settledCount + 1 else ledger.settledCount

        val newTotalLent = if (canonicalType == "lend") ledger.totalLentCents + amountCents else ledger.totalLentCents
        val newTotalBorrowed = if (canonicalType == "borrow") ledger.totalBorrowedCents + amountCents else ledger.totalBorrowedCents
        val newNetSettlementDelta = if (canonicalType == "settlement") {
            ledger.netSettlementDeltaCents + netDelta
        } else {
            ledger.netSettlementDeltaCents
        }
        val newNetBalance = ledger.netBalanceCents + netDelta

        check(newNetBalance == newTotalLent - newTotalBorrowed + newNetSettlementDelta) {
            "Ledger aggregate invariant violation after applying $entryType."
        }

        val safeNow = maxOf(nowMs, ledger.updatedAtMs)
        val nextReminder = if (newNetBalance == 0L) {
            0L
        } else {
            safeNow + ledger.reminderIntervalDays * 86_400_000L
        }

        return ledger.copy(
            lendCount = newLendCount,
            borrowCount = newBorrowCount,
            settledCount = newSettledCount,
            totalLentCents = newTotalLent,
            totalBorrowedCents = newTotalBorrowed,
            netSettlementDeltaCents = newNetSettlementDelta,
            netBalanceCents = newNetBalance,
            entrySeq = ledger.entrySeq + 1,
            lastEntryId = entryId ?: ledger.lastEntryId,
            nextReminderAtMs = nextReminder,
            updatedAtMs = safeNow
        )
    }

    /**
     * Resolves the original entry's canonical signed `netDeltaCents`.
     * Uses the persisted `netDeltaCents` whenever present; falls back to deriving the exact sign
     * for pre-Phase-C legacy `lend`/`borrow` entries where `netDeltaCents` was not yet stored.
     */
    fun resolveOriginalNetDeltaCents(
        ledgerOwnerUid: String,
        originalEntry: LendingEntry
    ): Long {
        require(originalEntry.amountCents > 0L) { "Original entry amount must be greater than zero." }
        if (originalEntry.netDeltaCents == originalEntry.amountCents ||
            originalEntry.netDeltaCents == -originalEntry.amountCents
        ) {
            return originalEntry.netDeltaCents
        }
        val actorIsOwner = originalEntry.createdByUid == ledgerOwnerUid
        return when (originalEntry.entryType) {
            "lend" -> if (actorIsOwner) originalEntry.amountCents else -originalEntry.amountCents
            "borrow" -> if (actorIsOwner) -originalEntry.amountCents else originalEntry.amountCents
            else -> throw IllegalStateException(
                "Original settlement entry ${originalEntry.id} is missing signed netDeltaCents and cannot be safely reversed."
            )
        }
    }

    /**
     * Applies an auditable, single-use reversal of [originalEntry] by [actorUid], inverting its
     * exact signed delta (`-originalEntry.netDeltaCents`) and preserving the closed-form aggregate
     * invariant even if the ledger balance flipped sign after the original entry was recorded.
     */
    fun applyReversal(
        ledger: SharedLendingLedger,
        originalEntry: LendingEntry,
        actorUid: String,
        nowMs: Long,
        reversalEntryId: String? = null
    ): SharedLendingLedger {
        require(!ledger.isArchived) { "Archived dashboards are read-only." }
        require(originalEntry.entryType in setOf("lend", "borrow", "settlement")) {
            "Reversal entries cannot themselves be reversed."
        }
        require(actorUid == originalEntry.createdByUid || actorUid == ledger.ownerUid) {
            "Only the original entry author or ledger owner can reverse an entry."
        }
        require(originalEntry.amountCents > 0L) { "Original entry amount must be greater than zero." }

        val origDelta = resolveOriginalNetDeltaCents(ledger.ownerUid, originalEntry)
        val amt = originalEntry.amountCents
        val origActorIsOwner = originalEntry.createdByUid == ledger.ownerUid
        val origCanonicalType = when (originalEntry.entryType) {
            "lend" -> if (origActorIsOwner) "lend" else "borrow"
            "borrow" -> if (origActorIsOwner) "borrow" else "lend"
            else -> "settlement"
        }

        val newLendCount = if (origCanonicalType == "lend") ledger.lendCount - 1 else ledger.lendCount
        val newBorrowCount = if (origCanonicalType == "borrow") ledger.borrowCount - 1 else ledger.borrowCount
        val newSettledCount = if (origCanonicalType == "settlement") ledger.settledCount - 1 else ledger.settledCount

        require(newLendCount >= 0 && newBorrowCount >= 0 && newSettledCount >= 0) {
            "Reversal would cause a negative activity counter."
        }

        val newTotalLent = if (origCanonicalType == "lend") ledger.totalLentCents - amt else ledger.totalLentCents
        val newTotalBorrowed = if (origCanonicalType == "borrow") ledger.totalBorrowedCents - amt else ledger.totalBorrowedCents
        require(newTotalLent >= 0L && newTotalBorrowed >= 0L) {
            "Reversal would cause a negative cumulative total."
        }

        val newNetSettlementDelta = if (origCanonicalType == "settlement") {
            ledger.netSettlementDeltaCents - origDelta
        } else {
            ledger.netSettlementDeltaCents
        }
        val newNetBalance = ledger.netBalanceCents - origDelta

        check(newNetBalance == newTotalLent - newTotalBorrowed + newNetSettlementDelta) {
            "Ledger aggregate invariant violation after reversing entry ${originalEntry.id}."
        }

        val safeNow = maxOf(nowMs, ledger.updatedAtMs)
        val nextReminder = if (newNetBalance == 0L) {
            0L
        } else {
            safeNow + ledger.reminderIntervalDays * 86_400_000L
        }

        return ledger.copy(
            lendCount = newLendCount,
            borrowCount = newBorrowCount,
            settledCount = newSettledCount,
            reversalCount = ledger.reversalCount + 1,
            totalLentCents = newTotalLent,
            totalBorrowedCents = newTotalBorrowed,
            netSettlementDeltaCents = newNetSettlementDelta,
            netBalanceCents = newNetBalance,
            entrySeq = ledger.entrySeq + 1,
            lastEntryId = reversalEntryId ?: ledger.lastEntryId,
            nextReminderAtMs = nextReminder,
            updatedAtMs = safeNow
        )
    }

    /**
     * Replays an ordered list of [LendingEntry] records (including reversals) from zero
     * to verify canonical ledger balances and aggregate invariants.
     */
    fun reconcileFromEntries(
        baseLedger: SharedLendingLedger,
        entriesAscending: List<LendingEntry>
    ): SharedLendingLedger {
        var current = baseLedger.copy(
            lendCount = 0,
            borrowCount = 0,
            settledCount = 0,
            reversalCount = 0,
            totalLentCents = 0L,
            totalBorrowedCents = 0L,
            netSettlementDeltaCents = 0L,
            netBalanceCents = 0L,
            entrySeq = 0,
            lastEntryId = null,
            status = "active"
        )
        val entriesById = linkedMapOf<String, LendingEntry>()
        val reversedIds = hashSetOf<String>()

        entriesAscending
            .sortedWith(compareBy<LendingEntry> { it.occurredAtMs }.thenBy { it.createdAtMs })
            .forEach { entry ->
                if (entry.entryType == "reversal") {
                    val targetId = requireNotNull(entry.reversesEntryId?.takeIf { it.isNotBlank() }) {
                        "Reversal entry ${entry.id} is missing reversesEntryId."
                    }
                    require(reversedIds.add(targetId)) {
                        "Duplicate reversal detected for entry $targetId."
                    }
                    val orig = requireNotNull(entriesById[targetId]) {
                        "Original entry $targetId not found prior to reversal ${entry.id}."
                    }
                    current = applyReversal(
                        ledger = current,
                        originalEntry = orig,
                        actorUid = entry.createdByUid,
                        nowMs = entry.occurredAtMs,
                        reversalEntryId = entry.id.takeIf { it.isNotBlank() }
                    )
                } else {
                    val computedDelta = computeNormalNetDeltaCents(
                        ledger = current,
                        actorUid = entry.createdByUid,
                        entryType = entry.entryType,
                        amountCents = entry.amountCents
                    )
                    val hydratedEntry = if (entry.netDeltaCents == 0L) {
                        entry.copy(netDeltaCents = computedDelta)
                    } else {
                        entry
                    }
                    if (hydratedEntry.id.isNotBlank()) {
                        entriesById[hydratedEntry.id] = hydratedEntry
                    }
                    current = applyActivity(
                        ledger = current,
                        actorUid = entry.createdByUid,
                        entryType = entry.entryType,
                        amountCents = entry.amountCents,
                        nowMs = entry.occurredAtMs,
                        entryId = entry.id.takeIf { it.isNotBlank() }
                    )
                }
            }
        return current
    }

    /**
     * Computes directional net balance, lend/borrow counts, and counterparty labels
     * from [viewerUid]'s point of view.
     */
    fun viewerPerspective(
        ledger: SharedLendingLedger,
        viewerUid: String
    ): ViewerLedgerPerspective {
        val viewerIsOwner = viewerUid.isBlank() || viewerUid == ledger.ownerUid
        val viewerNet = if (viewerIsOwner) ledger.netBalanceCents else -ledger.netBalanceCents
        val viewerLend = if (viewerIsOwner) ledger.lendCount else ledger.borrowCount
        val viewerBorrow = if (viewerIsOwner) ledger.borrowCount else ledger.lendCount

        val counterparty = if (viewerIsOwner) {
            val joinedFriendName = ledger.memberNames.entries
                .firstOrNull { it.key != ledger.ownerUid && it.value.isNotBlank() }
                ?.value
            joinedFriendName ?: ledger.friendName.ifBlank { "Friend" }
        } else {
            ledger.memberNames[ledger.ownerUid]?.takeIf { it.isNotBlank() } ?: "Vault Owner"
        }

        val directionLabel = when {
            viewerNet > 0L -> "$counterparty owes you"
            viewerNet < 0L -> "You owe $counterparty"
            else -> "All settled up"
        }

        val detailDirectionLabel = when {
            viewerNet > 0L -> "$counterparty owes you"
            viewerNet < 0L -> "You owe $counterparty"
            else -> "Reconciled · ${LedgerFormatting.formatCents(0L, ledger.currencyCode)} Balance"
        }

        return ViewerLedgerPerspective(
            viewerNetBalanceCents = viewerNet,
            viewerLendCount = viewerLend,
            viewerBorrowCount = viewerBorrow,
            settledCount = ledger.settledCount,
            counterpartyName = counterparty,
            directionLabel = directionLabel,
            detailDirectionLabel = detailDirectionLabel
        )
    }

    /**
     * Formats an entry's badge and actor attribution string using [LendingEntry.createdByUid].
     */
    fun entryActorLabel(entry: LendingEntry, viewerUid: String): String {
        val isViewer = entry.createdByUid.isNotBlank() && entry.createdByUid == viewerUid
        val actor = if (isViewer) "You" else entry.createdByName.ifBlank { "Member" }
        return when (entry.entryType) {
            "lend" -> "$actor lent"
            "borrow" -> "$actor borrowed"
            "reversal" -> "$actor reversed"
            else -> "$actor settled"
        }
    }

    fun formatSettlementReminderMessage(
        ledger: SharedLendingLedger,
        viewerUid: String
    ): String {
        val perspective = viewerPerspective(ledger, viewerUid)
        val formattedAbs = LedgerFormatting.formatCents(abs(perspective.viewerNetBalanceCents), ledger.currencyCode)
        val direction = if (perspective.viewerNetBalanceCents > 0L) {
            "${perspective.counterpartyName} owes you $formattedAbs"
        } else {
            "You owe ${perspective.counterpartyName} $formattedAbs"
        }
        return "$direction (${perspective.viewerLendCount}x lent · ${perspective.viewerBorrowCount}x borrowed). Open Friends tab to reconcile."
    }
}
