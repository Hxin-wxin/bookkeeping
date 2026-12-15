package com.yoga.bookkeeping.domain

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

object Money {
    fun parseToCents(input: String): Long? {
        return parseAmount(input)?.takeIf { it > 0 }
    }

    /** Parses a non-negative amount. Zero is a valid strict monthly quota. */
    fun parseNonNegativeToCents(input: String): Long? {
        return parseAmount(input)
    }

    private fun parseAmount(input: String): Long? {
        val clean = input.trim()
            .replace(",", "")
            .replace("¥", "")
            .replace("￥", "")
            .replace("元", "")
            .replace(" ", "")
        if (!Regex("""\d+(\.\d{1,2})?""").matches(clean)) return null
        return runCatching {
            BigDecimal(clean).movePointRight(2).setScale(0, RoundingMode.UNNECESSARY).longValueExact()
        }.getOrNull()?.takeIf { it >= 0 }
    }

    fun format(cents: Long): String {
        val symbols = DecimalFormatSymbols(Locale.CHINA)
        val format = DecimalFormat("#,##0.00", symbols)
        return "¥" + format.format(BigDecimal.valueOf(cents, 2))
    }

    fun plain(cents: Long): String =
        BigDecimal.valueOf(cents, 2).setScale(2, RoundingMode.UNNECESSARY).toPlainString()
}
