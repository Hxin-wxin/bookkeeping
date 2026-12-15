package com.yoga.bookkeeping.capture

import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryType
import java.security.MessageDigest

data class NotificationText(
    val packageName: String,
    val title: String,
    val text: String,
    val bigText: String = "",
    val subText: String = "",
    val postedAt: Long,
)

data class ParsedPaymentNotification(
    val type: EntryType,
    val source: EntrySource,
    val amountCents: Long,
    val occurredAt: Long,
    val merchant: String,
    val originalText: String,
    val sourceKey: String,
)

/**
 * Conservative parser for payment notifications. Anything without an explicit
 * payment/refund signal remains unread. Real Alipay/WeChat samples are still
 * required before claiming coverage of current production wording.
 */
object PaymentNotificationParser {
    const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"
    const val WECHAT_PACKAGE = "com.tencent.mm"

    private val amountPatterns = listOf(
        Regex("""(?:人民币\s*)?[¥￥]\s*(-?\d+(?:\.\d{1,2})?)"""),
        Regex("""(?:人民币\s*)?(-?\d+(?:\.\d{1,2})?)\s*元"""),
    )
    private val expenseSignals = listOf(
        "支付成功",
        "付款成功",
        "成功付款",
        "已支付",
        "已付款",
        "扣款成功",
        "自动扣款",
        "消费",
        "支出",
    )
    private val refundSignals = listOf("退款成功", "已退款", "退款到账", "退回", "已退回")
    private val incomeSignals = listOf("收款到账", "已收款", "向你付款", "到账")

    fun parse(input: NotificationText): ParsedPaymentNotification? {
        val source = when (input.packageName) {
            ALIPAY_PACKAGE -> EntrySource.ALIPAY_NOTIFICATION
            WECHAT_PACKAGE -> EntrySource.WECHAT_NOTIFICATION
            else -> return null
        }
        val title = input.title.trim()
        val body = listOf(input.text, input.bigText, input.subText)
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
            .joinToString(" ")
        val all = listOf(title, body).filter(String::isNotBlank).joinToString(" ")
        if (all.isBlank()) return null

        val fromTrustedPaymentService = when (source) {
            EntrySource.WECHAT_NOTIFICATION ->
                title.contains("微信支付") || title.contains("收款商业版") ||
                    body.contains("微信支付凭证") || body.contains("微信支付通知")
            else ->
                title == "支付宝" || title.contains("支付宝") ||
                    body.contains("支付宝付款") || body.contains("支付宝支付") ||
                    (
                        title == "交易提醒" &&
                            alipayTransactionReminder.containsMatchIn(body)
                    )
        }
        if (!fromTrustedPaymentService) return null

        val isRefund = refundSignals.any(all::contains)
        val hasExpenseSignal = expenseSignals.any(all::contains)
        if (!isRefund && (!hasExpenseSignal || incomeSignals.any(all::contains))) return null

        val amountText = amountPatterns.firstNotNullOfOrNull { pattern ->
            pattern.find(all)?.groupValues?.getOrNull(1)
        } ?: return null
        val amountCents = runCatching {
            java.math.BigDecimal(amountText.replace("-", "")).movePointRight(2).longValueExact()
        }.getOrNull()?.takeIf { it > 0 } ?: return null

        // A refund of 0.01 or a balance summary is not enough to create a ledger item.
        if (all.contains("余额") && !hasExpenseSignal && !isRefund) return null

        val merchant = extractMerchant(title, body, source)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$title|$body|$amountCents".toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(20)
        return ParsedPaymentNotification(
            type = if (isRefund) EntryType.REFUND else EntryType.EXPENSE,
            source = source,
            amountCents = amountCents,
            occurredAt = input.postedAt,
            merchant = merchant,
            originalText = all,
            sourceKey = "NOTICE:${input.packageName}:${input.postedAt}:$digest",
        )
    }

    private fun extractMerchant(
        title: String,
        body: String,
        source: EntrySource,
    ): String {
        val patterns = listOf(
            Regex("""(?:向|在)(.{1,36}?)(?:付款|支付|消费|购买)"""),
            Regex("""(?:商户|收款方)[：:]\s*([^，。,；;\s]{1,36})"""),
        )
        patterns.forEach { pattern ->
            val value = pattern.find(body)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            if (value.isNotBlank() && value != "你" && !value.all { it.isDigit() }) return value
        }
        val genericTitles = setOf(
            "支付宝",
            "交易提醒",
            "微信支付",
            "微信支付凭证",
            "付款成功",
            "支付成功",
            "扣款通知",
        )
        if (title.isNotBlank() && title !in genericTitles && !title.contains("通知")) return title.take(40)
        return when (source) {
            EntrySource.ALIPAY_NOTIFICATION -> "支付宝未识别商户"
            else -> "微信未识别商户"
        }
    }

    private val alipayTransactionReminder = Regex(
        """你有一笔\s*[¥￥]?\s*\d+(?:\.\d{1,2})?\s*元的(?:支出|付款|消费)""",
    )
}
