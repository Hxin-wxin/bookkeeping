package com.yoga.bookkeeping.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yoga.bookkeeping.notify.NightlyKind
import com.yoga.bookkeeping.notify.NotificationSystemState

@Composable
fun NightlySettingsCard(
    state: UiState,
    system: NotificationSystemState,
    onToggle: (NightlyKind, Boolean) -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onSetLockScreenDetails: (Boolean) -> Unit,
) {
    SectionCard(
        title = "每晚提醒与日报",
        subtitle = "固定按设备当前时区运行；所有内容只在本机生成。",
    ) {
        NightlySettingRow(
            title = "22:00 账目核对",
            checked = state.nightlyReminderEnabled,
            status = notificationStatus(
                enabled = state.nightlyReminderEnabled,
                system = system,
                channelEnabled = system.reminderChannelEnabled,
                scheduledTime = "22:00",
            ),
            onCheckedChange = { onToggle(NightlyKind.REMINDER, it) },
        )
        if (needsNotificationSettings(state.nightlyReminderEnabled, system, system.reminderChannelEnabled)) {
            FilledTonalButton(onClick = onOpenNotificationSettings, modifier = Modifier.fillMaxWidth()) {
                Text(notificationSettingsLabel(system))
            }
        }
        if (state.nightlyReminderEnabled && !system.exactAlarmAllowed) {
            FilledTonalButton(onClick = onOpenExactAlarmSettings, modifier = Modifier.fillMaxWidth()) {
                Text("允许精确闹钟（当前不可用）")
            }
        }

        NightlySettingRow(
            title = "23:00 每日总结",
            checked = state.nightlySummaryEnabled,
            status = notificationStatus(
                enabled = state.nightlySummaryEnabled,
                system = system,
                channelEnabled = system.summaryChannelEnabled,
                scheduledTime = "23:00",
            ),
            onCheckedChange = { onToggle(NightlyKind.SUMMARY, it) },
        )
        if (needsNotificationSettings(state.nightlySummaryEnabled, system, system.summaryChannelEnabled)) {
            FilledTonalButton(onClick = onOpenNotificationSettings, modifier = Modifier.fillMaxWidth()) {
                Text(notificationSettingsLabel(system))
            }
        }
        if (state.nightlySummaryEnabled && !system.exactAlarmAllowed) {
            FilledTonalButton(onClick = onOpenExactAlarmSettings, modifier = Modifier.fillMaxWidth()) {
                Text("允许精确闹钟（当前不可用）")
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
}

@Composable
private fun NightlySettingRow(
    title: String,
    checked: Boolean,
    status: String,
    onCheckedChange: (Boolean) -> Unit,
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
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun notificationStatus(
    enabled: Boolean,
    system: NotificationSystemState,
    channelEnabled: Boolean,
    scheduledTime: String,
): String {
    if (!enabled) return "未开启"
    if (!system.postNotificationsGranted) return "需要通知授权，当前不会发送"
    if (!system.notificationsEnabled) return "系统已关闭本应用通知"
    if (!channelEnabled) return "系统已关闭这一类通知"
    return if (system.exactAlarmAllowed) {
        "已开启 · 目标时间 $scheduledTime"
    } else {
        "已开启 · 目标时间 $scheduledTime；未授予精确闹钟，可能延后"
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
