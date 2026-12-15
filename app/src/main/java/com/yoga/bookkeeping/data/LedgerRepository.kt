package com.yoga.bookkeeping.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.core.content.edit
import androidx.core.database.sqlite.transaction
import com.yoga.bookkeeping.backup.BackupTables
import com.yoga.bookkeeping.capture.ParsedPaymentEvidence
import com.yoga.bookkeeping.domain.AuditRecord
import com.yoga.bookkeeping.domain.BudgetPlan
import com.yoga.bookkeeping.domain.Budgets
import com.yoga.bookkeeping.domain.Category
import com.yoga.bookkeeping.domain.CategoryKind
import com.yoga.bookkeeping.domain.CaptureEvidenceResult
import com.yoga.bookkeeping.domain.Channel
import com.yoga.bookkeeping.domain.ClassificationRule
import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.EvidenceKind
import com.yoga.bookkeeping.domain.EvidencePlatform
import com.yoga.bookkeeping.domain.EvidenceState
import com.yoga.bookkeeping.domain.ImportSummary
import com.yoga.bookkeeping.domain.LedgerEntry
import com.yoga.bookkeeping.domain.MonthBudget
import com.yoga.bookkeeping.domain.MonthlyBudgetOverride
import com.yoga.bookkeeping.domain.Money
import com.yoga.bookkeeping.domain.TransactionEvidence
import com.yoga.bookkeeping.importer.BillImportPreview
import com.yoga.bookkeeping.importer.BillPreviewItem
import com.yoga.bookkeeping.importer.BillRecord
import java.security.MessageDigest
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.Instant
import java.time.ZoneId
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONObject

class LedgerRepository(context: Context) {
    private val appContext = context.applicationContext
    private val helper = LedgerDatabase.get(appContext)
    private val db: SQLiteDatabase get() = helper.writableDatabase

    fun budgetPlans(): List<BudgetPlan> =
        db.query(
            "budget_plans",
            arrayOf("effective_month", "amount_cents"),
            null,
            null,
            null,
            null,
            "effective_month",
        ).use { cursor ->
            cursor.collectRows { cursor ->
                BudgetPlan(
                    effectiveMonth = cursor.string("effective_month"),
                    amountCents = cursor.nullableLong("amount_cents"),
                )
            }
        }

    fun budgetOverrides(): List<MonthlyBudgetOverride> =
        db.query(
            "budget_overrides",
            arrayOf("month", "amount_cents"),
            null,
            null,
            null,
            null,
            "month",
        ).use { cursor ->
            cursor.collectRows { cursor ->
                MonthlyBudgetOverride(
                    month = cursor.string("month"),
                    amountCents = cursor.long("amount_cents"),
                )
            }
        }

    fun budgetForMonth(month: YearMonth): MonthBudget =
        Budgets.forMonth(month.toString(), budgetPlans(), budgetOverrides())

