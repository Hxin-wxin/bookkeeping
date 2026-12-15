package com.yoga.bookkeeping.capture

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.yoga.bookkeeping.BookkeepingApplication
import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.LedgerEntry
import java.util.concurrent.Executors

class PaymentNotificationListener : NotificationListenerService() {
    private val executor = Executors.newSingleThreadExecutor()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName != PaymentNotificationParser.ALIPAY_PACKAGE &&
            sbn.packageName != PaymentNotificationParser.WECHAT_PACKAGE
        ) return
        val extras = sbn.notification.extras ?: return
        val parsed = PaymentNotificationParser.parse(
            NotificationText(
                packageName = sbn.packageName,
                title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
                text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty(),
                bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty(),
                subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString().orEmpty(),
                postedAt = sbn.postTime,
            ),
        ) ?: return
        val repository = (application as BookkeepingApplication).repository
        executor.execute {
            val channelCode = if (parsed.source == EntrySource.ALIPAY_NOTIFICATION) "ALIPAY" else "WECHAT"
            val channel = repository.channelByCode(channelCode) ?: return@execute
            repository.insertNotificationCandidate(
                LedgerEntry(
                    type = parsed.type,
                    status = EntryStatus.PENDING,
                    amountCents = parsed.amountCents,
                    occurredAt = parsed.occurredAt,
                    channelId = channel.id,
                    merchant = parsed.merchant,
                    note = "由付款通知生成，请核对原文后确认",
                    source = parsed.source,
                    sourceKey = parsed.sourceKey,
                    originalEvidence = parsed.originalText,
                ),
            )
        }
    }

    override fun onDestroy() {
        executor.shutdownNow()
        super.onDestroy()
    }
}
