package com.yoga.bookkeeping.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BudgetRulesTest {
    @Test
    fun recurringPlansAreVersionedAndOverridesCanBeZero() {
        val plans = listOf(
            BudgetPlan("2026-10", 300_000),
            BudgetPlan("2026-12", 320_000),
            BudgetPlan("2027-02", null),
        )
        val overrides = listOf(MonthlyBudgetOverride("2027-01", 0))

        assertEquals(300_000L, Budgets.forMonth("2026-11", plans, overrides).effectiveAmountCents)
        assertEquals(320_000L, Budgets.forMonth("2026-12", plans, overrides).effectiveAmountCents)
        assertEquals(0L, Budgets.forMonth("2027-01", plans, overrides).effectiveAmountCents)
        assertTrue(Budgets.forMonth("2027-01", plans, overrides).hasOverride)
        assertNull(Budgets.forMonth("2027-02", plans, overrides).effectiveAmountCents)
        assertFalse(Budgets.forMonth("2027-02", plans, overrides).hasOverride)
    }

    @Test
    fun budgetUsesNetExpenseAndReportsExactBoundaries() {
        val spent = SpendingSummary(
            netExpenseCents = 12_000,
            grossExpenseCents = 15_000,
            refundCents = 3_000,
            incomeCents = 500_000,
            categoryTotals = emptyList(),
        )

        assertEquals(BudgetState.NOT_SET, LedgerMath.budgetProgress(spent, null).state)
        assertEquals(8_000L, LedgerMath.budgetProgress(spent, 20_000).remainingCents)
        assertEquals(BudgetState.WITHIN, LedgerMath.budgetProgress(spent, 20_000).state)
        assertEquals(BudgetState.REACHED, LedgerMath.budgetProgress(spent, 12_000).state)
        val exceeded = LedgerMath.budgetProgress(spent, 10_000)
        assertEquals(BudgetState.EXCEEDED, exceeded.state)
        assertEquals(-2_000L, exceeded.remainingCents)
    }

    @Test
    fun attentionIncludesPendingTransfersAndIncomeButNotConfirmedTransfers() {
        val entries = listOf(
            entry(1, EntryType.EXPENSE, EntryStatus.PENDING, categoryId = null),
            entry(2, EntryType.TRANSFER, EntryStatus.PENDING, categoryId = null),
            entry(3, EntryType.INCOME, EntryStatus.CONFIRMED, categoryId = null),
            entry(4, EntryType.TRANSFER, EntryStatus.CONFIRMED, categoryId = null),
            entry(5, EntryType.EXPENSE, EntryStatus.CONFIRMED, categoryId = 20),
            entry(6, EntryType.EXPENSE, EntryStatus.VOID, categoryId = null),
        )

        assertEquals(listOf(1L, 2L, 3L), LedgerMath.outstanding(entries).map { it.entry.id })
    }

    @Test
    fun quotaParserAcceptsZeroButOrdinaryMoneyStillDoesNot() {
        assertEquals(0L, Money.parseNonNegativeToCents("0"))
        assertEquals(1_205L, Money.parseNonNegativeToCents("12.05"))
        assertNull(Money.parseNonNegativeToCents("-0.01"))
        assertNull(Money.parseNonNegativeToCents("1.234"))
        assertNull(Money.parseToCents("0"))
    }

    private fun entry(
        id: Long,
        type: EntryType,
        status: EntryStatus,
        categoryId: Long?,
    ): EntryView = EntryView(
        entry = LedgerEntry(
            id = id,
            type = type,
            status = status,
            amountCents = 100,
            occurredAt = 1_000,
            channelId = 1,
            categoryId = categoryId,
            source = EntrySource.MANUAL,
        ),
        channelName = "现金",
        targetChannelName = null,
        categoryName = null,
        parentCategoryName = null,
        topCategoryId = null,
    )
}
