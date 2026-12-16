package com.yoga.bookkeeping.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 全 App 唯一的一套动效参数。
 *
 * 之前没有任何动画，现在也不追求"到处都在动"：只给状态变化加过渡，
 * 时长压在 140–260ms 之间，视线不会被拖住。
 */
object Motion {
    const val Instant = 90
    const val Short = 140
    const val Medium = 220
    const val Long = 320

    val Standard: Easing = FastOutSlowInEasing

    /** 卡片、列表项进出场：轻一点，带一点回弹。 */
    val Gentle: Easing = CubicBezierEasing(0.22f, 0.61f, 0.36f, 1f)

    fun <T> standard(duration: Int = Medium): TweenSpec<T> = tween(duration, easing = Standard)

    fun <T> gentle(duration: Int = Long): TweenSpec<T> = tween(duration, easing = Gentle)

    fun <T> springy(): FiniteAnimationSpec<T> = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = Spring.StiffnessMediumLow,
    )
}

/**
 * 尺寸 token。改造前页面上散落着 12/16/18/20/72 这样的魔术数，
 * 首屏看起来"每块都在自己呼吸"，这里固定成四档间距。
 */
object Dimens {
    val Hairline: Dp = 1.dp
    val Tight: Dp = 4.dp
    val Small: Dp = 8.dp
    val Item: Dp = 12.dp
    val Gutter: Dp = 16.dp
    val Section: Dp = 24.dp
    val CardPadding: Dp = 18.dp
    val AmountColumn: Dp = 108.dp
    val TypeBadge: Dp = 34.dp
    val ChartBar: Dp = 8.dp

    /** 列表底部为悬浮按钮和导航栏预留的空间。 */
    val ListBottomInset: Dp = 104.dp
}