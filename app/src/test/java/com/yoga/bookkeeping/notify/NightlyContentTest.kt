package com.yoga.bookkeeping.notify

import com.yoga.bookkeeping.domain.BudgetPlan
import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.LedgerEntry
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NightlyContentTest {
    private val zone = ZoneOffset.UTC
    private val date = LocalDate.of(2026, 12, 15)
    private val dayStart = date.atStartOfDay(zone).toInstant().toEpochMilli()

    @Test
    fun summaryShowsConfirmedSpendingDestinationsIncomeBudgetAndPendingExclusion() {
        val entries = listOf(
            view(1, EntryType.EXPENSE, EntryStatus.CONFIRMED, 3_000, "午餐", "餐饮"),
            view(2, EntryType.REFUND, EntryStatus.CONFIRMED, 500, "午餐退款", "餐饮"),
            view(3, EntryType.INCOME, EntryStatus.CONFIRMED, 50_000, "工资", category = "工资"),
            view(4, EntryType.EXPENSE, EntryStatus.PENDING, 9_000, "超市", "购物"),
            view(5, EntryType.TRANSFER, EntryStatus.CONFIRMED, 80_000, "转账", category = null),
        )
        val text = NightlyContent.summary(
            entries = entries,
            date = date,
            plans = listOf(BudgetPlan("2026-12", 2_000)),
            zone = zone,
        )

        assertTrue(text.longText.contains("净支出：¥25.00"))
        assertTrue(text.longText.contains("餐饮 ¥25.00"))
        assertTrue(text.longText.contains("收入（单列"))
        assertTrue(text.longText.contains("已超支 ¥5.00"))
        assertTrue(text.longText, text.longText.contains("另有 1 笔待确认，尚未计入"))
        assertTrue(text.longText.contains("午餐"))
        assertFalse(text.longText.contains("¥90.00"))
        assertEquals("今日总结已生成", text.publicTitle)
        assertFalse(text.publicText.contains("25.00"))
    }

    @Test
    fun emptySummaryIsStillUsefulAndPrivateOnLockScreen() {
        val text = NightlyContent.summary(emptyList(), date, zone = zone)
        assertTrue(text.longText.contains("今天没有已确认消费"))
        assertEquals("今日总结已生成", text.publicTitle)
        assertFalse(text.publicText.contains("消费去向："))
    }

    @Test
    fun confirmedUnclassifiedSpendingIsIncludedButStillCalledOut() {
        val text = NightlyContent.summary(
            listOf(view(1, EntryType.EXPENSE, EntryStatus.CONFIRMED, 2_000, "小店", category = null)),
            date,
            zone = zone,
        )
        assertTrue(text.longText.contains("净支出：¥20.00"))
        assertTrue(text.longText.contains("1 笔已确认但待分类，已计入合计"))
        assertFalse(text.longText.contains("尚未计入以上合计"))
    }

    @Test
    fun reminderListsActionableItemsAndFallsBackToGenericCheck() {
        val actionable = NightlyContent.reminder(
            listOf(
                view(1, EntryType.EXPENSE, EntryStatus.PENDING, 1_200, "咖啡", "餐饮"),
                view(2, EntryType.INCOME, EntryStatus.CONFIRMED, 8_000, "红包", category = null),
                view(3, EntryType.TRANSFER, EntryStatus.CONFIRMED, 50_000, "转账", category = null),
            ),
            date,
            zone,
        )
        assertTrue(actionable.title.contains("2 笔"))
        assertTrue(actionable.longText.contains("待确认"))
        assertTrue(actionable.longText.contains("待分类"))
        assertFalse(actionable.longText.contains("转账"))

        val generic = NightlyContent.reminder(
            listOf(view(3, EntryType.TRANSFER, EntryStatus.CONFIRMED, 50_000, "转账", category = null)),
            date,
            zone,
        )
        assertTrue(generic.longText.contains("现金"))
        assertEquals("今日账目提醒", generic.publicTitle)
    }

    private fun view(
        id: Long,
        type: EntryType,
        status: EntryStatus,
        amount: Long,
        merchant: String,
        category: String?,
    ): EntryView = EntryView(
        entry = LedgerEntry(
            id = id,
            type = type,
            status = status,
            amountCents = amount,
            occurredAt = dayStart + 12 * 60 * 60 * 1000,
            channelId = 1,
            categoryId = category?.let { 10 + id },
            relatedEntryId = if (type == EntryType.REFUND) 1 else null,
            merchant = merchant,
            source = EntrySource.MANUAL,
        ),
        channelName = "现金",
        targetChannelName = if (type == EntryType.TRANSFER) "银行卡" else null,
        categoryName = category,
        parentCategoryName = category,
        topCategoryId = category?.let { 10L },
    )
}
