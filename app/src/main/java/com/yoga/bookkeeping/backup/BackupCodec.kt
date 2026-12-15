package com.yoga.bookkeeping.backup

import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupPasswordException(message: String) : Exception(message)

data class BackupPreview(
    val exportedAt: Long,
    val entryCount: Int,
    val channelCount: Int,
    val categoryCount: Int,
    val ruleCount: Int,
)

object BackupCodec {
    private val magic = "BKUP1".toByteArray(StandardCharsets.US_ASCII)
    private const val iterations = 120_000
    private const val saltLength = 16
    private const val ivLength = 12

    fun encrypt(json: String, password: CharArray): ByteArray {
        require(password.size >= 8) { "备份密码至少需要 8 个字符" }
        val salt = ByteArray(saltLength).also(SecureRandom()::nextBytes)
        val iv = ByteArray(ivLength).also(SecureRandom()::nextBytes)
        val key = deriveKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        val encrypted = cipher.doFinal(json.toByteArray(StandardCharsets.UTF_8))
        return magic + salt + iv + encrypted
    }

    fun decrypt(bytes: ByteArray, password: CharArray): String {
        if (bytes.size <= magic.size + saltLength + ivLength ||
            !bytes.copyOfRange(0, magic.size).contentEquals(magic)
        ) {
            throw BackupPasswordException("这不是记账本完整备份，或文件已损坏")
        }
        val salt = bytes.copyOfRange(magic.size, magic.size + saltLength)
        val iv = bytes.copyOfRange(magic.size + saltLength, magic.size + saltLength + ivLength)
        val encrypted = bytes.copyOfRange(magic.size + saltLength + ivLength, bytes.size)
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(deriveKey(password, salt), "AES"),
                GCMParameterSpec(128, iv),
            )
            String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            throw BackupPasswordException("密码不正确，或备份文件已损坏")
        }
    }

    fun preview(json: String): BackupPreview {
        val root = JSONObject(json)
        require(root.getInt("backupVersion") == 1) { "不支持这个备份版本" }
        val tables = root.getJSONObject("tables")
        return BackupPreview(
            exportedAt = root.getLong("exportedAt"),
            entryCount = tables.optJSONArray("entries")?.length() ?: 0,
            channelCount = tables.optJSONArray("channels")?.length() ?: 0,
            categoryCount = tables.optJSONArray("categories")?.length() ?: 0,
            ruleCount = tables.optJSONArray("rules")?.length() ?: 0,
        )
    }

    /**
     * A tiny checksum used only to detect accidental corruption in the readable CSV,
     * never for passwords or authentication.
     */
    fun sha256(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    @Suppress("unused")
    private fun base64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun deriveKey(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
