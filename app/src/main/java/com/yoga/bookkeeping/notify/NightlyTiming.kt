package com.yoga.bookkeeping.notify

import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

data class NightlyTime(val hour: Int, val minute: Int) {
    init {
        require(hour in 0..23) { "小时必须在 0 到 23 之间" }
        require(minute in 0..59) { "分钟必须在 0 到 59 之间" }
    }

    fun on(date: LocalDate, zone: ZoneId): ZonedDateTime =
        date.atTime(hour, minute).atZone(zone)

    fun label(): String = "%02d:%02d".format(hour, minute)

    companion object {
        val DEFAULT_REMINDER = NightlyTime(22, 0)
        val DEFAULT_SUMMARY = NightlyTime(23, 0)
    }
}

object NightlyTiming {
    fun nextTrigger(
        now: ZonedDateTime,
        scheduled: NightlyTime,
        enabledFrom: LocalDate?,
        lastDelivered: LocalDate?,
    ): ZonedDateTime {
        var date = now.toLocalDate()
        if (enabledFrom != null && date.isBefore(enabledFrom)) date = enabledFrom
        var candidate = scheduled.on(date, now.zone)
        if (!candidate.isAfter(now) || lastDelivered == date) {
            date = date.plusDays(1)
            candidate = scheduled.on(date, now.zone)
        }
        return candidate
    }

    fun latestDueSummary(
        now: ZonedDateTime,
        scheduled: NightlyTime,
        enabledFrom: LocalDate?,
    ): LocalDate? {
        if (enabledFrom == null) return null
        val candidate = if (now.isBefore(scheduled.on(now.toLocalDate(), now.zone))) {
            now.toLocalDate().minusDays(1)
        } else {
            now.toLocalDate()
        }
        return candidate.takeIf { !it.isBefore(enabledFrom) }
    }

    fun isReminderWithinWindow(
        plannedDate: LocalDate,
        now: ZonedDateTime,
        scheduled: NightlyTime,
    ): Boolean {
        if (plannedDate != now.toLocalDate()) return false
        val start = scheduled.on(plannedDate, now.zone)
        return !now.isBefore(start) && now.isBefore(start.plusHours(1))
    }

    fun reminderIsSuperseded(
        reminder: NightlyTime,
        summary: NightlyTime,
        summaryEnabled: Boolean,
        summaryDeliveredToday: Boolean,
    ): Boolean {
        if (!summaryEnabled) return false
        val reminderMinute = reminder.hour * 60 + reminder.minute
        val summaryMinute = summary.hour * 60 + summary.minute
        if (reminderMinute == summaryMinute) return true
        return reminderMinute < summaryMinute && summaryDeliveredToday
    }
}
