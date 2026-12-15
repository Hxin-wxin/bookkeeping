package com.yoga.bookkeeping.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.yoga.bookkeeping.domain.CategoryKind
import com.yoga.bookkeeping.domain.EntrySource

class LedgerDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE channels(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                code TEXT NOT NULL UNIQUE,
                active INTEGER NOT NULL DEFAULT 1,
                sort_order INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE categories(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                parent_id INTEGER,
                kind TEXT NOT NULL,
                active INTEGER NOT NULL DEFAULT 1,
                sort_order INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE entries(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                type TEXT NOT NULL,
                status TEXT NOT NULL,
                amount_cents INTEGER NOT NULL CHECK(amount_cents > 0),
                occurred_at INTEGER NOT NULL,
                channel_id INTEGER NOT NULL,
                category_id INTEGER,
                merchant TEXT NOT NULL DEFAULT '',
                note TEXT NOT NULL DEFAULT '',
                source TEXT NOT NULL,
                source_key TEXT,
                original_evidence TEXT NOT NULL DEFAULT '',
                transfer_target_channel_id INTEGER,
                related_entry_id INTEGER,
                import_id INTEGER,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                confirmed_at INTEGER,
                voided_from TEXT
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE UNIQUE INDEX idx_entries_source_key ON entries(source_key) WHERE source_key IS NOT NULL")
        db.execSQL("CREATE INDEX idx_entries_occurred_at ON entries(occurred_at DESC)")
        db.execSQL("CREATE INDEX idx_entries_status ON entries(status)")
        createEntryLookupIndexes(db)
        db.execSQL(
            """
            CREATE TABLE rules(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                merchant_pattern TEXT NOT NULL,
                category_id INTEGER NOT NULL,
                active INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE imports(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                source TEXT NOT NULL,
                filename TEXT NOT NULL,
                imported_at INTEGER NOT NULL,
                inserted_count INTEGER NOT NULL,
                merged_count INTEGER NOT NULL,
                excluded_count INTEGER NOT NULL,
                undone INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE import_changes(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                import_id INTEGER NOT NULL,
                entry_id INTEGER NOT NULL,
                change_type TEXT NOT NULL,
                before_status TEXT,
                before_source TEXT,
                before_source_key TEXT,
                before_evidence TEXT,
                before_category_id INTEGER
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE audit_log(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                entry_id INTEGER,
                action TEXT NOT NULL,
                details TEXT NOT NULL,
                created_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        createEvidenceTables(db)
        createBudgetTables(db)
        seedDefaults(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) createBudgetTables(db)
        if (oldVersion < 4) createEvidenceTables(db)
        if (oldVersion < 2) LedgerDataMigrations.apply(db)
        if (oldVersion < 5) createEntryLookupIndexes(db)
    }

    private fun createEntryLookupIndexes(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_entries_similarity " +
                "ON entries(channel_id, amount_cents, occurred_at)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_entries_related ON entries(related_entry_id)",
        )
    }

    private fun createEvidenceTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS evidence(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                entry_id INTEGER,
                platform TEXT NOT NULL,
                kind TEXT NOT NULL,
                external_id TEXT,
                content_hash TEXT NOT NULL UNIQUE,
                observed_type TEXT NOT NULL,
                observed_status TEXT NOT NULL,
                amount_cents INTEGER NOT NULL CHECK(amount_cents > 0),
                occurred_at INTEGER NOT NULL,
                merchant TEXT NOT NULL DEFAULT '',
                state TEXT NOT NULL,
                conflict_reason TEXT NOT NULL DEFAULT '',
                import_id INTEGER,
                created_at INTEGER NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_evidence_entry ON evidence(entry_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_evidence_external ON evidence(platform, external_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_evidence_import ON evidence(import_id)")
        LedgerDataMigrations.backfillLegacyEvidence(db)
    }

    private fun createBudgetTables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS budget_plans(
                effective_month TEXT PRIMARY KEY,
                amount_cents INTEGER CHECK(amount_cents IS NULL OR amount_cents >= 0)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS budget_overrides(
                month TEXT PRIMARY KEY,
                amount_cents INTEGER NOT NULL CHECK(amount_cents >= 0)
            )
            """.trimIndent(),
        )
    }

    private fun seedDefaults(db: SQLiteDatabase) {
        val channels = listOf(
            Triple("支付宝", "ALIPAY", 10),
            Triple("微信支付", "WECHAT", 20),
            Triple("银行卡", "BANK", 30),
            Triple("现金", "CASH", 40),
        )
        channels.forEach { (name, code, order) ->
            db.insertOrThrow(
                "channels",
                null,
                ContentValues().apply {
                    put("name", name)
                    put("code", code)
                    put("active", 1)
                    put("sort_order", order)
                },
            )
        }

        val expense = listOf(
            "餐饮" to listOf("早餐", "午餐", "晚餐", "外卖"),
            "交通" to listOf("公共交通", "打车", "加油"),
            "购物" to listOf("服饰", "数码", "家居用品"),
            "日用" to listOf("粮油副食", "清洁", "其他日用"),
            "居住" to listOf("房租房贷", "水电燃气", "物业"),
            "通讯" to listOf("话费", "宽带"),
            "医疗" to listOf("药品", "就诊"),
            "娱乐" to listOf("电影", "游戏", "运动健身"),
            "学习" to listOf("书籍", "课程"),
            "人情" to listOf("红包礼金", "请客"),
            "旅行" to listOf("当地交通", "住宿", "门票"),
            "其他" to emptyList(),
        )
        val income: List<Pair<String, List<String>>> = listOf(
            "工资" to emptyList(),
            "奖金" to emptyList(),
            "兼职" to emptyList(),
            "红包礼金" to emptyList(),
            "其他收入" to emptyList(),
        )
        insertCategories(db, CategoryKind.EXPENSE, expense)
        insertCategories(db, CategoryKind.INCOME, income)
    }

    private fun insertCategories(
        db: SQLiteDatabase,
        kind: CategoryKind,
        values: List<Pair<String, List<String>>>,
    ) {
        values.forEachIndexed { index, (name, children) ->
            val parentId = db.insertOrThrow(
                "categories",
                null,
                ContentValues().apply {
                    put("name", name)
                    putNull("parent_id")
                    put("kind", kind.name)
                    put("active", 1)
                    put("sort_order", (index + 1) * 10)
                },
            )
            children.forEachIndexed { childIndex, child ->
                db.insertOrThrow(
                    "categories",
                    null,
                    ContentValues().apply {
                        put("name", child)
                        put("parent_id", parentId)
                        put("kind", kind.name)
                        put("active", 1)
                        put("sort_order", (childIndex + 1) * 10)
                    },
                )
            }
        }
    }

    companion object {
        const val DATABASE_NAME = "ledger.db"
        const val DATABASE_VERSION = 5

        @Volatile
        private var instance: LedgerDatabase? = null

        fun get(context: Context): LedgerDatabase =
            instance ?: synchronized(this) {
                instance ?: LedgerDatabase(context.applicationContext).also { instance = it }
            }

        fun resetForRestore(context: Context) {
            synchronized(this) {
                instance?.close()
                instance = null
            }
        }
    }
}
