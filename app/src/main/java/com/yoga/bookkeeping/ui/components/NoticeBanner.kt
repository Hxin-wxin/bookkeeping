package com.yoga.bookkeeping.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yoga.bookkeeping.ui.theme.Dimens
import com.yoga.bookkeeping.ui.theme.LedgerTheme

enum class NoticeTone { Info, Caution, Danger }

/**
 * 首屏提示条。
 *
 * 改造前"通知未授权"和"该备份了"是两张并列的大卡片，各自带长文案和按钮，
 * 一起出现时把账目本身挤到首屏之外。现在同一时刻只显示优先级最高的一条。
 */
@Composable
fun NoticeBanner(
    title: String,
    message: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    tone: NoticeTone = NoticeTone.Caution,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val container: Color
    val accent: Color
    when (tone) {
        NoticeTone.Info -> {
            container = MaterialTheme.colorScheme.secondaryContainer
            accent = MaterialTheme.colorScheme.onSecondaryContainer
        }
        NoticeTone.Caution -> {
            container = LedgerTheme.colors.pendingContainer
            accent = LedgerTheme.colors.onPendingContainer
        }
        NoticeTone.Danger -> {
            container = MaterialTheme.colorScheme.errorContainer
            accent = MaterialTheme.colorScheme.onErrorContainer
        }
    }
    Card(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = container, contentColor = accent),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = Dimens.Gutter, end = 8.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(Dimens.Item),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(
                    message,
                    style = MaterialTheme.typography.bodySmall,
                    color = accent.copy(alpha = 0.85f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (actionLabel != null && onAction != null) {
                TextButton(onClick = onAction) { Text(actionLabel, color = accent) }
            }
        }
    }
}