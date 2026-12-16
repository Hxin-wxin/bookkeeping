package com.yoga.bookkeeping.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.yoga.bookkeeping.domain.LedgerMath
import com.yoga.bookkeeping.domain.Money
import com.yoga.bookkeeping.ui.components.EmptyState
import com.yoga.bookkeeping.ui.components.EntryCard
import com.yoga.bookkeeping.ui.components.LedgerFilterSheet
import com.yoga.bookkeeping.ui.components.LedgerFilterState
import com.yoga.bookkeeping.ui.components.LedgerTopBar
import com.yoga.bookkeeping.ui.theme.Dimens
import java.time.LocalDate

/**
 * 明细页。
 *
 * 改造前顶部堆着七组筛选控件，展开时首屏只剩一条记录；现在只留搜索和筛选入口，
 * 其余条件进底部面板，列表按日期分组并带 sticky 日期头，扫读时能立刻定位"哪一天花了多少"。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LedgerScreen(
    state: UiState,
    statusPreset: EntryStatus?,
    uncategorizedPreset: Boolean,
    attentionPreset: Boolean,
    datePreset: String?,
    presetNonce: Int,
    onEditEntry: (EntryView) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var showFilters by remember { mutableStateOf(false) }
    val initialFilters = remember(presetNonce) {
        LedgerFilterState(
            status = statusPreset,
            uncategorizedOnly = uncategorizedPreset,
            attentionOnly = attentionPreset,
            start = datePreset?.let(::parseIsoDate),
            end = datePreset?.let(::parseIsoDate),
        )
    }
    var filters by remember { mutableStateOf(initialFilters) }

    LaunchedEffect(presetNonce) {
        filters = initialFilters
    }

    val startEpoch = filters.start?.startEpoch()
    val endEpoch = filters.end?.endExclusiveEpoch()

    val filtered = state.entries.asSequence()
        .filter { it.entry.status != EntryStatus.VOID || filters.status == EntryStatus.VOID }
        .filter { !filters.attentionOnly || LedgerMath.needsAttention(it.entry) }
        .filter { filters.channelId == null || it.entry.channelId == filters.channelId }
        .filter {
            when {
                filters.uncategorizedOnly -> it.entry.categoryId == null
                filters.categoryId != null -> {
                    val selected = state.categories.firstOrNull { category -> category.id == filters.categoryId }
                    val child = state.categories.firstOrNull { category -> category.id == it.entry.categoryId }
                    it.entry.categoryId == filters.categoryId ||
                        (selected?.parentId == null && child?.parentId == selected?.id)
                }
                else -> true
            }
        }
        .filter { filters.status == null || it.entry.status == filters.status }
        .filter { filters.type == null || it.entry.type == filters.type }
        .filter { startEpoch == null || it.entry.occurredAt >= startEpoch }
        .filter { endEpoch == null || it.entry.occurredAt < endEpoch }
        .filter {
            query.isBlank() ||
                it.entry.merchant.contains(query.trim(), ignoreCase = true) ||
                it.entry.note.contains(query.trim(), ignoreCase = true)
        }
        .let { sequence ->
            if (filters.sortByAmount) sequence.sortedByDescending { it.entry.amountCents }
            else sequence.sortedWith(
                compareByDescending<EntryView> { it.entry.occurredAt }.thenByDescending { it.entry.id },
            )
        }.toList()

    val hasCondition = filters.activeCount > 0 || query.isNotBlank()
    val resetAll: () -> Unit = {
        query = ""
        filters = LedgerFilterState()
    }

    Column(Modifier.fillMaxWidth()) {
        LedgerTopBar(
            title = "明细",
            subtitle = "共 ${filtered.size} 条",
            actions = {
                if (hasCondition) {
                    TextButton(onClick = resetAll) { Text("清除") }
                }
                IconButton(onClick = { showFilters = true }) {
                    Box {
                        Icon(Icons.Default.FilterList, contentDescription = "筛选")
                        if (filters.activeCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(8.dp)
                                    .background(MaterialTheme.colorScheme.error, CircleShape),
                            )
                        }
                    }
                }
            },
        )

        LazyColumn(
            contentPadding = PaddingValues(
                start = Dimens.Gutter,
                end = Dimens.Gutter,
                top = Dimens.Tight,
                bottom = Dimens.ListBottomInset,
            ),
            verticalArrangement = Arrangement.spacedBy(Dimens.Small),
            modifier = Modifier.fillMaxWidth(),
        ) {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索商户或备注") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                    leadingIcon = {
                        Icon(
                            Icons.Outlined.Search,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "清空搜索", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                )
            }
            item {
                ActiveFilterRow(
                    filters = filters,
                    onClearStatus = { filters = filters.copy(status = null) },
                    onClearType = { filters = filters.copy(type = null) },
                    onClearCategory = { filters = filters.copy(categoryId = null, uncategorizedOnly = false) },
                    onClearDate = { filters = filters.copy(start = null, end = null) },
                )
            }

            if (filtered.isEmpty()) {
                item {
                    EmptyState(
                        icon = Icons.Outlined.SearchOff,
                        title = if (hasCondition) "没有符合条件的记录" else "还没有任何账目",
                        description = if (hasCondition) {
                            "筛选只改变显示，不会改动账目。"
                        } else {
                            "点右下角「记一笔」，或导入支付宝、微信的官方账单。"
                        },
                        action = if (hasCondition) {
                            { TextButton(onClick = resetAll) { Text("清除全部筛选") } }
                        } else {
                            null
                        },
                    )
                }
            } else if (filters.sortByAmount) {
                items(filtered, key = { it.entry.id }) { view ->
                    EntryCard(
                        view = view,
                        onClick = { onEditEntry(view) },
                        modifier = Modifier.animateItem(),
                    )
                }
            } else {
                val groups = filtered.groupBy { epochToLocalDate(it.entry.occurredAt) }
                groups.forEach { (day, entries) ->
                    stickyHeader(key = "day-$day") {
                        DayGroupHeader(day = day, entries = entries)
                    }
                    items(entries, key = { it.entry.id }) { view ->
                        EntryCard(
                            view = view,
                            onClick = { onEditEntry(view) },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }
    }

    if (showFilters) {
        LedgerFilterSheet(
            filters = filters,
            categories = state.categories,
            channels = state.channels.filter { it.active },
            resultCount = filtered.size,
            onDismiss = { showFilters = false },
            onChange = { filters = it },
        )
    }
}

@Composable
private fun DayGroupHeader(day: LocalDate, entries: List<EntryView>) {
    val net = LedgerMath
        .summarize(entries, startInclusive = day.startEpoch(), endExclusive = day.endExclusiveEpoch())
        .netExpenseCents
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(top = Dimens.Item, bottom = Dimens.Tight),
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
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 已生效的条件用一排小胶囊摊开，避免"筛选了但看不出筛了什么"。 */
@Composable
private fun ActiveFilterRow(
    filters: LedgerFilterState,
    onClearStatus: () -> Unit,
    onClearType: () -> Unit,
    onClearCategory: () -> Unit,
    onClearDate: () -> Unit,
) {
    if (filters.activeCount == 0) return
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(Dimens.Small),
    ) {
        filters.status?.let {
            FilterChip(selected = true, onClick = onClearStatus, label = { Text(it.label) }, trailingIcon = { CloseIcon() })
        }
        filters.type?.let {
            FilterChip(selected = true, onClick = onClearType, label = { Text(it.label) }, trailingIcon = { CloseIcon() })
        }
        if (filters.categoryId != null || filters.uncategorizedOnly) {
            FilterChip(
                selected = true,
                onClick = onClearCategory,
                label = { Text(if (filters.uncategorizedOnly) "未分类" else "已选分类") },
                trailingIcon = { CloseIcon() },
            )
        }
        if (filters.start != null || filters.end != null) {
            FilterChip(
                selected = true,
                onClick = onClearDate,
                label = { Text("已限定日期") },
                trailingIcon = { CloseIcon() },
            )
        }
        Text(
            text = "${filters.activeCount} 项",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 2.dp, top = 8.dp),
            fontWeight = FontWeight.Normal,
        )
    }
}

@Composable
private fun CloseIcon() {
    Icon(Icons.Outlined.Close, contentDescription = null, modifier = Modifier.size(14.dp))
}