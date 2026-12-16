package com.yoga.bookkeeping.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yoga.bookkeeping.domain.Category
import com.yoga.bookkeeping.domain.CategoryKind
import com.yoga.bookkeeping.domain.Channel
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.ui.theme.Dimens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * 明细页的全部筛选条件。
 *
 * 改造前这些条件分散在列表顶部七组控件里，占掉近一屏；现在收进一个数据类，
 * 由底部面板统一编辑，列表本身只保留搜索和"筛选"入口。
 */
data class LedgerFilterState(
    val status: EntryStatus? = null,
    val type: EntryType? = null,
    val channelId: Long? = null,
    val categoryId: Long? = null,
    val uncategorizedOnly: Boolean = false,
    val attentionOnly: Boolean = false,
    val sortByAmount: Boolean = false,
    val start: LocalDate? = null,
    val end: LocalDate? = null,
) {
    val activeCount: Int
        get() {
            var count = 0
            if (status != null) count++
            if (type != null) count++
            if (channelId != null) count++
            if (categoryId != null || uncategorizedOnly) count++
            if (attentionOnly) count++
            if (start != null) count++
            if (end != null) count++
            if (sortByAmount) count++
            return count
        }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LedgerFilterSheet(
    filters: LedgerFilterState,
    categories: List<Category>,
    channels: List<Channel>,
    resultCount: Int,
    onDismiss: () -> Unit,
    onChange: (LedgerFilterState) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = Dimens.Section)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(Dimens.Section),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("筛选", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = { onChange(LedgerFilterState(sortByAmount = filters.sortByAmount)) }) {
                    Text("全部清除")
                }
            }

            FilterSection("状态") {
                FilterChipRow(
                    options = listOf(
                        null to "全部",
                        EntryStatus.PENDING to "待确认",
                        EntryStatus.CONFIRMED to "已确认",
                        EntryStatus.VOID to "已作废",
                    ),
                    selected = filters.status,
                    onSelect = { onChange(filters.copy(status = it)) },
                )
            }

            FilterSection("类型") {
                FilterChipRow(
                    options = listOf(
                        null to "全部",
                        EntryType.EXPENSE to "支出",
                        EntryType.INCOME to "收入",
                        EntryType.REFUND to "退款",
                        EntryType.TRANSFER to "转账",
                    ),
                    selected = filters.type,
                    onSelect = { onChange(filters.copy(type = it)) },
                )
            }

            FilterSection("渠道") {
                FilterChipRow(
                    options = listOf<Pair<Long?, String>>(null to "全部") + channels.map { it.id as Long? to it.name },
                    selected = filters.channelId,
                    onSelect = { onChange(filters.copy(channelId = it)) },
                )
            }

            FilterSection("分类") {
                CategoryFilterList(
                    categories = categories,
                    selectedId = filters.categoryId,
                    uncategorized = filters.uncategorizedOnly,
                    onSelectAll = { onChange(filters.copy(categoryId = null, uncategorizedOnly = false)) },
                    onSelectUncategorized = { onChange(filters.copy(categoryId = null, uncategorizedOnly = true)) },
                    onSelect = { onChange(filters.copy(categoryId = it, uncategorizedOnly = false)) },
                )
            }

            FilterSection("日期区间") {
                DateRangePicker(
                    start = filters.start,
                    end = filters.end,
                    onChange = { start, end -> onChange(filters.copy(start = start, end = end)) },
                )
            }

            FilterSection("排序") {
                FilterChipRow(
                    options = listOf(false to "按时间", true to "按金额"),
                    selected = filters.sortByAmount,
                    onSelect = { onChange(filters.copy(sortByAmount = it)) },
                )
            }

            FilterSection("其他") {
                FilterChip(
                    selected = filters.attentionOnly,
                    onClick = { onChange(filters.copy(attentionOnly = !filters.attentionOnly)) },
                    label = { Text("只看待处理的账目") },
                )
            }

            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
            ) {
                Text("查看 $resultCount 条记录")
            }
        }
    }
}

@Composable
private fun FilterSection(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Dimens.Small)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> FilterChipRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Small),
        verticalArrangement = Arrangement.spacedBy(Dimens.Small),
    ) {
        options.forEach { (value, label) ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(label) },
            )
        }
    }
}

