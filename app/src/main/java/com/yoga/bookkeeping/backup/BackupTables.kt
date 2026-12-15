package com.yoga.bookkeeping.backup

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import com.yoga.bookkeeping.data.LedgerDataMigrations
import org.json.JSONArray
import org.json.JSONObject

object BackupTables {
    val orderedTables = listOf(
        "channels",
        "categories",
        "entries",
        "rules",
        "imports",
        "import_changes",
        "audit_log",
        "budget_plans",
        "budget_overrides",
    )

    fun export(db: SQLiteDatabase, preferences: JSONObject? = null): String {
        val tables = JSONObject()
        orderedTables.forEach { table ->
            val rows = JSONArray()
            db.rawQuery("SELECT * FROM $table ORDER BY rowid", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val row = JSONObject()
                    cursor.columnNames.forEachIndexed { index, name ->
                        row.put(
                            name,
                            when (cursor.getType(index)) {
                                Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                                Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)
                                Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index)
                                Cursor.FIELD_TYPE_BLOB -> Base64.encodeToString(cursor.getBlob(index), Base64.NO_WRAP)
                                else -> cursor.getString(index) ?: JSONObject.NULL
                            },
                        )
                    }
                    rows.put(row)
                }
            }
            tables.put(table, rows)
        }
        return JSONObject().apply {
            put("format", "bookkeeping-full-backup")
            put("applicationId", "com.yoga.bookkeeping")
            put("backupVersion", 1)
            put("exportedAt", System.currentTimeMillis())
            put("tables", tables)
            if (preferences != null) put("preferences", preferences)
        }.toString()
    }

    fun exportedPreferences(json: String): Map<String, Any?>? {
        val root = JSONObject(json)
        require(root.optString("format") == "bookkeeping-full-backup") { "不是记账本的完整备份" }
        require(root.optInt("backupVersion") == 1) { "不支持这个备份版本" }
        val preferences = root.optJSONObject("preferences") ?: return null
        return buildMap {
            val keys = preferences.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = preferences.get(key)
                if (value != JSONObject.NULL) put(key, value)
            }
        }
    }

    fun replace(db: SQLiteDatabase, json: String) {
        val root = JSONObject(json)
        require(root.optString("format") == "bookkeeping-full-backup") { "不是记账本的完整备份" }
        require(root.optInt("backupVersion") == 1) { "不支持这个备份版本" }
        val tables = root.getJSONObject("tables")
        db.beginTransaction()
        try {
            orderedTables.asReversed().forEach { db.delete(it, null, null) }
            orderedTables.forEach { table ->
                val rows = tables.optJSONArray(table) ?: JSONArray()
                for (rowIndex in 0 until rows.length()) {
                    val row = rows.getJSONObject(rowIndex)
                    val values = ContentValues()
                    val keys = row.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        when (val value = row.get(key)) {
                            JSONObject.NULL -> values.putNull(key)
                            is Int, is Long -> values.put(key, (value as Number).toLong())
                            is Double -> values.put(key, value)
                            else -> values.put(key, value.toString())
                        }
                    }
                    db.insertOrThrow(table, null, values)
                }
            }
            LedgerDataMigrations.apply(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
