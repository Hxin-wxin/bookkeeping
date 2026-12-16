package com.yoga.bookkeeping.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.ui.formatTime
import com.yoga.bookkeeping.ui.theme.Dimens
import com.yoga.bookkeeping.ui.theme.LedgerTheme
import com.yoga.bookkeeping.ui.theme.Motion

/**
 * 账目卡片。
 *
 * 改造前这里把「时间 · 类型 · 渠道 · 分类」拼成一行 bodySmall，扫读时几乎无法定位金额。
 * 现在拆成三层：类型圆标 / 商户与来源 / 金额与时间，金额固定右侧列宽，列表滚动时不会左右跳。
 */
@Composable
fun EntryCard(
    view: EntryView,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entry = view.entry
    val muted = entry.status == EntryStatus.VOID
    val container by animateColorAsState(
        targetValue = when {
            muted -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            entry.status == EntryStatus.PENDING -> MaterialTheme.colorScheme.surfaceContainerHigh
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = tween(Motion.Medium),
        label = "entryCardBg",
    )

    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = container),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Dimens.Gutter, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(Dimens.Item),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EntryTypeBadge(type = entry.type, muted = muted)

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.merchant.ifBlank {
                        view.categoryName ?: if (entry.type == EntryType.TRANSFER) "渠道间转账" else "未填写商户"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (muted) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(view.channelName)
                        if (entry.type == EntryType.TRANSFER && view.targetChannelName != null) {
                            append(" → ")
                            append(view.targetChannelName)
                        } else if (!view.categoryName.isNullOrBlank()) {
                            append(" · ")
                            append(view.parentCategoryName?.let { "$it · " }.orEmpty())
                            append(view.categoryName)
                        } else if (entry.type != EntryType.TRANSFER) {
                            append(" · 未分类")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                StatusRow(status = entry.status, source = entry.source.label)
            }

            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.widthIn(min = Dimens.AmountColumn),
            ) {
                AmountText(
                    amountCents = entry.amountCents,
                    type = entry.type,
                    muted = muted,
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = formatTime(entry.occurredAt),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatusRow(status: EntryStatus, source: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = source,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
        AnimatedVisibility(
            visible = status != EntryStatus.CONFIRMED,
            enter = fadeIn(tween(Motion.Short)) + scaleIn(initialScale = 0.9f),
            exit = fadeOut(tween(Motion.Instant)) + scaleOut(targetScale = 0.9f),
        ) {
            val (label, bg, fg) = when (status) {
                EntryStatus.PENDING -> Triple(
                    "待确认",
                    LedgerTheme.colors.pendingContainer,
                    LedgerTheme.colors.onPendingContainer,
                )
                EntryStatus.VOID -> Triple(
                    "已作废",
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.onErrorContainer,
                )
                EntryStatus.CONFIRMED -> Triple("", MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.onSurface)
            }
            Surface(color = bg, contentColor = fg, shape = CircleShape) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 1.dp),
                )
            }
        }
    }
}