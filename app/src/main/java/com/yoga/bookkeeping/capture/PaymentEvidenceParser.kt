package com.yoga.bookkeeping.capture

import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EvidencePlatform
import java.math.BigDecimal
import java.math.RoundingMode
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

data class ParsedPaymentEvidence(
    val platform: EvidencePlatform,
    val type: EntryType,
    val amountCents: Long,
    val occurredAt: Long,
    val timeEstimated: Boolean,
    val merchant: String,
    val externalId: String?,
    val contentHash: String,
    val withdrawn: Boolean,
    val reason: String,
)

class EvidenceParseException(message: String) : IllegalArgumentException(message)

/**
 * Conservative parser for a single payment-detail page. OCR errors, list pages and
 * ambiguous amounts are rejected instead of being turned into ledger records.
 */
object PaymentEvidenceParser {
    private val datePatterns = listOf(
        Regex("""(20\d{2})[-/年](\d{1,2})[-/月](\d{1,2})日?\s+(\d{1,2})[:：](\d{2})(?:[:：](\d{2}))?"""),
    )
    private val labeledAmount = Regex(
        """(?:交易金额|付款金额|实付金额|实付款|订单金额|退款金额|收款金额)\s*[：:]?\s*(?:人民币)?\s*[¥￥]?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
    )
    private val currencyAmount = Regex("""[¥￥]\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""")
    private val idPatterns = listOf(
        Regex("""交易(?:订单)?(?:单)?号\s*[：:]?\s*([A-Za-z0-9_-]{8,})"""),
        Regex("""(?:订单号|交易单号)\s*[：:]?\s*([A-Za-z0-9_-]{8,})"""),
    )
    private val merchantLabels = listOf("商户名称", "商户全称", "收款方", "商家", "交易对方", "商户")
    private val successSignals = listOf("支付成功", "付款成功", "交易成功", "已支付", "已付款", "扣款成功")
    private val refundSignals = listOf("退款成功", "已退款", "退款到账", "已退回")
    private val incomeSignals = listOf("收款到账", "已收款", "向你付款")
    private val withdrawnSignals = listOf("交易关闭", "已关闭", "未付款", "支付失败", "付款失败", "已取消", "已撤销")
    private val transferSignals = listOf("转账", "还款", "提现", "充值", "信用卡还款")

    fun parse(text: String, receivedAt: Long): ParsedPaymentEvidence {
        val normalized = text.replace('\u00A0', ' ').replace('：', ':').trim()
        if (normalized.length < 8) throw EvidenceParseException("没有读到足够的付款详情")
        val lines = normalized.lines().map { it.trim().replace(Regex("""\s+"""), " ") }.filter(String::isNotBlank)

        val mentionsAlipay = normalized.contains("支付宝")
        val mentionsWechat = normalized.contains("微信") || normalized.contains("财付通")
        val platform = when {
            mentionsAlipay && !mentionsWechat -> EvidencePlatform.ALIPAY
            mentionsWechat && !mentionsAlipay -> EvidencePlatform.WECHAT
            else -> throw EvidenceParseException("无法唯一确定是支付宝还是微信付款详情")
        }

        val statusLines = lines.filter { line ->
            (successSignals + refundSignals + incomeSignals + withdrawnSignals).any(line::contains)
        }.distinct()
        if (statusLines.isEmpty()) throw EvidenceParseException("详情里没有明确的交易完成或关闭状态")
        val allText = statusLines.joinToString(" ")
        val withdrawn = withdrawnSignals.any(allText::contains) &&
            !(successSignals + refundSignals).any(allText::contains)
        val isRefund = refundSignals.any(allText::contains)
        val hasSuccess = successSignals.any(allText::contains)
        val isIncome = incomeSignals.any(allText::contains)
        if (!withdrawn && !isRefund && !hasSuccess && !isIncome) {
            throw EvidenceParseException("无法确定交易状态")
        }
        if (successSignals.any(allText::contains) && withdrawnSignals.any(allText::contains)) {
            throw EvidenceParseException("付款详情同时出现成功和关闭状态，需要人工核对")
        }

        val labeledAmounts = labeledAmount.findAll(normalized).mapNotNull { parseCents(it.groupValues[1]) }.toSet()
        val currencyAmounts = lines.asSequence()
            .filterNot { line ->
                listOf("余额", "优惠", "红包", "积分", "额度", "立减", "抵扣", "银行卡尾号").any(line::contains)
            }
            .flatMap { currencyAmount.findAll(it).asSequence() }
            .mapNotNull { parseCents(it.groupValues[1]) }
            .toSet()
        val amounts = when {
            labeledAmounts.size == 1 -> labeledAmounts
            labeledAmounts.size > 1 -> throw EvidenceParseException("读到多个不同的交易金额，不能确定主金额")
            currencyAmounts.size == 1 -> currencyAmounts
            currencyAmounts.isEmpty() -> throw EvidenceParseException("没有读到明确的交易金额")
            else -> throw EvidenceParseException("读到多个金额，可能不是单笔付款详情")
        }
        val amountCents = amounts.single().takeIf { it > 0 }
            ?: throw EvidenceParseException("交易金额无效")

        val amountsInStatusLines = statusLines.filter { line ->
            labeledAmount.find(line) != null || currencyAmount.find(line) != null
        }.size
        if (statusLines.size > 1 && amountsInStatusLines > 1) {
            throw EvidenceParseException("图片里似乎有多笔交易，请只分享一笔付款详情")
        }

        val type = when {
            isRefund -> EntryType.REFUND
            transferSignals.any(normalized::contains) -> EntryType.TRANSFER
            isIncome && !hasSuccess -> EntryType.INCOME
            else -> EntryType.EXPENSE
        }
        val externalId = idPatterns.firstNotNullOfOrNull { pattern ->
            pattern.find(normalized)?.groupValues?.getOrNull(1)
        }
        val merchant = extractMerchant(lines)
        val parsedTime = parseTime(normalized)
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(24)
        return ParsedPaymentEvidence(
            platform = platform,
            type = type,
            amountCents = amountCents,
            occurredAt = parsedTime ?: receivedAt,
            timeEstimated = parsedTime == null,
            merchant = merchant,
            externalId = externalId,
            contentHash = "${platform.name}:$digest",
            withdrawn = withdrawn,
            reason = when {
                withdrawn -> "付款详情明确显示交易未完成或已关闭"
                type == EntryType.TRANSFER -> "付款详情包含转账、充值、提现或还款，需要确认是否计入消费"
                else -> "来自用户主动分享的付款详情，需要确认后入账"
            },
        )
    }

    private fun extractMerchant(lines: List<String>): String {
        lines.forEachIndexed { index, line ->
            merchantLabels.forEach { label ->
                val match = Regex("""^${Regex.escape(label)}\s*[：:]?\s*(.*)$""").find(line)
                if (match != null) {
                    val sameLine = match.groupValues[1].trim().trim('，', ',', '。')
                    val value = sameLine.ifBlank { lines.getOrNull(index + 1).orEmpty().trim() }
                    if (value.isNotBlank() &&
                        value.length <= 60 &&
                        value !in merchantLabels &&
                        !value.contains("订单号") &&
                        !value.contains("交易单号")
                    ) return value
                }
            }
        }
        return "未识别商户"
    }

    private fun parseTime(text: String): Long? {
        datePatterns.forEach { pattern ->
            val match = pattern.find(text) ?: return@forEach
            val values = match.groupValues
            val result = runCatching {
                LocalDateTime.of(
                    values[1].toInt(),
                    values[2].toInt(),
                    values[3].toInt(),
                    values[4].toInt(),
                    values[5].toInt(),
                    values[6].ifBlank { "0" }.toInt(),
                ).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }

    private fun parseCents(raw: String): Long? = runCatching {
        BigDecimal(raw.replace(",", ""))
            .setScale(2, RoundingMode.UNNECESSARY)
            .movePointRight(2)
            .longValueExact()
    }.getOrNull()
}
