package com.yoga.bookkeeping.capture

import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PaymentNotificationParserTest {
    @Test
    fun parsesExplicitAlipayExpenseAsPendingCandidateData() {
        val parsed = PaymentNotificationParser.parse(
            NotificationText(
                packageName = PaymentNotificationParser.ALIPAY_PACKAGE,
                title = "支付宝",
                text = "你在星巴克付款成功，支付¥32.50元",
                postedAt = 1234,
            ),
        )
        assertNotNull(parsed)
        assertEquals(EntryType.EXPENSE, parsed!!.type)
        assertEquals(EntrySource.ALIPAY_NOTIFICATION, parsed.source)
        assertEquals(3250L, parsed.amountCents)
        assertEquals("星巴克", parsed.merchant)
        assertEquals(1234L, parsed.occurredAt)
    }

    @Test
    fun parsesAlipayTransactionReminderWithoutMerchantName() {
        val parsed = PaymentNotificationParser.parse(
            NotificationText(
                packageName = PaymentNotificationParser.ALIPAY_PACKAGE,
                title = "交易提醒",
                text = "你有一笔1.00元的支出，点此查看详情。",
                postedAt = 3456,
            ),
        )
        assertNotNull(parsed)
        assertEquals(EntryType.EXPENSE, parsed!!.type)
        assertEquals(EntrySource.ALIPAY_NOTIFICATION, parsed.source)
        assertEquals(100L, parsed.amountCents)
        assertEquals("支付宝未识别商户", parsed.merchant)
        assertEquals(3456L, parsed.occurredAt)
    }

    @Test
    fun ignoresNonTransactionAlipayReminder() {
        val parsed = PaymentNotificationParser.parse(
            NotificationText(
                packageName = PaymentNotificationParser.ALIPAY_PACKAGE,
                title = "交易提醒",
                text = "你有一笔待领取的红包，点此查看详情。",
                postedAt = 4567,
            ),
        )
        assertNull(parsed)
    }

    @Test
    fun parsesExplicitWechatRefund() {
        val parsed = PaymentNotificationParser.parse(
            NotificationText(
                packageName = PaymentNotificationParser.WECHAT_PACKAGE,
                title = "微信支付",
                text = "商户已退款￥18.00，退款成功",
                postedAt = 2345,
            ),
        )
        assertNotNull(parsed)
        assertEquals(EntryType.REFUND, parsed!!.type)
        assertEquals(1800L, parsed.amountCents)
    }

    @Test
    fun ignoresChatMessageWithoutTrustedPaymentServiceTitle() {
        val parsed = PaymentNotificationParser.parse(
            NotificationText(
                packageName = PaymentNotificationParser.WECHAT_PACKAGE,
                title = "朋友张三",
                text = "我刚才支付成功100元，转给你",
                postedAt = 1,
            ),
        )
        assertNull(parsed)
    }

    @Test
    fun ignoresIncomingMoneyAndUnrelatedPackages() {
        assertNull(
            PaymentNotificationParser.parse(
                NotificationText(
                    packageName = PaymentNotificationParser.ALIPAY_PACKAGE,
                    title = "支付宝",
                    text = "收款到账通知：已收款100.00元",
                    postedAt = 1,
                ),
            ),
        )
        assertNull(
            PaymentNotificationParser.parse(
                NotificationText(
                    packageName = "com.example.bank",
                    title = "银行",
                    text = "支付成功10.00元",
                    postedAt = 1,
                ),
            ),
        )
    }
}
