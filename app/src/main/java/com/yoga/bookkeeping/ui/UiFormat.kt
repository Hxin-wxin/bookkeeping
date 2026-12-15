package com.yoga.bookkeeping.ui

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val zone: ZoneId get() = ZoneId.systemDefault()
private val dateTimeFormatter = DateTimeFormatter.ofPattern("MM月dd日 HH:mm")
private val fullDateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
private val isoDateFormatter = DateTimeFormatter.ISO_LOCAL_DATE

fun formatDateTime(epochMillis: Long): String =
    dateTimeFormatter.withZone(zone).format(Instant.ofEpochMilli(epochMillis))

fun formatFullDateTime(epochMillis: Long): String =
    fullDateTimeFormatter.withZone(zone).format(Instant.ofEpochMilli(epochMillis))

fun formatLocalDateTime(epochMillis: Long): String =
    LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMillis), zone).format(fullDateTimeFormatter)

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