@Composable
private fun CategoryFilterList(
    categories: List<Category>,
    selectedId: Long?,
    uncategorized: Boolean,
    onSelectAll: () -> Unit,
    onSelectUncategorized: () -> Unit,
    onSelect: (Long) -> Unit,
) {
    val expanded = remember { mutableStateMapOf<Long, Boolean>() }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SimpleChoiceRow("全部分类", selected = selectedId == null && !uncategorized, onClick = onSelectAll)
        SimpleChoiceRow("未分类", selected = uncategorized, onClick = onSelectUncategorized)
        listOf(CategoryKind.EXPENSE to "支出分类", CategoryKind.INCOME to "收入分类").forEach { (kind, label) ->
            val roots = categories.filter { it.parentId == null && it.kind == kind }
                .sortedWith(compareBy({ it.sortOrder }, { it.id }))
            if (roots.isEmpty()) return@forEach
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = Dimens.Item, bottom = 2.dp),
            )
            roots.forEach { root ->
                CategoryRootRow(
                    root = root,
                    children = categories.filter { it.parentId == root.id }
                        .sortedWith(compareBy({ it.sortOrder }, { it.id })),
                    selectedId = selectedId,
                    expanded = expanded[root.id] == true,
                    onToggle = { expanded[root.id] = !(expanded[root.id] == true) },
                    onSelect = onSelect,
                )
            }
        }
    }
}

@Composable
private fun CategoryRootRow(
    root: Category,
    children: List<Category>,
    selectedId: Long?,
    expanded: Boolean,
    onToggle: () -> Unit,
    onSelect: (Long) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { if (children.isEmpty()) onSelect(root.id) else onToggle() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            root.name,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
            fontWeight = if (selectedId == root.id) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (selectedId == root.id) {
            Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        }
        if (children.isNotEmpty()) {
            Icon(
                Icons.Default.ArrowDropDown,
                contentDescription = if (expanded) "收起" else "展开",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp).rotate(if (expanded) 180f else 0f),
            )
        }
    }
    if (expanded) {
        children.forEach { child ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(child.id) }
                    .padding(start = 20.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(5.dp)
                        .background(MaterialTheme.colorScheme.outline, CircleShape),
                )
                Text(
                    child.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selectedId == child.id) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 10.dp),
                )
                if (selectedId == child.id) {
                    Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
}

@Composable
private fun SimpleChoiceRow(text: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (selected) {
            Icon(Icons.Default.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateRangePicker(
    start: LocalDate?,
    end: LocalDate?,
    onChange: (LocalDate?, LocalDate?) -> Unit,
) {
    var picking by remember { mutableStateOf<DateTarget?>(null) }

    Row(horizontalArrangement = Arrangement.spacedBy(Dimens.Small), modifier = Modifier.fillMaxWidth()) {
        OutlinedButton(
            onClick = { picking = DateTarget.Start },
            modifier = Modifier.weight(1f),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(start?.let { formatFilterDate(it) } ?: "开始日期", maxLines = 1)
        }
        OutlinedButton(
            onClick = { picking = DateTarget.End },
            modifier = Modifier.weight(1f),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text(end?.let { formatFilterDate(it) } ?: "结束日期", maxLines = 1)
        }
    }
    if (start != null || end != null) {
        TextButton(onClick = { onChange(null, null) }) { Text("清除日期") }
    }

    val target = picking
    if (target != null) {
        val initial = when (target) {
            DateTarget.Start -> start
            DateTarget.End -> end
        }
        val state = rememberDatePickerState(initialSelectedDateMillis = initial?.toPickerMillis())
        DatePickerDialog(
            onDismissRequest = { picking = null },
            confirmButton = {
                TextButton(onClick = {
                    val picked = state.selectedDateMillis?.let(::pickerMillisToDate)
                    when (target) {
                        DateTarget.Start -> onChange(picked, end)
                        DateTarget.End -> onChange(start, picked)
                    }
                    picking = null
                }) { Text("确定") }
            },
            dismissButton = {
                TextButton(onClick = { picking = null }) { Text("取消") }
            },
        ) {
            DatePicker(state = state)
        }
    }
}

private enum class DateTarget { Start, End }

private fun formatFilterDate(date: LocalDate): String = "${date.monthValue}月${date.dayOfMonth}日"

private fun LocalDate.toPickerMillis(): Long =
    atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

private fun pickerMillisToDate(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()