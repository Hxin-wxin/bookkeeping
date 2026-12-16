package com.yoga.bookkeeping.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.Money
import com.yoga.bookkeeping.ui.theme.Dimens
import com.yoga.bookkeeping.ui.theme.LedgerTheme
import com.yoga.bookkeeping.ui.theme.Motion
import com.yoga.bookkeeping.ui.theme.tabularNumbers

/**
 * 金额文本：符号、颜色、等宽数字三件事只在这里做一次。
 *
 * 之前收入绿和退款橙是散在界面里的十六进制值，现在统一取 [LedgerTheme.colors]，
 * 颜色变化也带过渡，确认、作废时不会突然跳色。
 */
@Composable
fun AmountText(
    amountCents: Long,
    type: EntryType,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    maxLines: Int = 1,
) {
    val semantic = LedgerTheme.colors
    val target = when {
        muted -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
        type == EntryType.INCOME -> semantic.income
        type == EntryType.REFUND -> semantic.refund
        else -> MaterialTheme.colorScheme.onSurface
    }
    val color by animateColorAsState(target, animationSpec = tween(Motion.Short), label = "amountColor")
    val sign = when (type) {
        EntryType.INCOME -> "+"
        EntryType.REFUND -> "−"
        else -> ""
    }
    Text(
        text = sign + Money.format(amountCents),
        modifier = modifier,
        style = style.tabularNumbers(),
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        textAlign = TextAlign.End,
    )
}

/** 列表左侧的类型圆标，用颜色和图标代替原来"一行文字里塞类型"的做法。 */
@Composable
fun EntryTypeBadge(
    type: EntryType,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    size: Dp = Dimens.TypeBadge,
) {
    val semantic = LedgerTheme.colors
    val container = when {
        muted -> MaterialTheme.colorScheme.surfaceContainerHigh
        type == EntryType.INCOME -> semantic.incomeContainer
        type == EntryType.REFUND -> semantic.refundContainer
        type == EntryType.TRANSFER -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val content = when {
        muted -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        type == EntryType.INCOME -> semantic.income
        type == EntryType.REFUND -> semantic.refund
        type == EntryType.TRANSFER -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val animatedContainer by animateColorAsState(container, tween(Motion.Medium), label = "badgeBg")
    val animatedContent by animateColorAsState(content, tween(Motion.Medium), label = "badgeIcon")
    Box(
        modifier = modifier
            .size(size)
            .background(animatedContainer, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = type.badgeIcon(),
            contentDescription = type.label,
            tint = animatedContent,
            modifier = Modifier.size(size * 0.5f),
        )
    }
}

private fun EntryType.badgeIcon(): ImageVector = when (this) {
    EntryType.EXPENSE -> Icons.Outlined.ShoppingCart
    EntryType.INCOME -> Icons.Outlined.Payments
    EntryType.REFUND -> Icons.Outlined.Restore
    EntryType.TRANSFER -> Icons.Outlined.SwapHoriz
}

/** 状态小圆点：只在待确认和冲突时出现，避免每条记录都挂一个标签。 */
@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier, size: Dp = 6.dp) {
    Box(modifier.size(size).background(color, CircleShape))
}