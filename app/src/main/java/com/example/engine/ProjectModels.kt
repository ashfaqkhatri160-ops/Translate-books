package com.example.engine

enum class ProjectType(val label: String) {
    WEB_APP("Web / HTML5 App"),
    REACT_NODE("React / Vite / TypeScript"),
    FLUTTER("Flutter / Dart"),
    ANDROID_PROJECT("Android (Kotlin / Java)"),
    REACT_NATIVE("React Native / Expo"),
    PYTHON("Python App"),
    PHP_WEB("PHP Web App"),
    C_CPP("C / C++ Project"),
    RUST("Rust Project"),
    GO_LANG("Go Project"),
    CSHARP_UNITY("C# / Unity / .NET"),
    RUBY("Ruby Project"),
    SWIFT("Swift Project"),
    LUA("Lua Script / Game"),
    SHELL("Shell / Bash Tool"),
    DATA_DOCS("Markdown / CSV / JSON App"),
    MIXED_ARCHIVE("Universal / Mixed ZIP"),
}

enum class ApkRuntimeMode(val label: String) {
    NATIVE_DEX_COMPILER("Real In-App DEX"),
    DIRECT_EXECUTABLE("Runs Directly in APK"),
    TRANSPILER_LIVE("Live Transpiled APK"),
    COMPANION_AND_CI("Studio APK + Build CI"),
}

data class LanguageStat(
    val language: String,
    val fileCount: Int,
    val percent: Int,
)

enum class FileStatus {
    ORIGINAL,
    AUTO_CREATED,
    AUTO_FIXED,
}

enum class DiagnosticSeverity {
    ERROR,
    WARNING,
    INFO,
}

data class ProjectFileEntry(
    val path: String,
    val content: ByteArray,
    val status: FileStatus = FileStatus.ORIGINAL,
    val note: String = "",
    val isBinary: Boolean = false,
) {
    val sizeBytes: Int get() = content.size
    val displayName: String get() = path.substringAfterLast('/')
    val extension: String get() = path.substringAfterLast('.', "").lowercase()

    fun textContent(): String = if (isBinary) {
        "[Binary file · ${content.size} bytes]"
    } else {
        content.toString(Charsets.UTF_8)
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ProjectFileEntry) return false
        return path == other.path &&
            status == other.status &&
            note == other.note &&
            isBinary == other.isBinary &&
            content.contentEquals(other.content)
    }

    override fun hashCode(): Int {
        var result = path.hashCode()
        result = 31 * result + content.contentHashCode()
        result = 31 * result + status.hashCode()
        result = 31 * result + note.hashCode()
        result = 31 * result + isBinary.hashCode()
        return result
    }
}

data class DiagnosticIssue(
    val id: String,
    val severity: DiagnosticSeverity,
    val title: String,
    val description: String,
    val filePath: String,
    val resolved: Boolean = false,
    val resolutionSummary: String = "",
)

data class ScannedProject(
    val sourceZipName: String,
    val projectType: ProjectType,
    val detectedAppName: String,
    val detectedPackageName: String,
    val detectedVersionName: String,
    val detectedEntryPoint: String,
    val files: List<ProjectFileEntry>,
    val issues: List<DiagnosticIssue>,
    val unwrappedRootFolder: String = "",
    val autoFixedCount: Int = 0,
    val autoCreatedCount: Int = 0,
    val junkRemovedCount: Int = 0,
    val runtimeMode: ApkRuntimeMode = ApkRuntimeMode.DIRECT_EXECUTABLE,
    val primaryLanguage: String = "HTML / JS",
    val languages: List<LanguageStat> = emptyList(),
    val frameworkHint: String = "",
) {
    val totalSizeBytes: Long get() = files.sumOf { it.sizeBytes.toLong() }
    val unresolvedErrors: Int get() = issues.count { it.severity == DiagnosticSeverity.ERROR && !it.resolved }
    val resolvedCount: Int get() = issues.count { it.resolved }
}

data class BuildConfigOptions(
    val appName: String,
    val packageName: String,
    val versionName: String = "1.0.0",
    val versionCode: Int = 1,
    val minSdk: Int = 24,
    val targetSdk: Int = 35,
    val enableJs: Boolean = true,
    val enableDomStorage: Boolean = true,
    val allowZoom: Boolean = false,
    val fullscreen: Boolean = false,
    val showSplash: Boolean = true,
    val debugConsole: Boolean = false,
    val confirmExit: Boolean = true,
    val orientation: String = "auto", // auto | portrait | landscape
    val bgColorHex: String = "#0E1116",
    val accentColorHex: String = "#00E5A0",
    val autoFixEnabled: Boolean = true,
    val customIconPngBytes: ByteArray? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is BuildConfigOptions) return false
        return appName == other.appName &&
            packageName == other.packageName &&
            versionName == other.versionName &&
            versionCode == other.versionCode &&
            minSdk == other.minSdk &&
            targetSdk == other.targetSdk &&
            enableJs == other.enableJs &&
            enableDomStorage == other.enableDomStorage &&
            allowZoom == other.allowZoom &&
            fullscreen == other.fullscreen &&
            showSplash == other.showSplash &&
            debugConsole == other.debugConsole &&
            confirmExit == other.confirmExit &&
            orientation == other.orientation &&
            bgColorHex == other.bgColorHex &&
            accentColorHex == other.accentColorHex &&
            autoFixEnabled == other.autoFixEnabled &&
            (customIconPngBytes?.contentEquals(other.customIconPngBytes) ?: (other.customIconPngBytes == null))
    }

    override fun hashCode(): Int {
        var r = appName.hashCode()
        r = 31 * r + packageName.hashCode()
        r = 31 * r + versionCode
        r = 31 * r + orientation.hashCode()
        r = 31 * r + (customIconPngBytes?.contentHashCode() ?: 0)
        return r
    }
}

data class BuildLogEntry(
    val stage: String,
    val message: String,
    val isWarning: Boolean = false,
    val isError: Boolean = false,
)

data class ApkBuildResult(
    val success: Boolean,
    val apkPath: String,
    val repairedZipPath: String,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val apkSizeBytes: Long,
    val durationMs: Long,
    val keystoreAlias: String,
    val certSha256: String,
    val issuesFound: Int,
    val issuesFixed: Int,
    val filesAutoCreated: Int,
    val signatureScheme: String,
    val isZipAligned: Boolean,
    val logs: List<BuildLogEntry>,
    val errorMessage: String? = null,
    val buildModeLabel: String = "",
    val compilerDiagnostics: String = "",
)
