package com.yoga.bookkeeping.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.Budgets
import com.yoga.bookkeeping.domain.LedgerMath
import com.yoga.bookkeeping.domain.Money
import java.time.YearMonth
import java.time.ZoneId

@Composable
fun HomeScreen(
    state: UiState,
    notificationAccessGranted: Boolean,
    onOpenLedger: (EntryStatus?, Boolean) -> Unit,
    onEditEntry: (EntryView) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenBackup: () -> Unit,
    onOpenBudget: (YearMonth) -> Unit,
) {
    var month by remember { mutableStateOf(YearMonth.now()) }
    val start = monthStart(month)
    val end = monthEndExclusive(month)
    val summary = LedgerMath.summarize(state.entries, startInclusive = start, endExclusive = end)
    val budget = Budgets.forMonth(month.toString(), state.budgetPlans, state.budgetOverrides)
    val monthEntries = state.entries.filter {
        it.entry.status != EntryStatus.VOID &&
            it.entry.occurredAt >= start &&
            it.entry.occurredAt < end
    }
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

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("记账本", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("先核对，再相信合计。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { month = month.minusMonths(1) }) {
                    Icon(Icons.Default.ChevronLeft, "上个月")
                }
                Text(
                    formatMonth(month),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                IconButton(onClick = { month = month.plusMonths(1) }) {
                    Icon(Icons.Default.ChevronRight, "下个月")
                }
            }
        }
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("本月净支出", color = MaterialTheme.colorScheme.onPrimaryContainer)
                    Text(
                        Money.format(summary.netExpenseCents),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        "原支出 ${Money.format(summary.grossExpenseCents)} · 退款 ${Money.format(summary.refundCents)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        "收入 ${Money.format(summary.incomeCents)}（不计入净支出）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }
        item {
            MonthBudgetCard(
                month = month,
                budget = budget,
                summary = summary,
                onClick = { onOpenBudget(month) },
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                TodoCard(
                    title = "待确认",
                    count = pending,
                    detail = "通知、截图、退款和官方账单争议",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenLedger(EntryStatus.PENDING, false) },
                )
                TodoCard(
                    title = "未分类",
                    count = uncategorized,
                    detail = "未分类仍计入支出",
                    modifier = Modifier.weight(1f),
                    onClick = { onOpenLedger(EntryStatus.CONFIRMED, true) },
                )
            }
        }
        if (!notificationAccessGranted) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("后台通知捕获尚未开启", fontWeight = FontWeight.SemiBold)
                        Text(
                            "手工记账、主动分享付款详情或截图以及官方账单导入照常可用。授权后只会读取支付宝、微信明确的付款通知并生成待确认记录。",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        FilledTonalButton(onClick = onOpenNotificationSettings) {
                            Text("打开系统通知访问设置")
                        }
                    }
                }
            }
        }
        if (backupDue) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("该做一次完整备份了", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (state.lastBackupAt == null) "还没有成功的完整备份。"
                            else "上次完整备份：${formatFullDateTime(state.lastBackupAt)}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        FilledTonalButton(onClick = onOpenBackup) { Text("去备份") }
                    }
                }
            }
        }
        item {
            Text("最近记录", style = MaterialTheme.typography.titleLarge)
        }
        if (monthEntries.isEmpty()) {
            item {
                Text(
                    "这个月还没有记录。可以从一笔金额、一个渠道开始。",
                    modifier = Modifier.padding(vertical = 24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(monthEntries.take(8), key = { it.entry.id }) { view ->
                EntryCard(view, onClick = { onEditEntry(view) })
            }
            if (monthEntries.size > 8) {
                item {
                    FilledTonalButton(
                        onClick = { onOpenLedger(null, false) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("查看本月全部 ${monthEntries.size} 条") }
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }
}

@Composable
private fun TodoCard(
    title: String,
    count: Int,
    detail: String,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    Card(
        onClick = onClick,
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text("$count", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(detail, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
