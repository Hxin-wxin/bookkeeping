package com.yoga.bookkeeping.domain

enum class EntryType(val label: String) {
    EXPENSE("支出"),
    INCOME("收入"),
    REFUND("退款"),
    TRANSFER("转账"),
}

enum class EntryStatus(val label: String) {
    PENDING("待确认"),
    CONFIRMED("已确认"),
    VOID("已作废"),
}

enum class EntrySource(val label: String) {
    MANUAL("手工记账"),
    ALIPAY_NOTIFICATION("支付宝通知"),
    WECHAT_NOTIFICATION("微信付款通知"),
    ALIPAY_BILL("支付宝账单"),
    WECHAT_BILL("微信账单"),
    RESTORED("备份恢复"),
}

enum class CategoryKind { EXPENSE, INCOME }

data class Channel(
    val id: Long,
    val name: String,
    val code: String,
    val active: Boolean,
    val sortOrder: Int,
)

data class Category(
    val id: Long,
    val name: String,
    val parentId: Long?,
    val kind: CategoryKind,
    val active: Boolean,
    val sortOrder: Int,
)

data class LedgerEntry(
    val id: Long = 0,
    val type: EntryType,
    val status: EntryStatus,
    val amountCents: Long,
    val occurredAt: Long,
    val channelId: Long,
    val categoryId: Long? = null,
    val merchant: String = "",
    val note: String = "",
    val source: EntrySource,
    val sourceKey: String? = null,
    val originalEvidence: String = "",
    val transferTargetChannelId: Long? = null,
    val relatedEntryId: Long? = null,
    val importId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val confirmedAt: Long? = if (status == EntryStatus.CONFIRMED) createdAt else null,
)

data class EntryView(
    val entry: LedgerEntry,
    val channelName: String,
    val targetChannelName: String?,
    val categoryName: String?,
    val parentCategoryName: String?,
    val topCategoryId: Long?,
)

data class ClassificationRule(
    val id: Long = 0,
    val merchantPattern: String,
    val categoryId: Long,
    val active: Boolean = true,
)

data class AuditRecord(
    val id: Long = 0,
    val entryId: Long?,
    val action: String,
    val details: String,
    val createdAt: Long = System.currentTimeMillis(),
)

data class ImportSummary(
    val id: Long,
    val source: EntrySource,
    val filename: String,
    val importedAt: Long,
    val insertedCount: Int,
    val mergedCount: Int,
    val excludedCount: Int,
    val undone: Boolean,
)

data class StoredSettings(
    val appLockEnabled: Boolean = false,
    val backupReminderDays: Int = 7,
    val lastBackupAt: Long? = null,
    val backupReminderEnabled: Boolean = true,
)

/**
 * A recurring-budget period starts in [effectiveMonth] (YYYY-MM).
 * A null amount ends the recurring budget from that month onward.
 */
data class BudgetPlan(
    val effectiveMonth: String,
    val amountCents: Long?,
)

data class MonthlyBudgetOverride(
    val month: String,
    val amountCents: Long,
)

data class MonthBudget(
    val month: String,
    val recurringAmountCents: Long?,
    val overrideAmountCents: Long?,
    val effectiveAmountCents: Long?,
    val hasOverride: Boolean,
)
