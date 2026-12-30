package com.example.engine

/**
 * Real APK-to-APK Comparison & Update Compatibility Analyzer.
 * Checks package name match, version upgrade monotonicity, signing certificate match
 * (crucial for in-place Android app updates), SDK deltas, permissions, ABIs, DEX stats,
 * and added/removed archive entries.
 */
data class ApkDiffReport(
    val baseName: String,
    val targetName: String,
    val sizeDeltaBytes: Long,
    val packageMatches: Boolean,
    val signatureMatches: Boolean,
    val versionUpgradeValid: Boolean,
    val baseVersion: String,
    val targetVersion: String,
    val minSdkDelta: Int,
    val targetSdkDelta: Int,
    val dexClassDelta: Int,
    val dexMethodDelta: Int,
    val addedPermissions: List<String>,
    val removedPermissions: List<String>,
    val addedAbis: List<String>,
    val removedAbis: List<String>,
    val addedEntryCount: Int,
    val removedEntryCount: Int,
    val sampleAddedEntries: List<String>,
    val sampleRemovedEntries: List<String>,
) {
    val canUpdateInPlace: Boolean get() = packageMatches && signatureMatches && versionUpgradeValid

    fun toFormattedText(): String = buildString {
        appendLine("=== ApkForge APK Compare Report ===")
        appendLine("Base: $baseName ($baseVersion)")
        appendLine("New:  $targetName ($targetVersion)")
        val sign = if (sizeDeltaBytes >= 0) "+" else ""
        appendLine("Size Delta: $sign${ApkForgeBuilder.formatBytes(kotlin.math.abs(sizeDeltaBytes))}${if (sizeDeltaBytes < 0) " smaller" else ""}")
        appendLine("In-Place Update Compatible: ${if (canUpdateInPlace) "YES ✓" else "NO ✗"}")
        appendLine("  Package Match: ${if (packageMatches) "OK" else "MISMATCH"}")
        appendLine("  Signature Cert Match: ${if (signatureMatches) "OK" else "MISMATCH (Uninstall required)"}")
        appendLine("  VersionCode Upgrade: ${if (versionUpgradeValid) "OK" else "NOT HIGHER"}")
        appendLine("DEX Delta: classes ${formatSigned(dexClassDelta)}, methods ${formatSigned(dexMethodDelta)}")
        appendLine("Entries: +$addedEntryCount / -$removedEntryCount")
        if (addedPermissions.isNotEmpty()) appendLine("Added Perms: ${addedPermissions.joinToString(", ") { it.substringAfterLast('.') }}")
        if (removedPermissions.isNotEmpty()) appendLine("Removed Perms: ${removedPermissions.joinToString(", ") { it.substringAfterLast('.') }}")
    }

    private fun formatSigned(n: Int): String = if (n >= 0) "+$n" else "$n"
}

object ApkDiffAnalyzer {

    fun compare(base: ApkInspectionReport, target: ApkInspectionReport): ApkDiffReport {
        val basePerms = base.permissions.toSet()
        val targetPerms = target.permissions.toSet()
        val baseAbis = base.abis.toSet()
        val targetAbis = target.abis.toSet()

        val addedEntries = (target.entryNames - base.entryNames).sorted()
        val removedEntries = (base.entryNames - target.entryNames).sorted()

        return ApkDiffReport(
            baseName = base.fileName,
            targetName = target.fileName,
            sizeDeltaBytes = target.fileSizeBytes - base.fileSizeBytes,
            packageMatches = base.packageName == target.packageName && base.packageName != "unknown",
            signatureMatches = base.certSha256 != "—" && base.certSha256 == target.certSha256,
            versionUpgradeValid = target.versionCode > base.versionCode,
            baseVersion = "${base.versionName} (${base.versionCode})",
            targetVersion = "${target.versionName} (${target.versionCode})",
            minSdkDelta = target.minSdk - base.minSdk,
            targetSdkDelta = target.targetSdk - base.targetSdk,
            dexClassDelta = target.dexClassCount - base.dexClassCount,
            dexMethodDelta = target.dexMethodCount - base.dexMethodCount,
            addedPermissions = (targetPerms - basePerms).sorted(),
            removedPermissions = (basePerms - targetPerms).sorted(),
            addedAbis = (targetAbis - baseAbis).sorted(),
            removedAbis = (baseAbis - targetAbis).sorted(),
            addedEntryCount = addedEntries.size,
            removedEntryCount = removedEntries.size,
            sampleAddedEntries = addedEntries.take(8),
            sampleRemovedEntries = removedEntries.take(8),
        )
    }
}
