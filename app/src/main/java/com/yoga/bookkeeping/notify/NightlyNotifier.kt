package com.yoga.bookkeeping.notify

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import com.yoga.bookkeeping.BookkeepingApplication
import com.yoga.bookkeeping.MainActivity
import com.yoga.bookkeeping.R
import java.time.LocalDate
import java.time.ZonedDateTime

enum class NightlyKind(
    val channelId: String,
    val channelName: String,
    val channelDescription: String,
    val requestCode: Int,
    val notificationId: Int,
) {
    REMINDER(
        channelId = "nightly_ledger_reminder",
        channelName = "每晚账目核对提醒",
        channelDescription = "在自定义时间提醒确认、分类或补记当天账目",
        requestCode = 2201,
        notificationId = 2201,
    ),
    SUMMARY(
        channelId = "daily_spending_summary",
        channelName = "每日消费总结",
        channelDescription = "在自定义时间总结当天已确认的消费、收入与额度",
        requestCode = 2301,
        notificationId = 2302,
    ),
}

enum class NotificationRouteKind { REMINDER, SUMMARY }

data class NotificationRoute(
    val kind: NotificationRouteKind,
    val date: LocalDate,
    val nonce: Long = System.nanoTime(),
)

data class NotificationSystemState(
    val postNotificationsGranted: Boolean = false,
    val notificationsEnabled: Boolean = false,
    val reminderChannelEnabled: Boolean = false,
    val summaryChannelEnabled: Boolean = false,
    val exactAlarmAllowed: Boolean = false,
)

