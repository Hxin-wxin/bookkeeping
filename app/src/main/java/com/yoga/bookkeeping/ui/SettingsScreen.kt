package com.yoga.bookkeeping.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yoga.bookkeeping.domain.Category
import com.yoga.bookkeeping.domain.CategoryKind
import com.yoga.bookkeeping.domain.Channel
import com.yoga.bookkeeping.domain.ClassificationRule
import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.notify.NightlyKind
import com.yoga.bookkeeping.notify.NightlyTime
import com.yoga.bookkeeping.notify.NotificationSystemState

@Composable
fun SettingsScreen(
    state: UiState,
    notificationAccessGranted: Boolean,
    notificationSystemState: NotificationSystemState,
    onOpenNotifications: () -> Unit,
    onOpenAppNotificationSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onToggleNightly: (NightlyKind, Boolean) -> Unit,
    onSetNightlyTime: (NightlyKind, NightlyTime) -> Unit,
    onSetLockScreenDetails: (Boolean) -> Unit,
    onPickPaymentScreenshot: () -> Unit,
    onImportBills: () -> Unit,
    onEncryptedBackup: () -> Unit,
    onCsvExport: () -> Unit,
    onRestore: () -> Unit,
    onSetAppLock: (Boolean) -> Unit,
    onSetBackupReminder: (Boolean, Int) -> Unit,
    onUndoImport: (Long) -> Unit,
    onDeleteAll: () -> Unit,
    onRestoreLatestSafety: () -> Unit,
    onAddChannel: (String) -> Unit,
    onUpdateChannel: (Channel, String, Boolean) -> Unit,
    onAddCategory: (String, CategoryKind, Long?) -> Unit,
    onUpdateCategory: (Category, String, Boolean) -> Unit,
    onSaveRule: (String, Long, Long) -> Unit,
    onToggleRule: (Long, Boolean) -> Unit,
) {
    var manager by remember { mutableStateOf<Manager?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmSafetyRestore by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        item {
            Text("设置", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("自动捕获、备份和账本规则都在这里管理。", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item {
            SectionCard(
                title = if (notificationAccessGranted) "通知访问已授权" else "通知访问未授权",
                subtitle = if (notificationAccessGranted)
                    "仅解析支付宝、微信明确的付款或退款通知，生成待确认记录。"
                else "自动捕获已暂停；手工记账和导入仍可使用。",
            ) {
                FilledTonalButton(onClick = onOpenNotifications) {
                    Text(if (notificationAccessGranted) "管理系统通知访问" else "去授权")
                }
            }
        }
        item {
            NightlySettingsCard(
                state = state,
                system = notificationSystemState,
                onToggle = onToggleNightly,
                onSetTime = onSetNightlyTime,
                onOpenNotificationSettings = onOpenAppNotificationSettings,
                onOpenExactAlarmSettings = onOpenExactAlarmSettings,
                onSetLockScreenDetails = onSetLockScreenDetails,
            )
        }
        item {
            SectionCard(
                title = "主动补录一笔付款",
                subtitle = "可在支付宝或微信付款详情页使用“分享”发送给记账本；图片只在本机识别，一张图只对应一笔交易，结果始终先待确认。",
            ) {
                FilledTonalButton(onClick = onPickPaymentScreenshot) { Text("选择一张付款截图") }
            }
        }
        item {
            SectionCard(
                title = "导入官方账单",
                subtitle = "导入支付宝或微信导出的 CSV 或加密 ZIP。明确交易单号可自动确认和补充证据；相似记录只提示，冲突会暂停统计。",
            ) {
                Button(onClick = onImportBills) { Text("选择账单并预览") }
            }
        }
        item {
            SectionCard(
                title = "备份与导出",
                subtitle = when (state.lastBackupAt) {
                    null -> "还没有成功的完整备份。"
                    else -> "上次完整备份：${formatFullDateTime(state.lastBackupAt)}"
                },
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = onEncryptedBackup, modifier = Modifier.weight(1f)) {
                        Text("加密完整备份")
                    }
                    OutlinedButton(onClick = onCsvExport, modifier = Modifier.weight(1f)) {
                        Text("明文 CSV")
                    }
                }
                OutlinedButton(onClick = onRestore, modifier = Modifier.fillMaxWidth()) {
                    Text("从完整备份恢复")
                }
            }
        }
        item {
            SectionCard(
                title = "备份提醒",
                subtitle = "只有账本出现变化且超过间隔未备份时才提醒；不会自动上传。",
                trailing = {
                    Switch(
                        checked = state.backupReminderEnabled,
                        onCheckedChange = { onSetBackupReminder(it, state.backupReminderDays) },
                    )
                },
            ) {
                if (state.backupReminderEnabled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(7 to "7 天", 14 to "14 天", 30 to "30 天").forEach { (days, label) ->
                            FilterChip(
                                selected = state.backupReminderDays == days,
                                onClick = { onSetBackupReminder(true, days) },
                                label = { Text(label) },
                            )
                        }
                    }
                }
            }
        }
        item {
            SectionCard(
                title = "应用启动锁",
                subtitle = "使用手机已有的指纹、面容或锁屏凭证；冷启动和后台超过约一分钟后验证。",
                trailing = {
                    Switch(checked = state.appLockEnabled, onCheckedChange = onSetAppLock)
                },
            )
        }
        item {
            SectionCard(title = "账本维护", subtitle = "分类、渠道和商户规则只影响以后；不会自动改写已确认账目。") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = { manager = Manager.CATEGORIES }, modifier = Modifier.weight(1f)) {
                        Text("分类")
                    }
                    FilledTonalButton(onClick = { manager = Manager.CHANNELS }, modifier = Modifier.weight(1f)) {
                        Text("渠道")
                    }
                    FilledTonalButton(onClick = { manager = Manager.RULES }, modifier = Modifier.weight(1f)) {
                        Text("规则")
                    }
                }
            }
        }
        if (state.imports.isNotEmpty()) {
            item {
                Text("导入记录", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
            items(state.imports, key = { it.id }) { summary ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(summary.filename, fontWeight = FontWeight.SemiBold, maxLines = 2)
                            Text(
                                "${formatFullDateTime(summary.importedAt)} · 新增 ${summary.insertedCount} · 合并 ${summary.mergedCount} · 排除 ${summary.excludedCount}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (summary.undone) {
                            Text("已撤销", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            TextButton(onClick = { onUndoImport(summary.id) }) { Text("撤销整批") }
                        }
                    }
                }
            }
        }
        item {
            SectionCard(
                title = "隐私与清空",
                subtitle = "应用不申请网络权限，不包含广告、统计或崩溃上报。清空会删除账目、规则、额度、修改历史、关联证据和导入记录，无法撤销；分类、渠道与提醒偏好保留。请先做完整备份。",
            ) {
                if (state.safetySnapshots.isNotEmpty()) {
                    Text(
                        "最近本机安全快照：${formatFullDateTime(state.safetySnapshots.first().modifiedAt)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = { confirmSafetyRestore = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("恢复最近的本机安全快照")
                    }
                }
                OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                    Text("彻底清空账本", color = MaterialTheme.colorScheme.error)
                }
            }
        }
        item { Spacer(Modifier.height(72.dp)) }
    }

    when (manager) {
        Manager.CATEGORIES -> CategoryManager(
            state = state,
            onDismiss = { manager = null },
            onAdd = onAddCategory,
            onUpdate = onUpdateCategory,
        )
        Manager.CHANNELS -> ChannelManager(
            state = state,
            onDismiss = { manager = null },
            onAdd = onAddChannel,
            onUpdate = onUpdateChannel,
        )
        Manager.RULES -> RuleManager(
            state = state,
            onDismiss = { manager = null },
            onSave = onSaveRule,
            onToggle = onToggleRule,
        )
        null -> Unit
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "彻底清空账本？",
            text = "这会删除所有账目、商户规则、额度、修改历史、关联证据、导入记录和备份时间。分类、渠道与通知偏好保留。此操作不能在应用内撤销；本机安全快照仅在恢复备份前自动生成。",
            confirmLabel = "确认彻底清空",
            onConfirm = { confirmDelete = false; onDeleteAll() },
            onDismiss = { confirmDelete = false },
            destructive = true,
        )
    }
    if (confirmSafetyRestore) {
        ConfirmDialog(
            title = "恢复最近的本机安全快照？",
            text = "当前账本会被替换为最近一次“恢复完整备份”之前自动保存的账本。这个快照只保存在本机，不能用于换机。",
            confirmLabel = "确认恢复快照",
            onConfirm = { confirmSafetyRestore = false; onRestoreLatestSafety() },
            onDismiss = { confirmSafetyRestore = false },
        )
    }
}

