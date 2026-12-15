package com.yoga.bookkeeping.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.yoga.bookkeeping.domain.CategoryKind

/**
 * Content migrations that do not change the SQLite table layout.
 *
 * They are also safe to apply after restoring a full backup made by an older app version.
 */
object LedgerDataMigrations {
    fun apply(db: SQLiteDatabase) {
        backfillLegacyEvidence(db)
        renameUntouchedDefault(
            db = db,
            id = 15,
            parentId = 14,
            kind = CategoryKind.EXPENSE,
            from = "食品",
            to = "粮油副食",
        )
        renameUntouchedDefault(
            db = db,
            id = 13,
            parentId = 10,
            kind = CategoryKind.EXPENSE,
            from = "家居",
            to = "家居用品",
        )
        renameUntouchedDefault(
            db = db,
            id = 31,
            parentId = 28,
            kind = CategoryKind.EXPENSE,
            from = "运动",
            to = "运动健身",
        )
        renameUntouchedDefault(
            db = db,
            id = 39,
            parentId = 38,
            kind = CategoryKind.EXPENSE,
            from = "交通",
            to = "当地交通",
        )
    }

    /**
     * Full backups made before evidence existed contain ledger rows only. Recreate
     * minimal evidence so those records still participate in matching and correction.
     */
    internal fun backfillLegacyEvidence(db: SQLiteDatabase) {
        db.execSQL(
            """
            INSERT OR IGNORE INTO evidence(
                entry_id, platform, kind, external_id, content_hash, observed_type,
                observed_status, amount_cents, occurred_at, merchant, state,
                conflict_reason, import_id, created_at
            )
            SELECT
                id,
                CASE WHEN source LIKE 'WECHAT%' THEN 'WECHAT' ELSE 'ALIPAY' END,
                CASE WHEN source LIKE '%BILL' THEN 'OFFICIAL_BILL' ELSE 'NOTIFICATION' END,
                NULL,
                'legacy:' || COALESCE(source_key, id),
                type,
                status,
                amount_cents,
                occurred_at,
                merchant,
                'ATTACHED',
                '',
                import_id,
                created_at
            FROM entries
            WHERE source NOT IN ('MANUAL', 'RESTORED')
              AND NOT EXISTS (
                  SELECT 1 FROM evidence existing WHERE existing.entry_id = entries.id
              )
            """.trimIndent(),
        )
    }

    private fun renameUntouchedDefault(
        db: SQLiteDatabase,
        id: Long,
        parentId: Long,
        kind: CategoryKind,
        from: String,
        to: String,
    ) {
        db.update(
            "categories",
            ContentValues().apply { put("name", to) },
            "id = ? AND parent_id = ? AND kind = ? AND name = ? AND active = 1",
            arrayOf(id.toString(), parentId.toString(), kind.name, from),
        )
    }
}
