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
import java.time.LocalTime
import java.time.ZonedDateTime

enum class NightlyKind(
    val channelId: String,
    val channelName: String,
    val channelDescription: String,
    val hour: Int,
    val requestCode: Int,
    val notificationId: Int,
) {
    REMINDER(
        channelId = "nightly_ledger_reminder",
        channelName = "每晚账目核对提醒",
        channelDescription = "每天 22:00 提醒确认、分类或补记当天账目",
        hour = 22,
        requestCode = 2201,
        notificationId = 2201,
    ),
    SUMMARY(
        channelId = "daily_spending_summary",
        channelName = "每日消费总结",
        channelDescription = "每天 23:00 总结当天已确认的消费、收入与额度",
        hour = 23,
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

    fun showDetailsOnLockScreen(context: Context): Boolean =
        preferences(context).getBoolean(KEY_DETAILS, false)

    fun setEnabled(context: Context, kind: NightlyKind, enabled: Boolean) {
        ensureChannels(context)
        val prefs = preferences(context)
        val editor = prefs.edit().putBoolean(enabledKey(kind), enabled)
        if (enabled) {
            val now = ZonedDateTime.now()
            val target = now.toLocalDate().atTime(kind.hour, 0).atZone(now.zone)
            val firstDate = if (now.isBefore(target)) now.toLocalDate() else now.toLocalDate().plusDays(1)
            if (kind == NightlyKind.SUMMARY) {
                editor.putString(KEY_SUMMARY_ENABLED_FROM, firstDate.toString())
                editor.remove(KEY_LAST_SUMMARY)
            } else {
                editor.putString(KEY_REMINDER_ENABLED_FROM, firstDate.toString())
                editor.remove(KEY_LAST_REMINDER)
            }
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
        catchUpReminder(context)
        catchUpSummary(context)
    }

    fun deliverReminder(
        context: Context,
        intendedDate: LocalDate,
        now: ZonedDateTime = ZonedDateTime.now(),
    ) {
        if (!isEnabled(context, NightlyKind.REMINDER)) return
        if (intendedDate != now.toLocalDate() ||
            now.toLocalTime() < LocalTime.of(22, 0) ||
            !now.toLocalTime().isBefore(LocalTime.of(23, 0))
        ) return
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
            val old = preferences(context).getString(KEY_LAST_REMINDER, null)
            if (old == null || old < intendedDate.toString()) {
                preferences(context).edit().putString(KEY_LAST_REMINDER, intendedDate.toString()).apply()
            }
        }
    }

    fun deliverSummary(context: Context, date: LocalDate): Boolean {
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
        val old = preferences(context).getString(KEY_LAST_SUMMARY, null)
        if (old == null || old < date.toString()) {
            preferences(context).edit().putString(KEY_LAST_SUMMARY, date.toString()).apply()
        }
        return true
    }

    private fun catchUpReminder(context: Context) {
        if (!isEnabled(context, NightlyKind.REMINDER)) return
        val now = ZonedDateTime.now()
        val todayTarget = now.toLocalDate().atTime(NightlyKind.REMINDER.hour, 0).atZone(now.zone)
        if (now.isBefore(todayTarget) || !now.isBefore(todayTarget.plusHours(1))) return
        val enabledFrom = preferences(context).getString(KEY_REMINDER_ENABLED_FROM, null)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: return
        val today = now.toLocalDate()
        if (today.isBefore(enabledFrom)) return
        val last = preferences(context).getString(KEY_LAST_REMINDER, null)
        if (last == null || last < today.toString()) deliverReminder(context, today)
    }

    private fun catchUpSummary(context: Context) {
        if (!isEnabled(context, NightlyKind.SUMMARY)) return
        val now = ZonedDateTime.now()
        val due = latestDueSummary(context, now) ?: return
        val last = preferences(context).getString(KEY_LAST_SUMMARY, null)
        if (last == null || last < due.toString()) deliverSummary(context, due)
    }

    private fun latestDueSummary(context: Context, now: ZonedDateTime = ZonedDateTime.now()): LocalDate? {
        val enabledFrom = preferences(context).getString(KEY_SUMMARY_ENABLED_FROM, null)
            ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: return null
        val todayTarget = now.toLocalDate().atTime(NightlyKind.SUMMARY.hour, 0).atZone(now.zone)
        val candidate = if (now.isBefore(todayTarget)) now.toLocalDate().minusDays(1) else now.toLocalDate()
        return candidate.takeIf { !it.isBefore(enabledFrom) }
    }

    private fun schedule(context: Context, kind: NightlyKind) {
        val now = ZonedDateTime.now()
        var next = now.toLocalDate().atTime(kind.hour, 0).atZone(now.zone)
        if (!next.isAfter(now)) next = now.toLocalDate().plusDays(1).atTime(kind.hour, 0).atZone(now.zone)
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

    private fun enabledKey(kind: NightlyKind): String =
        if (kind == NightlyKind.REMINDER) KEY_REMINDER_ENABLED else KEY_SUMMARY_ENABLED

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
                } else if (kind == NightlyKind.SUMMARY && intendedDate != null &&
                    NightlyNotifier.isEnabled(appContext, NightlyKind.SUMMARY)
                ) {
                    val now = ZonedDateTime.now()
                    val todayTarget = now.toLocalDate().atTime(23, 0).atZone(now.zone)
                    val latest = if (now.isBefore(todayTarget)) now.toLocalDate().minusDays(1) else now.toLocalDate()
                    NightlyNotifier.deliverSummary(appContext, maxOf(intendedDate, latest))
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
