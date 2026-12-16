package com.yoga.bookkeeping.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

private val LightColors = lightColorScheme(
    primary = InkGreen30,
    onPrimary = Salt,
    primaryContainer = InkGreen90,
    onPrimaryContainer = InkGreen10,
    secondary = InkGreen40,
    onSecondary = Salt,
    secondaryContainer = Color(0xFFDCE7E2),
    onSecondaryContainer = InkGreen10,
    tertiary = AmberInk,
    onTertiary = Salt,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberOnContainer,
    background = WarmPaper,
    onBackground = Graphite,
    surface = WarmPaper,
    onSurface = Graphite,
    surfaceVariant = WarmContainer,
    onSurfaceVariant = GraphiteSoft,
    surfaceContainerLowest = Salt,
    surfaceContainerLow = Color(0xFFF7F5EF),
    surfaceContainer = WarmPaperDim,
    surfaceContainerHigh = WarmContainer,
    surfaceContainerHighest = WarmContainerHigh,
    outline = Color(0xFF7C8A84),
    outlineVariant = Color(0xFFCFD7D1),
    error = ErrorInk,
    onError = Salt,
    errorContainer = ErrorContainerLight,
    onErrorContainer = ErrorOnContainerLight,
    inverseSurface = Graphite,
    inverseOnSurface = WarmPaper,
    inversePrimary = InkGreen80,
    surfaceTint = InkGreen30,
)

private val DarkColors = darkColorScheme(
    primary = InkGreen80,
    onPrimary = InkGreen10,
    primaryContainer = InkGreen20,
    onPrimaryContainer = InkGreen90,
    secondary = Color(0xFFB6C9C1),
    onSecondary = InkGreen10,
    secondaryContainer = Color(0xFF2B3B35),
    onSecondaryContainer = Color(0xFFD8E5DF),
    tertiary = AmberInkDark,
    onTertiary = Color(0xFF3D2E00),
    tertiaryContainer = AmberContainerDark,
    onTertiaryContainer = Color(0xFFF7E3B5),
    background = NightBase,
    onBackground = NightOnSurface,
    surface = NightSurface,
    onSurface = NightOnSurface,
    surfaceVariant = NightContainer,
    onSurfaceVariant = NightOnSurfaceVariant,
    surfaceContainerLowest = Color(0xFF0C110F),
    surfaceContainerLow = NightContainer,
    surfaceContainer = Color(0xFF1B2320),
    surfaceContainerHigh = NightContainerHigh,
    surfaceContainerHighest = Color(0xFF2F3934),
    outline = Color(0xFF8C9A93),
    outlineVariant = Color(0xFF3B4641),
    error = ErrorInkDark,
    onError = Color(0xFF690005),
    errorContainer = ErrorContainerDark,
    onErrorContainer = Color(0xFFFFDAD6),
    inverseSurface = NightOnSurface,
    inverseOnSurface = Color(0xFF212725),
    inversePrimary = InkGreen30,
    surfaceTint = InkGreen80,
)

/** 卡片用 20dp、弹层用 28dp，跟列表的 16dp 间距一起构成固定的圆角节奏。 */
private val LedgerShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun BookkeepingTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    /** 默认关闭动态取色：账本需要一个稳定的身份色，而不是跟着壁纸变。 */
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor ->
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        darkTheme -> DarkColors
        else -> LightColors
    }

    CompositionLocalProvider(LocalLedgerColors provides semanticColors(darkTheme)) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = LedgerShapes,
            content = content,
        )
    }
}