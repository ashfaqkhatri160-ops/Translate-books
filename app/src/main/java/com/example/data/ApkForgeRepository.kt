package com.example.data

import android.content.Context
import com.example.engine.ApkBuildResult
import com.example.engine.CreateKeystoreRequest
import com.example.engine.KeystoreEngine
import com.example.engine.SigningCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File

class ApkForgeRepository(
    private val context: Context,
    private val dao: ApkForgeDao,
) {
    val keystores: Flow<List<KeystoreEntity>> = dao.observeKeystores()
    val buildHistory: Flow<List<BuildHistoryEntity>> = dao.observeBuildHistory()

    suspend fun ensureDefaultKeystore(): KeystoreEntity = withContext(Dispatchers.IO) {
        val existing = dao.getAllKeystores()
        val valid = existing.firstOrNull { File(it.filePath).exists() }
        if (valid != null) {
            return@withContext valid
        }

        val defaultPwd = "android_apkforge"
        val info = KeystoreEngine.generateKeystore(
            outputDir = KeystoreEngine.keystoresDir(context),
            request = CreateKeystoreRequest(
                label = "ApkForge Quick Debug Key",
                alias = "apkforgedebug",
                password = defaultPwd,
                commonName = "ApkForge Debug",
                orgUnit = "Local Builder",
                org = "ApkForge Studio",
                locality = "Local",
                state = "Dev",
                country = "US",
                validityYears = 25,
                keySizeBits = 2048,
            ),
        )
        val (encPwd, iv) = KeystoreEngine.encryptSecret(defaultPwd)
        val entity = KeystoreEntity(
            label = "ApkForge Quick Debug Key",
            alias = info.alias,
            filePath = info.filePath,
            encryptedPassword = encPwd,
            passwordIv = iv,
            format = info.format,
            commonName = info.commonName,
            subjectDn = info.subjectDn,
            sha256Fingerprint = info.sha256Fingerprint,
            sha1Fingerprint = info.sha1Fingerprint,
            keyAlgorithm = info.keyAlgorithm,
            validFromMillis = info.validFromMillis,
            validUntilMillis = info.validUntilMillis,
            isDefault = true,
        )
        val id = dao.insertKeystore(entity)
        entity.copy(id = id)
    }

    suspend fun createKeystore(request: CreateKeystoreRequest): KeystoreEntity = withContext(Dispatchers.IO) {
        val info = KeystoreEngine.generateKeystore(KeystoreEngine.keystoresDir(context), request)
        val (encPwd, iv) = KeystoreEngine.encryptSecret(request.password)
        val entity = KeystoreEntity(
            label = request.label.ifBlank { request.alias },
            alias = info.alias,
            filePath = info.filePath,
            encryptedPassword = encPwd,
            passwordIv = iv,
            format = info.format,
            commonName = info.commonName,
            subjectDn = info.subjectDn,
            sha256Fingerprint = info.sha256Fingerprint,
            sha1Fingerprint = info.sha1Fingerprint,
            keyAlgorithm = info.keyAlgorithm,
            validFromMillis = info.validFromMillis,
            validUntilMillis = info.validUntilMillis,
            isDefault = false,
        )
        val id = dao.insertKeystore(entity)
        entity.copy(id = id)
    }

    suspend fun importKeystore(
        fileName: String,
        bytes: ByteArray,
        password: String,
        label: String,
        preferredAlias: String?,
    ): KeystoreEntity = withContext(Dispatchers.IO) {
        val info = KeystoreEngine.importKeystoreBytes(
            outputDir = KeystoreEngine.keystoresDir(context),
            fileName = fileName,
            bytes = bytes,
            password = password,
            preferredAlias = preferredAlias,
        )
        val (encPwd, iv) = KeystoreEngine.encryptSecret(password)
        val entity = KeystoreEntity(
            label = label.ifBlank { fileName.substringBeforeLast('.') },
            alias = info.alias,
            filePath = info.filePath,
            encryptedPassword = encPwd,
            passwordIv = iv,
            format = info.format,
            commonName = info.commonName,
            subjectDn = info.subjectDn,
            sha256Fingerprint = info.sha256Fingerprint,
            sha1Fingerprint = info.sha1Fingerprint,
            keyAlgorithm = info.keyAlgorithm,
            validFromMillis = info.validFromMillis,
            validUntilMillis = info.validUntilMillis,
            isDefault = false,
        )
        val id = dao.insertKeystore(entity)
        entity.copy(id = id)
    }

    suspend fun unlockCredentials(entity: KeystoreEntity): SigningCredentials = withContext(Dispatchers.IO) {
        val password = KeystoreEngine.decryptSecret(entity.encryptedPassword, entity.passwordIv)
        KeystoreEngine.loadSigningCredentials(
            filePath = entity.filePath,
            alias = entity.alias,
            storePassword = password,
            keyPassword = password,
            formatHint = entity.format,
        )
    }

    suspend fun setDefaultKeystore(id: Long) = withContext(Dispatchers.IO) {
        dao.setDefaultKeystore(id)
    }

    suspend fun deleteKeystore(entity: KeystoreEntity) = withContext(Dispatchers.IO) {
        runCatching { File(entity.filePath).delete() }
        dao.deleteKeystore(entity.id)
    }

    suspend fun saveBuildRecord(sourceZipName: String, result: ApkBuildResult) = withContext(Dispatchers.IO) {
        if (!result.success) return@withContext
        dao.insertBuild(
            BuildHistoryEntity(
                appName = result.appName,
                packageName = result.packageName,
                versionName = result.versionName,
                versionCode = result.versionCode,
                sourceZipName = sourceZipName,
                apkPath = result.apkPath,
                repairedZipPath = result.repairedZipPath,
                apkSizeBytes = result.apkSizeBytes,
                durationMs = result.durationMs,
                keystoreAlias = result.keystoreAlias,
                certSha256 = result.certSha256,
                signatureScheme = result.signatureScheme,
                isZipAligned = result.isZipAligned,
                issuesFound = result.issuesFound,
                issuesFixed = result.issuesFixed,
                filesAutoCreated = result.filesAutoCreated,
            )
        )
    }

    suspend fun deleteBuildRecord(record: BuildHistoryEntity) = withContext(Dispatchers.IO) {
        runCatching { File(record.apkPath).delete() }
        runCatching { File(record.repairedZipPath).delete() }
        dao.deleteBuild(record.id)
    }
}
