package com.yoga.bookkeeping.importer

import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType

data class BillRecord(
    val source: EntrySource,
    val occurredAt: Long,
    val amountCents: Long,
    val type: EntryType,
    val proposedStatus: EntryStatus,
    val included: Boolean,
    val channelCode: String,
    val merchant: String,
    val note: String,
    val orderId: String?,
    val rawType: String,
    val rawStatus: String,
    val reason: String,
)

data class BillPreviewItem(
    val key: String,
    val record: BillRecord,
    val duplicateOf: Long? = null,
    val suggestedEntryId: Long? = null,
    val conflictWith: Long? = null,
    val relatedExpenseId: Long? = null,
    val included: Boolean = record.included,
)

data class BillImportPreview(
    val source: EntrySource,
    val filename: String,
    val items: List<BillPreviewItem>,
    val warnings: List<String> = emptyList(),
)

data class ParsedBillFile(
    val source: EntrySource,
    val records: List<BillRecord>,
    val warnings: List<String> = emptyList(),
)
