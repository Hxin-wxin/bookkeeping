package com.yoga.bookkeeping.importer

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.file.Files

class BillFileReaderTest {
    @Test
    fun readsEncryptedZipAndRejectsWrongPassword() {
        val directory = Files.createTempDirectory("ledger-zip-test").toFile()
        try {
            val source = java.io.File(directory, "bill.csv").apply {
                writeText("交易时间,金额,收/支\n2026-12-01 12:00:00,10.00,支出")
            }
            val archiveFile = java.io.File(directory, "bill.zip")
            ZipFile(archiveFile).apply {
                setPassword("correct-password".toCharArray())
                addFile(
                    source,
                    ZipParameters().apply {
                        fileNameInZip = "微信支付账单.csv"
                        isEncryptFiles = true
                        encryptionMethod = EncryptionMethod.AES
                    },
                )
            }
            val bytes = archiveFile.readBytes()

            val files = BillFileReader.read(bytes, "bill.zip", "correct-password")
            assertEquals(1, files.size)
            assertEquals("微信支付账单.csv", files.single().first)
            assertEquals(source.readText(), files.single().second.toString(Charsets.UTF_8))
            assertThrows(Exception::class.java) {
                BillFileReader.read(bytes, "bill.zip", "wrong-password")
            }
        } finally {
            directory.deleteRecursively()
        }
    }
}
