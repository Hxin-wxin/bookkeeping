package com.yoga.bookkeeping.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import com.yoga.bookkeeping.notify.NightlyKind
import com.yoga.bookkeeping.notify.NightlyTime
import com.yoga.bookkeeping.notify.NotificationSystemState
import com.yoga.bookkeeping.ui.components.LedgerTopBar
import com.yoga.bookkeeping.ui.components.SettingsGroup
import com.yoga.bookkeeping.ui.components.SettingsRow
import com.yoga.bookkeeping.ui.components.StatusChip
import com.yoga.bookkeeping.ui.theme.Dimens
import com.yoga.bookkeeping.ui.theme.Motion

/**
 * 设置页回调用一个数据类收口。
 * 改造前是 22 个函数参数从 MainActivity 一路透传到这一层，签名比内容还长。
 */
data class SettingsActions(
    val openNotificationAccess: () -> Unit,
    val openAppNotificationSettings: () -> Unit,
    val openExactAlarmSettings: () -> Unit,
    val toggleNightly: (NightlyKind, Boolean) -> Unit,
    val setNightlyTime: (NightlyKind, NightlyTime) -> Unit,
    val setLockScreenDetails: (Boolean) -> Unit,
    val pickScreenshot: () -> Unit,
    val importBills: () -> Unit,
    val encryptedBackup: () -> Unit,
    val csvExport: () -> Unit,
    val restore: () -> Unit,
    val setAppLock: (Boolean) -> Unit,
    val setBackupReminder: (Boolean, Int) -> Unit,
    val undoImport: (Long) -> Unit,
    val deleteAll: () -> Unit,
    val restoreLatestSafety: () -> Unit,
    val addChannel: (String) -> Unit,
    val updateChannel: (Channel, String, Boolean) -> Unit,
    val addCategory: (String, CategoryKind, Long?) -> Unit,
    val updateCategory: (Category, String, Boolean) -> Unit,
    val saveRule: (String, Long, Long) -> Unit,
    val toggleRule: (Long, Boolean) -> Unit,
)

