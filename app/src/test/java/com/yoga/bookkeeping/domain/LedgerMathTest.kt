package com.yoga.bookkeeping.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class LedgerMathTest {
    @Test
    fun netExpenseIncludesRefundsAndExcludesPendingTransferAndIncome() {
        val views = listOf(
            view(1, EntryType.EXPENSE, EntryStatus.CONFIRMED, 10_000, topCategory = 1, category = 11, parent = "餐饮"),
            view(2, EntryType.EXPENSE, EntryStatus.CONFIRMED, 2_000, topCategory = 1, category = 12, parent = "餐饮"),
            view(
                3,
                EntryType.REFUND,
                EntryStatus.CONFIRMED,
                3_000,
                topCategory = 1,
                category = 11,
                parent = "餐饮",
                relatedEntryId = 1,
            ),
            view(4, EntryType.EXPENSE, EntryStatus.PENDING, 9_999, topCategory = 1, category = 11, parent = "餐饮"),
            view(5, EntryType.TRANSFER, EntryStatus.CONFIRMED, 50_000, topCategory = null, category = null),
            view(6, EntryType.INCOME, EntryStatus.CONFIRMED, 80_000, topCategory = null, category = null),
            view(7, EntryType.EXPENSE, EntryStatus.CONFIRMED, 500, topCategory = null, category = null),
        )
        val summary = LedgerMath.summarize(views)

        assertEquals(9_500L, summary.netExpenseCents)
        assertEquals(12_500L, summary.grossExpenseCents)
        assertEquals(3_000L, summary.refundCents)
        assertEquals(80_000L, summary.incomeCents)
        assertEquals(2, summary.categoryTotals.size)
        val food = summary.categoryTotals.first { it.categoryId == 1L }
        assertEquals(12_000L, food.grossExpenseCents)
        assertEquals(3_000L, food.refundCents)
        assertEquals(9_000L, food.netExpenseCents)
        assertEquals(3, food.entryCount)
        val uncategorized = summary.categoryTotals.first { it.categoryId == null }
        assertEquals("未分类", uncategorized.name)
        assertEquals(500L, uncategorized.netExpenseCents)
    }

    @Test
    fun linkedRefundReducesOnlyItsOwnExpense() {
        val summary = LedgerMath.summarize(
            listOf(
                view(10, EntryType.EXPENSE, EntryStatus.CONFIRMED, 4_000, topCategory = 1, category = 11, parent = "购物"),
                view(
                    11,
                    EntryType.REFUND,
                    EntryStatus.CONFIRMED,
                    2_500,
                    topCategory = 1,
                    category = 11,
                    parent = "购物",
                    relatedEntryId = 10,
                ),
            ),
        )
        assertEquals(1_500L, summary.netExpenseCents)
        assertEquals(1_500L, summary.categoryTotals.single().netExpenseCents)
    }

    @Test
    fun unlinkedRefundCannotReduceUnrelatedSpending() {
        val summary = LedgerMath.summarize(
            listOf(
                view(1, EntryType.EXPENSE, EntryStatus.CONFIRMED, 4_000),
                view(2, EntryType.REFUND, EntryStatus.CONFIRMED, 2_500),
            ),
        )
        assertEquals(4_000L, summary.netExpenseCents)
        assertEquals(0L, summary.refundCents)
    }

    @Test
    fun optionalFiltersUseOccurrenceTimeAndChannel() {
        val views = listOf(
            view(1, EntryType.EXPENSE, EntryStatus.CONFIRMED, 100, occurredAt = 100, channelId = 1),
            view(2, EntryType.EXPENSE, EntryStatus.CONFIRMED, 200, occurredAt = 200, channelId = 2),
            view(3, EntryType.EXPENSE, EntryStatus.CONFIRMED, 400, occurredAt = 300, channelId = 1),
        )
        val summary = LedgerMath.summarize(
            views,
            channelFilterId = 1,
            startInclusive = 150,
            endExclusive = 350,
        )
        assertEquals(400L, summary.netExpenseCents)
    }

    private fun view(
        id: Long,
        type: EntryType,
        status: EntryStatus,
        amount: Long,
        occurredAt: Long = 1_000,
        channelId: Long = 1,
        topCategory: Long? = null,
        category: Long? = null,
        parent: String? = null,
        relatedEntryId: Long? = null,
    ): EntryView = EntryView(
        entry = LedgerEntry(
            id = id,
            type = type,
            status = status,
            amountCents = amount,
            occurredAt = occurredAt,
            channelId = channelId,
            categoryId = category,
            relatedEntryId = relatedEntryId,
            source = EntrySource.MANUAL,
        ),
        channelName = "测试渠道",
        targetChannelName = null,
        categoryName = parent?.let { "$it 子类" },
        parentCategoryName = parent,
        topCategoryId = topCategory,
    )
}
