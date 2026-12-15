package com.yoga.bookkeeping.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yoga.bookkeeping.domain.Budgets
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.LedgerMath
import com.yoga.bookkeeping.domain.Money
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs

data class DailyReportPreset(val date: LocalDate, val nonce: Long)

private enum class ReportMode { MONTHLY, DAILY }

@Composable
fun StatsScreen(
    state: UiState,
    dailyPreset: DailyReportPreset?,
    onEditEntry: (EntryView) -> Unit,
    onOpenPending: (LocalDate) -> Unit,
    onOpenBudget: (YearMonth) -> Unit,
) {
    key(dailyPreset?.nonce ?: 0L) {
        var mode by remember {
            mutableStateOf(if (dailyPreset == null) ReportMode.MONTHLY else ReportMode.DAILY)
        }
        var month by remember { mutableStateOf(YearMonth.now()) }
        var day by remember { mutableStateOf(dailyPreset?.date ?: LocalDate.now()) }
        var channelId by remember { mutableStateOf<Long?>(null) }
        var detailCategoryId by remember { mutableStateOf<Long?>(null) }
        var detailOpen by remember { mutableStateOf(false) }

        val monthStart = monthStart(month)
        val monthEnd = monthEndExclusive(month)
        val monthSummary = LedgerMath.summarize(state.entries, channelId, monthStart, monthEnd)
        val monthBudget = Budgets.forMonth(month.toString(), state.budgetPlans, state.budgetOverrides)
        val maxAbsolute = monthSummary.categoryTotals.maxOfOrNull { abs(it.netExpenseCents) }?.coerceAtLeast(1) ?: 1

        val dayStart = day.startEpoch()
        val dayEnd = day.endExclusiveEpoch()
        val daySummary = LedgerMath.summarize(state.entries, startInclusive = dayStart, endExclusive = dayEnd)
        val dayBudget = Budgets.forMonth(
            YearMonth.from(day).toString(),
            state.budgetPlans,
            state.budgetOverrides,
        )
        val daySpending = state.entries.filter {
            val entry = it.entry
            entry.status == EntryStatus.CONFIRMED &&
                entry.occurredAt in dayStart until dayEnd &&
                (entry.type == EntryType.EXPENSE || entry.type == EntryType.REFUND)
        }.sortedWith(compareByDescending<EntryView> { it.entry.occurredAt }.thenByDescending { it.entry.id })
        val dayIncome = state.entries.filter {
            val entry = it.entry
            entry.status == EntryStatus.CONFIRMED &&
                entry.occurredAt in dayStart until dayEnd &&
                entry.type == EntryType.INCOME
        }.sortedWith(compareByDescending<EntryView> { it.entry.occurredAt }.thenByDescending { it.entry.id })
        val outstanding = LedgerMath.outstanding(state.entries, dayStart, dayEnd)
        val pendingCount = outstanding.count { it.entry.status == EntryStatus.PENDING }
        val unclassifiedCount = outstanding.size - pendingCount

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            item {
                Text("统计", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("月度看趋势；日报是随账本实时更新的当天结果。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(mode == ReportMode.MONTHLY, { mode = ReportMode.MONTHLY }, { Text("月度") })
                    FilterChip(mode == ReportMode.DAILY, { mode = ReportMode.DAILY }, { Text("日报") })
                }
            }

            if (mode == ReportMode.MONTHLY) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { month = month.minusMonths(1) }) {
                            Icon(Icons.Default.ChevronLeft, "上个月")
                        }
                        Text(formatMonth(month), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        IconButton(onClick = { month = month.plusMonths(1) }) {
                            Icon(Icons.Default.ChevronRight, "下个月")
                        }
                    }
                }
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    ) {
                        FilterChip(channelId == null, { channelId = null }, { Text("全部渠道") })
                        state.channels.filter { it.active }.forEach { channel ->
                            FilterChip(
                                selected = channelId == channel.id,
                                onClick = { channelId = channel.id },
                                label = { Text(channel.name) },
                            )
                        }
                    }
                }
                item {
                    SummaryCard(monthSummary)
                }
                item {
                    MonthBudgetCard(month, monthBudget, monthSummary) { onOpenBudget(month) }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { detailCategoryId = null; detailOpen = true }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("分类净支出", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        Text("点开查看原支出与退款")
                    }
                }
                if (monthSummary.categoryTotals.isEmpty()) {
                    item {
                        Text(
                            "这个月还没有已确认的支出或退款。待确认记录不会提前算进来。",
                            modifier = Modifier.padding(vertical = 24.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    monthSummary.categoryTotals.forEach { total ->
                        item(key = total.categoryId?.toString() ?: "uncategorized") {
                            CategoryBar(
                                name = total.name,
                                net = total.netExpenseCents,
                                gross = total.grossExpenseCents,
                                refund = total.refundCents,
                                count = total.entryCount,
                                maxAbsolute = maxAbsolute,
                                onClick = { detailCategoryId = total.categoryId; detailOpen = true },
                            )
                        }
                    }
                }
            } else {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { day = day.minusDays(1) }) {
                            Icon(Icons.Default.ChevronLeft, "前一天")
                        }
                        Text(
                            "${day.year}年${day.monthValue}月${day.dayOfMonth}日",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        IconButton(onClick = { day = day.plusDays(1) }) {
                            Icon(Icons.Default.ChevronRight, "后一天")
                        }
                    }
                }
                item { SummaryCard(daySummary) }
                item {
                    MonthBudgetCard(YearMonth.from(day), dayBudget, LedgerMath.summarize(
                        state.entries,
                        startInclusive = monthStart(YearMonth.from(day)),
                        endExclusive = monthEndExclusive(YearMonth.from(day)),
                    )) { onOpenBudget(YearMonth.from(day)) }
                }
                item {
                    Text("花到哪里", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                if (daySummary.categoryTotals.isEmpty()) {
                    item {
                        Text(
                            "当天没有已确认的支出或退款。",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    }
                } else {
                    val dailyMax = daySummary.categoryTotals.maxOfOrNull { abs(it.netExpenseCents) }?.coerceAtLeast(1) ?: 1
                    daySummary.categoryTotals.forEach { total ->
                        item {
                            CategoryBar(
                                name = total.name,
                                net = total.netExpenseCents,
                                gross = total.grossExpenseCents,
                                refund = total.refundCents,
                                count = total.entryCount,
                                maxAbsolute = dailyMax,
                                onClick = null,
                            )
                        }
                    }
                }
                if (outstanding.isNotEmpty()) {
                    item {
                        Card(
                            onClick = { onOpenPending(day) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    when {
                                        pendingCount > 0 && unclassifiedCount > 0 -> "还有 ${outstanding.size} 笔账目待处理"
                                        pendingCount > 0 -> "$pendingCount 笔待确认，尚未计入"
                                        else -> "$unclassifiedCount 笔已确认，等待分类"
                                    },
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    when {
                                        pendingCount > 0 && unclassifiedCount > 0 ->
                                            "$pendingCount 笔待确认尚未计入；$unclassifiedCount 笔已确认但待分类，已计入合计。"
                                        pendingCount > 0 -> "$pendingCount 笔待确认，尚未计入合计。"
                                        else -> "$unclassifiedCount 笔已确认但待分类，已计入合计。"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
                item {
                    Text("逐笔明细", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                if (daySpending.isEmpty()) {
                    item {
                        Text("没有已确认的支出或退款。", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    daySpending.forEach { view ->
                        item(key = "day-spending-${view.entry.id}") {
                            EntryCard(view, onClick = { onEditEntry(view) })
                        }
                    }
                }
                if (dayIncome.isNotEmpty()) {
                    item {
                        Text("收入（单列）", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text("收入不计入消费与额度。", style = MaterialTheme.typography.bodySmall)
                    }
                    dayIncome.forEach { view ->
                        item(key = "day-income-${view.entry.id}") {
                            EntryCard(view, onClick = { onEditEntry(view) })
                        }
                    }
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }

        if (detailOpen && mode == ReportMode.MONTHLY) {
            CategoryDetailDialog(
                categoryId = detailCategoryId,
                month = month,
                channelId = channelId,
                state = state,
                onDismiss = { detailOpen = false },
            )
        }
    }
}

@Composable
private fun SummaryCard(summary: com.yoga.bookkeeping.domain.SpendingSummary) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("净支出", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                Money.format(summary.netExpenseCents),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
            )
            Text("原支出 ${Money.format(summary.grossExpenseCents)} − 退款 ${Money.format(summary.refundCents)}")
            Text("收入 ${Money.format(summary.incomeCents)} · 转账不计入")
        }
    }
}

@Composable
private fun CategoryBar(
    name: String,
    net: Long,
    gross: Long,
    refund: Long,
    count: Int,
    maxAbsolute: Long,
    onClick: (() -> Unit)?,
) {
    Column(
        Modifier.fillMaxWidth().then(
            if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        ).padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Text(Money.format(net), fontWeight = FontWeight.Bold)
        }
        Box(
            Modifier.fillMaxWidth().height(9.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            val fraction = (abs(net).toFloat() / maxAbsolute.toFloat()).coerceIn(0.03f, 1f)
            Box(
                Modifier.fillMaxWidth(fraction)
                    .height(9.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (net < 0) Color(0xFFC26A00) else MaterialTheme.colorScheme.primary),
            )
        }
        Text(
            "原支出 ${Money.format(gross)} · 退款 ${Money.format(refund)} · $count 条",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