object NightlyNotifier {
    const val ACTION_REMINDER_DUE = "com.yoga.bookkeeping.action.REMINDER_DUE"
    const val ACTION_SUMMARY_DUE = "com.yoga.bookkeeping.action.SUMMARY_DUE"
    const val EXTRA_KIND = "nightly_kind"
    const val EXTRA_DATE = "nightly_date"
    const val ACTION_OPEN_REMINDER = "com.yoga.bookkeeping.action.OPEN_REMINDER"
    const val ACTION_OPEN_SUMMARY = "com.yoga.bookkeeping.action.OPEN_SUMMARY"
    private const val PREFERENCES = "ui_settings"
    private const val KEY_REMINDER_ENABLED = "nightly_reminder_enabled"
    private const val KEY_SUMMARY_ENABLED = "nightly_summary_enabled"
    private const val KEY_DETAILS = "lock_screen_details"
    private const val KEY_SUMMARY_ENABLED_FROM = "summary_enabled_from"
    private const val KEY_LAST_SUMMARY = "last_summary_delivered"
    private const val KEY_REMINDER_ENABLED_FROM = "reminder_enabled_from"
    private const val KEY_LAST_REMINDER = "last_reminder_delivered"
    const val KEY_REMINDER_HOUR = "nightly_reminder_hour"
    const val KEY_REMINDER_MINUTE = "nightly_reminder_minute"
    const val KEY_SUMMARY_HOUR = "nightly_summary_hour"
    const val KEY_SUMMARY_MINUTE = "nightly_summary_minute"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        NightlyKind.entries.forEach { kind ->
            val channel = NotificationChannel(
                kind.channelId,
                kind.channelName,
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = kind.channelDescription
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun isEnabled(context: Context, kind: NightlyKind): Boolean =
        preferences(context).getBoolean(enabledKey(kind), false)

    fun scheduledTime(context: Context, kind: NightlyKind): NightlyTime {
        val prefs = preferences(context)
        val default = if (kind == NightlyKind.REMINDER) {
            NightlyTime.DEFAULT_REMINDER
        } else {
            NightlyTime.DEFAULT_SUMMARY
        }
        val hourKey = if (kind == NightlyKind.REMINDER) KEY_REMINDER_HOUR else KEY_SUMMARY_HOUR
        val minuteKey = if (kind == NightlyKind.REMINDER) KEY_REMINDER_MINUTE else KEY_SUMMARY_MINUTE
        return runCatching {
            NightlyTime(
                hour = prefs.getInt(hourKey, default.hour),
                minute = prefs.getInt(minuteKey, default.minute),
            )
        }.getOrDefault(default)
    }

    fun showDetailsOnLockScreen(context: Context): Boolean =
        preferences(context).getBoolean(KEY_DETAILS, false)

    fun setEnabled(context: Context, kind: NightlyKind, enabled: Boolean) {
        ensureChannels(context)
        val prefs = preferences(context)
        val editor = prefs.edit().putBoolean(enabledKey(kind), enabled)
        if (enabled) {
            val now = ZonedDateTime.now()
            val target = scheduledTime(context, kind).on(now.toLocalDate(), now.zone)
            val firstDate = if (now.isBefore(target)) now.toLocalDate() else now.toLocalDate().plusDays(1)
            editor.putString(enabledFromKey(kind), firstDate.toString())
            editor.remove(lastDeliveredKey(kind))
        }
        editor.apply()
        if (enabled) {
            schedule(context, kind)
        } else {
            cancelAlarm(context, kind)
            val manager = context.getSystemService(NotificationManager::class.java)
            if (kind == NightlyKind.REMINDER) manager.cancel(kind.notificationId)
            if (kind == NightlyKind.SUMMARY) manager.cancel(kind.notificationId)
        }
    }

    fun setTime(context: Context, kind: NightlyKind, time: NightlyTime) {
        val prefs = preferences(context)
        val hourKey = if (kind == NightlyKind.REMINDER) KEY_REMINDER_HOUR else KEY_SUMMARY_HOUR
        val minuteKey = if (kind == NightlyKind.REMINDER) KEY_REMINDER_MINUTE else KEY_SUMMARY_MINUTE
        val editor = prefs.edit()
            .putInt(hourKey, time.hour)
            .putInt(minuteKey, time.minute)
        if (isEnabled(context, kind)) {
            val now = ZonedDateTime.now()
            val today = now.toLocalDate()
            val deliveredToday = deliveredDate(context, kind) == today
            val futureToday = time.on(today, now.zone).isAfter(now)
            val newEnabledFrom = if (futureToday && !deliveredToday) today else today.plusDays(1)
            editor.putString(enabledFromKey(kind), newEnabledFrom.toString())
        }
        editor.apply()
        if (isEnabled(context, kind)) {
            cancelAlarm(context, kind)
            schedule(context, kind)
        }
    }

    fun setShowDetailsOnLockScreen(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean(KEY_DETAILS, enabled).apply()
    }

    fun systemState(context: Context): NotificationSystemState {
        ensureChannels(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        val alarms = context.getSystemService(AlarmManager::class.java)
        return NotificationSystemState(
            postNotificationsGranted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED,
            notificationsEnabled = manager.areNotificationsEnabled(),
            reminderChannelEnabled = manager.getNotificationChannel(NightlyKind.REMINDER.channelId)
                ?.importance != NotificationManager.IMPORTANCE_NONE,
            summaryChannelEnabled = manager.getNotificationChannel(NightlyKind.SUMMARY.channelId)
                ?.importance != NotificationManager.IMPORTANCE_NONE,
            exactAlarmAllowed = alarms.canScheduleExactAlarms(),
        )
    }

    fun sync(context: Context) {
        ensureChannels(context)
        NightlyKind.entries.forEach { kind ->
            if (isEnabled(context, kind)) schedule(context, kind) else cancelAlarm(context, kind)
        }
        catchUpSummary(context)
        catchUpReminder(context)
    }

    fun deliverReminder(
        context: Context,
        intendedDate: LocalDate,
        now: ZonedDateTime = ZonedDateTime.now(),
    ) {
        if (!isEnabled(context, NightlyKind.REMINDER)) return
        val today = now.toLocalDate()
        if (intendedDate != today || deliveredDate(context, NightlyKind.REMINDER) == today) return
        if (!NightlyTiming.isReminderWithinWindow(intendedDate, now, scheduledTime(context, NightlyKind.REMINDER))) return
        val enabledFrom = datePreference(context, enabledFromKey(NightlyKind.REMINDER))
        if (enabledFrom == null || today.isBefore(enabledFrom)) return
        if (reminderIsSuperseded(context, today)) return
        val repository = (context.applicationContext as BookkeepingApplication).repository
        val content = NightlyContent.reminder(repository.allEntryViews(), intendedDate)
        val posted = post(
            context = context,
            kind = NightlyKind.REMINDER,
            content = content,
            date = intendedDate,
            routeKind = NotificationRouteKind.REMINDER,
        )
        if (posted) {
            markDelivered(context, NightlyKind.REMINDER, intendedDate)
        }
    }

    fun deliverSummary(context: Context, date: LocalDate): Boolean {
        val last = deliveredDate(context, NightlyKind.SUMMARY)
        if (last != null && last >= date) return false
        val manager = context.getSystemService(NotificationManager::class.java)
        // The summary supersedes an outstanding reminder even if this summary's channel is blocked.
        manager.cancel(NightlyKind.REMINDER.notificationId)
        if (!isEnabled(context, NightlyKind.SUMMARY)) return false
        val repository = (context.applicationContext as BookkeepingApplication).repository
        val content = NightlyContent.summary(
            entries = repository.allEntryViews(),
            date = date,
            plans = repository.budgetPlans(),
            overrides = repository.budgetOverrides(),
        )
        val posted = post(
            context = context,
            kind = NightlyKind.SUMMARY,
            content = content,
            date = date,
            routeKind = NotificationRouteKind.SUMMARY,
        )
        if (!posted) return false
        markDelivered(context, NightlyKind.SUMMARY, date)
        return true
    }

    private fun catchUpReminder(context: Context) {
        if (!isEnabled(context, NightlyKind.REMINDER)) return
        val now = ZonedDateTime.now()
        val today = now.toLocalDate()
        val enabledFrom = datePreference(context, enabledFromKey(NightlyKind.REMINDER)) ?: return
        if (today.isBefore(enabledFrom)) return
        if (deliveredDate(context, NightlyKind.REMINDER) == today) return
        if (reminderIsSuperseded(context, today)) return
        deliverReminder(context, today, now)
    }

    private fun catchUpSummary(context: Context) {
        if (!isEnabled(context, NightlyKind.SUMMARY)) return
        val now = ZonedDateTime.now()
        val due = latestDueSummary(context, now) ?: return
        val last = deliveredDate(context, NightlyKind.SUMMARY)
        if (last == null || last < due) deliverSummary(context, due)
    }

    fun latestDueSummary(context: Context, now: ZonedDateTime = ZonedDateTime.now()): LocalDate? {
        return NightlyTiming.latestDueSummary(
            now = now,
            scheduled = scheduledTime(context, NightlyKind.SUMMARY),
            enabledFrom = datePreference(context, enabledFromKey(NightlyKind.SUMMARY)),
        )
    }

    private fun schedule(context: Context, kind: NightlyKind) {
        val now = ZonedDateTime.now()
        val next = NightlyTiming.nextTrigger(
            now = now,
            scheduled = scheduledTime(context, kind),
            enabledFrom = datePreference(context, enabledFromKey(kind)),
            lastDelivered = deliveredDate(context, kind),
        )
        val intent = Intent(context, NightlyAlarmReceiver::class.java).apply {
            action = if (kind == NightlyKind.REMINDER) ACTION_REMINDER_DUE else ACTION_SUMMARY_DUE
            data = Uri.parse("bookkeeping://nightly/${kind.name.lowercase()}")
            putExtra(EXTRA_KIND, kind.name)
            putExtra(EXTRA_DATE, next.toLocalDate().toString())
        }
        val pending = PendingIntent.getBroadcast(
            context,
            kind.requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alarms = context.getSystemService(AlarmManager::class.java)
        val triggerAt = next.toInstant().toEpochMilli()
        if (alarms.canScheduleExactAlarms()) {
            runCatching { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending) }
                .onFailure { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending) }
        } else {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }
    }

    private fun cancelAlarm(context: Context, kind: NightlyKind) {
        val intent = Intent(context, NightlyAlarmReceiver::class.java).apply {
            action = if (kind == NightlyKind.REMINDER) ACTION_REMINDER_DUE else ACTION_SUMMARY_DUE
            data = Uri.parse("bookkeeping://nightly/${kind.name.lowercase()}")
        }
        val pending = PendingIntent.getBroadcast(
            context,
            kind.requestCode,
            intent,
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
        ) ?: return
        context.getSystemService(AlarmManager::class.java).cancel(pending)
        pending.cancel()
    }

    private fun post(
        context: Context,
        kind: NightlyKind,
        content: NotificationText,
        date: LocalDate,
        routeKind: NotificationRouteKind,
    ): Boolean {
        ensureChannels(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ||
            !manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(kind.channelId)?.importance == NotificationManager.IMPORTANCE_NONE
        ) return false
        val intent = Intent(context, MainActivity::class.java).apply {
            action = if (routeKind == NotificationRouteKind.REMINDER) ACTION_OPEN_REMINDER else ACTION_OPEN_SUMMARY
            putExtra(EXTRA_DATE, date.toString())
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            kind.requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val details = showDetailsOnLockScreen(context)
        val builder = Notification.Builder(context, kind.channelId)
            .setSmallIcon(R.drawable.ic_stat_bookkeeping)
            .setContentTitle(content.title)
            .setContentText(content.shortText)
            .setStyle(Notification.BigTextStyle().bigText(content.longText))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setCategory(Notification.CATEGORY_REMINDER)
            .setVisibility(if (details) Notification.VISIBILITY_PUBLIC else Notification.VISIBILITY_PRIVATE)
        if (!details) {
            val publicVersion = Notification.Builder(context, kind.channelId)
                .setSmallIcon(R.drawable.ic_stat_bookkeeping)
                .setContentTitle(content.publicTitle)
                .setContentText(content.publicText)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .build()
            builder.setPublicVersion(publicVersion)
        }
        manager.notify(kind.notificationId, builder.build())
        return true
    }

    private fun reminderIsSuperseded(context: Context, date: LocalDate): Boolean {
        if (!isEnabled(context, NightlyKind.SUMMARY)) return false
        val reminder = scheduledTime(context, NightlyKind.REMINDER)
        val summary = scheduledTime(context, NightlyKind.SUMMARY)
        return NightlyTiming.reminderIsSuperseded(
            reminder = reminder,
            summary = summary,
            summaryEnabled = isEnabled(context, NightlyKind.SUMMARY),
            summaryDeliveredToday = deliveredDate(context, NightlyKind.SUMMARY) == date,
        )
    }

    private fun markDelivered(context: Context, kind: NightlyKind, date: LocalDate) {
        val old = deliveredDate(context, kind)
        if (old == null || old < date) {
            preferences(context).edit().putString(lastDeliveredKey(kind), date.toString()).apply()
        }
    }

    private fun deliveredDate(context: Context, kind: NightlyKind): LocalDate? =
        datePreference(context, lastDeliveredKey(kind))

    private fun datePreference(context: Context, key: String): LocalDate? =
        preferences(context).getString(key, null)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    private fun enabledKey(kind: NightlyKind): String =
        if (kind == NightlyKind.REMINDER) KEY_REMINDER_ENABLED else KEY_SUMMARY_ENABLED

    private fun enabledFromKey(kind: NightlyKind): String =
        if (kind == NightlyKind.REMINDER) KEY_REMINDER_ENABLED_FROM else KEY_SUMMARY_ENABLED_FROM

    private fun lastDeliveredKey(kind: NightlyKind): String =
        if (kind == NightlyKind.REMINDER) KEY_LAST_REMINDER else KEY_LAST_SUMMARY

    private fun preferences(context: Context) =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
}

class NightlyAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val kindName = intent.getStringExtra(NightlyNotifier.EXTRA_KIND)
        val dateText = intent.getStringExtra(NightlyNotifier.EXTRA_DATE)
        Thread {
            try {
                val kind = kindName?.let { runCatching { NightlyKind.valueOf(it) }.getOrNull() }
                val intendedDate = dateText?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                if (kind == NightlyKind.REMINDER && intendedDate != null) {
                    NightlyNotifier.deliverReminder(appContext, intendedDate)
                } else if (kind == NightlyKind.SUMMARY &&
                    NightlyNotifier.isEnabled(appContext, NightlyKind.SUMMARY)
                ) {
                    val now = ZonedDateTime.now()
                    NightlyNotifier.latestDueSummary(appContext, now)?.let {
                        NightlyNotifier.deliverSummary(appContext, it)
                    }
                }
                NightlyNotifier.sync(appContext)
            } finally {
                pendingResult.finish()
            }
        }.start()
    }
}

class NightlyRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val allowed = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
        )
        if (intent.action !in allowed) return
        val pendingResult = goAsync()
        val appContext = context.applicationContext
        Thread {
            try {
                NightlyNotifier.sync(appContext)
            } finally {
                pendingResult.finish()
            }
        }.start()
    }
}
