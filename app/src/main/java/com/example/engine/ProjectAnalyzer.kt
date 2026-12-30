package com.example.engine

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Safely unpacks and classifies any user-supplied ZIP archive with Zip-Slip path traversal
 * protection, zip-bomb caps, junk removal, and automatic wrapper-folder unwrapping.
 */
object ProjectAnalyzer {

    private const val MAX_ENTRIES = 1200
    private const val MAX_TOTAL_BYTES = 48L * 1024L * 1024L // 48 MB uncompressed cap
    private val BINARY_EXTENSIONS = setOf(
        "png", "jpg", "jpeg", "webp", "gif", "ico", "bmp", "svgz", "avif", "heic", "heif", "tif", "tiff",
        "psd", "ai", "sketch", "fig",
        "woff", "woff2", "ttf", "otf", "eot",
        "mp3", "wav", "ogg", "m4a", "flac", "aac", "mp4", "webm", "avi", "mkv", "mov",
        "pdf", "zip", "jar", "aar", "apk", "aab", "apks", "xapk",
        "tar", "gz", "tgz", "7z", "rar", "bz2", "xz",
        "whl", "crate", "gem", "nupkg",
        "dex", "so", "arsc", "p12", "jks", "bks", "keystore", "class", "pyc", "pyo", "wasm",
        "o", "a", "obj", "elf", "exe", "dll", "dylib", "bin",
        "db", "sqlite", "sqlite3",
    )

    internal fun looksBinaryContent(data: ByteArray): Boolean {
        if (data.isEmpty()) return false
        // Common binary magic headers
        if (data.size >= 4) {
            val b0 = data[0].toInt() and 0xFF
            val b1 = data[1].toInt() and 0xFF
            val b2 = data[2].toInt() and 0xFF
            val b3 = data[3].toInt() and 0xFF
            if ((b0 == 0x50 && b1 == 0x4B && b2 == 0x03 && b3 == 0x04) || // ZIP / APK / JAR
                (b0 == 0x7F && b1 == 0x45 && b2 == 0x4C && b3 == 0x46) || // ELF / .so
                (b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) || // PNG
                (b0 == 0x64 && b1 == 0x65 && b2 == 0x78 && b3 == 0x0A) || // DEX
                (b0 == 0x25 && b1 == 0x50 && b2 == 0x44 && b3 == 0x46) || // PDF
                (b0 == 0x00 && b1 == 0x61 && b2 == 0x73 && b3 == 0x6D) || // WASM
                (b0 == 0x1F && b1 == 0x8B) || // GZIP
                (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF) // JPEG
            ) {
                return true
            }
        }
        val sampleLen = minOf(data.size, 4096)
        var nullCount = 0
        var ctrlCount = 0
        for (i in 0 until sampleLen) {
            val b = data[i].toInt() and 0xFF
            if (b == 0) {
                nullCount++
                if (nullCount >= 2) return true
            } else if (b < 0x09 || (b in 0x0E..0x1F)) {
                ctrlCount++
            }
        }
        return ctrlCount > sampleLen / 100 && ctrlCount >= 4
    }

    fun analyzeZipBytes(zipFileName: String, zipBytes: ByteArray): ScannedProject {
        val rawMap = LinkedHashMap<String, ByteArray>()
        var junkRemoved = 0
        var totalBytes = 0L
        var duplicatesRemoved = 0

        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var count = 0
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.isDirectory) {
                    zis.closeEntry()
                    continue
                }
                val sanitized = sanitizeEntryPath(entry.name)
                if (sanitized == null) {
                    junkRemoved++
                    zis.closeEntry()
                    continue
                }
                if (isJunkFile(sanitized)) {
                    junkRemoved++
                    zis.closeEntry()
                    continue
                }
                if (++count > MAX_ENTRIES) break

