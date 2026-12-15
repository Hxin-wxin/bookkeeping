package com.yoga.bookkeeping.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yoga.bookkeeping.notify.NightlyKind
import com.yoga.bookkeeping.notify.NightlyTime
import com.yoga.bookkeeping.notify.NotificationSystemState

@Composable
fun NightlySettingsCard(
    state: UiState,
    system: NotificationSystemState,
    onToggle: (NightlyKind, Boolean) -> Unit,
    onSetTime: (NightlyKind, NightlyTime) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onSetLockScreenDetails: (Boolean) -> Unit,
) {
    var editingKind by remember { mutableStateOf<NightlyKind?>(null) }

    SectionCard(
        title = "每日提醒与日报",
        subtitle = "按设备当前时区和自定义时间发普通通知；所有内容只在本机生成。",
    ) {
        Text(
            "“准点发送”使用系统的“闹钟与提醒”权限，只用于按时触发普通通知；不会创建或启动闹钟，不会持续响铃或全屏弹出。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        NightlySettingRow(
            title = "账目核对",
            timeLabel = state.nightlyReminderTime.label(),
            checked = state.nightlyReminderEnabled,
            status = notificationStatus(
                enabled = state.nightlyReminderEnabled,
                system = system,
                channelEnabled = system.reminderChannelEnabled,
                scheduledTime = state.nightlyReminderTime.label(),
            ),
            onCheckedChange = { onToggle(NightlyKind.REMINDER, it) },
            onEditTime = { editingKind = NightlyKind.REMINDER },
        )
        if (needsNotificationSettings(state.nightlyReminderEnabled, system, system.reminderChannelEnabled)) {
            FilledTonalButton(onClick = onOpenNotificationSettings, modifier = Modifier.fillMaxWidth()) {
                Text(notificationSettingsLabel(system))
            }
        }
        if (state.nightlyReminderEnabled && !system.exactAlarmAllowed) {
            FilledTonalButton(onClick = onOpenExactAlarmSettings, modifier = Modifier.fillMaxWidth()) {
                Text("允许准点发送（当前由系统决定时间）")
            }
        }

        NightlySettingRow(
            title = "每日总结",
            timeLabel = state.nightlySummaryTime.label(),
            checked = state.nightlySummaryEnabled,
            status = notificationStatus(
                enabled = state.nightlySummaryEnabled,
                system = system,
                channelEnabled = system.summaryChannelEnabled,
                scheduledTime = state.nightlySummaryTime.label(),
            ),
            onCheckedChange = { onToggle(NightlyKind.SUMMARY, it) },
            onEditTime = { editingKind = NightlyKind.SUMMARY },
        )
        if (needsNotificationSettings(state.nightlySummaryEnabled, system, system.summaryChannelEnabled)) {
            FilledTonalButton(onClick = onOpenNotificationSettings, modifier = Modifier.fillMaxWidth()) {
                Text(notificationSettingsLabel(system))
            }
        }
        if (state.nightlySummaryEnabled && !system.exactAlarmAllowed) {
            FilledTonalButton(onClick = onOpenExactAlarmSettings, modifier = Modifier.fillMaxWidth()) {
                Text("允许准点发送（当前由系统决定时间）")
            }
        }

        NightlySettingRow(
            title = "锁屏始终显示详情",
            checked = state.showDetailsOnLockScreen,
            status = if (state.showDetailsOnLockScreen)
                "锁屏通知会显示金额、商户和分类。"
            else "默认：锁屏只显示提醒类型，解锁后展开完整内容。",
            onCheckedChange = onSetLockScreenDetails,
        )
    }

    editingKind?.let { kind ->
        val time = if (kind == NightlyKind.REMINDER) state.nightlyReminderTime else state.nightlySummaryTime
        NightlyTimePickerDialog(
            kind = kind,
            initial = time,
            onConfirm = {
                onSetTime(kind, it)
                editingKind = null
            },
            onDismiss = { editingKind = null },
        )
    }
}

@Composable
private fun NightlySettingRow(
    title: String,
    checked: Boolean,
    status: String,
    onCheckedChange: (Boolean) -> Unit,
    timeLabel: String? = null,
    onEditTime: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.End) {
            if (timeLabel != null && onEditTime != null) {
                TextButton(onClick = onEditTime) { Text(timeLabel) }
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NightlyTimePickerDialog(
    kind: NightlyKind,
    initial: NightlyTime,
    onConfirm: (NightlyTime) -> Unit,
    onDismiss: () -> Unit,
) {
    val pickerState = rememberTimePickerState(
        initialHour = initial.hour,
        initialMinute = initial.minute,
        is24Hour = true,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (kind == NightlyKind.REMINDER) "修改账目核对时间" else "修改每日总结时间") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "每天按设备当前时区在这个时间发送普通通知。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TimePicker(state = pickerState)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(NightlyTime(pickerState.hour, pickerState.minute)) }) {
                Text("保存")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

private fun notificationStatus(
    enabled: Boolean,
    system: NotificationSystemState,
    channelEnabled: Boolean,
    scheduledTime: String,
): String {
    if (!enabled) return "每天 $scheduledTime · 未开启"
    if (!system.postNotificationsGranted) return "每天 $scheduledTime · 需要通知授权，当前不会发送"
    if (!system.notificationsEnabled) return "每天 $scheduledTime · 系统已关闭本应用通知"
    if (!channelEnabled) return "每天 $scheduledTime · 系统已关闭这一类通知"
    return if (system.exactAlarmAllowed) {
        "每天 $scheduledTime · 已开启，发送普通通知"
    } else {
        "每天 $scheduledTime · 已开启；准点发送权限未开启，系统可能延后"
    }
}

private fun needsNotificationSettings(
    enabled: Boolean,
    system: NotificationSystemState,
    channelEnabled: Boolean,
): Boolean = enabled &&
    (!system.postNotificationsGranted || !system.notificationsEnabled || !channelEnabled)

private fun notificationSettingsLabel(system: NotificationSystemState): String =
    if (!system.postNotificationsGranted) "授予通知权限" else "打开系统通知设置"
