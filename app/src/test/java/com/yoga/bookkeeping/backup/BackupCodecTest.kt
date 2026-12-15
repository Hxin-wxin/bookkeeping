package com.yoga.bookkeeping.backup

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BackupCodecTest {
    @Test
    fun encryptedBackupRoundTripsAndHasPreviewMetadata() {
        val json = JSONObject().apply {
            put("format", "bookkeeping-full-backup")
            put("backupVersion", 1)
            put("exportedAt", 123456789L)
            put(
                "tables",
                JSONObject().apply {
                    put("entries", JSONArray().put(JSONObject().put("id", 1)))
                    put("channels", JSONArray().put(JSONObject()).put(JSONObject()))
                    put("categories", JSONArray().put(JSONObject()))
                    put("rules", JSONArray())
                },
            )
        }.toString()
        val password = "correct horse battery staple".toCharArray()
        val encrypted = BackupCodec.encrypt(json, password)

        assertEquals(json, BackupCodec.decrypt(encrypted, password))
        val preview = BackupCodec.preview(json)
        assertEquals(123456789L, preview.exportedAt)
        assertEquals(1, preview.entryCount)
        assertEquals(2, preview.channelCount)
        assertEquals(1, preview.categoryCount)
        assertEquals(0, preview.ruleCount)
        assertThrows(BackupPasswordException::class.java) {
            BackupCodec.decrypt(encrypted, "wrong password".toCharArray())
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesShortBackupPasswords() {
        BackupCodec.encrypt("{}", "short".toCharArray())
    }
}
