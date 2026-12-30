package com.example.engine

data class PlayCheckItem(
    val id: String,
    val title: String,
    val detail: String,
    val passed: Boolean,
    val required: Boolean = true,
)

data class PlayChecklistReport(
    val items: List<PlayCheckItem>,
    val passedCount: Int,
    val totalCount: Int,
    val readinessPercent: Int,
)

/**
 * Generates an honest Google Play Store pre-flight audit checklist and formatted Markdown release notes
 * from the active project, signing configuration, and APK inspection report.
 */
object ReleasePlayChecklist {

    fun evaluate(
        project: ScannedProject?,
        config: BuildConfigOptions,
        inspected: ApkInspectionReport?,
    ): PlayChecklistReport {
        val pkg = inspected?.packageName?.ifBlank { config.packageName } ?: config.packageName
        val targetSdk = inspected?.targetSdk ?: config.targetSdk
        val vName = inspected?.versionName?.ifBlank { config.versionName } ?: config.versionName
        val vCode = inspected?.versionCode?.takeIf { it > 0 } ?: config.versionCode
        val hasCustomIcon = config.customIconPngBytes != null
        val isPackageValid = Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z][a-zA-Z0-9_]*)+$").matches(pkg) &&
            !pkg.startsWith("com.example.") &&
            !pkg.startsWith("com.demo.")
        val hasSignedV2 = inspected?.let { it.hasV2Signature && it.v2SignatureValid } ?: false
        val isAligned = inspected?.isZipAligned ?: true
        val elf16Ok = inspected?.let { it.nativeLibBytes == 0L || (it.nativeLibs16KbAligned && it.elf16KbAligned) } ?: true
        val permsCount = inspected?.permissions?.size ?: 0
        val hasManifest = inspected?.hasManifest ?: (project != null)

        val items = listOf(
            PlayCheckItem(
                id = "pkg",
                title = "Unique Application ID",
                detail = if (isPackageValid) pkg else "Avoid com.example.*/com.demo.* ($pkg)",
                passed = isPackageValid,
            ),
            PlayCheckItem(
                id = "target_sdk",
                title = "Target SDK >= 35",
                detail = "Current targetSdk: $targetSdk (Google Play 2025/2026 baseline)",
                passed = targetSdk >= 35,
            ),
            PlayCheckItem(
                id = "version",
                title = "Version Name & Code",
                detail = "v$vName (code $vCode)",
                passed = vName.isNotBlank() && vCode >= 1,
            ),
            PlayCheckItem(
                id = "signature",
                title = "APK Signature Scheme v2 Verified",
                detail = if (inspected == null) "Build or inspect an APK to verify signature" else if (hasSignedV2) "v2 signature cryptographically valid" else "Missing valid v2 signature",
                passed = hasSignedV2,
            ),
            PlayCheckItem(
                id = "zipalign",
                title = "ZipAlign & 16 KB ELF Alignment",
                detail = if (!isAligned) "Not zip-aligned" else if (!elf16Ok) "Native .so not 16 KB page aligned" else "Alignment checks ready",
                passed = isAligned && elf16Ok,
            ),
            PlayCheckItem(
                id = "icon",
                title = "Custom Branded Launcher Icon",
                detail = if (hasCustomIcon) "Custom 512x512 PNG icon loaded" else "Using default icon — generate one in Icon Studio",
                passed = hasCustomIcon,
                required = false,
            ),
            PlayCheckItem(
                id = "manifest",
                title = "AndroidManifest & Permissions Audit",
                detail = if (hasManifest) "$permsCount declared permission(s)" else "Load/build project to inspect manifest",
                passed = hasManifest,
            ),
        )

        val passed = items.count { it.passed }
        val pct = ((passed.toFloat() / items.size.coerceAtLeast(1)) * 100).toInt()
        return PlayChecklistReport(
            items = items,
            passedCount = passed,
            totalCount = items.size,
            readinessPercent = pct,
        )
    }

    fun exportMarkdown(
        appName: String,
        packageName: String,
        versionName: String,
        versionCode: Int,
        releaseNotes: String,
        report: PlayChecklistReport,
    ): String = buildString {
        appendLine("# ${appName.ifBlank { "App" }} — v$versionName (Build $versionCode)")
        appendLine("Package: `$packageName`")
        appendLine("Play Readiness: **${report.readinessPercent}% (${report.passedCount}/${report.totalCount})**")
        appendLine()
        appendLine("## Release Notes")
        appendLine(releaseNotes.trim().ifBlank { "- Performance improvements and bug fixes." })
        appendLine()
        appendLine("## Google Play Pre-Flight Checklist")
        report.items.forEach { item ->
            val mark = if (item.passed) "[x]" else "[ ]"
            val tag = if (item.required) "" else " *(recommended)*"
            appendLine("- $mark **${item.title}**$tag — ${item.detail}")
        }
    }
}
