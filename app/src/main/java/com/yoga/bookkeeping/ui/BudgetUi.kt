package com.yoga.bookkeeping.ui

import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yoga.bookkeeping.domain.BudgetState
import com.yoga.bookkeeping.domain.LedgerMath
import com.yoga.bookkeeping.domain.Money
import com.yoga.bookkeeping.domain.MonthBudget
import com.yoga.bookkeeping.domain.SpendingSummary
import com.yoga.bookkeeping.ui.theme.Motion
import java.time.YearMonth

@Composable
fun MonthBudgetCard(
    month: YearMonth,
    budget: MonthBudget,
    summary: SpendingSummary,
    onClick: () -> Unit,
) {
    val progress = LedgerMath.budgetProgress(summary, budget.effectiveAmountCents)
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            if (progress.limitCents == null) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (month == YearMonth.now()) "本月额度" else "${formatMonth(month)}额度",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text("未设置额度", style = MaterialTheme.typography.titleMedium)
                    }
                    TextButton(onClick = onClick) { Text("设置额度") }
                }
            } else {
                Text(
                    if (month == YearMonth.now()) "本月额度" else "${formatMonth(month)}额度",
                    fontWeight = FontWeight.SemiBold,
                )
                val limit = progress.limitCents
                val fraction = when {
                    limit == 0L -> if (progress.spentCents > 0) 1f else 0f
                    else -> (progress.spentCents.toDouble() / limit.toDouble()).coerceIn(0.0, 1.0).toFloat()
                }
                val animatedFraction by animateFloatAsState(
                    targetValue = fraction,
                    animationSpec = tween(Motion.Long),
                    label = "monthBudgetBar",
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(Money.format(limit), modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    Text(
                        progress.state.label,
                        color = when (progress.state) {
                            BudgetState.EXCEEDED, BudgetState.REACHED -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.primary
                        },
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(
                    Modifier.fillMaxWidth().height(10.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    if (fraction > 0f) {
                        Box(
                            Modifier.fillMaxWidth(animatedFraction).height(10.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (progress.state == BudgetState.EXCEEDED || progress.state == BudgetState.REACHED)
                                        MaterialTheme.colorScheme.error
                                    else MaterialTheme.colorScheme.primary,
                                ),
                        )
                    }
                }
                val remaining = progress.remainingCents ?: 0
                Text(
                    when (progress.state) {
                        BudgetState.EXCEEDED -> "已超支 ${Money.format(-remaining)}"
                        BudgetState.REACHED -> "剩余 ¥0.00"
                        else -> "已用 ${Money.format(progress.spentCents)} · 剩余 ${Money.format(remaining)}"
                    },
                    fontWeight = FontWeight.Medium,
                )
                val source = if (budget.hasOverride) "本月使用单月例外" else "跟随经常性额度"
                Text(source, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onClick) { Text("管理额度") }
            }
        }
    }
}

@Composable
fun BudgetEditorDialog(
    month: YearMonth,
    budget: MonthBudget,
    canEditRecurring: Boolean,
    onSaveOverride: (Long) -> Unit,
    onClearOverride: () -> Unit,
    onSaveRecurring: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    var overrideText by remember(month, budget) {
        mutableStateOf(budget.overrideAmountCents?.let(Money::plain).orEmpty())
    }
    var recurringText by remember(month, budget) {
        mutableStateOf(budget.recurringAmountCents?.let(Money::plain).orEmpty())
    }
    var error by remember(month, budget) { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(18.dp),
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
        ) {
            Column(
                Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("${formatMonth(month)}额度", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(
                    when (budget.effectiveAmountCents) {
                        null -> "这个月当前没有额度。"
                        else -> "当前生效额度：${Money.format(budget.effectiveAmountCents!!)}" +
                            if (budget.hasOverride) "（单月例外）" else "（经常性额度）"
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text("只设置这个月", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "单月例外只影响 ${formatMonth(month)}。填 0 表示这个月不允许有任何净支出。",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = overrideText,
                    onValueChange = { overrideText = it.filter { char -> char.isDigit() || char == '.' }.take(14); error = null },
                    label = { Text("本月额度（元）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val cents = Money.parseNonNegativeToCents(overrideText)
                            if (cents == null) error = "请输入不小于 0、最多两位小数的金额"
                            else {
                                onSaveOverride(cents)
                                onDismiss()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("保存单月额度") }
                    if (budget.hasOverride) {
                        TextButton(onClick = {
                            onClearOverride()
                            onDismiss()
                        }) { Text("清除例外") }
                    }
                }
                if (canEditRecurring) {
                    HorizontalDivider()
                    Text("从 ${formatMonth(month)} 起沿用", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "修改经常性额度只影响本月及以后没有单月例外的月份；过去的月份不会改变。清除后从本月起不再自动设置额度。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = recurringText,
                        onValueChange = { recurringText = it.filter { char -> char.isDigit() || char == '.' }.take(14); error = null },
                        label = { Text("经常性月额度（元）") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                val cents = Money.parseNonNegativeToCents(recurringText)
                                if (cents == null) error = "请输入不小于 0、最多两位小数的金额"
                                else {
                                    onSaveRecurring(cents)
                                    onDismiss()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("保存并沿用") }
                        TextButton(onClick = {
                            onSaveRecurring(null)
                            onDismiss()
                        }) { Text("清除经常性额度") }
                    }
                } else {
                    Text(
                        "历史月份仍可设置单月例外，但不能从过去开始修改经常性额度。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
            }
        }
    }
}
