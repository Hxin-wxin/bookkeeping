package com.yoga.bookkeeping.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.yoga.bookkeeping.backup.BackupTables
import com.yoga.bookkeeping.domain.AuditRecord
import com.yoga.bookkeeping.domain.BudgetPlan
import com.yoga.bookkeeping.domain.Budgets
import com.yoga.bookkeeping.domain.Category
import com.yoga.bookkeeping.domain.CategoryKind
import com.yoga.bookkeeping.domain.Channel
import com.yoga.bookkeeping.domain.ClassificationRule
import com.yoga.bookkeeping.domain.EntrySource
import com.yoga.bookkeeping.domain.EntryStatus
import com.yoga.bookkeeping.domain.EntryType
import com.yoga.bookkeeping.domain.EntryView
import com.yoga.bookkeeping.domain.ImportSummary
import com.yoga.bookkeeping.domain.LedgerEntry
import com.yoga.bookkeeping.domain.MonthBudget
import com.yoga.bookkeeping.domain.MonthlyBudgetOverride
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
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        BudgetPlan(
                            effectiveMonth = cursor.string("effective_month"),
                            amountCents = cursor.nullableLong("amount_cents"),
                        ),
                    )
                }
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
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        MonthlyBudgetOverride(
                            month = cursor.string("month"),
                            amountCents = cursor.long("amount_cents"),
                        ),
                    )
                }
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
            buildList {
                while (cursor.moveToNext()) add(cursor.toChannel())
            }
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
            buildList {
                while (cursor.moveToNext()) add(cursor.toCategory())
            }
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

    fun allEntryViews(): List<EntryView> =
        db.rawQuery(
            """
            SELECT e.*, c.name AS channel_name, tc.name AS target_channel_name,
                   cat.name AS category_name, pcat.name AS parent_category_name,
                   COALESCE(cat.parent_id, cat.id) AS top_category_id
            FROM entries e
            JOIN channels c ON c.id = e.channel_id
            LEFT JOIN channels tc ON tc.id = e.transfer_target_channel_id
            LEFT JOIN categories cat ON cat.id = e.category_id
            LEFT JOIN categories pcat ON pcat.id = cat.parent_id
            ORDER BY e.occurred_at DESC, e.id DESC
            """.trimIndent(),
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        EntryView(
                            entry = cursor.toEntry(),
                            channelName = cursor.string("channel_name"),
                            targetChannelName = cursor.nullableString("target_channel_name"),
                            categoryName = cursor.nullableString("category_name"),
                            parentCategoryName = cursor.nullableString("parent_category_name"),
                            topCategoryId = cursor.nullableLong("top_category_id"),
                        ),
                    )
                }
            }
        }

    fun entryById(id: Long): EntryView? =
        allEntryViews().firstOrNull { it.entry.id == id }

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
        if (entry.sourceKey != null && db.rawQuery(
                "SELECT id FROM entries WHERE source_key = ? LIMIT 1",
                arrayOf(entry.sourceKey),
            ).use { it.moveToFirst() }
        ) return null
        val suggested = suggestCategory(entry.merchant)?.id
        return runCatching { insertEntry(entry.copy(categoryId = entry.categoryId ?: suggested)) }.getOrNull()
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
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        AuditRecord(
                            id = cursor.long("id"),
                            entryId = cursor.nullableLong("entry_id"),
                            action = cursor.string("action"),
                            details = cursor.string("details"),
                            createdAt = cursor.long("created_at"),
                        ),
                    )
                }
            }
        }

    fun findSimilarEntries(
        channelId: Long,
        amountCents: Long,
        occurredAt: Long,
        excludeId: Long? = null,
        windowMillis: Long = 10 * 60_000L,
    ): List<EntryView> =
        allEntryViews().filter {
            val e = it.entry
            e.status != EntryStatus.VOID &&
                e.id != excludeId &&
                e.channelId == channelId &&
                e.amountCents == amountCents &&
                e.type != EntryType.TRANSFER &&
                kotlin.math.abs(e.occurredAt - occurredAt) <= windowMillis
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
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        ClassificationRule(
                            id = cursor.long("id"),
                            merchantPattern = cursor.string("merchant_pattern"),
                            categoryId = cursor.long("category_id"),
                            active = cursor.int("active") == 1,
                        ),
                    )
                }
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

    fun suggestCategory(merchant: String): Category? {
        if (merchant.isBlank()) return null
        val normalized = merchant.lowercase(Locale.ROOT)
        val rule = rules().firstOrNull {
            it.active && normalized.contains(it.merchantPattern.lowercase(Locale.ROOT))
        } ?: return null
        return categories().firstOrNull { it.id == rule.categoryId && it.active }
    }

    fun imports(): List<ImportSummary> =
        db.query("imports", null, null, null, null, null, "imported_at DESC, id DESC").use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        ImportSummary(
                            id = cursor.long("id"),
                            source = EntrySource.valueOf(cursor.string("source")),
                            filename = cursor.string("filename"),
                            importedAt = cursor.long("imported_at"),
                            insertedCount = cursor.int("inserted_count"),
                            mergedCount = cursor.int("merged_count"),
                            excludedCount = cursor.int("excluded_count"),
                            undone = cursor.int("undone") == 1,
                        ),
                    )
                }
            }
        }

    fun undoImport(importId: Long) {
        db.beginTransaction()
        try {
            val changes = db.rawQuery(
                "SELECT * FROM import_changes WHERE import_id = ?",
                arrayOf(importId.toString()),
            ).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(
                            RestoreChange(
                                entryId = cursor.long("entry_id"),
                                type = cursor.string("change_type"),
                                beforeStatus = cursor.nullableString("before_status"),
                                beforeSource = cursor.nullableString("before_source"),
                                beforeSourceKey = cursor.nullableString("before_source_key"),
                                beforeEvidence = cursor.nullableString("before_evidence"),
                                beforeCategoryId = cursor.nullableLong("before_category_id"),
                            ),
                        )
                    }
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
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun previewBill(
        source: EntrySource,
        filename: String,
        records: List<BillRecord>,
    ): BillImportPreview {
        val all = allEntryViews()
        val items = records.mapIndexed { index, record ->
            val channel = channelByCode(record.channelCode)
            val duplicate = if (record.proposedStatus == EntryStatus.CONFIRMED) {
                findBillDuplicate(all, record, channel?.id)
            } else null
            val relatedExpense = if (record.type == EntryType.REFUND) {
                findRefundExpense(all, record, channel?.id)
            } else null
            BillPreviewItem(
                key = "$index:${record.orderId.orEmpty()}:${record.occurredAt}:${record.amountCents}",
                record = record.copy(
                    channelCode = channel?.code ?: "BANK",
                    reason = if (duplicate != null) "可靠匹配到已有记录，导入后合并并保留双方证据" else record.reason,
                ),
                duplicateOf = duplicate?.entry?.id,
                relatedExpenseId = relatedExpense?.entry?.id,
                included = record.included,
            )
        }
        val warnings = buildList {
            if (records.none { it.type == EntryType.EXPENSE && it.proposedStatus == EntryStatus.CONFIRMED }) {
                add("没有识别到可自动确认的普通支出；请重点核对预览")
            }
            if (records.any { it.type == EntryType.REFUND }) {
                add("退款只有在原支出唯一可匹配时才会自动关联，否则保持待确认")
            }
        }
        return BillImportPreview(source, filename, items, warnings)
    }

    fun commitBillImport(preview: BillImportPreview): Long {
        var inserted = 0
        var merged = 0
        var excluded = 0
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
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
                if (!item.included) {
                    excluded++
                    return@forEachIndexed
                }
                val record = item.record
                val duplicateId = item.duplicateOf
                if (duplicateId != null) {
                    val existing = entryById(duplicateId)?.entry
                    if (existing == null || existing.status == EntryStatus.VOID) {
                        excluded++
                    } else if (existing.status == EntryStatus.PENDING) {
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
                        val categoryId = existing.categoryId ?: suggestCategory(record.merchant)?.id
                            ?: if (item.relatedExpenseId != null) entryById(item.relatedExpenseId)?.entry?.categoryId else null
                        db.update(
                            "entries",
                            ContentValues().apply {
                                put("status", record.proposedStatus.name)
                                if (record.proposedStatus == EntryStatus.CONFIRMED) put("confirmed_at", now)
                                put("source", record.source.name)
                                put("source_key", billSourceKey(record, preview.filename, index))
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
                        audit(existing.id, "IMPORT_MERGE", "与 ${preview.filename} 第 ${index + 1} 条可靠匹配合并")
                        merged++
                    } else {
                        excluded++
                    }
                } else {
                    val channel = channelByCode(record.channelCode) ?: channelByCode("BANK")
                        ?: error("缺少默认资金渠道")
                    val related = item.relatedExpenseId?.let { entryById(it)?.entry }
                    val categoryId = when {
                        record.type == EntryType.EXPENSE || record.type == EntryType.REFUND ->
                            related?.categoryId ?: suggestCategory(record.merchant)?.id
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
                            sourceKey = billSourceKey(record, preview.filename, index),
                            originalEvidence = buildString {
                                append("官方账单：${preview.filename}\n")
                                append("原始类型：${record.rawType}；原始状态：${record.rawStatus}\n")
                                if (record.orderId != null) append("订单：${record.orderId}")
                            },
                            relatedEntryId = related?.id,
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
                    inserted++
                }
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
            db.setTransactionSuccessful()
            return importId
        } finally {
            db.endTransaction()
        }
    }

    fun deleteAllData() {
        db.beginTransaction()
        try {
            listOf(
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
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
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
        if (restoredPreferences != null) {
            val preferences = appContext.getSharedPreferences("ui_settings", Context.MODE_PRIVATE)
            // Older backups predate custom times and must restore the old 22:00/23:00 defaults.
            val editor = preferences.edit()
                .remove("nightly_reminder_hour")
                .remove("nightly_reminder_minute")
                .remove("nightly_summary_hour")
                .remove("nightly_summary_minute")
            BACKED_UP_PREFERENCES.forEach { key ->
                if (restoredPreferences.containsKey(key)) {
                    when (key) {
                        "backup_reminder_days",
                        "nightly_reminder_hour",
                        "nightly_reminder_minute",
                        "nightly_summary_hour",
                        "nightly_summary_minute",
                        -> {
                            val value = (restoredPreferences[key] as? Number)?.toInt()
                            if (value != null) editor.putInt(key, value)
                        }
                        "last_backup_at" -> {
                            val value = (restoredPreferences[key] as? Number)?.toLong()
                            if (value != null) editor.putLong(key, value)
                        }
                        "app_lock_enabled",
                        "backup_reminder_enabled",
                        "lock_screen_details",
                        "nightly_reminder_enabled",
                        "nightly_summary_enabled",
                        -> editor.putBoolean(key, restoredPreferences[key] == true)
                        else -> {
                            val value = restoredPreferences[key]?.toString()
                            if (value != null) editor.putString(key, value)
                        }
                    }
                }
            }
            editor.apply()
        } else {
            appContext.getSharedPreferences("ui_settings", Context.MODE_PRIVATE).edit()
                .remove("nightly_reminder_hour")
                .remove("nightly_reminder_minute")
                .remove("nightly_summary_hour")
                .remove("nightly_summary_minute")
                .apply()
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
                "%.2f".format(Locale.ROOT, entry.amountCents / 100.0),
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

    private fun findBillDuplicate(
        all: List<EntryView>,
        record: BillRecord,
        channelId: Long?,
    ): EntryView? {
        if (channelId == null) return null
        val normalizedMerchant = normalizeMerchant(record.merchant)
        return all.firstOrNull { view ->
            val entry = view.entry
            if (entry.status == EntryStatus.VOID || entry.channelId != channelId) return@firstOrNull false
            if (entry.occurredAt > record.occurredAt + 10 * 60_000L ||
                entry.occurredAt < record.occurredAt - 10 * 60_000L
            ) return@firstOrNull false
            if (entry.amountCents != record.amountCents) return@firstOrNull false
            val merchantMatch = normalizeMerchant(entry.merchant).let {
                it.isNotBlank() && it == normalizedMerchant
            }
            val explicitBillMatch = record.orderId != null &&
                entry.sourceKey?.endsWith("|${record.orderId}") == true
            explicitBillMatch || merchantMatch
        }
    }

    private fun findRefundExpense(
        all: List<EntryView>,
        record: BillRecord,
        channelId: Long?,
    ): EntryView? {
        val merchant = normalizeMerchant(record.merchant)
        if (merchant.isBlank() || channelId == null) return null
        val maxAge = 90L * 24 * 60 * 60 * 1000
        val candidates = all.filter {
            val entry = it.entry
            entry.status == EntryStatus.CONFIRMED &&
                entry.type == EntryType.EXPENSE &&
                entry.channelId == channelId &&
                entry.occurredAt in (record.occurredAt - maxAge)..record.occurredAt &&
                normalizeMerchant(entry.merchant) == merchant
        }
        return candidates.singleOrNull()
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
