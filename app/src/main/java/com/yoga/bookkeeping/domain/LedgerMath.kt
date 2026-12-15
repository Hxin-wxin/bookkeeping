package com.yoga.bookkeeping.domain

data class CategoryTotal(
    val categoryId: Long?,
    val name: String,
    val grossExpenseCents: Long,
    val refundCents: Long,
    val netExpenseCents: Long,
    val entryCount: Int,
)

data class SpendingSummary(
    val netExpenseCents: Long,
    val grossExpenseCents: Long,
    val refundCents: Long,
    val incomeCents: Long,
    val categoryTotals: List<CategoryTotal>,
)

enum class BudgetState(val label: String) {
    NOT_SET("未设置额度"),
    WITHIN("额度内"),
    REACHED("额度已用完"),
    EXCEEDED("已超支"),
}

data class BudgetProgress(
    val limitCents: Long?,
    val spentCents: Long,
    val remainingCents: Long?,
    val state: BudgetState,
)

object LedgerMath {
    /**
     * Only confirmed records count. Transfers and pending records are excluded.
     * A refund contributes negatively to the category it belongs to.
     */
    fun summarize(
        entries: List<EntryView>,
        channelFilterId: Long? = null,
        startInclusive: Long? = null,
        endExclusive: Long? = null,
    ): SpendingSummary {
        val relevant = entries.asSequence()
            .filter { it.entry.status == EntryStatus.CONFIRMED }
            .filter { channelFilterId == null || it.entry.channelId == channelFilterId }
            .filter { startInclusive == null || it.entry.occurredAt >= startInclusive }
            .filter { endExclusive == null || it.entry.occurredAt < endExclusive }
            .toList()

        var income = 0L
        var grossExpense = 0L
        var linkedRefunds = 0L
        val categories = linkedMapOf<Long?, MutableCategory>()
        val confirmedIds = relevant.mapTo(mutableSetOf()) { it.entry.id }
        for (view in relevant) {
            val entry = view.entry
            when (entry.type) {
                EntryType.INCOME -> income += entry.amountCents
                EntryType.TRANSFER -> Unit
                EntryType.EXPENSE -> {
                    val bucket = categories.getOrPut(view.topCategoryId) {
                        MutableCategory(
                            view.topCategoryId,
                            view.parentCategoryName ?: view.categoryName ?: "未分类",
                        )
                    }
                    bucket.gross += entry.amountCents
                    grossExpense += entry.amountCents
                    bucket.count++
                }
                EntryType.REFUND -> {
                    // An unlinked refund must not silently reduce an unrelated purchase.
                    if (entry.relatedEntryId !in confirmedIds) continue
                    val bucket = categories.getOrPut(view.topCategoryId) {
                        MutableCategory(
                            view.topCategoryId,
                            view.parentCategoryName ?: view.categoryName ?: "未分类",
                        )
                    }
                    bucket.refunds += entry.amountCents
                    linkedRefunds += entry.amountCents
                    bucket.count++
                }
            }
        }
        val totals = categories.values
            .map {
                CategoryTotal(
                    categoryId = it.categoryId,
                    name = it.name,
                    grossExpenseCents = it.gross,
                    refundCents = it.refunds,
                    netExpenseCents = it.gross - it.refunds,
                    entryCount = it.count,
                )
            }
            .sortedWith(compareBy<CategoryTotal> { it.netExpenseCents < 0 }.thenByDescending { it.netExpenseCents })
        return SpendingSummary(
            netExpenseCents = grossExpense - linkedRefunds,
            grossExpenseCents = grossExpense,
            refundCents = linkedRefunds,
            incomeCents = income,
            categoryTotals = totals,
        )
    }

    /**
     * A transaction needs attention when it is pending, or when it is a confirmed
     * non-transfer without a category. Transfers intentionally need no category.
     */
    fun needsAttention(entry: LedgerEntry): Boolean =
        entry.status == EntryStatus.PENDING ||
            (
                entry.status == EntryStatus.CONFIRMED &&
                    entry.type != EntryType.TRANSFER &&
                    entry.categoryId == null
                )

    fun outstanding(
        entries: List<EntryView>,
        startInclusive: Long? = null,
        endExclusive: Long? = null,
    ): List<EntryView> = entries.filter { view ->
        val entry = view.entry
        needsAttention(entry) &&
            (startInclusive == null || entry.occurredAt >= startInclusive) &&
            (endExclusive == null || entry.occurredAt < endExclusive)
    }

    fun budgetProgress(summary: SpendingSummary, limitCents: Long?): BudgetProgress {
        if (limitCents == null) {
            return BudgetProgress(
                limitCents = null,
                spentCents = summary.netExpenseCents,
                remainingCents = null,
                state = BudgetState.NOT_SET,
            )
        }
        require(limitCents >= 0) { "月度额度不能为负数" }
        val remaining = limitCents - summary.netExpenseCents
        val state = when {
            remaining < 0 -> BudgetState.EXCEEDED
            remaining == 0L -> BudgetState.REACHED
            else -> BudgetState.WITHIN
        }
        return BudgetProgress(
            limitCents = limitCents,
            spentCents = summary.netExpenseCents,
            remainingCents = remaining,
            state = state,
        )
    }

    private data class MutableCategory(
        val categoryId: Long?,
        val name: String,
        var gross: Long = 0,
        var refunds: Long = 0,
        var count: Int = 0,
    )
}

object Budgets {
    fun forMonth(
        month: String,
        plans: List<BudgetPlan>,
        overrides: List<MonthlyBudgetOverride>,
    ): MonthBudget {
        val recurring = plans
            .asSequence()
            .filter { it.effectiveMonth <= month }
            .maxByOrNull { it.effectiveMonth }
            ?.amountCents
        val override = overrides.firstOrNull { it.month == month }?.amountCents
        return MonthBudget(
            month = month,
            recurringAmountCents = recurring,
            overrideAmountCents = override,
            effectiveAmountCents = override ?: recurring,
            hasOverride = override != null,
        )
    }
}