private enum class Manager { CATEGORIES, CHANNELS, RULES }

@Composable
private fun CategoryManager(
    state: UiState,
    onDismiss: () -> Unit,
    onAdd: (String, CategoryKind, Long?) -> Unit,
    onUpdate: (Category, String, Boolean) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(CategoryKind.EXPENSE) }
    var parentId by remember { mutableStateOf<Long?>(null) }
    var editing by remember { mutableStateOf<Category?>(null) }
    var editName by remember { mutableStateOf("") }
    val roots = state.categories
        .filter { it.kind == kind && it.parentId == null }
        .sortedWith(compareBy<Category> { it.sortOrder }.thenBy { it.id })
    ManagerFrame("分类管理", onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(kind == CategoryKind.EXPENSE, { kind = CategoryKind.EXPENSE; parentId = null }, { Text("支出") })
                FilterChip(kind == CategoryKind.INCOME, { kind = CategoryKind.INCOME; parentId = null }, { Text("收入") })
            }
            OutlinedTextField(name, { name = it }, label = { Text("新分类名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            DropdownSelector(
                "上级分类（最多两级）",
                parentId,
                listOf<Pair<Long?, String>>(null to "作为一级分类") +
                    roots.map { it.id to (it.name + if (it.active) "" else "（已停用）") },
                { parentId = it },
                Modifier.fillMaxWidth(),
            )
            Button(
                enabled = name.isNotBlank(),
                onClick = { onAdd(name.trim(), kind, parentId); name = "" },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("新增分类") }
            if (editing != null) {
                Card {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("编辑：${editing!!.name}", fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(editName, { editName = it }, label = { Text("名称") }, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = {
                                val item = editing ?: return@Button
                                onUpdate(item, editName, item.active)
                                editing = null
                            }) { Text("保存名称") }
                            OutlinedButton(onClick = { editing = null }) { Text("取消") }
                        }
                    }
                }
            }
            LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(roots, key = { it.id }) { root ->
                    val children = state.categories
                        .filter { it.parentId == root.id && it.kind == kind }
                        .sortedWith(compareBy<Category> { it.sortOrder }.thenBy { it.id })
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val rootStatus = when {
                            !root.active && children.isNotEmpty() -> "已停用；其下分类暂不可选"
                            !root.active -> "已停用"
                            children.isEmpty() -> "使用中 · 可直接记账"
                            children.none { it.active } -> "使用中 · 暂无可用二级分类"
                            else -> "使用中 · ${children.count { it.active }} 个可用二级分类"
                        }
                        CategoryManagerRow(
                            category = root,
                            isChild = false,
                            status = rootStatus,
                            onEdit = { editing = root; editName = root.name },
                            onToggle = { onUpdate(root, root.name, it) },
                        )
                        children.forEach { child ->
                            val childStatus = when {
                                !child.active -> "已停用"
                                !root.active -> "随上级目录停用"
                                else -> "使用中"
                            }
                            CategoryManagerRow(
                                category = child,
                                isChild = true,
                                status = childStatus,
                                onEdit = { editing = child; editName = child.name },
                                onToggle = { onUpdate(child, child.name, it) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CategoryManagerRow(
    category: Category,
    isChild: Boolean,
    status: String,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = if (isChild) 24.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text((if (isChild) "└ " else "") + category.name)
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = onEdit) { Text("改名") }
        Switch(
            checked = category.active,
            onCheckedChange = onToggle,
        )
    }
}

@Composable
private fun ChannelManager(
    state: UiState,
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit,
    onUpdate: (Channel, String, Boolean) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Channel?>(null) }
    var editName by remember { mutableStateOf("") }
    ManagerFrame("渠道管理", onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("新渠道名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(enabled = name.isNotBlank(), onClick = { onAdd(name.trim()); name = "" }, modifier = Modifier.fillMaxWidth()) {
                Text("新增渠道")
            }
            if (editing != null) {
                Card {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(editName, { editName = it }, label = { Text("渠道名称") }, modifier = Modifier.fillMaxWidth())
                        Button(onClick = {
                            val item = editing ?: return@Button
                            onUpdate(item, editName, item.active)
                            editing = null
                        }) { Text("保存名称") }
                    }
                }
            }
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(state.channels, key = { it.id }) { channel ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(channel.name)
                            Text(if (channel.active) "使用中" else "已停用；历史账目保留", style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = { editing = channel; editName = channel.name }) { Text("改名") }
                        Switch(channel.active, { onUpdate(channel, channel.name, it) })
                    }
                }
            }
        }
    }
}

