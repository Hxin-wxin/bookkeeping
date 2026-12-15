package com.yoga.bookkeeping.notify

import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NightlyTimingTest {
    private val zone = ZoneOffset.UTC
    private val day = LocalDate.of(2026, 12, 15)

    @Test
    fun nextTriggerCanStillUseAFutureCustomTimeToday() {
        val now = ZonedDateTime.of(day.year, day.monthValue, day.dayOfMonth, 20, 0, 0, 0, zone)
        val next = NightlyTiming.nextTrigger(
            now = now,
            scheduled = NightlyTime(21, 35),
            enabledFrom = day,
            lastDelivered = day.minusDays(1),
        )
        assertEquals(ZonedDateTime.of(day.year, day.monthValue, day.dayOfMonth, 21, 35, 0, 0, zone), next)
    }

    @Test
    fun nextTriggerSkipsTodayWhenTimePassedOrAlreadyDelivered() {
        val now = ZonedDateTime.of(day.year, day.monthValue, day.dayOfMonth, 22, 0, 0, 0, zone)
        val passed = NightlyTiming.nextTrigger(now, NightlyTime(21, 35), day, null)
        assertEquals(day.plusDays(1).atTime(21, 35).atZone(zone), passed)

        val alreadyDelivered = NightlyTiming.nextTrigger(now, NightlyTime(22, 30), day, day)
        assertEquals(day.plusDays(1).atTime(22, 30).atZone(zone), alreadyDelivered)
    }

    @Test
    fun enabledFromTomorrowCannotBePulledBackIntoToday() {
        val now = ZonedDateTime.of(day.year, day.monthValue, day.dayOfMonth, 20, 0, 0, 0, zone)
        val next = NightlyTiming.nextTrigger(
            now,
            NightlyTime(21, 35),
            enabledFrom = day.plusDays(1),
            lastDelivered = null,
        )
        assertEquals(day.plusDays(1).atTime(21, 35).atZone(zone), next)
    }

    @Test
    fun summaryDueDateUsesTheSelectedClockTimeBeforeAndAfterIt() {
        val time = NightlyTime(8, 15)
        val before = ZonedDateTime.of(day.year, day.monthValue, day.dayOfMonth, 8, 14, 59, 0, zone)
        val atTime = ZonedDateTime.of(day.year, day.monthValue, day.dayOfMonth, 8, 15, 0, 0, zone)

        assertEquals(day.minusDays(1), NightlyTiming.latestDueSummary(before, time, day.minusDays(2)))
        assertEquals(day, NightlyTiming.latestDueSummary(atTime, time, day))
        assertNull(NightlyTiming.latestDueSummary(before, time, day))
    }

    @Test
    fun reminderFreshnessIsSixtyMinutesAndNeverCrossesMidnight() {
        val time = NightlyTime(23, 30)
        val early = ZonedDateTime.of(day.year, day.monthValue, day.dayOfMonth, 23, 29, 59, 0, zone)
        val start = ZonedDateTime.of(day.year, day.monthValue, day.dayOfMonth, 23, 30, 0, 0, zone)
        val within = ZonedDateTime.of(day.year, day.monthValue, day.dayOfMonth, 23, 59, 59, 0, zone)
        val nextDay = within.plusSeconds(61)

        assertFalse(NightlyTiming.isReminderWithinWindow(day, early, time))
        assertTrue(NightlyTiming.isReminderWithinWindow(day, start, time))
        assertTrue(NightlyTiming.isReminderWithinWindow(day, within, time))
        assertFalse(NightlyTiming.isReminderWithinWindow(day, nextDay, time))
    }

    @Test
    fun summaryOnlySupersedesEarlierOrSameTimeReminder() {
        assertTrue(
            NightlyTiming.reminderIsSuperseded(
                reminder = NightlyTime(21, 0),
                summary = NightlyTime(22, 0),
                summaryEnabled = true,
                summaryDeliveredToday = true,
            ),
        )
        assertFalse(
            NightlyTiming.reminderIsSuperseded(
                reminder = NightlyTime(21, 0),
                summary = NightlyTime(22, 0),
                summaryEnabled = true,
                summaryDeliveredToday = false,
            ),
        )
        assertFalse(
            NightlyTiming.reminderIsSuperseded(
                reminder = NightlyTime(22, 0),
                summary = NightlyTime(21, 0),
                summaryEnabled = true,
                summaryDeliveredToday = true,
            ),
        )
        assertTrue(
            NightlyTiming.reminderIsSuperseded(
                reminder = NightlyTime(22, 0),
                summary = NightlyTime(22, 0),
                summaryEnabled = true,
                summaryDeliveredToday = false,
            ),
        )
        assertFalse(
            NightlyTiming.reminderIsSuperseded(
                reminder = NightlyTime(22, 0),
                summary = NightlyTime(22, 0),
                summaryEnabled = false,
                summaryDeliveredToday = false,
            ),
        )
    }
}
