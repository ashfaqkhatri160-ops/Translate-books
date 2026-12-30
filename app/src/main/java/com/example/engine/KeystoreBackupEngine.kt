package com.example.engine

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Real offline AES-256-GCM encrypted keystore ZIP backup & restore engine.
 * Uses PBKDF2WithHmacSHA256 (120,000 iterations), random 16-byte salt, and random 12-byte IV.
 * Binary format: "AFKS" (4B) | salt (16B) | iv (12B) | AES-GCM ciphertext+tag.
 */
object KeystoreBackupEngine {

    private val MAGIC = "AFKS".toByteArray(Charsets.US_ASCII)
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val PBKDF2_ITERS = 120_000

    fun createEncryptedBackupFile(context: Context, password: String): File {
        require(password.length >= 6) { "Backup password must be at least 6 characters." }
        val ksDir = KeystoreEngine.keystoresDir(context)
        val files = ksDir.listFiles()?.filter { it.isFile }.orEmpty()
        require(files.isNotEmpty()) { "No keystores found to back up." }

        val zipBytes = ByteArrayOutputStream().use { baos ->
            ZipOutputStream(baos).use { zos ->
                files.forEach { f ->
                    zos.putNextEntry(ZipEntry(f.name))
                    zos.write(f.readBytes())
                    zos.closeEntry()
                }
            }
            baos.toByteArray()
        }

        val encrypted = encryptBytes(zipBytes, password)
        val outFile = File(ApkForgeBuilder.exportsDir(context), "apkforge_keystores_backup.afks")
        outFile.writeBytes(encrypted)
        return outFile
    }

    fun restoreEncryptedBackup(context: Context, encryptedBytes: ByteArray, password: String): Int {
        require(password.isNotBlank()) { "Enter the backup password." }
        val plainZip = decryptBytes(encryptedBytes, password)
        val targetDir = KeystoreEngine.keystoresDir(context)
        var restored = 0
        ZipInputStream(plainZip.inputStream()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                val safeName = File(e.name).name // zip-slip guard
                if (!e.isDirectory && safeName.isNotBlank() && !safeName.contains("..")) {
                    val out = File(targetDir, safeName)
                    out.writeBytes(zis.readBytes())
                    restored++
                }
                zis.closeEntry()
            }
        }
        return restored
    }

    fun encryptBytes(plain: ByteArray, password: String): ByteArray {
        val rng = SecureRandom()
        val salt = ByteArray(SALT_LEN).also { rng.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { rng.nextBytes(it) }
        val key = deriveKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(plain)
        return MAGIC + salt + iv + ct
    }

    fun decryptBytes(blob: ByteArray, password: String): ByteArray {
        require(blob.size > MAGIC.size + SALT_LEN + IV_LEN + 16) { "Invalid or corrupted backup file." }
        val magic = blob.copyOfRange(0, 4)
        require(magic.contentEquals(MAGIC)) { "Not a valid ApkForge encrypted backup (.afks)." }
        val salt = blob.copyOfRange(4, 4 + SALT_LEN)
        val iv = blob.copyOfRange(4 + SALT_LEN, 4 + SALT_LEN + IV_LEN)
        val ct = blob.copyOfRange(4 + SALT_LEN + IV_LEN, blob.size)
        val key = deriveKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        return try {
            cipher.doFinal(ct)
        } catch (_: Exception) {
            throw IllegalStateException("Wrong backup password or tampered backup archive.")
        }
    }

    private fun deriveKey(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }
}
