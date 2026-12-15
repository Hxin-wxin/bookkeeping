package com.yoga.bookkeeping.importer

import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import java.math.BigDecimal
import java.math.RoundingMode
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

object BillCsvParser {
    private val directories = listOf(
        "交易时间" to "time",
        "付款时间" to "time",
        "创建时间" to "time",
        "金额" to "amount",
        "金额(元)" to "amount",
        "交易金额" to "amount",
        "发生金额" to "amount",
        "收/支" to "direction",
        "收支" to "direction",
        "资金方向" to "direction",
        "交易类型" to "type",
        "交易分类" to "type",
        "交易对方" to "merchant",
        "商户名称" to "merchant",
        "商品说明" to "description",
        "商品" to "description",
        "商品名称" to "description",
        "收/付款方式" to "payment",
        "支付方式" to "payment",
        "付款方式" to "payment",
        "交易状态" to "status",
        "当前状态" to "status",
        "交易订单号" to "order",
        "交易单号" to "order",
        "订单号" to "order",
        "备注" to "note",
    )
    private val dateFormats = listOf(
        "yyyy-M-d H:m:s",
        "yyyy/M/d H:m:s",
        "yyyy-M-d H:m",
        "yyyy/M/d H:m",
        "yyyy-MM-dd'T'HH:mm:ss",
    ).map(DateTimeFormatter::ofPattern)

    fun parse(
        bytes: ByteArray,
        filename: String,
        sourceHint: EntrySource? = null,
    ): ParsedBillFile {
        val rows = Csv.decode(bytes)
        val headerIndex = rows.take(40).indexOfFirst { row ->
            val normalized = row.map(::normalizeHeader).toSet()
            normalized.any { it.startsWith("交易时间") || it.startsWith("付款时间") } &&
                normalized.any { it.startsWith("金额") } &&
                normalized.any { it.startsWith("收/支") || it == "收支" }
        }
        require(headerIndex >= 0) { "没有找到包含交易时间、金额和收支方向的表头；该文件尚不是已支持的账单格式" }
        val headers = rows[headerIndex].map(::normalizeHeader)
        val source = sourceHint ?: detectSource(filename, rows.take(headerIndex), headers)
            ?: error("无法确定账单来自支付宝还是微信，请手动选择来源")

        val index = mutableMapOf<String, Int>()
        headers.forEachIndexed { column, header ->
            val canonical = directories.firstOrNull { (alias, _) -> normalizeHeader(alias) == header }?.second
            if (canonical != null && canonical !in index) index[canonical] = column
        }
        require("time" in index) { "账单缺少交易时间列" }
        require("amount" in index) { "账单缺少金额列" }
        require("direction" in index) { "账单缺少收支方向列" }

        val warnings = mutableListOf<String>()
        val records = buildList {
            rows.drop(headerIndex + 1).forEachIndexed { rowOffset, row ->
                if (row.all { it.isBlank() }) return@forEachIndexed
                val timeText = row.cell(index["time"])
                val amountText = row.cell(index["amount"])
                val occurredAt = parseTime(timeText)
                val amountCents = parseAmount(amountText)
                if (occurredAt == null || amountCents == null) {
                    warnings += "数据第 ${headerIndex + rowOffset + 2} 行：时间“$timeText”或金额“$amountText”无法理解，已跳过"
                    return@forEachIndexed
                }
                val direction = row.cell(index["direction"])
                val rawType = row.cell(index["type"])
                val rawStatus = row.cell(index["status"])
                val merchant = row.cell(index["merchant"]).ifBlank {
                    row.cell(index["description"])
                }
                val note = listOf(
                    row.cell(index["description"]),
                    row.cell(index["note"]),
                    rawType,
                ).map(String::trim).filter(String::isNotBlank).distinct().joinToString("；")
                val payment = row.cell(index["payment"])
                add(
                    classify(
                        source = source,
                        occurredAt = occurredAt,
                        amountCents = amountCents,
                        direction = direction,
                        rawType = rawType,
                        rawStatus = rawStatus,
                        merchant = merchant.ifBlank { "未知商户" },
                        note = note,
                        payment = payment,
                        orderId = row.cell(index["order"]).ifBlank { null },
                    ),
                )
            }
        }
        return ParsedBillFile(source, records, warnings)
    }

