package com.yoga.bookkeeping.ui

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private val zone: ZoneId get() = ZoneId.systemDefault()
private val dateTimeFormatter = DateTimeFormatter.ofPattern("MM月dd日 HH:mm")
private val fullDateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val isoDateFormatter = DateTimeFormatter.ISO_LOCAL_DATE
private val timeFormatter = DateTimeFormatter.ofPattern("HH:mm")
private val dayFormatter = DateTimeFormatter.ofPattern("M月d日")

fun formatDateTime(epochMillis: Long): String =
    dateTimeFormatter.withZone(zone).format(Instant.ofEpochMilli(epochMillis))

fun formatFullDateTime(epochMillis: Long): String =
    fullDateTimeFormatter.withZone(zone).format(Instant.ofEpochMilli(epochMillis))

fun formatLocalDateTime(epochMillis: Long): String =
    LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), zone).format(fullDateTimeFormatter)

fun formatTime(epochMillis: Long): String =
    timeFormatter.withZone(zone).format(Instant.ofEpochMilli(epochMillis))

/** 列表分组标题，例如「12月15日 周一」。 */
fun formatDayLabel(date: LocalDate): String {
    val weekday = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.CHINA)
    return "${date.monthValue}月${date.dayOfMonth}日 $weekday"
}

fun formatDayLabel(epochMillis: Long): String = formatDayLabel(epochToLocalDate(epochMillis))

fun formatShortDay(date: LocalDate): String = dayFormatter.format(date)

fun epochToLocalDate(epochMillis: Long): LocalDate =
    Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()

fun parseLocalDateTime(input: String): Long? = runCatching {
    LocalDateTime.parse(input.trim(), fullDateTimeFormatter).atZone(zone).toInstant().toEpochMilli()
}.getOrNull()

fun monthStart(month: YearMonth): Long =
    month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

fun monthEndExclusive(month: YearMonth): Long =
    month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

fun parseIsoDate(input: String): LocalDate? =
    runCatching { LocalDate.parse(input.trim(), isoDateFormatter) }.getOrNull()

fun LocalDate.startEpoch(): Long = atStartOfDay(zone).toInstant().toEpochMilli()

fun LocalDate.endExclusiveEpoch(): Long = plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

fun formatMonth(month: YearMonth): String = "${month.year}年${month.monthValue}月"