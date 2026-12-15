package com.yoga.bookkeeping.importer

import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BillCsvParserTest {
    @Test
    fun parsesAlipaySyntheticExportAndClassifiesRowsConservatively() {
        val csv = """
            支付宝交易记录明细
            交易时间,交易分类,交易对方,商品说明,收/支,金额,收/付款方式,交易状态,交易订单号
            2026-12-01 08:20:00,餐饮美食,早餐店,早餐,支出,12.50,支付宝余额,交易成功,A001
            2026-12-01 09:00:00,转账,张三,转账,支出,100.00,余额,交易成功,A002
            2026-12-01 10:00:00,理财,基金,买入,不计收支,500.00,余额宝,交易成功,A003
            2026-12-01 11:00:00,餐饮美食,早餐店,全额退款,收入,2.50,支付宝余额,退款成功,A004
            日期坏了,餐饮美食,坏行,无法解析,支出,金额也坏了,余额,交易成功,A005
        """.trimIndent().toByteArray()
        val parsed = BillCsvParser.parse(csv, "alipay.csv")
        val source = parsed.source
        val records = parsed.records

        assertEquals(EntrySource.ALIPAY_BILL, source)
        assertEquals(4, records.size)
        assertEquals(EntryType.EXPENSE, records[0].type)
        assertEquals(EntryStatus.CONFIRMED, records[0].proposedStatus)
        assertEquals(1250L, records[0].amountCents)
        assertEquals("早餐店", records[0].merchant)

        assertEquals(EntryType.TRANSFER, records[1].type)
        assertEquals(EntryStatus.PENDING, records[1].proposedStatus)
        assertTrue(records[1].included)

        assertFalse(records[2].included)
        assertTrue(records[2].reason.contains("理财"))

        assertEquals(EntryType.REFUND, records[3].type)
        assertEquals(EntryStatus.PENDING, records[3].proposedStatus)
        assertEquals(1, parsed.warnings.size)
        assertTrue(parsed.warnings.single().contains("已跳过"))
    }

    @Test
    fun handlesQuotedCommasAndGb18030() {
        val text = "交易时间,交易类型,交易对方,商品,收/支,金额(元),支付方式,当前状态,交易单号\n" +
            "2026-12-02 12:00:00,商户消费,\"商店,有限公司\",\"午饭,套餐\",支出,¥38.00,零钱,支付成功,W001"
        val (source, records) = BillCsvParser.parse(text.toByteArray(charset("GB18030")), "微信支付账单.csv")

        assertEquals(EntrySource.WECHAT_BILL, source)
        assertEquals("商店,有限公司", records.single().merchant)
        assertEquals(3800L, records.single().amountCents)
        assertEquals("WECHAT", records.single().channelCode)
    }

    @Test
    fun withoutAnExplicitTransactionNumberOfficialRowStaysPending() {
        val text = "交易时间,交易类型,交易对方,收/支,金额(元),支付方式,当前状态,交易单号\n" +
            "2026-12-02 12:00:00,商户消费,商店,支出,38.00,零钱,支付成功,"
        val record = BillCsvParser.parse(
            text.toByteArray(),
            "微信支付账单.csv",
        ).records.single()

        assertEquals(EntryStatus.PENDING, record.proposedStatus)
        assertTrue(record.reason.contains("缺少"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsUnknownTableInsteadOfGuessing() {
        BillCsvParser.parse("a,b,c\n1,2,3".toByteArray(), "unknown.csv", EntrySource.ALIPAY_BILL)
    }
}
