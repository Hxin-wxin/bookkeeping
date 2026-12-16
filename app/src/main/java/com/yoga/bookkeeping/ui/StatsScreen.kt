package com.yoga.bookkeeping.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yoga.bookkeeping.domain.Budgets
import com.yoga.bookkeeping.domain.CategoryTotal
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.LedgerMath
import com.yoga.bookkeeping.domain.Money
import com.yoga.bookkeeping.domain.SpendingSummary
import com.yoga.bookkeeping.ui.components.EmptyState
import com.yoga.bookkeeping.ui.components.EntryCard
import com.yoga.bookkeeping.ui.components.LedgerTopBar
import com.yoga.bookkeeping.ui.components.NoticeBanner
import com.yoga.bookkeeping.ui.components.NoticeTone
import com.yoga.bookkeeping.ui.theme.Dimens
import com.yoga.bookkeeping.ui.theme.LedgerTheme
import com.yoga.bookkeeping.ui.theme.Motion
import com.yoga.bookkeeping.ui.theme.tabularNumbers
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import kotlin.math.abs

data class DailyReportPreset(val date: LocalDate, val nonce: Long)

private enum class ReportMode { MONTHLY, DAILY }

/**
 * 统计页。月度与日报改成同一页内的两种视图，切换时整块内容做方向性位移，
 * 而不是像改造前那样 `if / else` 直接替换、界面闪一下。
 */
