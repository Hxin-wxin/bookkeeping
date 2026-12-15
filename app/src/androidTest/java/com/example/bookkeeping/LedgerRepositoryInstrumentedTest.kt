package com.yoga.bookkeeping

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.yoga.bookkeeping.data.LedgerRepository
import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.LedgerEntry
import com.yoga.bookkeeping.domain.LedgerMath
import com.yoga.bookkeeping.importer.BillRecord
import com.yoga.bookkeeping.notify.NightlyKind
import com.yoga.bookkeeping.notify.NightlyNotifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.YearMonth
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

@RunWith(AndroidJUnit4::class)
class LedgerRepositoryInstrumentedTest {
    @Test
    fun repositoryPersistsManualEntryVoidRestoreAndAuditOnDeviceDatabase() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = LedgerRepository(context)
        repository.deleteAllData()
        try {
            assertTrue(repository.channels().size >= 4)
            assertTrue(repository.categories().any { it.name == "餐饮" })
            val channel = repository.channelByCode("ALIPAY")
            assertNotNull(channel)
            val id = repository.insertEntry(
                LedgerEntry(
                    type = EntryType.EXPENSE,
                    status = EntryStatus.CONFIRMED,
                    amountCents = 1_250,
                    occurredAt = System.currentTimeMillis(),
                    channelId = channel!!.id,
                    merchant = "设备测试商户",
                    source = EntrySource.MANUAL,
                ),
            )
            val stored = repository.entryById(id)
            assertNotNull(stored)
            assertEquals(1_250L, stored!!.entry.amountCents)
            assertEquals(1_250L, LedgerMath.summarize(repository.allEntryViews()).netExpenseCents)

            repository.voidEntry(id)
            assertEquals(EntryStatus.VOID, repository.entryById(id)!!.entry.status)
            assertEquals(0L, LedgerMath.summarize(repository.allEntryViews()).netExpenseCents)
            repository.restoreVoidedEntry(id)
            assertEquals(EntryStatus.CONFIRMED, repository.entryById(id)!!.entry.status)
            assertTrue(repository.auditFor(id).any { it.action == "VOID" })
            assertTrue(repository.auditFor(id).any { it.action == "RESTORE" })

            val backupJson = repository.exportBackupJson()
            repository.deleteAllData()
            assertTrue(repository.allEntryViews().isEmpty())
            repository.restoreBackupJson(backupJson)
            assertEquals(1_250L, repository.entryById(id)!!.entry.amountCents)
            assertTrue(repository.auditFor(id).any { it.action == "RESTORE" })
            val snapshot = repository.createSafetySnapshot()
            assertTrue(snapshot.isFile)
            repository.deleteAllData()
            repository.restoreSafetySnapshot(snapshot)
            assertEquals(1_250L, repository.entryById(id)!!.entry.amountCents)
            assertTrue(repository.exportCsv().contains("设备测试商户"))
        } finally {
            repository.deleteAllData()
        }
    }

    @Test
    fun billImportCanBeUndoneAsOneBatchWithoutCountingTransfers() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = LedgerRepository(context)
        repository.deleteAllData()
        try {
            val now = System.currentTimeMillis()
            val records = listOf(
                bill(EntryType.EXPENSE, EntryStatus.CONFIRMED, 2_500, "咖啡店", "订单-1", now),
                bill(EntryType.TRANSFER, EntryStatus.PENDING, 10_000, "本人银行卡", "订单-2", now + 1),
            )
            val preview = repository.previewBill(EntrySource.ALIPAY_BILL, "合成账单.csv", records)
            val importId = repository.commitBillImport(preview)
            assertEquals(2, repository.allEntryViews().size)
            assertEquals(2_500L, LedgerMath.summarize(repository.allEntryViews()).netExpenseCents)
            assertEquals(2, repository.imports().first { it.id == importId }.insertedCount)

            repository.undoImport(importId)
            assertTrue(repository.allEntryViews().all { it.entry.status == EntryStatus.VOID })
            assertEquals(0L, LedgerMath.summarize(repository.allEntryViews()).netExpenseCents)
            assertTrue(repository.imports().first { it.id == importId }.undone)
        } finally {
            repository.deleteAllData()
        }
    }

    @Test
    fun recurringBudgetOverridesPreferencesAndBackupSurviveDeviceRoundTrip() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val repository = LedgerRepository(context)
        val preferences = context.getSharedPreferences("ui_settings", android.content.Context.MODE_PRIVATE)
        repository.deleteAllData()
        preferences.edit().clear().apply()
        try {
            val october = YearMonth.of(2026, 10)
            val december = YearMonth.of(2026, 12)
            val january = YearMonth.of(2027, 1)
            repository.saveRecurringBudget(october, 300_000)
            repository.saveRecurringBudget(december, 320_000)
            repository.saveMonthlyOverride(january, 0)
            preferences.edit()
                .putBoolean("nightly_reminder_enabled", true)
                .putBoolean("nightly_summary_enabled", true)
                .putBoolean("lock_screen_details", true)
                .putString("summary_enabled_from", "2026-12-16")
                .putInt("nightly_reminder_hour", 21)
                .putInt("nightly_reminder_minute", 35)
                .putInt("nightly_summary_hour", 8)
                .putInt("nightly_summary_minute", 15)
                .apply()

            assertEquals(300_000L, repository.budgetForMonth(YearMonth.of(2026, 11)).effectiveAmountCents)
            assertEquals(320_000L, repository.budgetForMonth(december).effectiveAmountCents)
            assertEquals(0L, repository.budgetForMonth(january).effectiveAmountCents)

            val backupJson = repository.exportBackupJson()
            repository.deleteAllData()
            preferences.edit().clear().apply()
            assertTrue(repository.budgetPlans().isEmpty())
            assertTrue(repository.budgetOverrides().isEmpty())

            repository.restoreBackupJson(backupJson)
            assertEquals(320_000L, repository.budgetForMonth(december).effectiveAmountCents)
            assertEquals(0L, repository.budgetForMonth(january).effectiveAmountCents)
            assertTrue(preferences.getBoolean("nightly_reminder_enabled", false))
            assertTrue(preferences.getBoolean("nightly_summary_enabled", false))
            assertTrue(preferences.getBoolean("lock_screen_details", false))
            assertEquals("2026-12-16", preferences.getString("summary_enabled_from", null))
            assertEquals(21, preferences.getInt("nightly_reminder_hour", -1))
            assertEquals(35, preferences.getInt("nightly_reminder_minute", -1))
            assertEquals(8, preferences.getInt("nightly_summary_hour", -1))
            assertEquals(15, preferences.getInt("nightly_summary_minute", -1))

            val legacyBackup = org.json.JSONObject(backupJson).apply {
                remove("preferences")
            }.toString()
            repository.restoreBackupJson(legacyBackup)
            assertTrue(
                NightlyNotifier.scheduledTime(context, NightlyKind.REMINDER) ==
                    com.yoga.bookkeeping.notify.NightlyTime.DEFAULT_REMINDER,
            )
            assertTrue(
                NightlyNotifier.scheduledTime(context, NightlyKind.SUMMARY) ==
                    com.yoga.bookkeeping.notify.NightlyTime.DEFAULT_SUMMARY,
            )
        } finally {
            repository.deleteAllData()
            preferences.edit().clear().apply()
        }
    }

    @Test
    fun nightlyNotificationsAreActuallyPostedWithPrivateLockScreenVersions() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val manager = context.getSystemService(android.app.NotificationManager::class.java)
        instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName,
            android.Manifest.permission.POST_NOTIFICATIONS,
        )
        NightlyNotifier.setTime(context, NightlyKind.REMINDER, com.yoga.bookkeeping.notify.NightlyTime.DEFAULT_REMINDER)
        NightlyNotifier.setTime(context, NightlyKind.SUMMARY, com.yoga.bookkeeping.notify.NightlyTime.DEFAULT_SUMMARY)
        NightlyNotifier.setShowDetailsOnLockScreen(context, false)
        try {
            NightlyNotifier.setEnabled(context, NightlyKind.REMINDER, true)
            val date = LocalDate.now()
            context.getSharedPreferences("ui_settings", android.content.Context.MODE_PRIVATE).edit()
                .putString("reminder_enabled_from", date.toString())
                .apply()
            NightlyNotifier.deliverReminder(
                context,
                date,
                ZonedDateTime.of(date, LocalTime.of(22, 30), ZoneId.systemDefault()),
            )
            val reminder = awaitNotification(manager, NightlyKind.REMINDER.notificationId)
            assertNotNull("提醒通知应出现在系统通知栏", reminder)
            reminder!!
            assertEquals(android.app.Notification.VISIBILITY_PRIVATE, reminder.notification.visibility)
            assertNotNull(reminder.notification.publicVersion)
            assertEquals(
                "今日账目提醒",
                reminder.notification.publicVersion.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString(),
            )
            assertNotNull(reminder.notification.contentIntent)

            NightlyNotifier.setEnabled(context, NightlyKind.SUMMARY, true)
            assertTrue(NightlyNotifier.deliverSummary(context, date))
            val summary = awaitNotification(manager, NightlyKind.SUMMARY.notificationId)
            assertNotNull("总结通知应出现在系统通知栏", summary)
            summary!!
            assertEquals(android.app.Notification.VISIBILITY_PRIVATE, summary.notification.visibility)
            assertEquals(
                "今日总结已生成",
                summary.notification.publicVersion.extras.getCharSequence(android.app.Notification.EXTRA_TITLE).toString(),
            )
            assertNull(awaitNotification(manager, NightlyKind.REMINDER.notificationId, attempts = 3))
        } finally {
            NightlyNotifier.setEnabled(context, NightlyKind.REMINDER, false)
            NightlyNotifier.setEnabled(context, NightlyKind.SUMMARY, false)
            NightlyNotifier.setShowDetailsOnLockScreen(context, false)
            context.getSharedPreferences("ui_settings", android.content.Context.MODE_PRIVATE).edit()
                .remove("summary_enabled_from")
                .remove("last_summary_delivered")
                .remove("reminder_enabled_from")
                .remove("last_reminder_delivered")
                .remove("nightly_reminder_hour")
                .remove("nightly_reminder_minute")
                .remove("nightly_summary_hour")
                .remove("nightly_summary_minute")
                .apply()
        }
    }

    private fun awaitNotification(
        manager: android.app.NotificationManager,
        id: Int,
        attempts: Int = 30,
    ): android.service.notification.StatusBarNotification? {
        repeat(attempts) {
            manager.activeNotifications.firstOrNull { it.id == id }?.let { return it }
            Thread.sleep(50)
        }
        return null
    }

    private fun bill(
        type: EntryType,
        status: EntryStatus,
        amount: Long,
        merchant: String,
        orderId: String,
        occurredAt: Long,
    ) = BillRecord(
        source = EntrySource.ALIPAY_BILL,
        occurredAt = occurredAt,
        amountCents = amount,
        type = type,
        proposedStatus = status,
        included = true,
        channelCode = "ALIPAY",
        merchant = merchant,
        note = "合成边界测试",
        orderId = orderId,
        rawType = type.label,
        rawStatus = "交易成功",
        reason = "测试",
    )
}