@Composable
fun SettingsScreen(
    state: UiState,
    notificationAccessGranted: Boolean,
    notificationSystemState: NotificationSystemState,
    actions: SettingsActions,
) {
    var manager by remember { mutableStateOf<Manager?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmSafetyRestore by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth()) {
        LedgerTopBar(title = "设置", subtitle = "捕获、备份与账本规则")
        LazyColumn(
            contentPadding = PaddingValues(
                start = Dimens.Gutter,
                end = Dimens.Gutter,
                top = Dimens.Tight,
                bottom = Dimens.ListBottomInset,
            ),
            verticalArrangement = Arrangement.spacedBy(Dimens.Gutter),
            modifier = Modifier.fillMaxWidth(),
        ) {
            item {
                SettingsGroup(
                    title = "自动捕获",
                    description = "只解析支付宝、微信明确的付款与退款，结果一律先待确认。",
                ) {
                    SettingsRow(
                        title = "通知访问",
                        subtitle = if (notificationAccessGranted) {
                            "已授权，后台付款通知会生成待确认记录"
                        } else {
                            "未授权；手工记账、截图与账单导入不受影响"
                        },
                        icon = Icons.Outlined.NotificationsActive,
                        onClick = actions.openNotificationAccess,
                        trailing = { StatusChip(if (notificationAccessGranted) "已授权" else "未授权", notificationAccessGranted) },
                    )
                    SettingsRow(
                        title = "付款截图补录",
                        subtitle = "一张图只对应一笔交易，本机识别且不保存原图",
                        icon = Icons.Outlined.Image,
                        onClick = actions.pickScreenshot,
                    )
                    SettingsRow(
                        title = "导入官方账单",
                        subtitle = "CSV / TXT / 加密 ZIP，可整批撤销",
                        icon = Icons.Outlined.UploadFile,
                        onClick = actions.importBills,
                        showDivider = false,
                    )
                }
            }

            item {
                NightlySettingsCard(
                    state = state,
                    system = notificationSystemState,
                    onToggle = actions.toggleNightly,
                    onSetTime = actions.setNightlyTime,
                    onOpenNotificationSettings = actions.openAppNotificationSettings,
                    onOpenExactAlarmSettings = actions.openExactAlarmSettings,
                    onSetLockScreenDetails = actions.setLockScreenDetails,
                )
            }

            item {
                val lastBackup = state.lastBackupAt
                SettingsGroup(title = "数据与备份") {
                    SettingsRow(
                        title = "加密完整备份",
                        subtitle = if (lastBackup == null) "还没有成功的完整备份" else "上次备份：${formatFullDateTime(lastBackup)}",
                        icon = Icons.Outlined.Save,
                        onClick = actions.encryptedBackup,
                    )
                    SettingsRow(
                        title = "导出明文 CSV",
                        subtitle = "不含密码，导出后请自行保管",
                        icon = Icons.Outlined.Description,
                        onClick = actions.csvExport,
                    )
                    SettingsRow(
                        title = "从完整备份恢复",
                        subtitle = "替换式恢复，恢复前自动生成本机快照",
                        icon = Icons.Outlined.Restore,
                        onClick = actions.restore,
                    )
                    SettingsRow(
                        title = "备份提醒",
                        subtitle = if (state.backupReminderEnabled) {
                            "超过 ${state.backupReminderDays} 天未备份时提醒"
                        } else {
                            "已关闭；不会自动上传任何数据"
                        },
                        icon = Icons.Outlined.Notifications,
                        showDivider = state.backupReminderEnabled,
                        trailing = {
                            Switch(
                                checked = state.backupReminderEnabled,
                                onCheckedChange = { actions.setBackupReminder(it, state.backupReminderDays) },
                            )
                        },
                    )
                    AnimatedVisibility(
                        visible = state.backupReminderEnabled,
                        enter = fadeIn(tween(Motion.Short)) + expandVertically(tween(Motion.Medium)),
                        exit = shrinkVertically(tween(Motion.Short)),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = Dimens.Gutter, vertical = Dimens.Small),
                            horizontalArrangement = Arrangement.spacedBy(Dimens.Small),
                        ) {
                            listOf(7 to "7 天", 14 to "14 天", 30 to "30 天").forEach { (days, label) ->
                                FilterChip(
                                    selected = state.backupReminderDays == days,
                                    onClick = { actions.setBackupReminder(true, days) },
                                    label = { Text(label) },
                                )
                            }
                        }
                    }
                }
            }

            item {
                SettingsGroup(title = "安全") {
                    SettingsRow(
                        title = "应用启动锁",
                        subtitle = "使用手机已有的指纹、面容或锁屏凭证；后台超过约一分钟后验证",
                        icon = Icons.Outlined.Notifications,
                        showDivider = false,
                        trailing = {
                            Switch(checked = state.appLockEnabled, onCheckedChange = actions.setAppLock)
                        },
                    )
                }
            }

            item {
                SettingsGroup(
                    title = "账本维护",
                    description = "分类、渠道和商户规则只影响以后，不会自动改写已确认账目。",
                ) {
                    SettingsRow(title = "分类", subtitle = "两级分类，可停用", onClick = { manager = Manager.CATEGORIES })
                    SettingsRow(title = "渠道", subtitle = "支付宝、微信、银行卡、现金及自定义", onClick = { manager = Manager.CHANNELS })
                    SettingsRow(
                        title = "商户规则",
                        subtitle = "商户关键词 → 分类建议",
                        onClick = { manager = Manager.RULES },
                        showDivider = false,
                    )
                }
            }

            if (state.imports.isNotEmpty()) {
                item {
                    SettingsGroup(title = "导入记录", description = "整批撤销只会回滚这一批导入带来的改动。") {
                        state.imports.forEachIndexed { index, summary ->
                            SettingsRow(
                                title = summary.filename,
                                subtitle = "${formatFullDateTime(summary.importedAt)} · 新增 ${summary.insertedCount} · 合并 ${summary.mergedCount} · 排除 ${summary.excludedCount}",
                                showDivider = index != state.imports.lastIndex,
                                trailing = {
                                    if (summary.undone) {
                                        Text(
                                            "已撤销",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    } else {
                                        TextButton(onClick = { actions.undoImport(summary.id) }) { Text("撤销整批") }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            item {
                SettingsGroup(
                    title = "危险操作",
                    description = "清空前请先做一次完整备份。清空会删除账目、规则、额度、修改历史、关联证据和导入记录，分类、渠道与提醒偏好保留。",
                ) {
                    if (state.safetySnapshots.isNotEmpty()) {
                        SettingsRow(
                            title = "恢复最近的本机安全快照",
                            subtitle = "快照时间：${formatFullDateTime(state.safetySnapshots.first().modifiedAt)}",
                            icon = Icons.Outlined.History,
                            onClick = { confirmSafetyRestore = true },
                        )
                    }
                    SettingsRow(
                        title = "彻底清空账本",
                        subtitle = "删除后无法在应用内撤销",
                        icon = Icons.Outlined.DeleteForever,
                        onClick = { confirmDelete = true },
                        showDivider = false,
                        danger = true,
                    )
                }
            }

            item {
                Text(
                    "应用不申请网络权限，也不包含广告、统计或崩溃上报。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = Dimens.Tight),
                )
            }
        }
    }

    when (manager) {
        Manager.CATEGORIES -> CategoryManager(
            state = state,
            onDismiss = { manager = null },
            onAdd = actions.addCategory,
            onUpdate = actions.updateCategory,
        )
        Manager.CHANNELS -> ChannelManager(
            state = state,
            onDismiss = { manager = null },
            onAdd = actions.addChannel,
            onUpdate = actions.updateChannel,
        )
        Manager.RULES -> RuleManager(
            state = state,
            onDismiss = { manager = null },
            onSave = actions.saveRule,
            onToggle = actions.toggleRule,
        )
        null -> Unit
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "彻底清空账本？",
            text = "这会删除所有账目、商户规则、额度、修改历史、关联证据、导入记录和备份时间。分类、渠道与通知偏好保留。此操作不能在应用内撤销；本机安全快照仅在恢复备份前自动生成。",
            confirmLabel = "确认彻底清空",
            onConfirm = { confirmDelete = false; actions.deleteAll() },
            onDismiss = { confirmDelete = false },
            destructive = true,
        )
    }
    if (confirmSafetyRestore) {
        ConfirmDialog(
            title = "恢复最近的本机安全快照？",
            text = "当前账本会被替换为最近一次“恢复完整备份”之前自动保存的账本。这个快照只保存在本机，不能用于换机。",
            confirmLabel = "确认恢复快照",
            onConfirm = { confirmSafetyRestore = false; actions.restoreLatestSafety() },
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