    fun classify(
        source: EntrySource,
        occurredAt: Long,
        amountCents: Long,
        direction: String,
        rawType: String,
        rawStatus: String,
        merchant: String,
        note: String,
        payment: String,
        orderId: String?,
    ): BillRecord {
        val typeText = "$direction $rawType $rawStatus $note"
        val channelCode = when (source) {
            EntrySource.WECHAT_BILL -> "WECHAT"
            EntrySource.ALIPAY_BILL -> "ALIPAY"
            else -> when {
                payment.contains("支付宝") -> "ALIPAY"
                payment.contains("微信") -> "WECHAT"
                payment.contains("现金") -> "CASH"
                else -> "BANK"
            }
        }
        val normalizedDirection = direction.trim()
        val finance = listOf("理财", "基金", "余额宝", "零钱通", "买入", "卖出", "申购", "赎回")
            .any { typeText.contains(it) }
        val transfer = listOf("转账", "提现", "充值", "还款", "信用卡还款", "零钱提现", "转入零钱通")
            .any { typeText.contains(it) }
        val redPacket = typeText.contains("红包")
        val refund = typeText.contains("退款") || typeText.contains("退回") ||
            (normalizedDirection.contains("收入") && typeText.contains("退"))
        val failed = listOf("关闭", "取消", "失败", "等待付款", "未支付").any { typeText.contains(it) }

        val (type, status, included, reason) = when {
            finance -> Classified(EntryType.TRANSFER, EntryStatus.PENDING, false, "理财资金变化，不进入消费统计")
            failed -> Classified(EntryType.EXPENSE, EntryStatus.PENDING, false, "交易未完成或已关闭，默认忽略")
            refund -> Classified(
                EntryType.REFUND,
                EntryStatus.PENDING,
                true,
                "退款需要确认并尽量关联原支出",
            )
            transfer -> Classified(EntryType.TRANSFER, EntryStatus.PENDING, true, "可能是渠道间转账，需要你判断")
            redPacket -> Classified(EntryType.EXPENSE, EntryStatus.PENDING, true, "红包用途不明确，需要你判断")
            normalizedDirection.contains("支出") && amountCents > 0 && !orderId.isNullOrBlank() ->
                Classified(EntryType.EXPENSE, EntryStatus.CONFIRMED, true, "官方账单中明确的支出")
            normalizedDirection.contains("收入") && amountCents > 0 && !orderId.isNullOrBlank() ->
                Classified(EntryType.INCOME, EntryStatus.CONFIRMED, true, "官方账单中明确的收入")
            normalizedDirection.contains("支出") ->
                Classified(
                    EntryType.EXPENSE,
                    EntryStatus.PENDING,
                    true,
                    "官方账单方向明确，但缺少可用于自动确认的交易单号",
                )
            normalizedDirection.contains("收入") ->
                Classified(
                    EntryType.INCOME,
                    EntryStatus.PENDING,
                    true,
                    "官方账单方向明确，但缺少可用于自动确认的交易单号",
                )
            else -> Classified(EntryType.EXPENSE, EntryStatus.PENDING, true, "收支方向不明确，需要你判断")
        }
        return BillRecord(
            source = source,
            occurredAt = occurredAt,
            amountCents = amountCents,
            type = type,
            proposedStatus = status,
            included = included,
            channelCode = channelCode,
            merchant = merchant,
            note = note,
            orderId = orderId,
            rawType = rawType,
            rawStatus = rawStatus,
            reason = reason,
        )
    }

    private data class Classified(
        val type: EntryType,
        val status: EntryStatus,
        val included: Boolean,
        val reason: String,
    )

    private fun detectSource(
        filename: String,
        preamble: List<List<String>>,
        headers: List<String>,
    ): EntrySource? {
        val text = filename + "\n" + preamble.flatten().joinToString("\n") + headers.joinToString("\n")
        val saysAlipay = text.contains("支付宝", true) || text.contains("alipay", true) ||
            headers.any { it.contains("交易订单号") || it.contains("收/付款方式") }
        val saysWechat = text.contains("微信", true) || text.contains("wechat", true) || text.contains("weixin", true) ||
            headers.any { it.contains("交易单号") }
        return when {
            saysAlipay && !saysWechat -> EntrySource.ALIPAY_BILL
            saysWechat && !saysAlipay -> EntrySource.WECHAT_BILL
            text.contains("支付宝", true) && text.contains("微信", true) && filename.contains("支付宝") ->
                EntrySource.ALIPAY_BILL
            text.contains("支付宝", true) && text.contains("微信", true) && filename.contains("微信") ->
                EntrySource.WECHAT_BILL
            else -> null
        }
    }

    private fun parseAmount(value: String): Long? = runCatching {
        val clean = value.trim().replace(",", "").replace("¥", "").replace("￥", "")
            .replace("元", "").replace(" ", "")
        val decimal = BigDecimal(clean).abs().setScale(2, RoundingMode.UNNECESSARY)
        decimal.movePointRight(2).longValueExact()
    }.getOrNull()?.takeIf { it > 0 }

    private fun parseTime(value: String): Long? {
        val clean = value.trim()
        dateFormats.forEach { format ->
            try {
                return LocalDateTime.parse(clean, format).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            } catch (_: DateTimeParseException) {
                // Try the next known export format.
            }
        }
        return null
    }

    private fun normalizeHeader(raw: String): String =
        raw.replace("\uFEFF", "").replace(Regex("""\s+"""), "").trim()

    private fun List<String>.cell(index: Int?): String = index?.let { getOrNull(it)?.trim().orEmpty() }.orEmpty()
}

object Csv {
    fun decode(bytes: ByteArray): List<List<String>> {
        val withoutBom = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            bytes.copyOfRange(3, bytes.size)
        } else bytes
        val text = decodeStrictUtf8(withoutBom) ?: String(withoutBom, charset("GB18030"))
        return parseText(text)
    }

    fun parseText(text: String): List<List<String>> {
        val rows = mutableListOf<MutableList<String>>()
        var row = mutableListOf<String>()
        val field = StringBuilder()
        var quoted = false
        var index = 0
        while (index < text.length) {
            val char = text[index]
            when {
                char == '"' && quoted && index + 1 < text.length && text[index + 1] == '"' -> {
                    field.append('"')
                    index++
                }
                char == '"' -> quoted = !quoted
                char == ',' && !quoted -> {
                    row.add(field.toString())
                    field.clear()
                }
                (char == '\n' || char == '\r') && !quoted -> {
                    if (char == '\r' && index + 1 < text.length && text[index + 1] == '\n') index++
                    row.add(field.toString())
                    field.clear()
                    if (row.any { it.isNotBlank() }) rows.add(row)
                    row = mutableListOf()
                }
                else -> field.append(char)
            }
            index++
        }
        if (field.isNotEmpty() || row.isNotEmpty()) {
            row.add(field.toString())
            if (row.any { it.isNotBlank() }) rows.add(row)
        }
        return rows
    }

    private fun decodeStrictUtf8(bytes: ByteArray): String? = runCatching {
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    }.getOrNull()
}
