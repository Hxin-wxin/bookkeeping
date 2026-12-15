package com.yoga.bookkeeping.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.Money

@Composable
fun EntryCard(
    view: EntryView,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entry = view.entry
    val muted = entry.status == EntryStatus.VOID
    Card(
        modifier = modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(
            containerColor = if (muted) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.merchant.ifBlank {
                        view.categoryName ?: if (entry.type == EntryType.TRANSFER) "渠道间转账" else "未填写商户"
                    },
                    fontWeight = FontWeight.SemiBold,
                    color = if (muted) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildString {
                        append(formatDateTime(entry.occurredAt))
                        append(" · ")
                        append(entry.type.label)
                        append(" · ")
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
                )
                Text(
                    text = "${entry.source.label} · ${entry.status.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = when (entry.status) {
                        EntryStatus.PENDING -> MaterialTheme.colorScheme.tertiary
                        EntryStatus.CONFIRMED -> MaterialTheme.colorScheme.primary
                        EntryStatus.VOID -> MaterialTheme.colorScheme.error
                    },
                )
            }
            Text(
                text = (if (entry.type == EntryType.INCOME) "+" else if (entry.type == EntryType.REFUND) "−" else "") +
                    Money.format(entry.amountCents),
                fontWeight = FontWeight.Bold,
                color = when {
                    muted -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
                    entry.type == EntryType.INCOME -> Color(0xFF16825D)
                    entry.type == EntryType.REFUND -> Color(0xFFC26A00)
                    else -> MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}

@Composable
fun <T> DropdownSelector(
    label: String,
    selected: T?,
    options: List<Pair<T, String>>,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = modifier) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box {
            OutlinedButton(
                onClick = { expanded = true },
                enabled = enabled,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    options.firstOrNull { it.first == selected }?.second ?: "请选择",
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(" ▾")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (value, text) ->
                    DropdownMenuItem(
                        text = { Text(text) },
                        onClick = {
                            expanded = false
                            onSelect(value)
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun SectionCard(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    content: @Composable (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth().then(
            if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier,
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (subtitle != null) {
                        Text(
                            subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                trailing?.invoke()
            }
            content?.invoke()
        }
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
