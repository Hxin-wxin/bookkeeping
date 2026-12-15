package com.yoga.bookkeeping.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yoga.bookkeeping.domain.CategoryKind
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.LedgerMath
import com.yoga.bookkeeping.domain.Money
import java.time.YearMonth

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEntryDialog(
    state: UiState,
    onDismiss: () -> Unit,
    onSave: (ManualDraft) -> Unit,
) {
    var type by remember { mutableStateOf(EntryType.EXPENSE) }
    var amount by remember { mutableStateOf("") }
    var channelId by remember { mutableStateOf<Long?>(null) }
    var categoryId by remember { mutableStateOf<Long?>(null) }
    var targetChannelId by remember { mutableStateOf<Long?>(null) }
    var relatedEntryId by remember { mutableStateOf<Long?>(null) }
    var merchant by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    val channels = state.channels.filter { it.active }
    val categoryKind = categoryKindFor(type)
    val recentCategories = recentCategoryIds(state.entries, state.categories, categoryKind)
    val confirmedExpenses = state.entries.filter {
        it.entry.status == EntryStatus.CONFIRMED && it.entry.type == EntryType.EXPENSE
    }

    LaunchedEffect(type) {
        val selectedKind = state.categories.firstOrNull { it.id == categoryId }?.kind
        if (type == EntryType.TRANSFER || (selectedKind != null && selectedKind != categoryKind)) {
            categoryId = null
        }
        if (type != EntryType.REFUND) relatedEntryId = null
    }
    LaunchedEffect(relatedEntryId) {
        val original = confirmedExpenses.firstOrNull { it.entry.id == relatedEntryId }?.entry
        if (original != null) {
            categoryId = original.categoryId
            channelId = original.channelId
            merchant = original.merchant
        }
    }

    FullScreenDialog(onDismiss) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text("记一笔") },
                navigationIcon = { TextButton(onClick = onDismiss) { Text("取消") } },
                actions = {
                    val cents = Money.parseToCents(amount)
                    val validTransfer = type != EntryType.TRANSFER ||
                        (targetChannelId != null && targetChannelId != channelId)
                    TextButton(
                        enabled = cents != null && channelId != null && validTransfer,
                        onClick = {
                            onSave(
                                ManualDraft(
                                    type = type,
                                    amountCents = cents ?: return@TextButton,
                                    channelId = channelId ?: return@TextButton,
                                    categoryId = categoryId.takeIf { type != EntryType.TRANSFER },
                                    merchant = merchant,
                                    note = note,
                                    targetChannelId = targetChannelId.takeIf { type == EntryType.TRANSFER },
                                    relatedEntryId = relatedEntryId.takeIf { type == EntryType.REFUND },
                                ),
                            )
                            onDismiss()
                        },
                    ) { Text("保存") }
                },
            )
            LazyColumn(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                item {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(EntryType.EXPENSE, EntryType.INCOME, EntryType.REFUND, EntryType.TRANSFER).forEach {
                            FilterChip(selected = type == it, onClick = { type = it }, label = { Text(it.label) })
                        }
                    }
                }
                item {
                    Text(
                        if (amount.isBlank()) "¥0.00" else "¥$amount",
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.End,
                    )
                }
                item {
                    DropdownSelector(
                        label = if (type == EntryType.TRANSFER) "转出渠道" else "支付渠道",
                        selected = channelId,
                        options = channels.map { it.id to it.name },
                        onSelect = { channelId = it },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (type == EntryType.TRANSFER) {
                    item {
                        DropdownSelector(
                            label = "转入渠道",
                            selected = targetChannelId,
                            options = channels.filter { it.id != channelId }.map { it.id to it.name },
                            onSelect = { targetChannelId = it },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    if (type == EntryType.REFUND) {
                        item {
                            DropdownSelector(
                                label = "关联原支出（可稍后补）",
                                selected = relatedEntryId,
                                options = confirmedExpenses.map {
                                    it.entry.id to "${formatDateTime(it.entry.occurredAt)} · ${it.channelName} · ${Money.format(it.entry.amountCents)} · ${it.entry.merchant.ifBlank { "未填商户" }}"
                                },
                                onSelect = { relatedEntryId = it },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    item {
                        CategoryPickerField(
                            label = "分类（可以不选，计入未分类）",
                            selectedId = categoryId,
                            kind = categoryKind,
                            categories = state.categories,
                            recentIds = recentCategories,
                            onSelect = { categoryId = it },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item {
                    OutlinedTextField(
                        value = merchant,
                        onValueChange = { merchant = it },
                        label = { Text("商户（可选）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("备注（可选）") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    Text("发生时间默认为现在；保存后可在明细中修改。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                item {
                    AmountKeypad(
                        onKey = { amount = appendAmountKey(amount, it) },
                        onBackspace = { amount = amount.dropLast(1).takeUnless { it == "-" } ?: "" },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntryEditorDialog(
    view: EntryView,
    state: UiState,
    onDismiss: () -> Unit,
    onConfirm: (categoryId: Long?) -> Unit,
    onMarkTransfer: (targetChannelId: Long) -> Unit,
    onVoid: () -> Unit,
    onRestore: () -> Unit,
    onUpdate: (
        type: EntryType,
        amountCents: Long,
        occurredAt: Long,
        channelId: Long,
        categoryId: Long?,
        merchant: String,
        note: String,
        targetChannelId: Long?,
        status: EntryStatus,
        rememberRule: Boolean,
    ) -> Unit,
    loadAudit: (Long) -> List<com.yoga.bookkeeping.domain.AuditRecord>,
) {
    val original = view.entry
    var type by remember { mutableStateOf(original.type) }
    var amount by remember { mutableStateOf(Money.plain(original.amountCents)) }
    var occurredText by remember { mutableStateOf(formatLocalDateTime(original.occurredAt)) }
    var channelId by remember { mutableStateOf(original.channelId) }
    var categoryId by remember { mutableStateOf(original.categoryId) }
    var targetChannelId by remember { mutableStateOf(original.transferTargetChannelId) }
    var merchant by remember { mutableStateOf(original.merchant) }
    var note by remember { mutableStateOf(original.note) }
    var status by remember { mutableStateOf(original.status) }
    var rememberRule by remember { mutableStateOf(false) }
    var showAudit by remember { mutableStateOf(false) }
    val channels = state.channels.filter { it.active || it.id == channelId || it.id == targetChannelId }
    val kind = categoryKindFor(type)
    val recentCategories = recentCategoryIds(state.entries, state.categories, kind)
    val audit = remember(showAudit) { if (showAudit) loadAudit(original.id) else emptyList() }

    FullScreenDialog(onDismiss) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(
                title = { Text("账目详情") },
                navigationIcon = { TextButton(onClick = onDismiss) { Text("关闭") } },
                actions = {
                    TextButton(onClick = {
                        val cents = Money.parseToCents(amount) ?: return@TextButton
                        val time = parseLocalDateTime(occurredText) ?: return@TextButton
                        onUpdate(
                            type,
                            cents,
                            time,
                            channelId,
                            categoryId.takeIf { type != EntryType.TRANSFER },
                            merchant,
                            note,
                            targetChannelId.takeIf { type == EntryType.TRANSFER },
                            status,
                            rememberRule,
                        )
                        onDismiss()
                    }) { Text("保存") }
                },
            )
            LazyColumn(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f),
            ) {
                item {
                    Text(
                        "来源：${original.source.label} · 状态：${original.status.label}",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (original.status == EntryStatus.PENDING) {
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val selected = categoryId ?: repositorySuggestion(state, merchant, kind)
                                    onConfirm(selected)
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text("确认入账") }
                            FilledTonalButton(
                                onClick = { onVoid(); onDismiss() },
                                modifier = Modifier.weight(1f),
                            ) { Text("不是支出/作废") }
                        }
                    }
                }
                item {
                    DropdownSelector(
                        "类型",
                        type,
                        EntryType.entries.map { it to it.label },
                        {
                            type = it
                            val selectedKind = state.categories.firstOrNull { category -> category.id == categoryId }?.kind
                            if (it == EntryType.TRANSFER || (selectedKind != null && selectedKind != categoryKindFor(it))) {
                                categoryId = null
                            }
                        },
                        Modifier.fillMaxWidth(),
                    )
                }
                item {
                    OutlinedTextField(
                        value = amount,
                        onValueChange = { amount = it.filter { char -> char.isDigit() || char == '.' }.take(14) },
                        label = { Text("金额") },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        isError = Money.parseToCents(amount) == null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    OutlinedTextField(
                        value = occurredText,
                        onValueChange = { occurredText = it },
                        label = { Text("发生时间 yyyy-MM-dd HH:mm:ss") },
                        singleLine = true,
                        isError = parseLocalDateTime(occurredText) == null,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    DropdownSelector(
                        if (type == EntryType.TRANSFER) "转出渠道" else "渠道",
                        channelId,
                        channels.map { it.id to it.name },
                        { channelId = it },
                        Modifier.fillMaxWidth(),
                    )
                }
                if (type == EntryType.TRANSFER) {
                    item {
                        DropdownSelector(
                            "转入渠道",
                            targetChannelId,
                            channels.filter { it.id != channelId }.map { it.id to it.name },
                            { targetChannelId = it },
                            Modifier.fillMaxWidth(),
                        )
                    }
                } else {
                    item {
                        CategoryPickerField(
                            label = "分类",
                            selectedId = categoryId,
                            kind = kind,
                            categories = state.categories,
                            recentIds = recentCategories,
                            onSelect = { categoryId = it },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                item {
                    OutlinedTextField(merchant, { merchant = it }, label = { Text("商户") }, modifier = Modifier.fillMaxWidth())
                }
                item {
                    OutlinedTextField(note, { note = it }, label = { Text("备注") }, modifier = Modifier.fillMaxWidth())
                }
                item {
                    DropdownSelector(
                        "状态",
                        status,
                        EntryStatus.entries.filter { it != EntryStatus.VOID || original.status == EntryStatus.VOID }
                            .map { it to it.label },
                        { status = it },
                        Modifier.fillMaxWidth(),
                    )
                }
                if (type == EntryType.EXPENSE && categoryId != null && merchant.isNotBlank()) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(rememberRule, { rememberRule = it })
                            Text("以后同商户归入此分类（不改已确认旧账）")
                        }
                    }
                }
                item {
                    FilledTonalButton(
                        enabled = original.status == EntryStatus.PENDING &&
                            targetChannelId != null && targetChannelId != channelId,
                        onClick = { onMarkTransfer(targetChannelId ?: return@FilledTonalButton); onDismiss() },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("标记为渠道间转账（不计支出）") }
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { onVoid(); onDismiss() },
                            enabled = original.status != EntryStatus.VOID,
                            modifier = Modifier.weight(1f),
                        ) { Text("作废") }
                        OutlinedButton(
                            onClick = { onRestore(); onDismiss() },
                            enabled = original.status == EntryStatus.VOID,
                            modifier = Modifier.weight(1f),
                        ) { Text("恢复") }
                    }
                }
                if (original.originalEvidence.isNotBlank()) {
                    item {
                        Text("原始证据", style = MaterialTheme.typography.titleMedium)
                        Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                            Text(original.originalEvidence, modifier = Modifier.padding(12.dp))
                        }
                    }
                }
                item {
                    TextButton(onClick = { showAudit = !showAudit }) {
                        Text(if (showAudit) "收起修改历史" else "查看修改历史")
                    }
                }
                if (showAudit) {
                    items(audit) { record ->
                        Column {
                            Text("${formatFullDateTime(record.createdAt)} · ${record.action}", style = MaterialTheme.typography.labelLarge)
                            Text(record.details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                item { Spacer(Modifier.height(48.dp)) }
            }
        }
    }
}

@Composable
fun CategoryDetailDialog(
    categoryId: Long?,
    month: YearMonth,
    channelId: Long?,
    state: UiState,
    onDismiss: () -> Unit,
) {
    val start = monthStart(month)
    val end = monthEndExclusive(month)
    val relevant = state.entries.filter {
        it.entry.status == EntryStatus.CONFIRMED &&
            it.entry.occurredAt in start until end &&
            (channelId == null || it.entry.channelId == channelId) &&
            it.topCategoryId == categoryId &&
            it.entry.type in listOf(EntryType.EXPENSE, EntryType.REFUND)
    }
    val summary = LedgerMath.summarize(relevant, channelFilterId = channelId)
    val name = categoryId?.let { id -> state.categories.firstOrNull { it.id == id }?.name } ?: "未分类"
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(16.dp).heightIn(max = 720.dp), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(16.dp)) {
                Text("$name · ${formatMonth(month)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("原支出 ${Money.format(summary.grossExpenseCents)} · 退款 ${Money.format(summary.refundCents)} · 净额 ${Money.format(summary.netExpenseCents)}")
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(relevant) { view ->
                        EntryCard(view, onClick = {})
                    }
                }
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("关闭") }
            }
        }
    }
}

@Composable
private fun FullScreenDialog(
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    BackHandler(onBack = onDismiss)
    Surface(Modifier.fillMaxSize()) { content() }
}

@Composable
private fun AmountKeypad(
    onKey: (String) -> Unit,
    onBackspace: () -> Unit,
) {
    val rows = listOf(
        listOf("1", "2", "3"),
        listOf("4", "5", "6"),
        listOf("7", "8", "9"),
        listOf(".", "0", "⌫"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                row.forEach { key ->
                    FilledTonalButton(
                        onClick = { if (key == "⌫") onBackspace() else onKey(key) },
                        modifier = Modifier.weight(1f).height(54.dp),
                    ) { Text(key, style = MaterialTheme.typography.titleLarge) }
                }
            }
        }
    }
}

private fun appendAmountKey(current: String, key: String): String {
    if (key == ".") {
        if (current.contains('.')) return current
        return if (current.isBlank()) "0." else "$current."
    }
    if (!current.contains('.') && current.replace(".", "").length >= 9) return current
    if (current.substringAfter('.', "").length >= 2) return current
    return if (current == "0") key else current + key
}

private fun repositorySuggestion(state: UiState, merchant: String, kind: CategoryKind): Long? {
    if (kind != CategoryKind.EXPENSE || merchant.isBlank()) return null
    val normalized = merchant.lowercase()
    val selectable = selectableCategoryIds(state.categories, kind)
    val rule = state.rules.firstOrNull {
        it.active &&
            it.categoryId in selectable &&
            normalized.contains(it.merchantPattern.lowercase())
    } ?: return null
    return rule.categoryId
}
