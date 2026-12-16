package com.yoga.bookkeeping.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * 账单里反复出现的几种"语义色"：收入、退款（负向调整）、待确认、轨道底色。
 *
 * 这些颜色不放进 ColorScheme 的原因是它们是业务含义而不是界面层级；
 * 一旦散落在各个 Composable 里写死（改造前就是 `Color(0xFF16825D)`），
 * 深色模式和换主题时就会互相打架。
 */
@Immutable
data class LedgerSemanticColors(
    val income: Color,
    val incomeContainer: Color,
    val onIncomeContainer: Color,
    val refund: Color,
    val refundContainer: Color,
    val onRefundContainer: Color,
    val pending: Color,
    val pendingContainer: Color,
    val onPendingContainer: Color,
    val chartTrack: Color,
)

private val LightSemantics = LedgerSemanticColors(
    income = Color(0xFF1E7A5A),
    incomeContainer = Color(0xFFDCF0E7),
    onIncomeContainer = Color(0xFF0B3A2B),
    refund = Color(0xFFB4690E),
    refundContainer = Color(0xFFF8E9D2),
    onRefundContainer = Color(0xFF3F2603),
    pending = AmberInk,
    pendingContainer = AmberContainer,
    onPendingContainer = AmberOnContainer,
    chartTrack = WarmContainer,
)

private val DarkSemantics = LedgerSemanticColors(
    income = Color(0xFF7FD3B2),
    incomeContainer = Color(0xFF16362B),
    onIncomeContainer = Color(0xFFCDEFE0),
    refund = Color(0xFFF2B276),
    refundContainer = Color(0xFF3A2A14),
    onRefundContainer = Color(0xFFFFDCC0),
    pending = AmberInkDark,
    pendingContainer = AmberContainerDark,
    onPendingContainer = Color(0xFFF7E3B5),
    chartTrack = NightContainerHigh,
)

internal fun semanticColors(dark: Boolean): LedgerSemanticColors =
    if (dark) DarkSemantics else LightSemantics

val LocalLedgerColors = staticCompositionLocalOf { LightSemantics }

object LedgerTheme {
    /** 业务语义色，例如 `LedgerTheme.colors.income`。 */
    val colors: LedgerSemanticColors
        @Composable
        @ReadOnlyComposable
        get() = LocalLedgerColors.current
}