package com.yoga.bookkeeping.notify

import com.yoga.bookkeeping.domain.Budgets
import com.yoga.bookkeeping.domain.BudgetState
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.LedgerMath
import com.yoga.bookkeeping.domain.Money
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class NotificationText(
    val title: String,
    val shortText: String,
    val longText: String,
    val publicTitle: String,
    val publicText: String,
)

object NightlyContent {
    private val dateFormatter = DateTimeFormatter.ofPattern("M月d日")

    fun reminder(
        entries: List<EntryView>,
        date: LocalDate,
        zone: ZoneId = ZoneId.systemDefault(),
    ): NotificationText {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val outstanding = LedgerMath.outstanding(entries, start, end)
        if (outstanding.isEmpty()) {
            return NotificationText(
                title = "今天的账都处理好了吗？",
                shortText = "花一分钟检查是否漏了现金等未自动采集的消费。",
                longText = buildString {
                    append("今天没有待确认或待分类的账目。\n")
                    append("请再检查一下现金、转账或没有自动捕获的消费是否已经记下。\n")
                    append("点开查看 ${date.format(dateFormatter)} 的账本并补记。")
                },
                publicTitle = "今日账目提醒",
                publicText = "解锁后查看今天的账目",
            )
        }
        val lines = outstanding.take(5).joinToString("\n") { view ->
            val entry = view.entry
            val reason = when {
                entry.status == com.yoga.bookkeeping.domain.EntryStatus.PENDING -> "待确认"
                else -> "待分类"
            }
            val name = entry.merchant.ifBlank { entry.type.label }
            "• $name · ${Money.format(entry.amountCents)} · $reason"
        }
        val more = if (outstanding.size > 5) "\n另有 ${outstanding.size - 5} 笔，点开查看全部。" else ""
        return NotificationText(
            title = "今日还有 ${outstanding.size} 笔账待处理",
            shortText = "待确认或待分类，点开逐笔处理。",
            longText = "$lines$more",
            publicTitle = "今日账目提醒",
            publicText = "解锁后查看今天还要处理的账目",
        )
    }

    fun summary(
        entries: List<EntryView>,
        date: LocalDate,
        plans: List<com.yoga.bookkeeping.domain.BudgetPlan> = emptyList(),
        overrides: List<com.yoga.bookkeeping.domain.MonthlyBudgetOverride> = emptyList(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): NotificationText {
        val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val summary = LedgerMath.summarize(entries, startInclusive = start, endExclusive = end)
        val confirmed = entries.asSequence()
            .filter {
                it.entry.status == com.yoga.bookkeeping.domain.EntryStatus.CONFIRMED &&
                    it.entry.occurredAt >= start &&
                    it.entry.occurredAt < end
            }
            .filter { it.entry.type != EntryType.TRANSFER }
            .sortedWith(compareByDescending<EntryView> { it.entry.occurredAt }.thenByDescending { it.entry.id })
            .toList()
        val spendingEntries = confirmed.filter { it.entry.type == EntryType.EXPENSE || it.entry.type == EntryType.REFUND }
        val incomeEntries = confirmed.filter { it.entry.type == EntryType.INCOME }
        val outstanding = LedgerMath.outstanding(entries, start, end)
        val pendingCount = outstanding.count {
            it.entry.status == com.yoga.bookkeeping.domain.EntryStatus.PENDING
        }
        val unclassifiedCount = outstanding.size - pendingCount
        val lines = mutableListOf<String>()
        if (spendingEntries.isEmpty()) {
            lines += "今天没有已确认消费。"
        } else {
            lines += "净支出：${Money.format(summary.netExpenseCents)}"
            lines += "原支出 ${Money.format(summary.grossExpenseCents)} · 退款 ${Money.format(summary.refundCents)}"
            val destinations = summary.categoryTotals.joinToString("；") {
                "${it.name} ${Money.format(it.netExpenseCents)}"
            }
            if (destinations.isNotBlank()) lines += "花到哪里：$destinations"
            lines += "逐笔明细："
            spendingEntries.take(40).forEach { view ->
                val entry = view.entry
                val category = view.parentCategoryName?.let { "$it / ${view.categoryName.orEmpty()}" }
                    ?: view.categoryName ?: "未分类"
                val merchant = entry.merchant.ifBlank { entry.type.label }
                lines += "• $merchant · ${entry.type.label} · $category · ${Money.format(entry.amountCents)}"
            }
            if (spendingEntries.size > 40) {
                lines += "另有 ${spendingEntries.size - 40} 笔，点开日报查看全部。"
            }
        }
        if (incomeEntries.isNotEmpty()) {
            lines += "收入（单列，不计入消费）：${Money.format(summary.incomeCents)}"
            incomeEntries.take(20).forEach { view ->
                lines += "• ${view.entry.merchant.ifBlank { "收入" }} · ${Money.format(view.entry.amountCents)}"
            }
            if (incomeEntries.size > 20) {
                lines += "另有 ${incomeEntries.size - 20} 笔收入，点开日报查看全部。"
            }
        }
        val month = YearMonth.from(date).toString()
        val budget = Budgets.forMonth(month, plans, overrides)
        val progress = LedgerMath.budgetProgress(summary = LedgerMath.summarize(
            entries,
            startInclusive = startOfMonth(date, zone),
            endExclusive = startOfMonth(date.plusMonths(1), zone),
        ), limitCents = budget.effectiveAmountCents)
        progress.limitCents?.let { limit ->
            val remaining = progress.remainingCents ?: 0
            lines += when (progress.state) {
                BudgetState.EXCEEDED ->
                    "本月额度：${Money.format(limit)}，已超支 ${Money.format(-remaining)}"
                BudgetState.REACHED ->
                    "本月额度：${Money.format(limit)}，额度已用完"
                else ->
                    "本月额度：${Money.format(limit)}，已用 ${Money.format(progress.spentCents)}，剩余 ${Money.format(remaining)}"
            }
        }
        if (pendingCount > 0) {
            lines += "另有 $pendingCount 笔待确认，尚未计入以上合计。"
        }
        if (unclassifiedCount > 0) {
            lines += "另有 $unclassifiedCount 笔已确认但待分类，已计入合计。"
        }
        val latePrefix = if (date != LocalDate.now(zone)) "${date.format(dateFormatter)} · " else ""
        return NotificationText(
            title = "${date.format(dateFormatter)}每日总结已生成",
            shortText = if (spendingEntries.isEmpty()) "今天没有已确认消费" else "今日净支出 ${Money.format(summary.netExpenseCents)}",
            longText = latePrefix + lines.joinToString("\n"),
            publicTitle = "今日总结已生成",
            publicText = "解锁后查看当天消费去向",
        )
    }

    private fun startOfMonth(date: LocalDate, zone: ZoneId): Long =
        YearMonth.from(date).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
}
