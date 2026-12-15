package com.yoga.bookkeeping.capture

import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EvidencePlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class PaymentEvidenceParserTest {
    @Test
    fun parsesOneClearAlipayDetail() {
        val parsed = PaymentEvidenceParser.parse(
            """
            支付宝
            交易成功
            付款金额
            ¥38.50
            收款方
            早餐店
            交易时间 2026-12-15 08:20:31
            交易订单号 202612150000012345
            """.trimIndent(),
            receivedAt = 1L,
        )

        assertEquals(EvidencePlatform.ALIPAY, parsed.platform)
        assertEquals(EntryType.EXPENSE, parsed.type)
        assertEquals(3850L, parsed.amountCents)
        assertEquals("早餐店", parsed.merchant)
        assertEquals("202612150000012345", parsed.externalId)
        assertFalse(parsed.timeEstimated)
        assertFalse(parsed.withdrawn)
        assertEquals(
            LocalDateTime.of(2026, 12, 15, 8, 20, 31)
                .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            parsed.occurredAt,
        )
    }

    @Test
    fun usesReceiptTimeWhenDetailHasNoDate() {
        val parsed = PaymentEvidenceParser.parse(
            """
            微信支付
            支付成功
            商户全称
            便利店
            ¥12.00
            """.trimIndent(),
            receivedAt = 123456L,
        )

        assertEquals(EvidencePlatform.WECHAT, parsed.platform)
        assertEquals(1200L, parsed.amountCents)
        assertEquals(123456L, parsed.occurredAt)
        assertTrue(parsed.timeEstimated)
        assertEquals("便利店", parsed.merchant)
    }

    @Test
    fun recognizesRefundAndTransferWithoutConfirmingThem() {
        val refund = PaymentEvidenceParser.parse(
            "支付宝 退款成功 退款金额 ¥8.00 商户 早餐店",
            receivedAt = 1L,
        )
        assertEquals(EntryType.REFUND, refund.type)
        val transfer = PaymentEvidenceParser.parse(
            "微信 交易成功 转账金额 ¥100.00 转账给 张三",
            receivedAt = 1L,
        )
        assertEquals(EntryType.TRANSFER, transfer.type)
    }

    @Test
    fun recognizesExplicitlyClosedPaymentAsWithdrawn() {
        val parsed = PaymentEvidenceParser.parse(
            "微信支付 交易关闭 付款金额 ¥20.00 商户 商店",
            receivedAt = 1L,
        )
        assertTrue(parsed.withdrawn)
        assertEquals(2000L, parsed.amountCents)
    }

    @Test(expected = EvidenceParseException::class)
    fun rejectsAmbiguousMultipleAmounts() {
        PaymentEvidenceParser.parse(
            "支付宝 交易成功 ¥18.00 ¥28.00 商户 商店",
            receivedAt = 1L,
        )
    }

    @Test(expected = EvidenceParseException::class)
    fun rejectsUnknownPlatform() {
        PaymentEvidenceParser.parse(
            "付款成功 付款金额 ¥18.00 商户 商店",
            receivedAt = 1L,
        )
    }

    @Test
    fun contentHashIsStableForRepeatedShare() {
        val text = "支付宝 交易成功 付款金额 ¥18.00 商户 商店"
        val first = PaymentEvidenceParser.parse(text, receivedAt = 1L)
        val repeated = PaymentEvidenceParser.parse("  $text  ", receivedAt = 99L)
        assertNotNull(first.contentHash)
        assertEquals(first.contentHash, repeated.contentHash)
    }
}