@Composable
fun StatsScreen(
    state: UiState,
    dailyPreset: DailyReportPreset?,
    onEditEntry: (EntryView) -> Unit,
    onOpenPending: (LocalDate) -> Unit,
    onOpenBudget: (YearMonth) -> Unit,
) {
    var mode by remember { mutableStateOf(if (dailyPreset == null) ReportMode.MONTHLY else ReportMode.DAILY) }
    var month by remember { mutableStateOf(YearMonth.now()) }
    var day by remember { mutableStateOf(dailyPreset?.date ?: LocalDate.now()) }
    var channelId by remember { mutableStateOf<Long?>(null) }
    var detailCategoryId by remember { mutableStateOf<Long?>(null) }
    var detailOpen by remember { mutableStateOf(false) }

    LaunchedEffect(dailyPreset?.nonce) {
        val preset = dailyPreset ?: return@LaunchedEffect
        mode = ReportMode.DAILY
        day = preset.date
    }

    Column(Modifier.fillMaxWidth()) {
        LedgerTopBar(
            title = "统计",
            subtitle = if (mode == ReportMode.MONTHLY) "月度看趋势" else "日报跟随账本实时更新",
        )
        ModeSwitch(mode = mode, onChange = { mode = it })

        AnimatedContent(
            targetState = mode,
            modifier = Modifier.fillMaxWidth().weight(1f),
            transitionSpec = {
                val direction = if (targetState.ordinal > initialState.ordinal) 1 else -1
                (
                    slideInHorizontally(tween(Motion.Medium)) { width -> direction * width / 10 } +
                        fadeIn(tween(Motion.Medium))
                    ).togetherWith(
                    slideOutHorizontally(tween(Motion.Short)) { width -> -direction * width / 10 } +
                        fadeOut(tween(Motion.Instant)),
                )
            },
            label = "reportMode",
        ) { current ->
            when (current) {
                ReportMode.MONTHLY -> MonthlyView(
                    state = state,
                    month = month,
                    onMonthChange = { month = it },
                    channelId = channelId,
                    onChannelChange = { channelId = it },
                    onOpenBudget = onOpenBudget,
                    onOpenDetail = { categoryId ->
                        detailCategoryId = categoryId
                        detailOpen = true
                    },
                )
                ReportMode.DAILY -> DailyView(
                    state = state,
                    day = day,
                    onDayChange = { day = it },
                    onEditEntry = onEditEntry,
                    onOpenPending = onOpenPending,
                    onOpenBudget = onOpenBudget,
                )
            }
        }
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModeSwitch(mode: ReportMode, onChange: (ReportMode) -> Unit) {
    SingleChoiceSegmentedButtonRow(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = Dimens.Gutter, vertical = Dimens.Small),
    ) {
        SegmentedButton(
            selected = mode == ReportMode.MONTHLY,
            onClick = { onChange(ReportMode.MONTHLY) },
            shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
        ) { Text("月度") }
        SegmentedButton(
            selected = mode == ReportMode.DAILY,
            onClick = { onChange(ReportMode.DAILY) },
            shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
        ) { Text("日报") }
    }
}

// ---------------------------------------------------------------- 月度

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthlyView(
    state: UiState,
    month: YearMonth,
    onMonthChange: (YearMonth) -> Unit,
    channelId: Long?,
    onChannelChange: (Long?) -> Unit,
    onOpenBudget: (YearMonth) -> Unit,
    onOpenDetail: (Long?) -> Unit,
) {
    val summary = LedgerMath.summarize(
        state.entries,
        channelId,
        monthStart(month),
        monthEndExclusive(month),
    )
    val budget = Budgets.forMonth(month.toString(), state.budgetPlans, state.budgetOverrides)
    val maxAbsolute = summary.categoryTotals.maxOfOrNull { abs(it.netExpenseCents) }?.coerceAtLeast(1) ?: 1

    LazyColumn(
        contentPadding = PaddingValues(
            start = Dimens.Gutter,
            end = Dimens.Gutter,
            bottom = Dimens.ListBottomInset,
        ),
        verticalArrangement = Arrangement.spacedBy(Dimens.Item),
        modifier = Modifier.fillMaxWidth(),
    ) {
        item {
            PeriodSwitcher(
                label = formatMonth(month),
                onPrevious = { onMonthChange(month.minusMonths(1)) },
                onNext = { onMonthChange(month.plusMonths(1)) },
                onReset = if (month != YearMonth.now()) {
                    { onMonthChange(YearMonth.now()) }
                } else {
                    null
                },
            )
        }
        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Dimens.Small),
                verticalArrangement = Arrangement.spacedBy(Dimens.Small),
                modifier = Modifier.fillMaxWidth(),
            ) {
                FilterChip(channelId == null, { onChannelChange(null) }, { Text("全部渠道") })
                state.channels.filter { it.active }.forEach { channel ->
                    FilterChip(
                        selected = channelId == channel.id,
                        onClick = { onChannelChange(channel.id) },
                        label = { Text(channel.name) },
                    )
                }
            }
        }
        item { SummaryCard(summary) }
        item { MonthBudgetCard(month, budget, summary) { onOpenBudget(month) } }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenDetail(null) }
                    .padding(top = Dimens.Small, bottom = Dimens.Tight),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("分类净支出", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                Text(
                    "查看原支出与退款",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (summary.categoryTotals.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Outlined.Inbox,
                    title = "这个月还没有已确认的支出",
                    description = "待确认的记录不会提前算进合计。",
                )
            }
        } else {
            items(summary.categoryTotals, key = { it.categoryId?.toString() ?: "uncategorized" }) { total ->
                CategoryBar(
                    total = total,
                    maxAbsolute = maxAbsolute,
                    onClick = if (total.categoryId != null) {
                        { onOpenDetail(total.categoryId) }
                    } else {
                        null
                    },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 日报

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DailyView(
    state: UiState,
    day: LocalDate,
    onDayChange: (LocalDate) -> Unit,
    onEditEntry: (EntryView) -> Unit,
    onOpenPending: (LocalDate) -> Unit,
    onOpenBudget: (YearMonth) -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    val dayStart = day.startEpoch()
    val dayEnd = day.endExclusiveEpoch()
    val summary = LedgerMath.summarize(state.entries, startInclusive = dayStart, endExclusive = dayEnd)
    val dayMonth = YearMonth.from(day)
    val dayBudget = Budgets.forMonth(dayMonth.toString(), state.budgetPlans, state.budgetOverrides)
    val monthSummary = LedgerMath.summarize(
        state.entries,
        startInclusive = monthStart(dayMonth),
        endExclusive = monthEndExclusive(dayMonth),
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
    val dailyMax = summary.categoryTotals.maxOfOrNull { abs(it.netExpenseCents) }?.coerceAtLeast(1) ?: 1

    LazyColumn(
        contentPadding = PaddingValues(
            start = Dimens.Gutter,
            end = Dimens.Gutter,
            bottom = Dimens.ListBottomInset,
        ),
        verticalArrangement = Arrangement.spacedBy(Dimens.Item),
        modifier = Modifier.fillMaxWidth(),
    ) {
        item {
            PeriodSwitcher(
                label = formatDayLabel(day),
                onPrevious = { onDayChange(day.minusDays(1)) },
                onNext = { onDayChange(day.plusDays(1)) },
                onReset = if (day != LocalDate.now()) {
                    { onDayChange(LocalDate.now()) }
                } else {
                    null
                },
                onLabelClick = { showPicker = true },
            )
        }
        item { SummaryCard(summary) }
        item { MonthBudgetCard(dayMonth, dayBudget, monthSummary) { onOpenBudget(dayMonth) } }

        item {
            Text(
                "花到哪里",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = Dimens.Small),
            )
        }
        if (summary.categoryTotals.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Outlined.Inbox,
                    title = "当天没有已确认的支出",
                    description = "退款会抵减对应分类，未关联原支出的退款不计入。",
                )
            }
        } else {
            items(summary.categoryTotals, key = { "day-cat-${it.categoryId}" }) { total ->
                CategoryBar(
                    total = total,
                    maxAbsolute = dailyMax,
                    onClick = null,
                    modifier = Modifier.animateItem(),
                )
            }
        }

        if (outstanding.isNotEmpty()) {
            item {
                NoticeBanner(
                    title = when {
                        pendingCount > 0 && unclassifiedCount > 0 -> "还有 ${outstanding.size} 笔账目待处理"
                        pendingCount > 0 -> "$pendingCount 笔待确认，尚未计入"
                        else -> "$unclassifiedCount 笔已确认，等待分类"
                    },
                    message = when {
                        pendingCount > 0 && unclassifiedCount > 0 ->
                            "$pendingCount 笔待确认尚未计入；$unclassifiedCount 笔已确认但待分类，已计入合计。"
                        pendingCount > 0 -> "$pendingCount 笔待确认，尚未计入合计。"
                        else -> "$unclassifiedCount 笔已确认但待分类，已计入合计。"
                    },
                    icon = Icons.Outlined.Inbox,
                    tone = NoticeTone.Caution,
                    onClick = { onOpenPending(day) },
                )
            }
        }

        item {
            Text(
                "逐笔明细",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(top = Dimens.Small),
            )
        }
        if (daySpending.isEmpty()) {
            item {
                EmptyState(
                    icon = Icons.Outlined.Inbox,
                    title = "没有已确认的支出或退款",
                    description = "待确认的记录确认后才会出现在这里。",
                )
            }
        } else {
            items(daySpending, key = { "day-spending-${it.entry.id}" }) { view ->
                EntryCard(
                    view = view,
                    onClick = { onEditEntry(view) },
                    modifier = Modifier.animateItem(),
                )
            }
        }

        if (dayIncome.isNotEmpty()) {
            item {
                Column(Modifier.padding(top = Dimens.Small)) {
                    Text("收入（单列）", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "收入不计入消费与额度。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(dayIncome, key = { "day-income-${it.entry.id}" }) { view ->
                EntryCard(
                    view = view,
                    onClick = { onEditEntry(view) },
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }

    if (showPicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = day.toPickerMillis())
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { onDayChange(it.toLocalDate()) }
                    showPicker = false
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { showPicker = false }) { Text("取消") }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

// ---------------------------------------------------------------- 公共部件

@Composable
private fun PeriodSwitcher(
    label: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onReset: (() -> Unit)?,
    onLabelClick: (() -> Unit)? = null,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious) {
            Icon(Icons.Default.ChevronLeft, "上一个", modifier = Modifier.height(20.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .padding(horizontal = Dimens.Tight)
                .then(if (onLabelClick != null) Modifier.clickable(onClick = onLabelClick) else Modifier),
        )
        if (onLabelClick != null) {
            Icon(
                Icons.Default.CalendarMonth,
                contentDescription = "选择日期",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.height(16.dp),
            )
        }
        IconButton(onClick = onNext) {
            Icon(Icons.Default.ChevronRight, "下一个", modifier = Modifier.height(20.dp))
        }
        Spacer(Modifier.weight(1f))
        if (onReset != null) {
            TextButton(onClick = onReset) { Text("回到现在") }
        }
    }
}

@Composable
private fun SummaryCard(summary: SpendingSummary) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(
            Modifier.padding(Dimens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.Small),
        ) {
            Text("净支出", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            AnimatedContent(
                targetState = summary.netExpenseCents,
                transitionSpec = {
                    fadeIn(tween(Motion.Medium)).togetherWith(fadeOut(tween(Motion.Instant)))
                },
                label = "statsNet",
            ) { net ->
                Text(
                    text = Money.format(net),
                    style = MaterialTheme.typography.displaySmall.tabularNumbers(),
                    fontWeight = FontWeight.Bold,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dimens.Item)) {
                Metric("原支出", Money.format(summary.grossExpenseCents), Modifier.weight(1f))
                Metric("退款", Money.format(summary.refundCents), Modifier.weight(1f))
                Metric(
                    "收入",
                    Money.format(summary.incomeCents),
                    Modifier.weight(1f),
                    color = LedgerTheme.colors.income,
                )
            }
        }
    }
}

@Composable
private fun Metric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    color: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
) {
    Column(modifier) {
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
            fontWeight = FontWeight.Medium,
            color = color,
            maxLines = 1,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun CategoryBar(
    total: CategoryTotal,
    maxAbsolute: Long,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(total.categoryId) { appeared = true }
    val target = (abs(total.netExpenseCents).toFloat() / maxAbsolute.toFloat()).coerceIn(0.02f, 1f)
    val fraction by animateFloatAsState(
        targetValue = if (appeared) target else 0f,
        animationSpec = tween(Motion.Long),
        label = "categoryBar",
    )
    val negative = total.netExpenseCents < 0

    Column(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = Dimens.Small),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                total.name,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            Text(
                Money.format(total.netExpenseCents),
                fontWeight = FontWeight.SemiBold,
                style = MaterialTheme.typography.bodyMedium.tabularNumbers(),
                color = if (negative) LedgerTheme.colors.refund else MaterialTheme.colorScheme.onSurface,
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(Dimens.ChartBar)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceVariant),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(Dimens.ChartBar)
                    .clip(RoundedCornerShape(50))
                    .background(if (negative) LedgerTheme.colors.refund else MaterialTheme.colorScheme.primary),
            )
        }
        Text(
            "原支出 ${Money.format(total.grossExpenseCents)} · 退款 ${Money.format(total.refundCents)} · ${total.entryCount} 条",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun LocalDate.toPickerMillis(): Long = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun Long.toLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()