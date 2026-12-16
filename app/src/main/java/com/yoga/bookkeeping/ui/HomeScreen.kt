package com.yoga.bookkeeping.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yoga.bookkeeping.domain.Budgets
import com.yoga.bookkeeping.domain.BudgetState
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.LedgerMath
import com.yoga.bookkeeping.domain.Money
import com.yoga.bookkeeping.domain.MonthBudget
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
import java.time.LocalDate
import java.time.YearMonth

@Composable
fun HomeScreen(
    state: UiState,
    month: YearMonth,
    onMonthChange: (YearMonth) -> Unit,
    notificationAccessGranted: Boolean,
    onOpenLedger: (EntryStatus?, Boolean) -> Unit,
    onEditEntry: (EntryView) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenBudget: (YearMonth) -> Unit,
    onAddEntry: () -> Unit,
) {
    val start = monthStart(month)
    val end = monthEndExclusive(month)
    val summary = LedgerMath.summarize(state.entries, startInclusive = start, endExclusive = end)
    val budget = Budgets.forMonth(month.toString(), state.budgetPlans, state.budgetOverrides)
    val monthEntries = state.entries
        .filter {
            it.entry.status != EntryStatus.VOID &&
                it.entry.occurredAt >= start &&
                it.entry.occurredAt < end
        }
        .sortedWith(compareByDescending<EntryView> { it.entry.occurredAt }.thenByDescending { it.entry.id })

    val pending = state.entries.count { it.entry.status == EntryStatus.PENDING }
    val uncategorized = state.entries.count {
        it.entry.status == EntryStatus.CONFIRMED &&
            it.entry.categoryId == null &&
            it.entry.type != EntryType.TRANSFER
    }
    val activeEntries = state.entries.filter { it.entry.status != EntryStatus.VOID }
    val backupBaseline = state.lastBackupAt ?: activeEntries.minOfOrNull { it.entry.createdAt }
    val backupDue = backupBaseline != null &&
        state.backupReminderEnabled &&
        System.currentTimeMillis() - backupBaseline >= state.backupReminderDays * 24L * 60 * 60 * 1000

    Column(Modifier.fillMaxWidth()) {
        LedgerTopBar(
            title = "记账本",
            subtitle = "先核对，再相信合计",
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(
                start = Dimens.Gutter,
                end = Dimens.Gutter,
                top = Dimens.Tight,
                bottom = Dimens.ListBottomInset,
            ),
            verticalArrangement = Arrangement.spacedBy(Dimens.Item),
        ) {
            item {
                MonthSwitcher(month = month, onMonthChange = onMonthChange)
            }
            item {
                HeroSummaryCard(
                    summary = summary,
                    budget = budget,
                    month = month,
                    onClick = { onOpenBudget(month) },
                )
            }
            item {
                InboxRow(
                    pending = pending,
                    uncategorized = uncategorized,
                    onOpenPending = { onOpenLedger(EntryStatus.PENDING, false) },
                    onOpenUncategorized = { onOpenLedger(EntryStatus.CONFIRMED, true) },
                )
            }
            item {
                AnimatedVisibility(
                    visible = backupDue || !notificationAccessGranted,
                    enter = fadeIn(tween(Motion.Medium)) + expandVertically(tween(Motion.Medium)),
                    exit = fadeOut(tween(Motion.Short)) + shrinkVertically(tween(Motion.Short)),
                ) {
                    if (backupDue) {
                        NoticeBanner(
                            title = "该做一次完整备份了",
                            message = if (state.lastBackupAt == null) {
                                "还没有成功的完整备份，账本目前只存在这台设备上。"
                            } else {
                                "上次完整备份：${formatFullDateTime(state.lastBackupAt)}"
                            },
                            icon = Icons.Outlined.Save,
                            tone = NoticeTone.Caution,
                            actionLabel = "去备份",
                            onAction = onOpenBackup,
                        )
                    } else {
                        NoticeBanner(
                            title = "后台通知捕获未开启",
                            message = "手工记账、付款截图和官方账单导入照常可用；授权后只会读取支付宝、微信明确的付款通知。",
                            icon = Icons.Outlined.NotificationsNone,
                            tone = NoticeTone.Info,
                            actionLabel = "去授权",
                            onAction = onOpenNotificationSettings,
                        )
                    }
                }
            }
            if (monthEntries.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Outlined.Inbox,
                        title = "这个月还没有记录",
                        description = "从一笔金额、一个渠道开始，先记下今天的第一笔。",
                        action = {
                            FilledTonalButton(onClick = onAddEntry) { Text("记一笔") }
                        },
                    )
                }
            } else {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = Dimens.Small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("最近记录", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                        TextButton(onClick = { onOpenLedger(null, false) }) {
                            Text("本月全部 ${monthEntries.size} 条")
                        }
                    }
                }
                val groups = monthEntries.take(8).groupBy { epochToLocalDate(it.entry.occurredAt) }
                groups.forEach { (day, entries) ->
                    item(key = "day-$day") {
                        DayHeader(day = day, entries = entries)
                    }
                    items(entries, key = { it.entry.id }) { view ->
                        EntryCard(
                            view = view,
                            onClick = { onEditEntry(view) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
                if (monthEntries.size > 8) {
                    item {
                        TextButton(
                            onClick = { onOpenLedger(null, false) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("查看本月全部 ${monthEntries.size} 条记录")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthSwitcher(month: YearMonth, onMonthChange: (YearMonth) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = { onMonthChange(month.minusMonths(1)) }) {
            Icon(Icons.Default.ChevronLeft, "上个月", modifier = Modifier.height(20.dp))
        }
        Text(
            text = formatMonth(month),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = Dimens.Tight),
        )
        IconButton(onClick = { onMonthChange(month.plusMonths(1)) }) {
            Icon(Icons.Default.ChevronRight, "下个月", modifier = Modifier.height(20.dp))
        }
        Spacer(Modifier.weight(1f))
        if (month != YearMonth.now()) {
            TextButton(onClick = { onMonthChange(YearMonth.now()) }) { Text("回到本月") }
        }
    }
}

/**
 * 首屏唯一的重心：本月净支出。额度和收入都收进同一张卡，
 * 不再像改造前那样三张等宽卡片平分视线。
 */
@Composable
private fun HeroSummaryCard(
    summary: SpendingSummary,
    budget: MonthBudget,
    month: YearMonth,
    onClick: () -> Unit,
) {
    val colors = LedgerTheme.colors

    Card(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(Dimens.CardPadding),
            verticalArrangement = Arrangement.spacedBy(Dimens.Small),
        ) {
            Text("本月净支出", style = MaterialTheme.typography.labelLarge)
            AnimatedContent(
                targetState = summary.netExpenseCents,
                transitionSpec = {
                    (
                        fadeIn(tween(Motion.Medium)) + slideInVertically(tween(Motion.Medium)) { it / 4 }
                        ).togetherWith(
                        fadeOut(tween(Motion.Instant)) + slideOutVertically(tween(Motion.Short)) { -it / 4 },
                    )
                },
                label = "netAmount",
            ) { value ->
                Text(
                    text = Money.format(value),
                    style = MaterialTheme.typography.displaySmall.tabularNumbers(),
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                "原支出 ${Money.format(summary.grossExpenseCents)} · 退款 ${Money.format(summary.refundCents)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
            )
            if (summary.incomeCents > 0) {
                Text(
                    "收入 ${Money.format(summary.incomeCents)}，不计入净支出",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.income,
                )
            }

            HorizontalDivider(
                modifier = Modifier.padding(vertical = Dimens.Tight),
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.15f),
            )

            BudgetInline(budget = budget, summary = summary)
        }
    }
}

@Composable
private fun BudgetInline(budget: MonthBudget, summary: SpendingSummary) {
    val progress = LedgerMath.budgetProgress(summary, budget.effectiveAmountCents)
    val limit = progress.limitCents
    if (limit == null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "未设置额度，点击设置",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, modifier = Modifier.height(18.dp))
        }
        return
    }

    val fraction = when {
        limit == 0L -> if (progress.spentCents > 0) 1f else 0f
        else -> (progress.spentCents.toDouble() / limit.toDouble()).coerceIn(0.0, 1.0).toFloat()
    }
    val animatedFraction by animateFloatAsState(fraction, tween(Motion.Long), label = "budgetBar")
    val over = progress.state == BudgetState.EXCEEDED || progress.state == BudgetState.REACHED
    val barColor = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("额度 ${Money.format(limit)}", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Text(
                when (progress.state) {
                    BudgetState.EXCEEDED -> "已超支 ${Money.format(-(progress.remainingCents ?: 0))}"
                    BudgetState.REACHED -> "额度已用完"
                    else -> "剩余 ${Money.format(progress.remainingCents ?: 0)}"
                },
                style = MaterialTheme.typography.labelLarge,
                color = if (over) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(Dimens.ChartBar)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.15f)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(animatedFraction)
                    .height(Dimens.ChartBar)
                    .clip(RoundedCornerShape(50))
                    .background(barColor),
            )
        }
        Text(
            if (budget.hasOverride) "本月使用单月例外额度" else "跟随经常性额度",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
        )
    }
}

/** 待确认 / 未分类合成一行，把首屏的竖向空间还给账目本身。 */
@Composable
private fun InboxRow(
    pending: Int,
    uncategorized: Int,
    onOpenPending: () -> Unit,
    onOpenUncategorized: () -> Unit,
) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            InboxMetric(
                label = "待确认",
                count = pending,
                onClick = onOpenPending,
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .width(1.dp)
                    .height(44.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
            )
            InboxMetric(
                label = "未分类",
                count = uncategorized,
                onClick = onOpenUncategorized,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun InboxMetric(
    label: String,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val animatedCount by animateIntAsState(count, tween(Motion.Medium), label = "inboxCount")
    Row(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(horizontal = Dimens.Gutter, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.Small),
    ) {
        Text(
            text = "$animatedCount",
            style = MaterialTheme.typography.headlineSmall.tabularNumbers(),
            color = if (count > 0) {
                LedgerTheme.colors.pending
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.height(16.dp),
        )
    }
}

@Composable
private fun DayHeader(day: LocalDate, entries: List<EntryView>) {
    val dayStart = day.startEpoch()
    val dayEnd = day.endExclusiveEpoch()
    val net = LedgerMath.summarize(entries, startInclusive = dayStart, endExclusive = dayEnd).netExpenseCents
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = Dimens.Small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatDayLabel(day),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (net != 0L) {
            Text(
                text = "净支出 ${Money.format(net)}",
                style = MaterialTheme.typography.labelMedium.tabularNumbers(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}