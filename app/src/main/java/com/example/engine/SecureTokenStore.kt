package com.example.engine

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class CloudAuthConfig(
    val githubToken: String = "",
    val githubUser: String = "",
    val selectedOwner: String = "",
    val selectedRepo: String = "",
    val defaultBranch: String = "main",
)

/**
 * Hardware-backed Android Keystore AES-256-GCM storage for the user's GitHub
 * Personal Access Token and selected cloud build repository. Zero plaintext secrets.
 */
object SecureTokenStore {

    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "apkforge_cloud_aes_key"
    private const val FILE_NAME = "cloud_auth.enc"
    private const val GCM_TAG_BITS = 128

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        gen.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun save(context: Context, config: CloudAuthConfig) {
        val json = JSONObject().apply {
            put("token", config.githubToken)
            put("user", config.githubUser)
            put("owner", config.selectedOwner)
            put("repo", config.selectedRepo)
            put("branch", config.defaultBranch)
        }.toString().toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(json)
        val payload = ByteArray(1 + iv.size + ct.size)
        payload[0] = iv.size.toByte()
        System.arraycopy(iv, 0, payload, 1, iv.size)
        System.arraycopy(ct, 0, payload, 1 + iv.size, ct.size)

        val file = File(context.filesDir, FILE_NAME)
        val tmp = File(context.filesDir, "$FILE_NAME.tmp")
        tmp.writeBytes(Base64.encode(payload, Base64.NO_WRAP))
        if (file.exists()) file.delete()
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
    }

    fun load(context: Context): CloudAuthConfig {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return CloudAuthConfig()
        return runCatching {
            val raw = Base64.decode(file.readBytes(), Base64.NO_WRAP)
            val ivLen = raw[0].toInt() and 0xFF
            val iv = raw.copyOfRange(1, 1 + ivLen)
            val ct = raw.copyOfRange(1 + ivLen, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            val json = JSONObject(String(cipher.doFinal(ct), Charsets.UTF_8))
            CloudAuthConfig(
                githubToken = json.optString("token", ""),
                githubUser = json.optString("user", ""),
                selectedOwner = json.optString("owner", ""),
                selectedRepo = json.optString("repo", ""),
                defaultBranch = json.optString("branch", "main").ifBlank { "main" },
            )
        }.getOrDefault(CloudAuthConfig())
    }

    fun clear(context: Context) {
        val file = File(context.filesDir, FILE_NAME)
        if (file.exists()) file.delete()
    }
}
