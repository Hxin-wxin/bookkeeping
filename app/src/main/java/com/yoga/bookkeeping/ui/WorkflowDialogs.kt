package com.yoga.bookkeeping.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.Money
import com.yoga.bookkeeping.importer.BillImportPreview

@Composable
fun DuplicateWarningDialog(
    similar: List<com.yoga.bookkeeping.domain.EntryView>,
    onUseExisting: () -> Unit,
    onSeparate: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("发现相似的已有记录") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("同渠道、相同金额，时间相差不超过十分钟：")
                similar.take(3).forEach {
                    Text(
                        "${formatDateTime(it.entry.occurredAt)} · ${it.channelName} · ${Money.format(it.entry.amountCents)} · ${it.entry.source.label} · ${it.entry.status.label}",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                Text("它可能就是你正在补记的那一笔，也可能只是另一杯同价咖啡。")
            }
        },
        confirmButton = { TextButton(onClick = onUseExisting) { Text("就是同一笔") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("先不保存") }
                TextButton(onClick = onSeparate) { Text("确实是另一笔") }
            }
        },
    )
}

@Composable
fun BillImportSetupDialog(
    onDismiss: () -> Unit,
    onContinue: (password: String, sourceHint: EntrySource?) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var source by remember { mutableStateOf<EntrySource?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择官方账单") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("支持支付宝或微信导出的 CSV/TXT，以及加密 ZIP。密码只用于本次打开文件，不会被保存。")
                DropdownSelector(
                    label = "来源",
                    selected = source,
                    options = listOf<Pair<EntrySource?, String>>(
                        null to "自动识别",
                        EntrySource.ALIPAY_BILL to "支付宝账单",
                        EntrySource.WECHAT_BILL to "微信账单",
                    ),
                    onSelect = { source = it },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("压缩包密码（未加密可留空）") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("真实账单格式尚未用你的样本验证。下一次选择文件后会先显示预览，不会立即入账。")
            }
        },
        confirmButton = { Button(onClick = { onContinue(password, source) }) { Text("选择文件") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun BillPreviewDialog(
    preview: BillImportPreview,
    onToggle: (String) -> Unit,
    onCommit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val included = preview.items.count { it.included }
    val duplicates = preview.items.count { it.included && it.duplicateOf != null }
    val conflicts = preview.items.count { it.included && it.conflictWith != null }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            Modifier.fillMaxWidth().padding(12.dp).heightIn(max = 820.dp),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("导入预览 · ${preview.source.label}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(preview.filename, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("解析 ${preview.items.size} 条 · 将处理 $included 条 · 明确单号匹配 $duplicates 条 · 冲突 $conflicts 条")
                preview.warnings.forEach {
                    Text("• $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(preview.items, key = { it.key }) { item ->
                        val record = item.record
                        Card(Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top) {
                                Checkbox(checked = item.included, onCheckedChange = { onToggle(item.key) })
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row {
                                        Text(
                                            "${record.type.label} ${Money.format(record.amountCents)}",
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(if (record.proposedStatus == EntryStatus.CONFIRMED) "将确认" else "待确认")
                                    }
                                    Text("${formatDateTime(record.occurredAt)} · ${record.merchant} · ${record.channelCode}")
                                    Text("${record.rawType} / ${record.rawStatus}", style = MaterialTheme.typography.bodySmall)
                                    if (item.conflictWith != null) Text("与已确认记录 #${item.conflictWith} 冲突：导入后暂停统计，等待你决定", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                                    else if (item.duplicateOf != null) Text("明确单号匹配已有记录 #${item.duplicateOf}，只补充证据", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                                    if (item.suggestedEntryId != null) Text("相似记录 #${item.suggestedEntryId} 仅供参考，不会自动合并（将新建一条）", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall)
                                    Text(record.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = onDismiss, modifier = Modifier.weight(1f)) { Text("取消本次导入") }
                    Button(onClick = onCommit, enabled = included > 0, modifier = Modifier.weight(1f)) {
                        Text("导入所选 $included 条")
                    }
                }
            }
        }
    }
}

@Composable
fun CreateBackupPasswordDialog(
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var repeated by remember { mutableStateOf("") }
    val lengthOk = password.length >= 8
    val matches = password == repeated
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置备份密码") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("至少 8 个字符。密码不会保存；忘记后无法恢复这份备份。")
                PasswordField("备份密码", password) { password = it }
                PasswordField("再次输入密码", repeated) { repeated = it }
                if (password.isNotEmpty() && !lengthOk) Text("密码还不足 8 个字符", color = MaterialTheme.colorScheme.error)
                if (repeated.isNotEmpty() && !matches) Text("两次输入不一致", color = MaterialTheme.colorScheme.error)
                Text("完整备份可恢复账目、分类、渠道、规则、关联和修改历史。", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            Button(enabled = lengthOk && matches, onClick = { onSubmit(password) }) { Text("生成加密备份") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun CsvWarningDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导出明文 CSV？") },
        text = { Text("CSV 便于你自己查看和处理，但不会加密，也不是完整备份。文件包含商户、备注、渠道和金额；交给他人或网盘前请确认风险。") },
        confirmButton = { TextButton(onClick = onConfirm) { Text("我知道，继续导出") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun RestorePasswordDialog(
    filename: String,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("解锁完整备份") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(filename)
                PasswordField("备份密码", password) { password = it }
                Text("密码只用于本次解密，不会被保存。")
            }
        },
        confirmButton = {
            Button(enabled = password.isNotEmpty(), onClick = { onSubmit(password) }) { Text("解锁并预览") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
fun RestoreConfirmDialog(
    filename: String,
    preview: com.yoga.bookkeeping.backup.BackupPreview,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("用这份备份替换当前账本？") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(filename)
                Text("备份时间：${formatFullDateTime(preview.exportedAt)}")
                Text("账目 ${preview.entryCount} 条 · 渠道 ${preview.channelCount} 个 · 分类 ${preview.categoryCount} 个 · 规则 ${preview.ruleCount} 条")
                Text("确认后会先把当前账本复制到应用私有的本机安全快照，再完整替换。不会合并两份账本。", fontWeight = FontWeight.SemiBold)
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("确认替换") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun PasswordField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        visualTransformation = PasswordVisualTransformation(),
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )
}
