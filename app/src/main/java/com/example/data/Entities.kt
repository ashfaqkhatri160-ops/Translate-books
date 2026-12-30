package com.example.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "keystores")
data class KeystoreEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val label: String,
    val alias: String,
    val filePath: String,
    val encryptedPassword: String,
    val passwordIv: String,
    val format: String,
    val commonName: String,
    val subjectDn: String,
    val sha256Fingerprint: String,
    val sha1Fingerprint: String,
    val keyAlgorithm: String,
    val validFromMillis: Long,
    val validUntilMillis: Long,
    val isDefault: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(tableName = "build_history")
data class BuildHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val sourceZipName: String,
    val apkPath: String,
    val repairedZipPath: String,
    val apkSizeBytes: Long,
    val durationMs: Long,
    val keystoreAlias: String,
    val certSha256: String,
    val signatureScheme: String,
    val isZipAligned: Boolean,
    val issuesFound: Int,
    val issuesFixed: Int,
    val filesAutoCreated: Int,
    val builtAt: Long = System.currentTimeMillis(),
)
