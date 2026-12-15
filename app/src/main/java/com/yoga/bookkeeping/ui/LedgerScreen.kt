package com.yoga.bookkeeping.ui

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.LedgerMath
import java.math.BigDecimal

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
    key(presetNonce) {
        var query by remember { mutableStateOf("") }
        var channelFilter by remember { mutableStateOf<Long?>(null) }
        var categoryFilter by remember { mutableStateOf<Long?>(null) }
        var uncategorizedOnly by remember { mutableStateOf(uncategorizedPreset) }
        var attentionOnly by remember { mutableStateOf(attentionPreset) }
        var statusFilter by remember { mutableStateOf(statusPreset) }
        var typeFilter by remember { mutableStateOf<EntryType?>(null) }
        var sortAmount by remember { mutableStateOf(false) }
        var startText by remember { mutableStateOf(datePreset.orEmpty()) }
        var endText by remember { mutableStateOf(datePreset.orEmpty()) }
        var showFilters by remember { mutableStateOf(true) }

        val start = parseIsoDate(startText)?.startEpoch()
        val end = parseIsoDate(endText)?.endExclusiveEpoch()
        val filtered = state.entries.asSequence()
            .filter { it.entry.status != EntryStatus.VOID || statusFilter == EntryStatus.VOID }
            .filter { !attentionOnly || LedgerMath.needsAttention(it.entry) }
            .filter { channelFilter == null || it.entry.channelId == channelFilter }
            .filter {
                when {
                    uncategorizedOnly -> it.entry.categoryId == null
                    categoryFilter != null -> {
                        val selected = state.categories.firstOrNull { category -> category.id == categoryFilter }
                        val child = state.categories.firstOrNull { category -> category.id == it.entry.categoryId }
                        it.entry.categoryId == categoryFilter ||
                            (selected?.parentId == null && child?.parentId == selected?.id)
                    }
                    else -> true
                }
            }
            .filter { statusFilter == null || it.entry.status == statusFilter }
            .filter { typeFilter == null || it.entry.type == typeFilter }
            .filter { start == null || it.entry.occurredAt >= start }
            .filter { end == null || it.entry.occurredAt < end }
            .filter {
                query.isBlank() ||
                    it.entry.merchant.contains(query.trim(), ignoreCase = true) ||
                    it.entry.note.contains(query.trim(), ignoreCase = true)
            }
            .let { sequence ->
                if (sortAmount) sequence.sortedByDescending { it.entry.amountCents }
                else sequence.sortedWith(compareByDescending<EntryView> { it.entry.occurredAt }.thenByDescending { it.entry.id })
            }.toList()

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            item {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text("明细", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                        Text("共 ${filtered.size} 条", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { showFilters = !showFilters }) {
                        Text(if (showFilters) "收起筛选" else "展开筛选")
                    }
                }
            }
            if (showFilters) {
                item {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text("搜索商户或备注") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(null to "全部", EntryStatus.PENDING to "待确认", EntryStatus.CONFIRMED to "已确认", EntryStatus.VOID to "已作废")
                            .forEach { (value, label) ->
                                FilterChip(
                                    selected = statusFilter == value,
                                    onClick = { statusFilter = value },
                                    label = { Text(label) },
                                )
                            }
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(null to "全部类型", EntryType.EXPENSE to "支出", EntryType.INCOME to "收入", EntryType.REFUND to "退款", EntryType.TRANSFER to "转账")
                            .forEach { (value, label) ->
                                FilterChip(
                                    selected = typeFilter == value,
                                    onClick = { typeFilter = value },
                                    label = { Text(label) },
                                )
                            }
                    }
                }
                item {
                    DropdownSelector(
                        label = "渠道",
                        selected = channelFilter,
                        options = listOf<Pair<Long?, String>>(null to "全部渠道") +
                            state.channels.map { (it.id as Long?) to it.name },
                        onSelect = { channelFilter = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        CategoryChoiceButton(
                            selectedId = categoryFilter,
                            uncategorized = uncategorizedOnly,
                            categories = state.categories,
                            onAll = { categoryFilter = null; uncategorizedOnly = false },
                            onUncategorized = { categoryFilter = null; uncategorizedOnly = true },
                            onSelect = { categoryFilter = it; uncategorizedOnly = false },
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { sortAmount = !sortAmount }) {
                            Text(if (sortAmount) "按金额" else "按时间")
                        }
                    }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = startText,
                            onValueChange = { startText = it.take(10) },
                            label = { Text("开始 YYYY-MM-DD") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            isError = startText.isNotBlank() && start == null,
                        )
                        OutlinedTextField(
                            value = endText,
                            onValueChange = { endText = it.take(10) },
                            label = { Text("结束 YYYY-MM-DD") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            isError = endText.isNotBlank() && end == null,
                        )
                    }
                }
                item {
                    TextButton(onClick = {
                        query = ""; channelFilter = null; categoryFilter = null; uncategorizedOnly = false
                        attentionOnly = false; statusFilter = null; typeFilter = null; sortAmount = false
                        startText = ""; endText = ""
                    }) { Text("清除全部筛选") }
                }
            }
            if (filtered.isEmpty()) {
                item {
                    Text(
                        "没有符合条件的记录。筛选只改变显示，不会改动账目。",
                        modifier = Modifier.padding(vertical = 32.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                items(filtered, key = { it.entry.id }) { view ->
                    EntryCard(view, onClick = { onEditEntry(view) })
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }
}

@Composable
private fun CategoryChoiceButton(
    selectedId: Long?,
    uncategorized: Boolean,
    categories: List<com.yoga.bookkeeping.domain.Category>,
    onAll: () -> Unit,
    onUncategorized: () -> Unit,
    onSelect: (Long) -> Unit,
    modifier: Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier) {
        Text("分类", style = MaterialTheme.typography.labelMedium)
        Box {
            androidx.compose.material3.OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    when {
                        uncategorized -> "未分类"
                        selectedId == null -> "全部分类"
                        else -> categories.firstOrNull { it.id == selectedId }?.name ?: "全部分类"
                    },
                    modifier = Modifier.weight(1f),
                )
                Text(" ▾")
            }
            androidx.compose.material3.DropdownMenu(expanded, { expanded = false }) {
                androidx.compose.material3.DropdownMenuItem(text = { Text("全部分类") }, onClick = { expanded = false; onAll() })
                androidx.compose.material3.DropdownMenuItem(text = { Text("未分类") }, onClick = { expanded = false; onUncategorized() })
                categories.filter { it.active || it.id == selectedId }.forEach { category ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text(category.name) },
                        onClick = { expanded = false; onSelect(category.id) },
                    )
                }
            }
        }
    }
}
