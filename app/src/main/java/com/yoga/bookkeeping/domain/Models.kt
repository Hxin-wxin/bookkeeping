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
    ALIPAY_SCREENSHOT("支付宝付款截图/分享"),
    WECHAT_SCREENSHOT("微信付款截图/分享"),
    ALIPAY_BILL("支付宝账单"),
    WECHAT_BILL("微信账单"),
    RESTORED("备份恢复"),
}

enum class EvidencePlatform(val label: String) {
    ALIPAY("支付宝"),
    WECHAT("微信"),
}

enum class EvidenceKind(val label: String) {
    NOTIFICATION("通知"),
    SCREENSHOT("付款截图"),
    SHARED_TEXT("付款详情"),
    OFFICIAL_BILL("官方账单"),
}

enum class EvidenceState(val label: String) {
    ATTACHED("已关联"),
    CONFLICT("与已确认账目冲突"),
    RESOLVED_OFFICIAL("已采用官方更正"),
    WITHDRAWN("明确未发生"),
    REJECTED("已保留原账目"),
}

data class TransactionEvidence(
    val id: Long = 0,
    val entryId: Long? = null,
    val platform: EvidencePlatform,
    val kind: EvidenceKind,
    val externalId: String? = null,
    val contentHash: String,
    val observedType: EntryType,
    val observedStatus: EntryStatus,
    val amountCents: Long,
    val occurredAt: Long,
    val merchant: String,
    val state: EvidenceState = EvidenceState.ATTACHED,
    val conflictReason: String = "",
    val importId: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

data class CaptureEvidenceResult(
    val entryId: Long?,
    val duplicate: Boolean,
    val withdrawn: Boolean,
)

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
