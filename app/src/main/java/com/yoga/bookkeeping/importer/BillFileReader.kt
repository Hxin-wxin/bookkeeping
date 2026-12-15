package com.yoga.bookkeeping.importer

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

object BillFileReader {
    fun read(bytes: ByteArray, filename: String, password: String): List<Pair<String, ByteArray>> {
        val isZip = bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte()
        if (!isZip) return listOf(filename to bytes)

        val tempDirectory = Files.createTempDirectory("ledger-import-").toFile()
        try {
            val archive = File(tempDirectory, "bill.zip")
            archive.writeBytes(bytes)
            val zip = ZipFile(archive)
            if (zip.isEncrypted && password.isBlank()) {
                error("这份压缩账单已加密，请输入导出账单时设置的密码")
            }
            if (zip.isEncrypted) zip.setPassword(password.toCharArray())
            val headers = try {
                zip.fileHeaders.filter {
                    !it.isDirectory &&
                        (it.fileName.endsWith(".csv", true) || it.fileName.endsWith(".txt", true))
                }
            } catch (exception: ZipException) {
                error("无法打开压缩账单：${exception.message ?: "文件损坏或密码不正确"}")
            }
            require(headers.isNotEmpty()) { "压缩账单中没有找到 CSV 或 TXT 文件" }
            return headers.mapNotNull { header ->
                runCatching {
                    val output = ByteArrayOutputStream()
                    zip.getInputStream(header).use { input -> input.copyTo(output) }
                    header.fileName to output.toByteArray()
                }.getOrElse { exception ->
                    error("无法读取压缩账单：${exception.message ?: "密码不正确或文件已损坏"}")
                }
            }
        } finally {
            tempDirectory.deleteRecursively()
        }
    }
}