                val out = ByteArrayOutputStream()
                val buf = ByteArray(8192)
                var read: Int
                while (zis.read(buf).also { read = it } != -1) {
                    totalBytes += read
                    if (totalBytes > MAX_TOTAL_BYTES) {
                        throw IllegalStateException("ZIP exceeds 48 MB uncompressed safety limit.")
                    }
                    out.write(buf, 0, read)
                }
                if (rawMap.containsKey(sanitized)) {
                    duplicatesRemoved++
                }
                rawMap[sanitized] = out.toByteArray()
                zis.closeEntry()
            }
        }

        if (rawMap.isEmpty()) {
            throw IllegalArgumentException("ZIP archive is empty or contains no readable project files.")
        }

        // Unwrap redundant single top-level wrapper folder (e.g. GitHub `my-app-main/`)
        val unwrappedRoot = detectSingleTopLevelFolder(rawMap.keys)
        val entries = rawMap.map { (path, data) ->
            val stripped = if (unwrappedRoot.isNotEmpty() && path.startsWith("$unwrappedRoot/")) {
                path.removePrefix("$unwrappedRoot/")
            } else {
                path
            }
            val ext = stripped.substringAfterLast('.', "").lowercase(Locale.US)
            ProjectFileEntry(
                path = stripped,
                content = data,
                status = FileStatus.ORIGINAL,
                isBinary = ext in BINARY_EXTENSIONS || looksBinaryContent(data),
            )
        }.sortedBy { it.path }

        val type = classifyProject(entries)
        val languages = computeLanguageBreakdown(entries)
        val primaryLang = languages.firstOrNull()?.language ?: when (type) {
            ProjectType.WEB_APP -> "HTML / JS"
            ProjectType.ANDROID_PROJECT -> "Kotlin / Java"
            ProjectType.PYTHON -> "Python"
            ProjectType.FLUTTER -> "Dart"
            ProjectType.RUST -> "Rust"
            ProjectType.GO_LANG -> "Go"
            ProjectType.C_CPP -> "C / C++"
            ProjectType.CSHARP_UNITY -> "C#"
            ProjectType.PHP_WEB -> "PHP"
            ProjectType.RUBY -> "Ruby"
            else -> "Mixed"
        }
        val frameworkHint = detectFrameworkHint(entries, type)
        val hasBuiltWebBundle = hasRunnableWebEntry(entries, type)
        val hasCompilableJavaOrKt = entries.any { f ->
            (f.extension == "java" || f.extension == "kt") &&
                !NativeDexCompiler.isTestSourcePath(f.path)
        }
        val usesCompose = entries.any { f ->
            (f.extension == "kt" || f.extension == "java") &&
                (f.textContent().contains("androidx.compose.") || f.textContent().contains("@Composable"))
        }
        val hasMultiLangNativeSrc = type in setOf(
            ProjectType.RUST,
            ProjectType.FLUTTER,
            ProjectType.C_CPP,
            ProjectType.GO_LANG,
            ProjectType.CSHARP_UNITY,
            ProjectType.SWIFT,
            ProjectType.RUBY,
            ProjectType.LUA,
            ProjectType.SHELL,
        ) || entries.any { f ->
            val p = LanguageRegistry.findByExtension(f.extension)
            p != null && (p.engineBadge == "Native ECJ+DEX" || p.engineBadge == "Native Runner")
        }

        val runtimeMode = when {
            hasBuiltWebBundle -> ApkRuntimeMode.DIRECT_EXECUTABLE
            (type == ProjectType.ANDROID_PROJECT && hasCompilableJavaOrKt && !usesCompose) ||
                (hasMultiLangNativeSrc && type !in setOf(ProjectType.PYTHON, ProjectType.REACT_NODE, ProjectType.PHP_WEB, ProjectType.DATA_DOCS, ProjectType.ANDROID_PROJECT)) ->
                ApkRuntimeMode.NATIVE_DEX_COMPILER
            type in setOf(
                ProjectType.PYTHON,
                ProjectType.REACT_NODE,
                ProjectType.PHP_WEB,
                ProjectType.DATA_DOCS,
            ) -> ApkRuntimeMode.TRANSPILER_LIVE
            else -> ApkRuntimeMode.COMPANION_AND_CI
        }

        val baseTitle = deriveAppName(zipFileName, unwrappedRoot, entries)
        val pkg = sanitizePackageName("com.apkforge.${baseTitle.lowercase(Locale.US)}")
        val version = detectVersionName(entries)
        val entryPoint = detectEntryPoint(entries)

        val initialIssues = mutableListOf<DiagnosticIssue>()
        if (junkRemoved > 0) {
            initialIssues.add(
                DiagnosticIssue(
                    id = "junk_removed",
                    severity = DiagnosticSeverity.INFO,
                    title = "Removed archive junk files",
                    description = "Stripped $junkRemoved hidden macOS/IDE metadata entries.",
                    filePath = "__MACOSX / .DS_Store",
                    resolved = true,
                    resolutionSummary = "Cleaned automatically during ZIP extraction.",
                )
            )
        }
        if (duplicatesRemoved > 0) {
            initialIssues.add(
                DiagnosticIssue(
                    id = "duplicates_deduped",
                    severity = DiagnosticSeverity.WARNING,
                    title = "Duplicate ZIP paths resolved",
                    description = "Found $duplicatesRemoved duplicate file entries.",
                    filePath = "archive",
                    resolved = true,
                    resolutionSummary = "Kept the latest version of each entry.",
                )
            )
        }
        if (unwrappedRoot.isNotEmpty()) {
            initialIssues.add(
                DiagnosticIssue(
                    id = "unwrapped_root",
                    severity = DiagnosticSeverity.INFO,
                    title = "Unwrapped nested root folder",
                    description = "Detected wrapper folder '$unwrappedRoot/' around project root.",
                    filePath = "$unwrappedRoot/",
                    resolved = true,
                    resolutionSummary = "Promoted contents directly to project root.",
                )
            )
        }

        if (runtimeMode == ApkRuntimeMode.NATIVE_DEX_COMPILER) {
            initialIssues.add(
                DiagnosticIssue(
                    id = "native_dex_ready",
                    severity = DiagnosticSeverity.INFO,
                    title = "In-app ECJ + Dalvik DX ready ($primaryLang)",
                    description = "Project will compile directly into real Android classes.dex inside ApkForge (zero Termux).",
                    filePath = "classes.dex",
                    resolved = true,
                    resolutionSummary = "Using bundled Android API 36 stubs (4,691 classes) + Eclipse ECJ + Dalvik DX.",
                )
            )
        } else if (runtimeMode == ApkRuntimeMode.COMPANION_AND_CI) {
            initialIssues.add(
                DiagnosticIssue(
                    id = "native_ci_note",
                    severity = DiagnosticSeverity.INFO,
                    title = "Compiled language detected ($primaryLang)",
                    description = "Source code for $primaryLang requires external compiler/dependencies not bundled offline.",
                    filePath = ".github/workflows/apkforge-build.yml",
                    resolved = true,
                    resolutionSummary = "Added missing project configs + ready CI build workflow in repaired ZIP, and forged an interactive Source Studio APK.",
                )
            )
        }

        // Detect raw package/appName from existing AndroidManifest or strings.xml if present
        val manifestText = entries.firstOrNull { it.path.endsWith("AndroidManifest.xml") }?.textContent()
        val manifestPkg = manifestText?.let {
            Regex("""package\s*=\s*"([^"]+)"""").find(it)?.groupValues?.getOrNull(1)
        }
        val stringsText = entries.firstOrNull { it.path.endsWith("res/values/strings.xml") }?.textContent()
        val stringsAppName = stringsText?.let {
            Regex("""name="app_name"[^>]*>([^<]+)</string>""").find(it)?.groupValues?.getOrNull(1)?.trim()
        }

        return ScannedProject(
            sourceZipName = zipFileName,
            projectType = type,
            detectedAppName = stringsAppName?.takeIf { it.isNotBlank() && it != "My Application" } ?: baseTitle,
            detectedPackageName = manifestPkg?.let { sanitizePackageName(it) } ?: pkg,
            detectedVersionName = version,
            detectedEntryPoint = entryPoint,
            files = entries,
            issues = initialIssues,
            unwrappedRootFolder = unwrappedRoot,
            junkRemovedCount = junkRemoved,
            runtimeMode = runtimeMode,
            primaryLanguage = primaryLang,
            languages = languages,
            frameworkHint = frameworkHint,
        )
    }

    private fun sanitizeEntryPath(raw: String): String? {
        val normalized = raw.replace('\\', '/').trimStart('/')
        if (normalized.isEmpty()) return null
        val parts = normalized.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) return null // Zip-Slip defense
        return parts.joinToString("/")
    }

    private fun isJunkFile(path: String): Boolean {
        val lower = path.lowercase(Locale.US)
        val name = lower.substringAfterLast('/')
        return lower.startsWith("__macosx/") ||
            name == ".ds_store" ||
            name == "thumbs.db" ||
            name == "desktop.ini" ||
            name.startsWith("._")
    }

    private fun detectSingleTopLevelFolder(paths: Set<String>): String {
        if (paths.any { !it.contains('/') }) return ""
        val topDirs = paths.map { it.substringBefore('/') }.distinct()
        return if (topDirs.size == 1) topDirs.first() else ""
    }

    private fun classifyProject(entries: List<ProjectFileEntry>): ProjectType {
        val paths = entries.map { it.path.lowercase(Locale.US) }
        val exts = entries.map { it.extension }.toSet()
        val pkgJsonText = entries.firstOrNull { it.path.equals("package.json", ignoreCase = true) }?.textContent() ?: ""

        val hasFlutter = paths.any { it == "pubspec.yaml" || it.endsWith("/pubspec.yaml") } || "dart" in exts
        val hasReactNative = pkgJsonText.contains("\"react-native\"") || pkgJsonText.contains("\"expo\"")
        val hasAndroid = paths.any {
            it.endsWith("androidmanifest.xml") ||
                it.endsWith("build.gradle") ||
                it.endsWith("build.gradle.kts") ||
                it.endsWith("settings.gradle") ||
                it.endsWith("settings.gradle.kts")
        } || ("kt" in exts || "java" in exts)
        val hasPython = paths.any {
            it.endsWith("requirements.txt") || it.endsWith("pyproject.toml") || it.endsWith("buildozer.spec")
        } || "py" in exts
        val hasRust = paths.any { it.endsWith("cargo.toml") } || "rs" in exts
        val hasGo = paths.any { it.endsWith("go.mod") } || "go" in exts
        val hasCSharp = paths.any { it.endsWith(".csproj") || it.endsWith(".sln") } || "cs" in exts
        val hasCpp = paths.any { it.endsWith("cmakelists.txt") || it.endsWith("makefile") } ||
            exts.any { it in setOf("c", "cpp", "cc", "cxx", "hpp", "h") }
        val hasPhp = paths.any { it.endsWith("composer.json") } || "php" in exts
        val hasRuby = paths.any { it.endsWith("gemfile") } || "rb" in exts
        val hasSwift = paths.any { it.endsWith("package.swift") } || "swift" in exts
        val hasLua = "lua" in exts
        val hasShell = exts.any { it in setOf("sh", "bash", "zsh") }
        val hasDataDocs = exts.any { it in setOf("md", "csv", "tsv", "json", "sql", "yaml", "yml") }
        val hasNodeOrSpa = paths.any { it == "package.json" || it.endsWith("vite.config.js") || it.endsWith("vite.config.ts") } ||
            exts.any { it in setOf("tsx", "jsx", "ts", "vue", "svelte") }
        val hasHtml = paths.any { it.endsWith(".html") || it.endsWith(".htm") }
        val hasWebAssets = "js" in exts || "css" in exts

        return when {
            hasFlutter -> ProjectType.FLUTTER
            hasReactNative -> ProjectType.REACT_NATIVE
            hasAndroid && !hasHtml -> ProjectType.ANDROID_PROJECT
            hasRust -> ProjectType.RUST
            hasGo -> ProjectType.GO_LANG
            hasSwift -> ProjectType.SWIFT
            hasCSharp -> ProjectType.CSHARP_UNITY
            hasPython -> ProjectType.PYTHON
            hasPhp -> ProjectType.PHP_WEB
            hasRuby -> ProjectType.RUBY
            hasLua -> ProjectType.LUA
            hasCpp -> ProjectType.C_CPP
            hasNodeOrSpa -> ProjectType.REACT_NODE
            hasHtml || hasWebAssets -> ProjectType.WEB_APP
            hasShell -> ProjectType.SHELL
            hasDataDocs -> ProjectType.DATA_DOCS
            else -> ProjectType.MIXED_ARCHIVE
        }
    }

    private fun hasRunnableWebEntry(entries: List<ProjectFileEntry>, type: ProjectType): Boolean {
        if (type == ProjectType.WEB_APP) return true
        val paths = entries.map { it.path.lowercase(Locale.US) }
        if (type == ProjectType.REACT_NODE) {
            return paths.any {
                it == "dist/index.html" || it == "build/index.html" || it == "out/index.html" ||
                    it == "www/index.html" || it == "public/index.html" || it == "index.html"
            } && !paths.any { it.endsWith(".tsx") || it.endsWith(".jsx") }
        }
        return false
    }

    private fun detectFrameworkHint(entries: List<ProjectFileEntry>, type: ProjectType): String {
        val pkgJson = entries.firstOrNull { it.path.equals("package.json", ignoreCase = true) }?.textContent() ?: ""
        val reqs = entries.firstOrNull { it.path.equals("requirements.txt", ignoreCase = true) }?.textContent() ?: ""
        val pubspec = entries.firstOrNull { it.path.equals("pubspec.yaml", ignoreCase = true) }?.textContent() ?: ""
        val allPaths = entries.map { it.path.lowercase(Locale.US) }

        return when (type) {
            ProjectType.REACT_NATIVE -> if (pkgJson.contains("expo")) "Expo / React Native" else "React Native CLI"
            ProjectType.REACT_NODE -> when {
                pkgJson.contains("\"next\"") -> "Next.js"
                pkgJson.contains("\"vite\"") -> "Vite SPA"
                pkgJson.contains("\"vue\"") -> "Vue.js"
                pkgJson.contains("\"svelte\"") -> "Svelte"
                pkgJson.contains("\"@angular/core\"") -> "Angular"
                pkgJson.contains("\"react\"") -> "React"
                else -> "Node.js / TypeScript"
            }
            ProjectType.PYTHON -> when {
                reqs.contains("kivy", ignoreCase = true) || allPaths.any { it.endsWith("buildozer.spec") } -> "Kivy / Buildozer"
                reqs.contains("flet", ignoreCase = true) -> "Flet Mobile"
                reqs.contains("beeware", ignoreCase = true) || reqs.contains("toga", ignoreCase = true) -> "BeeWare"
                reqs.contains("flask", ignoreCase = true) -> "Flask"
                reqs.contains("django", ignoreCase = true) -> "Django"
                reqs.contains("fastapi", ignoreCase = true) -> "FastAPI"
                else -> "Python 3"
            }
            ProjectType.FLUTTER -> if (pubspec.contains("flutter")) "Flutter Material" else "Dart"
            ProjectType.CSHARP_UNITY -> if (allPaths.any { it.contains("assets/") && it.endsWith(".cs") }) "Unity 3D" else ".NET MAUI / C#"
            ProjectType.ANDROID_PROJECT -> if (allPaths.any { it.endsWith(".kt") }) "Kotlin / Gradle" else "Java / Gradle"
            ProjectType.PHP_WEB -> if (allPaths.any { it.endsWith("artisan") }) "Laravel PHP" else "PHP"
            ProjectType.RUST -> "Cargo / Rust"
            ProjectType.GO_LANG -> "Go Modules"
            ProjectType.SWIFT -> "Swift Package"
            ProjectType.LUA -> "Lua 5.4 / LÖVE"
            ProjectType.SHELL -> "Bash / POSIX Shell"
            ProjectType.DATA_DOCS -> "Data / Docs Reader"
            ProjectType.C_CPP -> "CMake / NDK"
            ProjectType.RUBY -> "Ruby"
            ProjectType.WEB_APP -> "HTML5 / CSS3 / JS"
            ProjectType.MIXED_ARCHIVE -> "Generic Source"
        }
    }

    private fun computeLanguageBreakdown(entries: List<ProjectFileEntry>): List<LanguageStat> {
        val counts = LinkedHashMap<String, Int>()
        val profiles = HashMap<String, LanguageProfile>()
        for (entry in entries) {
            val profile = LanguageRegistry.findByExtension(entry.extension) ?: continue
            counts[profile.name] = (counts[profile.name] ?: 0) + 1
            profiles[profile.name] = profile
        }
        val total = counts.values.sum().coerceAtLeast(1)
        return counts.entries
            .sortedWith(
                compareBy<Map.Entry<String, Int>>(
                    {
                        val cat = profiles[it.key]?.category ?: ""
                        if (cat == "Docs/Data" || cat == "Config" || cat == "Markup") 1 else 0
                    },
                    { -it.value },
                )
            )
            .take(6)
            .map { (lang, count) ->
                LanguageStat(
                    language = lang,
                    fileCount = count,
                    percent = ((count * 100.0) / total).toInt().coerceAtLeast(1),
                )
            }
    }

    private fun deriveAppName(zipFileName: String, unwrappedRoot: String, entries: List<ProjectFileEntry>): String {
        val index = entries.firstOrNull { it.path.equals("index.html", ignoreCase = true) }
            ?: entries.firstOrNull { it.extension == "html" }
        if (index != null) {
            val titleMatch = Regex("""<title[^>]*>([^<]+)</title>""", RegexOption.IGNORE_CASE)
                .find(index.textContent())?.groupValues?.getOrNull(1)?.trim()
            if (!titleMatch.isNullOrBlank() && titleMatch.length <= 32) {
                return titleMatch
            }
        }
        val raw = (unwrappedRoot.ifBlank { zipFileName.substringBeforeLast('.') })
            .replace(Regex("[-_]+"), " ")
            .replace(Regex("""\b(main|master|src|project|app|zip|v\d+)\b""", RegexOption.IGNORE_CASE), "")
            .trim()
        return raw.split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.US) } }
            .ifBlank { "Forged App" }
            .take(28)
    }

    private fun detectVersionName(entries: List<ProjectFileEntry>): String {
        val gradle = entries.firstOrNull {
            it.path.endsWith("app/build.gradle.kts") || it.path.endsWith("app/build.gradle")
        }?.textContent()
        if (gradle != null) {
            val match = Regex("""versionName\s*[=\s]\s*"([^"]+)"""").find(gradle)
            if (match != null) return match.groupValues[1]
        }
        val pkgJson = entries.firstOrNull { it.path.equals("package.json", ignoreCase = true) }?.textContent()
        if (pkgJson != null) {
            val match = Regex(""""version"\s*:\s*"([^"]+)"""").find(pkgJson)
            if (match != null) return match.groupValues[1]
        }
        val pubspec = entries.firstOrNull { it.path.equals("pubspec.yaml", ignoreCase = true) }?.textContent()
        if (pubspec != null) {
            val match = Regex("""version:\s*([0-9.]+)""").find(pubspec)
            if (match != null) return match.groupValues[1]
        }
        val manifest = entries.firstOrNull { it.path.endsWith("AndroidManifest.xml") }?.textContent()
        if (manifest != null) {
            val match = Regex("""android:versionName\s*=\s*"([^"]+)"""").find(manifest)
            if (match != null) return match.groupValues[1]
        }
        return "1.0.0"
    }

    private fun detectEntryPoint(entries: List<ProjectFileEntry>): String {
        val paths = entries.map { it.path }
        return paths.firstOrNull { it.equals("dist/index.html", ignoreCase = true) }
            ?: paths.firstOrNull { it.equals("build/index.html", ignoreCase = true) }
            ?: paths.firstOrNull { it.equals("out/index.html", ignoreCase = true) }
            ?: paths.firstOrNull { it.equals("www/index.html", ignoreCase = true) }
            ?: paths.firstOrNull { it.equals("index.html", ignoreCase = true) }
            ?: paths.firstOrNull { it.endsWith("/index.html", ignoreCase = true) }
            ?: paths.firstOrNull { it.endsWith(".html", ignoreCase = true) }
            ?: "index.html"
    }

    private val RESERVED_KEYWORDS = setOf(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
        "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
        "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
        "interface", "long", "native", "new", "package", "private", "protected", "public",
        "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
        "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null",
    )

    fun sanitizePackageName(raw: String): String {
        val cleaned = raw.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9._]"), "")
            .split('.')
            .map { seg ->
                var s = seg.replace(Regex("^[^a-z]+"), "")
                if (s.isEmpty() || s in RESERVED_KEYWORDS) s = "app${s}"
                s
            }
            .filter { it.isNotBlank() }
        return when {
            cleaned.isEmpty() -> "com.apkforge.app"
            cleaned.size == 1 -> "com.apkforge.${cleaned[0]}"
            else -> cleaned.joinToString(".")
        }
    }
}
