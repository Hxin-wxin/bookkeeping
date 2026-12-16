package com.yoga.bookkeeping.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 墨绿 + 暖白的中性配色。
 *
 * 记账工具的界面需要长时间停留，主色只负责"结构"，不承担情绪表达；
 * 金额的正负、待确认、冲突这些小语义交给 [LedgerSemanticColors] 里的固定色，
 * 这样换成深色模式或系统主题时，语义不会漂移。
 */
internal val InkGreen10 = Color(0xFF0E2A23)
internal val InkGreen20 = Color(0xFF163A31)
internal val InkGreen30 = Color(0xFF2F5D50)
internal val InkGreen40 = Color(0xFF3D6E5F)
internal val InkGreen80 = Color(0xFF9CCBB8)
internal val InkGreen90 = Color(0xFFD7E7DF)

internal val WarmPaper = Color(0xFFFBFAF7)
internal val WarmPaperDim = Color(0xFFF4F2EC)
internal val WarmContainer = Color(0xFFEDEBE4)
internal val WarmContainerHigh = Color(0xFFE4E2DA)

internal val Graphite = Color(0xFF1B1F1D)
internal val GraphiteSoft = Color(0xFF43524C)
internal val Salt = Color(0xFFFFFFFF)

internal val NightBase = Color(0xFF111614)
internal val NightSurface = Color(0xFF161C1A)
internal val NightContainer = Color(0xFF1E2623)
internal val NightContainerHigh = Color(0xFF27302C)
internal val NightOnSurface = Color(0xFFE3E8E4)
internal val NightOnSurfaceVariant = Color(0xFFB3BDB7)

internal val AmberInk = Color(0xFF8A6A1F)
internal val AmberContainer = Color(0xFFF3E4BE)
internal val AmberOnContainer = Color(0xFF3D2E00)
internal val AmberInkDark = Color(0xFFE0C27C)
internal val AmberContainerDark = Color(0xFF4A3B12)

internal val ErrorInk = Color(0xFFB3261E)
internal val ErrorContainerLight = Color(0xFFF9DEDC)
internal val ErrorOnContainerLight = Color(0xFF410E0B)
internal val ErrorInkDark = Color(0xFFFFB4AB)
internal val ErrorContainerDark = Color(0xFF8C1D18)