@Composable
private fun RuleManager(
    state: UiState,
    onDismiss: () -> Unit,
    onSave: (String, Long, Long) -> Unit,
    onToggle: (Long, Boolean) -> Unit,
) {
    var pattern by remember { mutableStateOf("") }
    var categoryId by remember { mutableStateOf<Long?>(null) }
    var editingId by remember { mutableLongStateOf(0L) }
    val recentExpenseCategories = recentCategoryIds(state.entries, state.categories, CategoryKind.EXPENSE)
    val selectableExpenseCategories = selectableCategoryIds(state.categories, CategoryKind.EXPENSE)
    ManagerFrame("商户分类规则", onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("商户名称包含关键词时，只给未确认、未分类的支出建议分类。已确认旧账保持不变。")
            OutlinedTextField(pattern, { pattern = it }, label = { Text("商户关键词，例如：星巴克") }, modifier = Modifier.fillMaxWidth())
            CategoryPickerField(
                label = "归入分类",
                selectedId = categoryId,
                kind = CategoryKind.EXPENSE,
                categories = state.categories,
                recentIds = recentExpenseCategories,
                onSelect = { categoryId = it },
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                enabled = pattern.isNotBlank() && categoryId != null,
                onClick = {
                    onSave(pattern.trim(), categoryId ?: return@Button, editingId)
                    pattern = ""; categoryId = null; editingId = 0
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (editingId == 0L) "新增规则" else "保存修改") }
            LazyColumn(Modifier.weight(1f, fill = false)) {
                items(state.rules, key = { it.id }) { rule ->
                    val category = state.categories.firstOrNull { it.id == rule.categoryId }
                    val unavailable = category == null || rule.categoryId !in selectableExpenseCategories
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "“${rule.merchantPattern}” → " +
                                    (categoryPath(rule.categoryId, state.categories, " / ") ?: "分类不可用"),
                            )
                            if (unavailable) {
                                Text(
                                    "该分类已停用或只是目录，规则不会自动归类，请编辑规则",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Text(if (rule.active) "启用" else "已停用", style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(onClick = {
                            editingId = rule.id
                            pattern = rule.merchantPattern
                            categoryId = rule.categoryId
                        }) { Text("编辑") }
                        Switch(rule.active, { onToggle(rule.id, it) })
                    }
                }
            }
        }
    }
}

@Composable
private fun ManagerFrame(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxWidth().padding(12.dp).heightIn(max = 760.dp), shape = MaterialTheme.shapes.extraLarge) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onDismiss) { Text("完成") }
                }
                content()
            }
        }
    }
}