    fun saveMonthlyOverride(month: YearMonth, amountCents: Long) {
        require(amountCents >= 0) { "月度额度不能为负数" }
        db.insertWithOnConflict(
            "budget_overrides",
            null,
            ContentValues().apply {
                put("month", month.toString())
                put("amount_cents", amountCents)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun clearMonthlyOverride(month: YearMonth) {
        db.delete("budget_overrides", "month = ?", arrayOf(month.toString()))
    }

    /**
     * Stores a recurring amount (or a null amount to stop it) beginning in the
     * selected month. Earlier plan periods stay intact, so historical reports do not move.
     */
    fun saveRecurringBudget(effectiveMonth: YearMonth, amountCents: Long?) {
        require(amountCents == null || amountCents >= 0) { "经常性额度不能为负数" }
        db.insertWithOnConflict(
            "budget_plans",
            null,
            ContentValues().apply {
                put("effective_month", effectiveMonth.toString())
                if (amountCents == null) putNull("amount_cents") else put("amount_cents", amountCents)
            },
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    fun channels(): List<Channel> =
        db.query("channels", null, null, null, null, null, "sort_order, id").use { cursor ->
            cursor.collectRows { it.toChannel() }
        }

    fun channelByCode(code: String): Channel? =
        db.query("channels", null, "code = ?", arrayOf(code), null, null, "id", "1").use { cursor ->
            if (cursor.moveToFirst()) cursor.toChannel() else null
        }

    fun addChannel(name: String, code: String = "CUSTOM_${System.currentTimeMillis()}"): Long =
        db.insertOrThrow(
            "channels",
            null,
            ContentValues().apply {
                put("name", name.trim())
                put("code", code)
                put("active", 1)
                put("sort_order", (channels().maxOfOrNull { it.sortOrder } ?: 0) + 10)
            },
        )

    fun updateChannel(id: Long, name: String, active: Boolean) {
        db.update(
            "channels",
            ContentValues().apply {
                put("name", name.trim())
                put("active", active.asInt())
            },
            "id = ?",
            arrayOf(id.toString()),
        )
    }

    fun categories(): List<Category> =
        db.query("categories", null, null, null, null, null, "kind, sort_order, id").use { cursor ->
            cursor.collectRows { it.toCategory() }
        }

    fun addCategory(name: String, kind: CategoryKind, parentId: Long?): Long {
        if (parentId != null) {
            val parent = categories().firstOrNull { it.id == parentId }
                ?: error("上级分类不存在")
            require(parent.parentId == null) { "第一版最多支持两级分类" }
            require(parent.kind == kind) { "上下级分类类型必须一致" }
        }
        val siblings = categories().filter { it.kind == kind && it.parentId == parentId }
        return db.insertOrThrow(
            "categories",
            null,
            ContentValues().apply {
                put("name", name.trim())
                if (parentId == null) putNull("parent_id") else put("parent_id", parentId)
                put("kind", kind.name)
                put("active", 1)
                put("sort_order", (siblings.maxOfOrNull { it.sortOrder } ?: 0) + 10)
            },
        )
    }

    fun updateCategory(id: Long, name: String, active: Boolean) {
        db.update(
            "categories",
            ContentValues().apply {
                put("name", name.trim())
                put("active", active.asInt())
            },
            "id = ?",
            arrayOf(id.toString()),
        )
    }

    fun allEntryViews(): List<EntryView> = entryViews()

    fun entryById(id: Long): EntryView? =
        entryViews(selection = "e.id = ?", selectionArgs = arrayOf(id.toString()), limit = 1).firstOrNull()

    private fun entryViews(
        selection: String? = null,
        selectionArgs: Array<String>? = null,
        limit: Int? = null,
    ): List<EntryView> =
        db.rawQuery(
            buildString {
                append(
                    """
            SELECT e.*, c.name AS channel_name, tc.name AS target_channel_name,
                   cat.name AS category_name, pcat.name AS parent_category_name,
                   COALESCE(cat.parent_id, cat.id) AS top_category_id
            FROM entries e
            JOIN channels c ON c.id = e.channel_id
            LEFT JOIN channels tc ON tc.id = e.transfer_target_channel_id
            LEFT JOIN categories cat ON cat.id = e.category_id
            LEFT JOIN categories pcat ON pcat.id = cat.parent_id
                    """.trimIndent(),
                )
                if (selection != null) append("\nWHERE ").append(selection)
                append("\nORDER BY e.occurred_at DESC, e.id DESC")
                if (limit != null) append("\nLIMIT ").append(limit)
            },
            selectionArgs,
        ).use { cursor ->
            cursor.collectRows { cursor ->
                EntryView(
                    entry = cursor.toEntry(),
                    channelName = cursor.string("channel_name"),
                    targetChannelName = cursor.nullableString("target_channel_name"),
                    categoryName = cursor.nullableString("category_name"),
                    parentCategoryName = cursor.nullableString("parent_category_name"),
                    topCategoryId = cursor.nullableLong("top_category_id"),
                )
            }
        }

    fun insertEntry(entry: LedgerEntry): Long {
        require(entry.amountCents > 0) { "金额必须大于零" }
        val now = System.currentTimeMillis()
        val values = entry.toValues().apply {
            put("created_at", if (entry.createdAt == 0L) now else entry.createdAt)
            put("updated_at", now)
            if (entry.confirmedAt != null) put("confirmed_at", entry.confirmedAt)
        }
        val id = db.insertOrThrow("entries", null, values)
        audit(id, "CREATE", "创建${entry.type.label} ${entry.amountCents} 分，来源：${entry.source.label}")
        return id
    }

    fun insertNotificationCandidate(entry: LedgerEntry): Long? {
        val evidenceHash = "NOTICE:${entry.sourceKey ?: return null}"
        if (db.rawQuery(
                "SELECT id FROM evidence WHERE content_hash = ? LIMIT 1",
                arrayOf(evidenceHash),
            ).use { it.moveToFirst() }
        ) return null
        return db.transaction {
            val suggested = suggestCategory(entry.merchant)?.id
            val id = runCatching { insertEntry(entry.copy(categoryId = entry.categoryId ?: suggested)) }
                .getOrNull() ?: return@transaction null
            insertEvidence(
                TransactionEvidence(
                    entryId = id,
                    platform = if (entry.source == EntrySource.WECHAT_NOTIFICATION) {
                        EvidencePlatform.WECHAT
                    } else {
                        EvidencePlatform.ALIPAY
                    },
                    kind = EvidenceKind.NOTIFICATION,
                    contentHash = evidenceHash,
                    observedType = entry.type,
                    observedStatus = EntryStatus.PENDING,
                    amountCents = entry.amountCents,
                    occurredAt = entry.occurredAt,
                    merchant = entry.merchant,
                ),
            )
            id
        }
    }

    fun evidence(): List<TransactionEvidence> =
        db.query("evidence", null, null, null, null, null, "created_at DESC, id DESC").use { cursor ->
            cursor.collectRows { it.toEvidence() }
        }

    fun insertCapturedEvidence(
        parsed: ParsedPaymentEvidence,
        kind: EvidenceKind,
    ): CaptureEvidenceResult {
        val platform = parsed.platform
        return db.transaction {
            if (db.rawQuery(
                    "SELECT id FROM evidence WHERE content_hash = ? LIMIT 1",
                    arrayOf(parsed.contentHash),
                ).use { it.moveToFirst() }
            ) {
                return@transaction CaptureEvidenceResult(null, duplicate = true, withdrawn = parsed.withdrawn)
            }
            if (parsed.withdrawn) {
                insertEvidence(
                    TransactionEvidence(
                        entryId = null,
                        platform = platform,
                        kind = kind,
                        externalId = parsed.externalId,
                        contentHash = parsed.contentHash,
                        observedType = parsed.type,
                        observedStatus = EntryStatus.VOID,
                        amountCents = parsed.amountCents,
                        occurredAt = parsed.occurredAt,
                        merchant = parsed.merchant,
                        state = EvidenceState.WITHDRAWN,
                        conflictReason = parsed.reason,
                    ),
                )
                audit(null, "EVIDENCE_WITHDRAWN", "${platform.label}${kind.label}明确显示交易未发生")
                return@transaction CaptureEvidenceResult(null, duplicate = false, withdrawn = true)
            }
            val channelCode = if (platform == EvidencePlatform.ALIPAY) "ALIPAY" else "WECHAT"
            val channel = channelByCode(channelCode) ?: error("缺少${platform.label}渠道")
            val source = if (platform == EvidencePlatform.ALIPAY) {
                EntrySource.ALIPAY_SCREENSHOT
            } else {
                EntrySource.WECHAT_SCREENSHOT
            }
            val suggested = if (parsed.type == EntryType.EXPENSE) suggestCategory(parsed.merchant)?.id else null
            val note = buildString {
                append(if (kind == EvidenceKind.SCREENSHOT) "由付款截图在本机识别" else "由主动分享的付款详情识别")
                if (parsed.timeEstimated) append("；原文未显示时间，暂按收到时间")
                append("；核对前不计入统计")
            }
            val entryId = insertEntry(
                LedgerEntry(
                    type = parsed.type,
                    status = EntryStatus.PENDING,
                    amountCents = parsed.amountCents,
                    occurredAt = parsed.occurredAt,
                    channelId = channel.id,
                    categoryId = suggested,
                    merchant = parsed.merchant,
                    note = note,
                    source = source,
                    sourceKey = "EVIDENCE:${parsed.contentHash}",
                    originalEvidence = "${platform.label}${kind.label}：${parsed.type.label}，金额与状态均待确认",
                ),
            )
            insertEvidence(
                TransactionEvidence(
                    entryId = entryId,
                    platform = platform,
                    kind = kind,
                    externalId = parsed.externalId,
                    contentHash = parsed.contentHash,
                    observedType = parsed.type,
                    observedStatus = EntryStatus.PENDING,
                    amountCents = parsed.amountCents,
                    occurredAt = parsed.occurredAt,
                    merchant = parsed.merchant,
                ),
            )
            audit(entryId, "EVIDENCE_CAPTURE", "新增${platform.label}${kind.label}；原始图片不保存")
            CaptureEvidenceResult(entryId, duplicate = false, withdrawn = false)
        }
    }

    fun confirmEntry(id: Long, categoryId: Long? = null, merchant: String? = null) {
        val current = entryById(id)?.entry ?: return
        val values = ContentValues().apply {
            put("status", EntryStatus.CONFIRMED.name)
            putNull("voided_from")
            put("updated_at", System.currentTimeMillis())
            put("confirmed_at", System.currentTimeMillis())
            if (categoryId != null) put("category_id", categoryId)
            if (merchant != null) put("merchant", merchant.trim())
        }
        db.update("entries", values, "id = ?", arrayOf(id.toString()))
        audit(id, "CONFIRM", "由${current.status.label}改为已确认")
    }

    fun resolveEvidenceWithOfficial(evidenceId: Long) {
        val evidence = evidenceById(evidenceId) ?: return
        val entryId = evidence.entryId ?: return
        val current = entryById(entryId)?.entry ?: return
        if (evidence.state != EvidenceState.CONFLICT) return
        val channelCode = if (evidence.platform == EvidencePlatform.ALIPAY) "ALIPAY" else "WECHAT"
        val channel = channelByCode(channelCode) ?: return
        val now = System.currentTimeMillis()
        val officialStatus = evidence.observedStatus
        db.transaction {
            db.update(
                "entries",
                ContentValues().apply {
                    put("type", evidence.observedType.name)
                    put("status", officialStatus.name)
                    put("amount_cents", evidence.amountCents)
                    put("occurred_at", evidence.occurredAt)
                    put("channel_id", channel.id)
                    put("merchant", evidence.merchant.ifBlank { current.merchant })
                    if (officialStatus == EntryStatus.CONFIRMED) put("confirmed_at", now) else putNull("confirmed_at")
                    if (evidence.observedType == EntryType.REFUND) putNull("category_id")
                    put(
                        "original_evidence",
                        listOf(
                            current.originalEvidence,
                            "用户采用${evidence.platform.label}官方账单更正：${evidence.conflictReason}",
                        ).filter { it.isNotBlank() }.joinToString("\n"),
                    )
                    put("updated_at", now)
                },
                "id = ?",
                arrayOf(entryId.toString()),
            )
            db.update(
                "evidence",
                ContentValues().apply {
                    put("state", EvidenceState.RESOLVED_OFFICIAL.name)
                    put("conflict_reason", "")
                },
                "id = ?",
                arrayOf(evidenceId.toString()),
            )
            audit(entryId, "OFFICIAL_ACCEPTED", "采用官方账单证据，冲突已解决")
        }
    }

    fun keepExistingAgainstEvidence(evidenceId: Long) {
        val evidence = evidenceById(evidenceId) ?: return
        val entryId = evidence.entryId ?: return
        val current = entryById(entryId)?.entry ?: return
        if (evidence.state != EvidenceState.CONFLICT || current.status == EntryStatus.VOID) return
        val now = System.currentTimeMillis()
        db.transaction {
            db.update(
                "entries",
                ContentValues().apply {
                    put("status", EntryStatus.CONFIRMED.name)
                    putNull("voided_from")
                    put("confirmed_at", now)
                    put("updated_at", now)
                },
                "id = ?",
                arrayOf(entryId.toString()),
            )
            db.update(
                "evidence",
                ContentValues().apply { put("state", EvidenceState.REJECTED.name) },
                "id = ?",
                arrayOf(evidenceId.toString()),
            )
            audit(entryId, "OFFICIAL_REJECTED", "保留此前确认的账目，官方账单差异未采用")
        }
    }

    fun linkRefundAndConfirm(refundId: Long, expenseId: Long) {
        val refund = entryById(refundId)?.entry ?: return
        val expense = entryById(expenseId)?.entry ?: return
        require(refund.type == EntryType.REFUND) { "只有退款可以关联原支出" }
        require(expense.type == EntryType.EXPENSE && expense.status == EntryStatus.CONFIRMED) {
            "原记录必须是已确认支出"
        }
        require(refund.channelId == expense.channelId) { "退款与原支出必须来自同一渠道" }
        require(refund.occurredAt >= expense.occurredAt) { "退款不能早于原支出" }
        val alreadyRefunded = entryViews(
            selection = """
                e.type = ? AND e.status = ? AND e.related_entry_id = ? AND e.id != ?
            """.trimIndent(),
            selectionArgs = arrayOf(
                EntryType.REFUND.name,
                EntryStatus.CONFIRMED.name,
                expenseId.toString(),
                refundId.toString(),
            ),
        )
            .sumOf { it.entry.amountCents }
        require(refund.amountCents <= expense.amountCents - alreadyRefunded) { "累计退款不能超过原支出金额" }
        val now = System.currentTimeMillis()
        db.update(
            "entries",
            ContentValues().apply {
                put("status", EntryStatus.CONFIRMED.name)
                put("related_entry_id", expenseId)
                if (expense.categoryId == null) putNull("category_id") else put("category_id", expense.categoryId)
                putNull("voided_from")
                put("confirmed_at", now)
                put("updated_at", now)
            },
            "id = ?",
            arrayOf(refundId.toString()),
        )
        audit(refundId, "REFUND_LINKED", "确认退款并关联原支出 #$expenseId")
    }

    fun mergeEvidenceInto(sourceId: Long, targetId: Long) {
        require(sourceId != targetId) { "不能把记录合并到自己" }
        val source = entryById(sourceId)?.entry ?: error("待合并记录不存在")
        val target = entryById(targetId)?.entry ?: error("目标记录不存在")
        require(source.status != EntryStatus.VOID && target.status != EntryStatus.VOID) {
            "已作废记录不能参与合并"
        }
        require(source.channelId == target.channelId) { "只有同一渠道的记录可以合并证据" }
        require(source.amountCents == target.amountCents) { "金额不同的记录不能合并" }
        require(source.type == target.type) { "收支类型不同的记录不能合并" }
        require(kotlin.math.abs(source.occurredAt - target.occurredAt) <= 24L * 60 * 60 * 1000) {
            "两条记录发生时间相差超过一天"
        }
        val allEvidence = evidence()
        val sourceEvidence = allEvidence.filter { it.entryId == sourceId && it.state != EvidenceState.WITHDRAWN }
        val targetEvidence = allEvidence.filter { it.entryId == targetId && it.state != EvidenceState.WITHDRAWN }
        val platforms = (sourceEvidence + targetEvidence).map { it.platform }.toSet()
        require(sourceEvidence.isNotEmpty() && targetEvidence.isNotEmpty()) { "两条记录都需要有可核对证据" }
        require(platforms.size == 1) { "不同平台的资金移动不能合并为同一笔消费" }
        val targetConfirmed = target.status == EntryStatus.CONFIRMED || source.status == EntryStatus.CONFIRMED
        val now = System.currentTimeMillis()
        db.transaction {
            db.update(
                "evidence",
                ContentValues().apply { put("entry_id", targetId) },
                "entry_id = ? AND state != ?",
                arrayOf(sourceId.toString(), EvidenceState.WITHDRAWN.name),
            )
            db.update(
                "entries",
                ContentValues().apply {
                    if (targetConfirmed) {
                        put("status", EntryStatus.CONFIRMED.name)
                        put("confirmed_at", now)
                    }
                    if (target.categoryId == null && source.categoryId != null) put("category_id", source.categoryId)
                    if (target.relatedEntryId == null && source.relatedEntryId != null) {
                        put("related_entry_id", source.relatedEntryId)
                    }
                    put(
                        "original_evidence",
                        listOf(
                            target.originalEvidence,
                            "用户确认与记录 #$sourceId 为同一笔并合并证据",
                        ).filter { it.isNotBlank() }.joinToString("\n"),
                    )
                    put("updated_at", now)
                },
                "id = ?",
                arrayOf(targetId.toString()),
            )
            db.update(
                "entries",
                ContentValues().apply {
                    put("voided_from", source.status.name)
                    put("status", EntryStatus.VOID.name)
                    putNull("source_key")
                    put("updated_at", now)
                },
                "id = ?",
                arrayOf(sourceId.toString()),
            )
            audit(sourceId, "EVIDENCE_MERGED", "用户确认与 #$targetId 为同一笔；原记录退出待办")
            audit(targetId, "EVIDENCE_MERGED", "接收 #$sourceId 的证据；可由详情核对全部证据")
        }
    }

    fun markAsTransfer(id: Long, targetChannelId: Long) {
        db.update(
            "entries",
            ContentValues().apply {
                put("type", EntryType.TRANSFER.name)
                putNull("category_id")
                put("transfer_target_channel_id", targetChannelId)
                put("status", EntryStatus.CONFIRMED.name)
                putNull("voided_from")
                put("updated_at", System.currentTimeMillis())
                put("confirmed_at", System.currentTimeMillis())
            },
            "id = ?",
            arrayOf(id.toString()),
        )
        audit(id, "MARK_TRANSFER", "标记为渠道间转账，不计入支出")
    }

    fun updateEntry(
        id: Long,
        type: EntryType,
        amountCents: Long,
        occurredAt: Long,
        channelId: Long,
        categoryId: Long?,
        merchant: String,
        note: String,
        targetChannelId: Long?,
        status: EntryStatus,
    ) {
        db.update(
            "entries",
            ContentValues().apply {
                put("type", type.name)
                put("amount_cents", amountCents)
                put("occurred_at", occurredAt)
                put("channel_id", channelId)
                if (categoryId == null) putNull("category_id") else put("category_id", categoryId)
                put("merchant", merchant.trim())
                put("note", note.trim())
                if (targetChannelId == null) putNull("transfer_target_channel_id")
                else put("transfer_target_channel_id", targetChannelId)
                put("status", status.name)
                put("updated_at", System.currentTimeMillis())
                if (status == EntryStatus.CONFIRMED) put("confirmed_at", System.currentTimeMillis())
            },
            "id = ?",
            arrayOf(id.toString()),
        )
        audit(id, "EDIT", "修改账目；当前类型 ${type.label}，金额 ${amountCents} 分，状态 ${status.label}")
    }

    fun voidEntry(id: Long) {
        val current = entryById(id)?.entry ?: return
        if (current.status == EntryStatus.VOID) return
        db.update(
            "entries",
            ContentValues().apply {
                put("voided_from", current.status.name)
                put("status", EntryStatus.VOID.name)
                put("updated_at", System.currentTimeMillis())
            },
            "id = ?",
            arrayOf(id.toString()),
        )
        audit(id, "VOID", "作废，不计入统计；原状态：${current.status.label}")
    }

    fun restoreVoidedEntry(id: Long) {
        val previous = db.rawQuery("SELECT voided_from FROM entries WHERE id = ?", arrayOf(id.toString())).use {
            if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else EntryStatus.PENDING.name
        }
        val status = runCatching { EntryStatus.valueOf(previous) }.getOrDefault(EntryStatus.PENDING)
        db.update(
            "entries",
            ContentValues().apply {
                put("status", status.name)
                putNull("voided_from")
                put("updated_at", System.currentTimeMillis())
            },
            "id = ?",
            arrayOf(id.toString()),
        )
        audit(id, "RESTORE", "恢复作废记录为${status.label}")
    }

    fun auditFor(entryId: Long): List<AuditRecord> =
        db.query(
            "audit_log",
            null,
            "entry_id = ?",
            arrayOf(entryId.toString()),
            null,
            null,
            "created_at DESC, id DESC",
        ).use { cursor ->
            cursor.collectRows { cursor ->
                AuditRecord(
                    id = cursor.long("id"),
                    entryId = cursor.nullableLong("entry_id"),
                    action = cursor.string("action"),
                    details = cursor.string("details"),
                    createdAt = cursor.long("created_at"),
                )
            }
        }

    fun findSimilarEntries(
        channelId: Long,
        amountCents: Long,
        occurredAt: Long,
        excludeId: Long? = null,
        windowMillis: Long = 10 * 60_000L,
    ): List<EntryView> {
        val args = mutableListOf(
            EntryStatus.VOID.name,
            EntryType.TRANSFER.name,
            channelId.toString(),
            amountCents.toString(),
            (occurredAt - windowMillis).toString(),
            (occurredAt + windowMillis).toString(),
        )
        val excludeClause = if (excludeId == null) "" else " AND e.id != ?"
        if (excludeId != null) args += excludeId.toString()
        return entryViews(
            selection = """
                e.status != ? AND e.type != ? AND e.channel_id = ? AND e.amount_cents = ?
                AND e.occurred_at BETWEEN ? AND ?$excludeClause
            """.trimIndent(),
            selectionArgs = args.toTypedArray(),
        )
    }

    fun completeUsingExistingDraft(existingId: Long, draft: LedgerEntry) {
        val existing = entryById(existingId)?.entry ?: return
        val merchant = draft.merchant.ifBlank { existing.merchant }
        val note = listOf(existing.note, draft.note).filter { it.isNotBlank() }.distinct().joinToString("；")
        db.update(
            "entries",
            ContentValues().apply {
                put("status", EntryStatus.CONFIRMED.name)
                putNull("voided_from")
                put("updated_at", System.currentTimeMillis())
                put("confirmed_at", System.currentTimeMillis())
                put("merchant", merchant)
                put("note", note)
                if (draft.categoryId != null) put("category_id", draft.categoryId)
            },
            "id = ?",
            arrayOf(existingId.toString()),
        )
        audit(existingId, "DUPLICATE_CONFIRM", "手工记账发现同一笔，补齐并确认；保留原来源 ${existing.source.label}")
    }

    fun rules(): List<ClassificationRule> =
        db.query("rules", null, null, null, null, null, "id DESC").use { cursor ->
            cursor.collectRows { cursor ->
                ClassificationRule(
                    id = cursor.long("id"),
                    merchantPattern = cursor.string("merchant_pattern"),
                    categoryId = cursor.long("category_id"),
                    active = cursor.int("active") == 1,
                )
            }
        }

    fun saveRule(rule: ClassificationRule): Long {
        val pattern = rule.merchantPattern.trim().replace("%", "").replace("_", "")
        require(pattern.isNotBlank()) { "商户规则不能为空" }
        val category = categories().firstOrNull { it.id == rule.categoryId }
            ?: error("分类不存在")
        require(category.kind == CategoryKind.EXPENSE) { "商户分类规则只用于支出" }
        val id = if (rule.id == 0L) {
            db.insertOrThrow(
                "rules",
                null,
                ContentValues().apply {
                    put("merchant_pattern", pattern)
                    put("category_id", rule.categoryId)
                    put("active", 1)
                },
            )
        } else {
            db.update(
                "rules",
                ContentValues().apply {
                    put("merchant_pattern", pattern)
                    put("category_id", rule.categoryId)
                    put("active", rule.active.asInt())
                },
                "id = ?",
                arrayOf(rule.id.toString()),
            )
            rule.id
        }
        // Only unconfirmed, unclassified records are suggested by a new rule.
        db.execSQL(
            """
            UPDATE entries
            SET category_id = ?, updated_at = ?
            WHERE status = 'PENDING'
              AND type = 'EXPENSE'
              AND category_id IS NULL
              AND lower(merchant) LIKE lower(?)
            """.trimIndent(),
            arrayOf<Any>(rule.categoryId, System.currentTimeMillis(), "%$pattern%"),
        )
        return id
    }

    fun toggleRule(id: Long, active: Boolean) {
        db.update(
            "rules",
            ContentValues().apply { put("active", active.asInt()) },
            "id = ?",
            arrayOf(id.toString()),
        )
    }

    fun suggestCategory(merchant: String): Category? =
        suggestCategory(merchant, rules(), categories())

    private fun suggestCategory(
        merchant: String,
        rules: List<ClassificationRule>,
        categories: List<Category>,
    ): Category? {
        if (merchant.isBlank()) return null
        val normalized = merchant.lowercase(Locale.ROOT)
        val rule = rules.firstOrNull {
            it.active && normalized.contains(it.merchantPattern.lowercase(Locale.ROOT))
        } ?: return null
        return categories.firstOrNull { it.id == rule.categoryId && it.active }
    }

    fun imports(): List<ImportSummary> =
        db.query("imports", null, null, null, null, null, "imported_at DESC, id DESC").use { cursor ->
            cursor.collectRows { cursor ->
                ImportSummary(
                    id = cursor.long("id"),
                    source = EntrySource.valueOf(cursor.string("source")),
                    filename = cursor.string("filename"),
                    importedAt = cursor.long("imported_at"),
                    insertedCount = cursor.int("inserted_count"),
                    mergedCount = cursor.int("merged_count"),
                    excludedCount = cursor.int("excluded_count"),
                    undone = cursor.int("undone") == 1,
                )
            }
        }

    fun undoImport(importId: Long) {
        val adoptedOfficial = db.rawQuery(
            "SELECT 1 FROM evidence WHERE import_id = ? AND state = ? LIMIT 1",
            arrayOf(importId.toString(), EvidenceState.RESOLVED_OFFICIAL.name),
        ).use { it.moveToFirst() }
        require(!adoptedOfficial) {
            "该批次包含你已采用的官方更正，不能整批撤销；请保留批次并逐条核对"
        }
        val mergedAfterImport = db.rawQuery(
            """
            SELECT 1
            FROM evidence imported
            JOIN import_changes change ON change.import_id = imported.import_id
                AND change.entry_id = imported.entry_id
                AND change.change_type = 'INSERTED'
            WHERE imported.import_id = ?
              AND imported.state != ?
              AND (
                  SELECT COUNT(*) FROM evidence linked
                  WHERE linked.entry_id = imported.entry_id
                    AND linked.state != ?
              ) > 1
            LIMIT 1
            """.trimIndent(),
            arrayOf(
                importId.toString(),
                EvidenceState.WITHDRAWN.name,
                EvidenceState.WITHDRAWN.name,
            ),
        ).use { it.moveToFirst() }
        require(!mergedAfterImport) {
            "该批次中的记录已与你确认的其他证据合并，不能整批撤销"
        }
        val movedAfterImport = db.rawQuery(
            """
            SELECT 1
            FROM evidence imported
            WHERE imported.import_id = ?
              AND EXISTS (
                  SELECT 1
                  FROM import_changes inserted
                  WHERE inserted.import_id = imported.import_id
                    AND inserted.change_type = 'INSERTED'
              )
              AND NOT EXISTS (
                  SELECT 1
                  FROM import_changes change
                  WHERE change.import_id = imported.import_id
                    AND change.entry_id = imported.entry_id
              )
            LIMIT 1
            """.trimIndent(),
            arrayOf(importId.toString()),
        ).use { it.moveToFirst() }
        require(!movedAfterImport) {
            "该批次中的官方证据已经由你合并到另一条记录，不能整批撤销"
        }
        db.transaction {
            db.delete("evidence", "import_id = ?", arrayOf(importId.toString()))
            val changes = db.rawQuery(
                "SELECT * FROM import_changes WHERE import_id = ?",
                arrayOf(importId.toString()),
            ).use { cursor ->
                cursor.collectRows { cursor ->
                    RestoreChange(
                        entryId = cursor.long("entry_id"),
                        type = cursor.string("change_type"),
                        beforeStatus = cursor.nullableString("before_status"),
                        beforeSource = cursor.nullableString("before_source"),
                        beforeSourceKey = cursor.nullableString("before_source_key"),
                        beforeEvidence = cursor.nullableString("before_evidence"),
                        beforeCategoryId = cursor.nullableLong("before_category_id"),
                    )
                }
            }
            changes.forEach { change ->
                when (change.type) {
                    "INSERTED" -> db.update(
                        "entries",
                        ContentValues().apply {
                            put("status", EntryStatus.VOID.name)
                            putNull("source_key")
                            put("updated_at", System.currentTimeMillis())
                        },
                        "id = ?",
                        arrayOf(change.entryId.toString()),
                    )
                    "MERGED" -> {
                        val values = ContentValues().apply {
                            put("status", change.beforeStatus ?: EntryStatus.PENDING.name)
                            put("source", change.beforeSource ?: EntrySource.MANUAL.name)
                            if (change.beforeSourceKey == null) putNull("source_key")
                            else put("source_key", change.beforeSourceKey)
                            put("original_evidence", change.beforeEvidence ?: "")
                            if (change.beforeCategoryId == null) putNull("category_id")
                            else put("category_id", change.beforeCategoryId)
                            putNull("import_id")
                            put("updated_at", System.currentTimeMillis())
                        }
                        db.update("entries", values, "id = ?", arrayOf(change.entryId.toString()))
                    }
                }
                audit(change.entryId, "IMPORT_UNDO", "撤销导入批次 $importId")
            }
            db.update(
                "imports",
                ContentValues().apply { put("undone", 1) },
                "id = ? AND undone = 0",
                arrayOf(importId.toString()),
            )
        }
    }

    fun previewBill(
        source: EntrySource,
        filename: String,
        records: List<BillRecord>,
    ): BillImportPreview {
        val all = allEntryViews()
        val existingEvidence = evidence()
        val entriesById = all.associateBy { it.entry.id }
        val evidenceByHash = existingEvidence.associateBy { it.contentHash }
        val evidenceEntryByExternal = buildMap {
            existingEvidence.forEach { item ->
                val externalId = item.externalId ?: return@forEach
                if (item.state == EvidenceState.WITHDRAWN) return@forEach
                putIfAbsent(item.platform to externalId, item.entryId ?: -1L)
            }
        }
        val entriesByChannelAndAmount = all.groupBy { it.entry.channelId to it.entry.amountCents }
        val channelsByCode = channels().associateBy { it.code }
        val items = records.mapIndexed { index, record ->
            val channel = channelsByCode[record.channelCode]
            val sameSource = evidenceByHash["BILL:${billSourceKey(record, filename, index)}"]
            val exact = sameSource?.entryId?.let(entriesById::get)
                ?: findExactBillMatch(
                    entries = all,
                    entriesById = entriesById,
                    evidenceEntryByExternal = evidenceEntryByExternal,
                    record = record,
                )
            val suggestion = if (exact == null && channel != null) {
                findBillFuzzySuggestion(
                    entriesByChannelAndAmount[channel.id to record.amountCents].orEmpty(),
                    record,
                    channel.id,
                )
            } else null
            val conflict = exact?.entry?.let {
                it.status == EntryStatus.CONFIRMED &&
                    (
                        it.amountCents != record.amountCents ||
                            it.type != record.type ||
                            record.proposedStatus != EntryStatus.CONFIRMED
                        )
            } == true
            BillPreviewItem(
                key = "$index:${record.orderId.orEmpty()}:${record.occurredAt}:${record.amountCents}",
                record = record.copy(
                    channelCode = channel?.code ?: "BANK",
                    reason = when {
                        conflict -> "明确单号指向已确认记录，但金额、类型或状态冲突；导入后暂停统计并交给你决定"
                        exact != null -> "明确单号匹配已有记录，导入后仅补充官方证据"
                        suggestion != null -> "金额、时间和商户接近已有记录 #${suggestion.entry.id}，仅作提示，不会自动合并"
                        else -> record.reason
                    },
                ),
                duplicateOf = exact?.entry?.id,
                suggestedEntryId = suggestion?.entry?.id,
                conflictWith = exact?.entry?.id?.takeIf { conflict },
                included = record.included && sameSource == null,
            )
        }
        val warnings = buildList {
            if (records.none { it.type == EntryType.EXPENSE && it.proposedStatus == EntryStatus.CONFIRMED }) {
                add("没有识别到可自动确认的普通支出；请重点核对预览")
            }
            if (records.any { it.type == EntryType.REFUND }) {
                add("退款不会按金额和时间自动关联；请在确认时明确选择原支出")
            }
            if (items.any { !it.record.orderId.isNullOrBlank() }) {
                add("只有明确交易单号可以自动匹配；相似记录只提示，不合并")
            }
        }
        return BillImportPreview(source, filename, items, warnings)
    }

    fun commitBillImport(preview: BillImportPreview): Long {
        var inserted = 0
        var merged = 0
        var excluded = 0
        val now = System.currentTimeMillis()
        val classificationRules = rules()
        val classificationCategories = categories()
        val channelsByCode = channels().associateBy { it.code }
        return db.transaction {
            val importId = db.insertOrThrow(
                "imports",
                null,
                ContentValues().apply {
                    put("source", preview.source.name)
                    put("filename", preview.filename)
                    put("imported_at", now)
                    put("inserted_count", 0)
                    put("merged_count", 0)
                    put("excluded_count", 0)
                },
            )
            preview.items.forEachIndexed { index, item ->
                val record = item.record
                val sourceKey = billSourceKey(record, preview.filename, index)
                val evidence = record.toTransactionEvidence(
                    importId = importId,
                    contentHash = "BILL:$sourceKey",
                )
                if (db.rawQuery(
                        "SELECT 1 FROM evidence WHERE content_hash = ? LIMIT 1",
                        arrayOf(evidence.contentHash),
                    ).use { it.moveToFirst() }
                ) {
                    excluded++
                    return@forEachIndexed
                }
                val existing = item.duplicateOf?.let { entryById(it)?.entry }
                val notOccurred = recordIsClearlyNotOccurred(record)
                if (notOccurred) {
                    if (existing == null) {
                        if (insertEvidence(evidence.copy(state = EvidenceState.WITHDRAWN))) excluded++
                    } else if (existing.status == EntryStatus.CONFIRMED) {
                        recordImportMerge(importId, existing)
                        pauseConfirmedForConflict(existing, importId, now)
                        insertEvidence(
                            evidence.copy(
                                entryId = existing.id,
                                state = EvidenceState.CONFLICT,
                                conflictReason = "官方账单显示 ${record.rawStatus}，与已确认账目冲突",
                            ),
                        )
                        audit(existing.id, "IMPORT_CONFLICT", "官方账单显示交易未发生；暂停统计并等待用户决定")
                        merged++
                    } else if (existing.status == EntryStatus.PENDING) {
                        recordImportMerge(importId, existing)
                        db.update(
                            "entries",
                            ContentValues().apply {
                                put("voided_from", EntryStatus.PENDING.name)
                                put("status", EntryStatus.VOID.name)
                                put("updated_at", now)
                            },
                            "id = ?",
                            arrayOf(existing.id.toString()),
                        )
                        insertEvidence(evidence.copy(entryId = existing.id, state = EvidenceState.WITHDRAWN))
                        audit(existing.id, "EVIDENCE_WITHDRAWN", "官方账单明确显示交易关闭或未发生，候选记录退出待办")
                        merged++
                    } else {
                        insertEvidence(evidence.copy(entryId = existing.id, state = EvidenceState.WITHDRAWN))
                        excluded++
                    }
                    return@forEachIndexed
                }
                if (!item.included) {
                    excluded++
                    return@forEachIndexed
                }
                if (existing != null) {
                    when (existing.status) {
                        EntryStatus.PENDING -> {
                            recordImportMerge(importId, existing)
                            val categoryId = existing.categoryId ?: suggestCategory(
                                record.merchant,
                                classificationRules,
                                classificationCategories,
                            )?.id
                            db.update(
                                "entries",
                                ContentValues().apply {
                                    put("status", record.proposedStatus.name)
                                    if (record.proposedStatus == EntryStatus.CONFIRMED) put("confirmed_at", now)
                                    put("source", record.source.name)
                                    put("source_key", sourceKey)
                                    put(
                                        "original_evidence",
                                        listOf(
                                            existing.originalEvidence,
                                            "合并官方账单：${record.rawType}/${record.rawStatus}；订单 ${record.orderId.orEmpty()}",
                                        ).filter { it.isNotBlank() }.joinToString("\n"),
                                    )
                                    if (categoryId != null) put("category_id", categoryId)
                                    put("import_id", importId)
                                    put("updated_at", now)
                                },
                                "id = ?",
                                arrayOf(existing.id.toString()),
                            )
                            insertEvidence(evidence.copy(entryId = existing.id))
                            audit(existing.id, "IMPORT_MERGE", "与 ${preview.filename} 第 ${index + 1} 条明确匹配并合并证据")
                            merged++
                        }
                        EntryStatus.CONFIRMED -> {
                            val conflict = existing.amountCents != record.amountCents ||
                                existing.type != record.type ||
                                record.proposedStatus != EntryStatus.CONFIRMED
                            if (conflict) {
                                recordImportMerge(importId, existing)
                                pauseConfirmedForConflict(existing, importId, now)
                                insertEvidence(
                                    evidence.copy(
                                        entryId = existing.id,
                                        state = EvidenceState.CONFLICT,
                                        conflictReason = "官方账单 ${record.type.label} ${record.amountCents} 分与已确认内容不同",
                                    ),
                                )
                                audit(existing.id, "IMPORT_CONFLICT", "明确单号相同但金额、类型或状态不同；暂停统计")
                            } else {
                                recordImportMerge(importId, existing)
                                insertEvidence(evidence.copy(entryId = existing.id))
                                audit(existing.id, "EVIDENCE_ATTACH", "补充官方账单证据；已确认内容保持不变")
                            }
                            merged++
                        }
                        EntryStatus.VOID -> excluded++
                    }
                    return@forEachIndexed
                }
                val channel = channelsByCode[record.channelCode] ?: channelsByCode["BANK"]
                    ?: error("缺少默认资金渠道")
                val categoryId = when {
                    record.type == EntryType.EXPENSE -> suggestCategory(
                        record.merchant,
                        classificationRules,
                        classificationCategories,
                    )?.id
                    else -> null
                }
                val insertedId = insertEntry(
                    LedgerEntry(
                        type = record.type,
                        status = record.proposedStatus,
                        amountCents = record.amountCents,
                        occurredAt = record.occurredAt,
                        channelId = channel.id,
                        categoryId = categoryId,
                        merchant = record.merchant,
                        note = record.note,
                        source = record.source,
                        sourceKey = sourceKey,
                        originalEvidence = buildString {
                            append("官方账单：${preview.filename}\n")
                            append("原始类型：${record.rawType}；原始状态：${record.rawStatus}\n")
                            if (record.orderId != null) append("订单：${record.orderId}")
                        },
                        importId = importId,
                        createdAt = now,
                        updatedAt = now,
                        confirmedAt = if (record.proposedStatus == EntryStatus.CONFIRMED) now else null,
                    ),
                )
                db.insertOrThrow(
                    "import_changes",
                    null,
                    ContentValues().apply {
                        put("import_id", importId)
                        put("entry_id", insertedId)
                        put("change_type", "INSERTED")
                    },
                )
                insertEvidence(evidence.copy(entryId = insertedId))
                inserted++
            }
            db.update(
                "imports",
                ContentValues().apply {
                    put("inserted_count", inserted)
                    put("merged_count", merged)
                    put("excluded_count", excluded)
                },
                "id = ?",
                arrayOf(importId.toString()),
            )
            importId
        }
    }

    fun deleteAllData() {
        db.transaction {
            listOf(
                "evidence",
                "import_changes",
                "imports",
                "audit_log",
                "rules",
                "entries",
                "budget_plans",
                "budget_overrides",
            ).forEach {
                db.delete(it, null, null)
            }
        }
    }

    fun exportBackupJson(): String {
        val preferences = JSONObject()
        val stored = appContext.getSharedPreferences("ui_settings", Context.MODE_PRIVATE).all
        BACKED_UP_PREFERENCES.forEach { key ->
            stored[key]?.let { preferences.put(key, it) }
        }
        return BackupTables.export(db, preferences)
    }

    fun restoreBackupJson(json: String) {
        val restoredPreferences = BackupTables.exportedPreferences(json)
        BackupTables.replace(db, json)
        appContext.getSharedPreferences("ui_settings", Context.MODE_PRIVATE).edit {
            // Older backups predate custom times and must restore the old defaults.
            listOf(
                "nightly_reminder_hour",
                "nightly_reminder_minute",
                "nightly_summary_hour",
                "nightly_summary_minute",
            ).forEach(::remove)
            restoredPreferences?.forEach { (key, value) ->
                if (key !in BACKED_UP_PREFERENCES) return@forEach
                when (key) {
                    "backup_reminder_days",
                    "nightly_reminder_hour",
                    "nightly_reminder_minute",
                    "nightly_summary_hour",
                    "nightly_summary_minute",
                    -> (value as? Number)?.toInt()?.let { putInt(key, it) }
                    "last_backup_at" -> (value as? Number)?.toLong()?.let { putLong(key, it) }
                    "app_lock_enabled",
                    "backup_reminder_enabled",
                    "lock_screen_details",
                    "nightly_reminder_enabled",
                    "nightly_summary_enabled",
                    -> putBoolean(key, value == true)
                    else -> value?.toString()?.let { putString(key, it) }
                }
            }
        }
        audit(null, "RESTORE", "使用完整备份替换账本")
    }

    fun createSafetySnapshot(): File {
        val directory = File(appContext.noBackupFilesDir, "safety-snapshots").apply { mkdirs() }
        val target = File(
            directory,
            "ledger-${DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault()).format(Instant.now())}.db",
        )
        helper.close()
        Files.copy(appContext.getDatabasePath(LedgerDatabase.DATABASE_NAME).toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        // The next access reopens the same helper against the unchanged current database.
        return target
    }

    fun safetySnapshots(): List<File> {
        val directory = File(appContext.noBackupFilesDir, "safety-snapshots")
        return directory.listFiles()
            ?.filter { it.isFile && it.extension == "db" }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
    }

    fun restoreSafetySnapshot(snapshot: File) {
        val directory = File(appContext.noBackupFilesDir, "safety-snapshots").canonicalFile
        require(snapshot.canonicalFile.parentFile == directory) { "安全快照路径无效" }
        require(snapshot.isFile) { "安全快照不存在" }
        helper.close()
        val databaseFile = appContext.getDatabasePath(LedgerDatabase.DATABASE_NAME)
        listOf("-journal", "-wal", "-shm").forEach { suffix ->
            File(databaseFile.absolutePath + suffix).delete()
        }
        Files.copy(snapshot.toPath(), databaseFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
        audit(null, "RESTORE_SAFETY_SNAPSHOT", "恢复本机安全快照 ${snapshot.name}")
    }

    fun exportCsv(): String {
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
            .withZone(ZoneId.of("Asia/Shanghai"))
        val header = listOf(
            "id",
            "类型",
            "状态",
            "金额",
            "发生时间",
            "渠道",
            "分类",
            "商户",
            "备注",
            "来源",
            "转入渠道",
            "关联记录",
            "原始证据",
        )
        val rows = allEntryViews().map { view ->
            val entry = view.entry
            listOf(
                entry.id.toString(),
                entry.type.label,
                entry.status.label,
                Money.plain(entry.amountCents),
                formatter.format(Instant.ofEpochMilli(entry.occurredAt)),
                view.channelName,
                view.parentCategoryName?.let { "$it / ${view.categoryName}" }
                    ?: view.categoryName.orEmpty(),
                entry.merchant,
                entry.note,
                entry.source.label,
                view.targetChannelName.orEmpty(),
                entry.relatedEntryId?.toString().orEmpty(),
                entry.originalEvidence.replace("\n", " ↵ "),
            )
        }
        return (listOf(header) + rows).joinToString("\r\n") { row ->
            row.joinToString(",") { cell ->
                "\"" + cell.replace("\"", "\"\"") + "\""
            }
        }
    }

    internal fun database(): SQLiteDatabase = db

    private fun findExactBillMatch(
        entries: List<EntryView>,
        entriesById: Map<Long, EntryView>,
        evidenceEntryByExternal: Map<Pair<EvidencePlatform, String>, Long>,
        record: BillRecord,
    ): EntryView? {
        val platform = record.source.evidencePlatform() ?: return null
        val orderId = record.orderId?.trim()?.takeIf(String::isNotBlank) ?: return null
        val evidenceEntryId = evidenceEntryByExternal[platform to orderId]
        if (evidenceEntryId != null && evidenceEntryId >= 0) return entriesById[evidenceEntryId]
        return entries.firstOrNull { view ->
            view.entry.sourceKey?.let { sourceKey ->
                sourceKey.endsWith("|$orderId") || sourceKey.endsWith(":$orderId")
            } == true
        }
    }

    private fun findBillFuzzySuggestion(
        candidates: List<EntryView>,
        record: BillRecord,
        channelId: Long,
    ): EntryView? {
        val normalizedMerchant = normalizeMerchant(record.merchant)
        return candidates.firstOrNull { view ->
            val entry = view.entry
            if (entry.status == EntryStatus.VOID || entry.channelId != channelId) return@firstOrNull false
            if (entry.occurredAt > record.occurredAt + 10 * 60_000L ||
                entry.occurredAt < record.occurredAt - 10 * 60_000L
            ) return@firstOrNull false
            if (entry.amountCents != record.amountCents) return@firstOrNull false
            val merchantMatch = normalizeMerchant(entry.merchant).let {
                it.isNotBlank() && it == normalizedMerchant
            }
            merchantMatch || normalizeMerchant(entry.merchant) == "未识别商户"
        }
    }

    private fun recordImportMerge(importId: Long, existing: LedgerEntry) {
        db.insertOrThrow(
            "import_changes",
            null,
            ContentValues().apply {
                put("import_id", importId)
                put("entry_id", existing.id)
                put("change_type", "MERGED")
                put("before_status", existing.status.name)
                put("before_source", existing.source.name)
                if (existing.sourceKey == null) putNull("before_source_key")
                else put("before_source_key", existing.sourceKey)
                put("before_evidence", existing.originalEvidence)
                if (existing.categoryId == null) putNull("before_category_id")
                else put("before_category_id", existing.categoryId)
            },
        )
    }

    private fun pauseConfirmedForConflict(existing: LedgerEntry, importId: Long, now: Long) {
        db.update(
            "entries",
            ContentValues().apply {
                put("status", EntryStatus.PENDING.name)
                putNull("confirmed_at")
                put("updated_at", now)
            },
            "id = ?",
            arrayOf(existing.id.toString()),
        )
        audit(existing.id, "PAUSED_FOR_CONFLICT", "官方账单与已确认账目冲突；暂停参与统计，等待用户决定")
    }

    private fun recordIsClearlyNotOccurred(record: BillRecord): Boolean {
        val status = "${record.rawStatus} ${record.rawType}"
        return !record.included && listOf("关闭", "未付款", "失败", "取消", "撤销", "未支付").any(status::contains) &&
            !listOf("退款", "退回").any(status::contains)
    }

    private fun BillRecord.toTransactionEvidence(
        importId: Long,
        contentHash: String,
    ) = TransactionEvidence(
        platform = source.evidencePlatform() ?: EvidencePlatform.ALIPAY,
        kind = EvidenceKind.OFFICIAL_BILL,
        externalId = orderId?.trim()?.takeIf(String::isNotBlank),
        contentHash = contentHash,
        observedType = type,
        observedStatus = proposedStatus,
        amountCents = amountCents,
        occurredAt = occurredAt,
        merchant = merchant,
        importId = importId,
    )

    private fun EntrySource.evidencePlatform(): EvidencePlatform? = when (this) {
        EntrySource.ALIPAY_NOTIFICATION,
        EntrySource.ALIPAY_SCREENSHOT,
        EntrySource.ALIPAY_BILL,
        -> EvidencePlatform.ALIPAY
        EntrySource.WECHAT_NOTIFICATION,
        EntrySource.WECHAT_SCREENSHOT,
        EntrySource.WECHAT_BILL,
        -> EvidencePlatform.WECHAT
        else -> null
    }

    private fun normalizeMerchant(value: String): String =
        value.lowercase(Locale.ROOT).replace(Regex("""[\s\-_（）()·,，.。]+"""), "")

    private fun billSourceKey(record: BillRecord, filename: String, index: Int): String {
        if (!record.orderId.isNullOrBlank()) return "BILL:${record.source.name}:${record.orderId}"
        val raw = "${record.source}:${record.occurredAt}:${record.amountCents}:${record.rawType}:$filename:$index"
        val hash = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
            .joinToString("") { "%02x".format(it) }
            .take(24)
        return "BILL_HASH:$hash"
    }

    private fun insertEvidence(evidence: TransactionEvidence): Boolean =
        db.insertWithOnConflict(
            "evidence",
            null,
            ContentValues().apply {
                if (evidence.entryId == null) putNull("entry_id") else put("entry_id", evidence.entryId)
                put("platform", evidence.platform.name)
                put("kind", evidence.kind.name)
                if (evidence.externalId == null) putNull("external_id") else put("external_id", evidence.externalId)
                put("content_hash", evidence.contentHash)
                put("observed_type", evidence.observedType.name)
                put("observed_status", evidence.observedStatus.name)
                put("amount_cents", evidence.amountCents)
                put("occurred_at", evidence.occurredAt)
                put("merchant", evidence.merchant.trim())
                put("state", evidence.state.name)
                put("conflict_reason", evidence.conflictReason)
                if (evidence.importId == null) putNull("import_id") else put("import_id", evidence.importId)
                put("created_at", evidence.createdAt)
            },
            SQLiteDatabase.CONFLICT_IGNORE,
        ) != -1L

    private fun evidenceById(id: Long): TransactionEvidence? =
        db.query("evidence", null, "id = ?", arrayOf(id.toString()), null, null, null, "1").use { cursor ->
            if (cursor.moveToFirst()) cursor.toEvidence() else null
        }

    private fun Cursor.toEvidence() = TransactionEvidence(
        id = long("id"),
        entryId = nullableLong("entry_id"),
        platform = EvidencePlatform.valueOf(string("platform")),
        kind = EvidenceKind.valueOf(string("kind")),
        externalId = nullableString("external_id"),
        contentHash = string("content_hash"),
        observedType = EntryType.valueOf(string("observed_type")),
        observedStatus = EntryStatus.valueOf(string("observed_status")),
        amountCents = long("amount_cents"),
        occurredAt = long("occurred_at"),
        merchant = string("merchant"),
        state = EvidenceState.valueOf(string("state")),
        conflictReason = string("conflict_reason"),
        importId = nullableLong("import_id"),
        createdAt = long("created_at"),
    )

    internal fun audit(entryId: Long?, action: String, details: String) {
        db.insert(
            "audit_log",
            null,
            ContentValues().apply {
                if (entryId == null) putNull("entry_id") else put("entry_id", entryId)
                put("action", action)
                put("details", details)
                put("created_at", System.currentTimeMillis())
            },
        )
    }

    private data class RestoreChange(
        val entryId: Long,
        val type: String,
        val beforeStatus: String?,
        val beforeSource: String?,
        val beforeSourceKey: String?,
        val beforeEvidence: String?,
        val beforeCategoryId: Long?,
    )

    companion object {
        private val BACKED_UP_PREFERENCES = setOf(
            "app_lock_enabled",
            "backup_reminder_enabled",
            "backup_reminder_days",
            "last_backup_at",
            "nightly_reminder_enabled",
            "nightly_summary_enabled",
            "lock_screen_details",
            "summary_enabled_from",
            "last_summary_delivered",
            "reminder_enabled_from",
            "last_reminder_delivered",
            "nightly_reminder_hour",
            "nightly_reminder_minute",
            "nightly_summary_hour",
            "nightly_summary_minute",
        )
    }

    private fun LedgerEntry.toValues() = ContentValues().apply {
        put("type", type.name)
        put("status", status.name)
        put("amount_cents", amountCents)
        put("occurred_at", occurredAt)
        put("channel_id", channelId)
        if (categoryId == null) putNull("category_id") else put("category_id", categoryId)
        put("merchant", merchant.trim())
        put("note", note.trim())
        put("source", source.name)
        if (sourceKey == null) putNull("source_key") else put("source_key", sourceKey)
        put("original_evidence", originalEvidence)
        if (transferTargetChannelId == null) putNull("transfer_target_channel_id")
        else put("transfer_target_channel_id", transferTargetChannelId)
        if (relatedEntryId == null) putNull("related_entry_id") else put("related_entry_id", relatedEntryId)
        if (importId == null) putNull("import_id") else put("import_id", importId)
    }

    private fun Cursor.toEntry() = LedgerEntry(
        id = long("id"),
        type = EntryType.valueOf(string("type")),
        status = EntryStatus.valueOf(string("status")),
        amountCents = long("amount_cents"),
        occurredAt = long("occurred_at"),
        channelId = long("channel_id"),
        categoryId = nullableLong("category_id"),
        merchant = string("merchant"),
        note = string("note"),
        source = EntrySource.valueOf(string("source")),
        sourceKey = nullableString("source_key"),
        originalEvidence = string("original_evidence"),
        transferTargetChannelId = nullableLong("transfer_target_channel_id"),
        relatedEntryId = nullableLong("related_entry_id"),
        importId = nullableLong("import_id"),
        createdAt = long("created_at"),
        updatedAt = long("updated_at"),
        confirmedAt = nullableLong("confirmed_at"),
    )

    private fun Cursor.toChannel() = Channel(
        id = long("id"),
        name = string("name"),
        code = string("code"),
        active = int("active") == 1,
        sortOrder = int("sort_order"),
    )

    private fun Cursor.toCategory() = Category(
        id = long("id"),
        name = string("name"),
        parentId = nullableLong("parent_id"),
        kind = CategoryKind.valueOf(string("kind")),
        active = int("active") == 1,
        sortOrder = int("sort_order"),
    )

    private fun Boolean.asInt() = if (this) 1 else 0
    private inline fun <T> Cursor.collectRows(transform: (Cursor) -> T): List<T> = buildList {
        while (moveToNext()) add(transform(this@collectRows))
    }
    private fun Cursor.string(name: String): String = getString(getColumnIndexOrThrow(name)) ?: ""
    private fun Cursor.nullableString(name: String): String? {
        val index = getColumnIndexOrThrow(name)
        return if (isNull(index)) null else getString(index)
    }
    private fun Cursor.long(name: String): Long = getLong(getColumnIndexOrThrow(name))
    private fun Cursor.nullableLong(name: String): Long? {
        val index = getColumnIndexOrThrow(name)
        return if (isNull(index)) null else getLong(index)
    }
    private fun Cursor.int(name: String): Int = getInt(getColumnIndexOrThrow(name))
}
