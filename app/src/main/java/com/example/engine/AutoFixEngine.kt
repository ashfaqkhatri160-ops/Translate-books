package com.example.engine

/**
 * Automatic Error Resolution & Missing-File Scaffolding Engine.
 * Inspects scanned Web Apps, Android Source Projects, or Mixed ZIP archives,
 * detects structural/manifest/Gradle/HTML errors, and generates or patches every missing file.
 */
object AutoFixEngine {

    fun inspectAndRepair(
        project: ScannedProject,
        appName: String,
        packageName: String,
        versionName: String,
        versionCode: Int,
        minSdk: Int,
        targetSdk: Int,
        customGradleJvmArgs: String = "-Xmx2048m -Dfile.encoding=UTF-8",
        customProguardRules: String = "",
    ): ScannedProject {
        val fileMap = LinkedHashMap<String, ProjectFileEntry>()
        project.files.forEach { fileMap[it.path] = it }

        val stalePrefixes = listOf(
            "conflict_", "delim_", "json_quote_", "xml_empty_", "html_docwrite_",
            "js_eval_", "py_urllib2_", "kt_bang_", "java_support_", "dart_opacity_",
            "ccpp_sec_", "rs_unsafe_", "go_pkg_", "go_ioutil_", "cs_asyncvoid_",
            "php_mysql_", "rb_eval_", "toml_dup_", "docker_maint_", "sem_",
        )
        val issues = project.issues
            .filterNot { !it.resolved && stalePrefixes.any { p -> it.id.startsWith(p) } }
            .toMutableList()
        var createdCount = project.autoCreatedCount
        var fixedCount = project.autoFixedCount

        val safePkg = ProjectAnalyzer.sanitizePackageName(packageName)
        if (safePkg != packageName && packageName.isNotBlank()) {
            issues.add(
                DiagnosticIssue(
                    id = "invalid_pkg",
                    severity = DiagnosticSeverity.ERROR,
                    title = "Invalid package name repaired",
                    description = "'$packageName' contains illegal characters or reserved keywords.",
                    filePath = "AndroidManifest.xml",
                    resolved = true,
                    resolutionSummary = "Normalized to valid Android package '$safePkg'.",
                )
            )
            fixedCount++
        }

        fun addMissingFile(path: String, content: String, title: String, reason: String) {
            if (!fileMap.containsKey(path)) {
                fileMap[path] = ProjectFileEntry(
                    path = path,
                    content = content.toByteArray(Charsets.UTF_8),
                    status = FileStatus.AUTO_CREATED,
                    note = title,
                )
                createdCount++
                issues.add(
                    DiagnosticIssue(
                        id = "created_${path.hashCode()}",
                        severity = DiagnosticSeverity.ERROR,
                        title = title,
                        description = reason,
                        filePath = path,
                        resolved = true,
                        resolutionSummary = "Auto-generated complete valid '$path'.",
                    )
                )
            }
        }

        fun patchFile(path: String, newText: String, title: String, reason: String, summary: String) {
            val prev = fileMap[path] ?: return
            fileMap[path] = prev.copy(
                content = newText.toByteArray(Charsets.UTF_8),
                status = FileStatus.AUTO_FIXED,
                note = title,
            )
            fixedCount++
            issues.add(
                DiagnosticIssue(
                    id = "fixed_${path.hashCode()}_${title.hashCode()}",
                    severity = DiagnosticSeverity.WARNING,
                    title = title,
                    description = reason,
                    filePath = path,
                    resolved = true,
                    resolutionSummary = summary,
                )
            )
        }

        // --- WEB APP / HTML5 AUTO-FIXES ---
        if (project.projectType == ProjectType.WEB_APP || project.projectType == ProjectType.MIXED_ARCHIVE) {
            val htmlFiles = fileMap.values.filter { it.extension == "html" || it.extension == "htm" }
            val hasRootIndex = fileMap.containsKey("index.html")
            val nestedIndex = fileMap.keys.firstOrNull { it.endsWith("/index.html", ignoreCase = true) }

            if (!hasRootIndex && nestedIndex != null) {
                val rel = "./$nestedIndex"
                addMissingFile(
                    path = "index.html",
                    content = buildRedirectIndex(appName, rel),
                    title = "Generated root index.html entry",
                    reason = "Found nested entry '$nestedIndex' but missing root 'index.html'.",
                )
            } else if (!hasRootIndex && htmlFiles.isNotEmpty()) {
                val firstHtml = htmlFiles.first().path
                addMissingFile(
                    path = "index.html",
                    content = buildRedirectIndex(appName, "./$firstHtml"),
                    title = "Generated root index.html redirect",
                    reason = "No 'index.html' found; linked directly to '$firstHtml'.",
                )
            } else if (!hasRootIndex) {
                val jsFiles = fileMap.values.filter { it.extension == "js" }.map { it.path }
                val cssFiles = fileMap.values.filter { it.extension == "css" }.map { it.path }
                addMissingFile(
                    path = "index.html",
                    content = buildFallbackWebIndex(appName, safePkg, versionName, jsFiles, cssFiles, fileMap.keys.sorted()),
                    title = "Auto-generated missing index.html",
                    reason = "ZIP did not contain an HTML entry point for APK packaging.",
                )
            }

            // Repair every HTML file for mobile WebView compatibility
            val htmlKeys = fileMap.values.filter { it.extension == "html" || it.extension == "htm" }.map { it.path }
            for (key in htmlKeys) {
                val entry = fileMap[key] ?: continue
                if (entry.status == FileStatus.AUTO_CREATED) continue
                var html = entry.textContent()
                var changed = false
                val fixes = mutableListOf<String>()

                if (!html.contains("viewport", ignoreCase = true)) {
                    val vpTag = """<meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">"""
                    html = injectIntoHead(html, vpTag)
                    fixes.add("Added responsive mobile viewport meta tag")
                    changed = true
                }
                if (!html.contains("charset", ignoreCase = true)) {
                    html = injectIntoHead(html, """<meta charset="UTF-8">""")
                    fixes.add("Added UTF-8 charset meta tag")
                    changed = true
                }
                if (!Regex("""<title[^>]*>.*?</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).containsMatchIn(html)) {
                    html = injectIntoHead(html, "<title>${escapeHtml(appName)}</title>")
                    fixes.add("Added missing <title> tag")
                    changed = true
                }
                // Fix root-relative links like href="/style.css" or src="/app.js" that fail on file:///android_asset/
                val absAttrRegex = Regex("""(href|src)\s*=\s*"/([^/"][^"]*)"""")
                if (absAttrRegex.containsMatchIn(html)) {
                    html = absAttrRegex.replace(html) { m ->
                        val attr = m.groupValues[1]
                        val rest = m.groupValues[2]
                        """$attr="./$rest""""
                    }
                    fixes.add("Converted root-relative /paths to WebView-safe ./paths")
                    changed = true
                }
                if (changed) {
                    patchFile(
                        path = key,
                        newText = html,
                        title = "Fixed WebView HTML compatibility",
                        reason = "Detected mobile WebView issues in '$key'.",
                        summary = fixes.joinToString("; ") + ".",
                    )
                }
            }
        }

        // --- ANDROID PROJECT MISSING-FILE SCAFFOLDING & REPAIR ---
        val existingManifestPath = fileMap.keys.firstOrNull { it.endsWith("AndroidManifest.xml") }
        val manifestPath = existingManifestPath ?: "app/src/main/AndroidManifest.xml"
        val resBase = if (manifestPath.contains("/")) manifestPath.substringBeforeLast('/') + "/res" else "app/src/main/res"

        if (existingManifestPath == null) {
            addMissingFile(
                path = manifestPath,
                content = generateAndroidManifest(appName, safePkg),
                title = "Generated missing AndroidManifest.xml",
                reason = "Every Android app requires a valid manifest with a MAIN/LAUNCHER activity.",
            )
        } else {
            val orig = fileMap[existingManifestPath]?.textContent().orEmpty()
            var fixed = orig
            val fixNotes = mutableListOf<String>()

            if (!fixed.contains("xmlns:android")) {
                fixed = fixed.replaceFirst(
                    "<manifest",
                    """<manifest xmlns:android="http://schemas.android.com/apk/res/android""""
                )
                fixNotes.add("Added missing xmlns:android namespace")
            }
            if (!fixed.contains("android:exported") && fixed.contains("<activity")) {
                fixed = fixed.replaceFirst(
                    Regex("""<activity\b"""),
                    """<activity android:exported="true" """
                )
                fixNotes.add("Added android:exported=\"true\" (required on Android 12+)")
            }
            if (!fixed.contains("android.permission.INTERNET")) {
                fixed = fixed.replaceFirst(
                    "<application",
                    """    <uses-permission android:name="android.permission.INTERNET" />""" + "\n\n    <application"
                )
                fixNotes.add("Added INTERNET permission")
            }
            if (fixed.contains("http://schemas.android.com") && !fixed.contains("android:label")) {
                fixed = fixed.replaceFirst("<application", """<application android:label="@string/app_name" """)
                fixNotes.add("Linked application label to @string/app_name")
            }
            if (fixNotes.isNotEmpty()) {
                patchFile(
                    path = existingManifestPath,
                    newText = fixed,
                    title = "Auto-repaired AndroidManifest.xml",
                    reason = "Found install-blocking manifest issues.",
                    summary = fixNotes.joinToString("; ") + ".",
                )
            }
        }

        // XML entity & header repair across ALL XML/XAML/SVG/values files is handled by SourceErrorFixer below.

        // Always generate missing Gradle / Android project scaffold so exported Project ZIP is 100% build-ready
        addMissingFile(
            path = "settings.gradle.kts",
            content = generateSettingsGradle(appName),
            title = "Generated missing settings.gradle.kts",
            reason = "Required by Gradle to configure repositories and include :app module.",
        )
        addMissingFile(
            path = "build.gradle.kts",
            content = generateRootBuildGradle(),
            title = "Generated missing root build.gradle.kts",
            reason = "Required top-level Gradle plugin configuration.",
        )
        addMissingFile(
            path = "app/build.gradle.kts",
            content = generateAppBuildGradle(safePkg, minSdk, targetSdk, versionCode, versionName),
            title = "Generated missing app/build.gradle.kts",
            reason = "Required Android module configuration with SDK and signing setup.",
        )
        addMissingFile(
            path = "gradle.properties",
            content = generateGradleProperties(customGradleJvmArgs),
            title = "Generated missing gradle.properties",
            reason = "Configures AndroidX, JVM memory, and non-transitive R classes.",
        )
        addMissingFile(
            path = "gradle/wrapper/gradle-wrapper.properties",
            content = generateGradleWrapperProps(),
            title = "Generated Gradle wrapper properties",
            reason = "Pins a compatible Gradle distribution version for builds.",
        )
        val proguardBody = buildString {
            append("# Auto-generated by ApkForge\n-keepattributes *Annotation*\n-dontwarn okhttp3.**\n")
            if (customProguardRules.isNotBlank()) {
                append("\n# Custom user ProGuard rules\n")
                append(customProguardRules.trimEnd())
                append('\n')
            }
        }
        addMissingFile(
            path = "app/proguard-rules.pro",
            content = proguardBody,
            title = "Generated missing proguard-rules.pro",
            reason = "Referenced by release buildType minify configuration.",
        )
        addMissingFile(
            path = "$resBase/values/strings.xml",
            content = """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="app_name">${escapeXml(appName)}</string>
</resources>
""",
            title = "Generated missing strings.xml",
            reason = "Provides @string/app_name referenced by AndroidManifest.xml.",
        )
        addMissingFile(
            path = "$resBase/values/colors.xml",
            content = """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="colorPrimary">#00E5A0</color>
    <color name="colorBackground">#0E1116</color>
</resources>
""",
            title = "Generated missing colors.xml",
            reason = "Defines default app theme colors.",
        )
        addMissingFile(
            path = "$resBase/values/themes.xml",
            content = """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="Theme.App" parent="android:Theme.DeviceDefault.NoActionBar">
        <item name="android:windowBackground">@color/colorBackground</item>
    </style>
</resources>
""",
            title = "Generated missing themes.xml",
            reason = "Defines base Material/DeviceDefault theme.",
        )
        addMissingFile(
            path = "$resBase/drawable/ic_launcher_background.xml",
            content = """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="#0E1116" />
</shape>
""",
            title = "Generated launcher icon background",
            reason = "Required layer for adaptive Android launcher icon.",
        )
        addMissingFile(
            path = "$resBase/drawable/ic_launcher_foreground.xml",
            content = """<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="#00E5A0"
        android:pathData="M54,28L78,42V66L54,80L30,66V42Z"/>
    <path android:fillColor="#0E1116"
        android:pathData="M54,42L66,49V61L54,68L42,61V49Z"/>
</vector>
""",
            title = "Generated launcher icon foreground",
            reason = "Required foreground vector for adaptive launcher icon.",
        )
        addMissingFile(
            path = "$resBase/mipmap-anydpi-v26/ic_launcher.xml",
            content = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@drawable/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
</adaptive-icon>
""",
            title = "Generated adaptive ic_launcher.xml",
            reason = "Ensures crisp launcher icon on Android 8.0+.",
        )

        // Ensure MainActivity.kt exists if it's an Android source project
        val hasMainActivity = fileMap.keys.any {
            it.endsWith("MainActivity.kt") || it.endsWith("MainActivity.java")
        }
        if (!hasMainActivity) {
            val pkgPath = safePkg.replace('.', '/')
            addMissingFile(
                path = "app/src/main/java/$pkgPath/MainActivity.kt",
                content = generateMainActivity(safePkg, appName, project.projectType == ProjectType.WEB_APP),
                title = "Generated missing MainActivity.kt",
                reason = "Entry-point launcher Activity was missing from source tree.",
            )
        }

        // Check outdated SDK versions inside existing app/build.gradle(.kts)
        val appGradleKey = fileMap.keys.firstOrNull {
            it == "app/build.gradle.kts" || it == "app/build.gradle"
        }
        if (appGradleKey != null && fileMap[appGradleKey]?.status == FileStatus.ORIGINAL) {
            val origGradle = fileMap[appGradleKey]?.textContent().orEmpty()
            val targetMatch = Regex("""targetSdk(?:Version)?\s*[=\s]\s*(\d+)""").find(origGradle)
            val foundTarget = targetMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (foundTarget != null && foundTarget < 33) {
                val updated = origGradle.replace(targetMatch.value, targetMatch.value.replace(foundTarget.toString(), targetSdk.toString()))
                patchFile(
                    path = appGradleKey,
                    newText = updated,
                    title = "Upgraded outdated targetSdk",
                    reason = "Project targeted API $foundTarget (below modern Android requirements).",
                    summary = "Bumped targetSdk from $foundTarget to $targetSdk.",
                )
            }
        }

        // --- LANGUAGE-SPECIFIC MISSING-FILE AUTO-GENERATION (ALL MAJOR LANGUAGES) ---
        when (project.projectType) {
            ProjectType.PYTHON -> {
                val pyFiles = fileMap.keys.filter { it.endsWith(".py") }
                if (pyFiles.none { it.endsWith("main.py") || it.endsWith("app.py") }) {
                    addMissingFile(
                        path = "main.py",
                        content = "# Auto-generated entry point by ApkForge\ndef main():\n    print(\"Running $appName\")\n\nif __name__ == \"__main__\":\n    main()\n",
                        title = "Generated missing Python main.py",
                        reason = "Buildozer/Kivy Android packaging expects a root main.py entry file.",
                    )
                }
                val reqFiles = fileMap.keys.filter {
                    it.equals("requirements.txt", ignoreCase = true) ||
                        it.endsWith("/requirements.txt", ignoreCase = true)
                }
                val detectedImports = DependencyEngine.scanPythonImports(fileMap.values)
                if (reqFiles.isEmpty()) {
                    val autoReqs = (listOf("kivy==2.3.0") + detectedImports).distinctBy {
                        DependencyEngine.barePipPackageName(it).lowercase()
                    }
                    addMissingFile(
                        path = "requirements.txt",
                        content = "# Auto-generated by ApkForge (scanned Python imports)\n" + autoReqs.joinToString("\n") + "\n",
                        title = "Generated requirements.txt (${autoReqs.size} pkgs)",
                        reason = if (detectedImports.isNotEmpty()) {
                            "Auto-detected third-party imports: ${detectedImports.joinToString(", ")}."
                        } else {
                            "Required to declare Python dependencies for APK packaging."
                        },
                    )
                } else {
                    for (rf in reqFiles) {
                        val orig = fileMap[rf]?.textContent() ?: continue
                        val normalized = DependencyEngine.normalizeRequirementsTxt(orig)
                        if (normalized != orig) {
                            patchFile(
                                path = rf,
                                newText = normalized,
                                title = "Cleaned & deduplicated $rf",
                                reason = "Removed BOM/CRLF or duplicate package lines that can break pip.",
                                summary = "Normalized UTF-8/LF lines in $rf.",
                            )
                        }
                    }
                }
                // Gather all parsed pip packages from every requirements.txt + detected imports
                val allPipSpecs = fileMap.keys
                    .filter { it.equals("requirements.txt", true) || it.endsWith("/requirements.txt", true) }
                    .flatMap { path -> fileMap[path]?.let { DependencyEngine.parseRequirementsTxt(it.textContent()) }.orEmpty() }
                    .plus(detectedImports)
                    .distinctBy { DependencyEngine.barePipPackageName(it).lowercase() }

                val specPath = fileMap.keys.firstOrNull { it.equals("buildozer.spec", true) } ?: "buildozer.spec"
                if (!fileMap.containsKey(specPath)) {
                    val syncedSpec = DependencyEngine.syncBuildozerRequirements(
                        generateBuildozerSpec(appName, safePkg, versionName, minSdk, targetSdk),
                        allPipSpecs,
                    )
                    addMissingFile(
                        path = "buildozer.spec",
                        content = syncedSpec,
                        title = "Generated buildozer.spec (synced deps)",
                        reason = "Synced ${allPipSpecs.size} Python package(s) and enabled SDK license acceptance.",
                    )
                } else {
                    val origSpec = fileMap[specPath]?.textContent().orEmpty()
                    val syncedSpec = DependencyEngine.syncBuildozerRequirements(origSpec, allPipSpecs)
                    if (syncedSpec != origSpec) {
                        patchFile(
                            path = specPath,
                            newText = syncedSpec,
                            title = "Synced requirements.txt into buildozer.spec",
                            reason = "Ensures Buildozer bundles every Python dependency into the APK.",
                            summary = "Updated requirements list and android.accept_sdk_license in $specPath.",
                        )
                    }
                }
            }
            ProjectType.FLUTTER -> {
                addMissingFile(
                    path = "pubspec.yaml",
                    content = "name: ${safePkg.substringAfterLast('.')}\ndescription: $appName\nversion: $versionName+$versionCode\nenvironment:\n  sdk: '>=3.3.0 <4.0.0'\ndependencies:\n  flutter:\n    sdk: flutter\nflutter:\n  uses-material-design: true\n",
                    title = "Generated missing pubspec.yaml",
                    reason = "Flutter projects require pubspec.yaml for dependencies and builds.",
                )
                addMissingFile(
                    path = "lib/main.dart",
                    content = "import 'package:flutter/material.dart';\nvoid main() => runApp(const MaterialApp(home: Scaffold(body: Center(child: Text('$appName')))));\n",
                    title = "Generated missing lib/main.dart",
                    reason = "Flutter app requires a lib/main.dart entry point.",
                )
            }
            ProjectType.REACT_NODE -> {
                addMissingFile(
                    path = "package.json",
                    content = "{\n  \"name\": \"${safePkg.substringAfterLast('.')}\",\n  \"version\": \"$versionName\",\n  \"private\": true,\n  \"scripts\": {\n    \"dev\": \"vite\",\n    \"build\": \"vite build\"\n  }\n}\n",
                    title = "Generated missing package.json",
                    reason = "Node/React/Vite projects require package.json for dependency management.",
                )
                addMissingFile(
                    path = "vite.config.js",
                    content = "import { defineConfig } from 'vite';\nexport default defineConfig({ base: './' });\n",
                    title = "Generated relative-base vite.config.js",
                    reason = "Ensures dist/ builds use relative paths safe for Android WebView APK.",
                )
            }
            ProjectType.REACT_NATIVE -> {
                addMissingFile(
                    path = "app.json",
                    content = "{\n  \"expo\": {\n    \"name\": \"$appName\",\n    \"slug\": \"${safePkg.substringAfterLast('.')}\",\n    \"version\": \"$versionName\",\n    \"android\": { \"package\": \"$safePkg\", \"versionCode\": $versionCode }\n  }\n}\n",
                    title = "Generated missing app.json",
                    reason = "Expo / React Native requires app.json for Android package config.",
                )
            }
            ProjectType.RUST -> {
                addMissingFile(
                    path = "Cargo.toml",
                    content = "[package]\nname = \"${safePkg.substringAfterLast('.')}\"\nversion = \"$versionName\"\nedition = \"2021\"\n\n[lib]\ncrate-type = [\"cdylib\"]\n",
                    title = "Generated missing Cargo.toml",
                    reason = "Rust Android NDK builds require a Cargo.toml manifest.",
                )
            }
            ProjectType.GO_LANG -> {
                addMissingFile(
                    path = "go.mod",
                    content = "module ${safePkg.replace('.', '/')}\n\ngo 1.22\n",
                    title = "Generated missing go.mod",
                    reason = "Go / gomobile builds require a go.mod file.",
                )
            }
            ProjectType.C_CPP -> {
                addMissingFile(
                    path = "CMakeLists.txt",
                    content = "cmake_minimum_required(VERSION 3.22.1)\nproject(\"${safePkg.substringAfterLast('.')}\")\nadd_library(native-lib SHARED native-lib.cpp)\n",
                    title = "Generated missing CMakeLists.txt",
                    reason = "Android NDK requires CMakeLists.txt to compile C/C++ sources.",
                )
            }
            ProjectType.PHP_WEB -> {
                addMissingFile(
                    path = "composer.json",
                    content = "{\n  \"name\": \"apkforge/${safePkg.substringAfterLast('.')}\",\n  \"description\": \"$appName\",\n  \"require\": { \"php\": \">=8.1\" }\n}\n",
                    title = "Generated missing composer.json",
                    reason = "Standardizes PHP project metadata and dependencies.",
                )
            }
            ProjectType.RUBY -> {
                addMissingFile(
                    path = "Gemfile",
                    content = "source 'https://rubygems.org'\n",
                    title = "Generated missing Gemfile",
                    reason = "Standardizes Ruby dependencies.",
                )
            }
            else -> Unit
        }

        // Universal missing-file scaffolding & JSON syntax repair across ALL 109 languages
        val nonDataCategories = setOf("Docs/Data", "Config", "Markup")
        val primaryCandidate = LanguageRegistry.findByName(project.primaryLanguage)
        val detectedProfile = if (primaryCandidate != null && primaryCandidate.category !in nonDataCategories) {
            primaryCandidate
        } else {
            project.files.firstNotNullOfOrNull { f ->
                LanguageRegistry.findByExtension(f.extension)?.takeIf { it.category !in nonDataCategories }
            } ?: primaryCandidate
                ?: project.files.firstNotNullOfOrNull { LanguageRegistry.findByExtension(it.extension) }
        }
        if (detectedProfile != null) {
            val hasManifest = fileMap.keys.any {
                it.equals(detectedProfile.manifestFileName, ignoreCase = true) ||
                    it.endsWith("/${detectedProfile.manifestFileName}", ignoreCase = true)
            }
            if (!hasManifest) {
                addMissingFile(
                    path = detectedProfile.manifestFileName,
                    content = detectedProfile.manifestTemplate,
                    title = "Generated missing ${detectedProfile.manifestFileName}",
                    reason = "Standardizes ${detectedProfile.name} project configuration for clean builds.",
                )
            }
            val hasAnyEntry = fileMap.values.any { it.extension in detectedProfile.extensions }
            if (!hasAnyEntry) {
                addMissingFile(
                    path = detectedProfile.entryFileName,
                    content = detectedProfile.starterCode,
                    title = "Generated missing ${detectedProfile.entryFileName}",
                    reason = "Provides a valid runnable entry file for ${detectedProfile.name}.",
                )
            }
        }

        if (fileMap.keys.none { it.equals(".gitignore", ignoreCase = true) }) {
            addMissingFile(
                path = ".gitignore",
                content = "build/\ndist/\nnode_modules/\ntarget/\n*.apk\n*.keystore\n*.jks\n*.p12\n.DS_Store\n",
                title = "Generated missing .gitignore",
                reason = "Prevents build outputs and signing keys from leaking into version control.",
            )
        }
        if (fileMap.keys.none { it.equals("README.md", ignoreCase = true) }) {
            addMissingFile(
                path = "README.md",
                content = "# $appName\n\n- Package: `$safePkg`\n- Version: `$versionName` ($versionCode)\n- Language: `${project.primaryLanguage}`\n- Built & signed with **ApkForge**\n",
                title = "Generated missing README.md",
                reason = "Documents project metadata, package ID, and detected language.",
            )
        }

        // Generate real GitHub Actions CI APK build workflow for non-direct compiled projects
        if (project.runtimeMode != ApkRuntimeMode.DIRECT_EXECUTABLE) {
            addMissingFile(
                path = ".github/workflows/apkforge-build.yml",
                content = generateCiWorkflow(project.projectType, appName, safePkg, versionName, versionCode),
                title = "Generated APK Build CI Workflow",
                reason = "Enables 1-click native cloud APK compilation & dependency install for ${project.primaryLanguage} on GitHub.",
            )
        }

        // Run deep multi-language source error detection & auto-repair across ALL 105+ languages
        val repairReport = SourceErrorFixer.repairProject(
            fileMap = fileMap,
            existingIssues = issues,
            startingFixedCount = fixedCount,
        )
        fixedCount = repairReport.filesFixed

        // Run deep cross-file semantic, symbol & static type analysis
        val semanticReport = SemanticTypeAnalyzer.analyzeProject(repairReport.files)
        val combinedIssues = repairReport.issues.toMutableList()
        semanticReport.findings.forEach { combinedIssues.add(it.toDiagnosticIssue()) }

        // Deduplicate diagnostic entries by id while preserving insertion order
        val dedupedIssues = combinedIssues.distinctBy { it.id }

        // Update project entry point for build
        val updatedEntry = if (fileMap.containsKey("index.html")) "index.html" else project.detectedEntryPoint

        return project.copy(
            detectedAppName = appName.ifBlank { project.detectedAppName },
            detectedPackageName = safePkg,
            detectedVersionName = versionName.ifBlank { project.detectedVersionName },
            detectedEntryPoint = updatedEntry,
            files = repairReport.files,
            issues = dedupedIssues,
            autoCreatedCount = createdCount,
            autoFixedCount = fixedCount,
        )
    }

    /**
     * Generates a sleek interactive HTML5 companion dashboard for Android Source ZIPs so
     * that even source-only ZIPs compile into a real installable signed APK right on device!
     */
    fun buildProjectCompanionHtml(
        project: ScannedProject,
        appName: String,
        packageName: String,
        versionName: String,
    ): String {
        val fileItems = project.files.take(60).joinToString("\n") { f ->
            val badgeClass = when (f.status) {
                FileStatus.AUTO_CREATED -> "created"
                FileStatus.AUTO_FIXED -> "fixed"
                FileStatus.ORIGINAL -> "orig"
            }
            val badgeText = when (f.status) {
                FileStatus.AUTO_CREATED -> "AUTO-CREATED"
                FileStatus.AUTO_FIXED -> "AUTO-FIXED"
                FileStatus.ORIGINAL -> "ORIGINAL"
            }
            """<div class="row"><span class="path">${escapeHtml(f.path)}</span><span class="badge $badgeClass">$badgeText</span></div>"""
        }
        val issueItems = project.issues.take(25).joinToString("\n") { issue ->
            """<div class="issue"><strong>${escapeHtml(issue.title)}</strong><div class="muted">${escapeHtml(issue.resolutionSummary.ifBlank { issue.description })}</div></div>"""
        }
        return """<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>${escapeHtml(appName)}</title>
<style>
  body { margin:0; font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif; background:#0E1116; color:#F2F5F9; padding:20px; }
  .hero { background:linear-gradient(135deg,#151A22,#0A2E24); border:1px solid #2E3849; border-radius:20px; padding:22px; margin-bottom:18px; }
  .pill { display:inline-block; background:#00E5A022; color:#00E5A0; border:1px solid #00E5A055; padding:4px 10px; border-radius:999px; font-size:11px; font-weight:700; letter-spacing:.05em; }
  h1 { margin:12px 0 4px; font-size:24px; }
  .mono { font-family:monospace; color:#38BDF8; font-size:12px; min-width:0; overflow-wrap:anywhere; word-break:break-word; }
  .stats { display:flex; gap:10px; margin-top:16px; }
  .stat { flex:1; background:#151A22; border:1px solid #222A37; border-radius:14px; padding:12px; text-align:center; }
  .stat b { display:block; font-size:20px; color:#00E5A0; }
  .stat span { font-size:11px; color:#9CA8BA; }
  .card { background:#151A22; border:1px solid #222A37; border-radius:16px; padding:16px; margin-bottom:16px; overflow:hidden; }
  h2 { margin:0 0 12px; font-size:15px; color:#F2F5F9; }
  .row { display:flex; justify-content:space-between; align-items:flex-start; gap:10px; padding:8px 0; border-bottom:1px solid #1E2530; }
  .row:last-child { border-bottom:none; }
  .path { font-family:monospace; font-size:11px; color:#D5DCE6; min-width:0; flex:1; overflow-wrap:anywhere; word-break:break-word; }
  .badge { font-size:9px; font-weight:700; padding:3px 7px; border-radius:6px; white-space:nowrap; flex-shrink:0; }
  .created { background:#00E5A025; color:#00E5A0; }
  .fixed { background:#FFB02025; color:#FFB020; }
  .orig { background:#38BDF818; color:#9DE2FF; }
  .issue { padding:8px 0; border-bottom:1px solid #1E2530; font-size:13px; overflow-wrap:anywhere; }
  .issue:last-child { border-bottom:none; }
  .muted { color:#9CA8BA; font-size:12px; margin-top:3px; overflow-wrap:anywhere; }
</style>
</head>
<body>
  <div class="hero">
    <span class="pill">BUILT &amp; SIGNED BY APKFORGE</span>
    <h1>${escapeHtml(appName)}</h1>
    <div class="mono">${escapeHtml(packageName)} · v${escapeHtml(versionName)}</div>
    <div class="stats">
      <div class="stat"><b>${project.files.size}</b><span>Files</span></div>
      <div class="stat"><b>${project.autoCreatedCount}</b><span>Generated</span></div>
      <div class="stat"><b>${project.autoFixedCount}</b><span>Auto-Fixed</span></div>
    </div>
  </div>
  <div class="card">
    <h2>Automatic Error Resolutions</h2>
    ${issueItems.ifBlank { "<div class='muted'>No errors found — project passed all checks.</div>" }}
  </div>
  <div class="card">
    <h2>Project Structure (${project.files.size} files)</h2>
    $fileItems
  </div>
</body>
</html>"""
    }

    private fun injectIntoHead(html: String, tag: String): String {
        val headMatch = Regex("""<head[^>]*>""", RegexOption.IGNORE_CASE).find(html)
        return if (headMatch != null) {
            html.substring(0, headMatch.range.last + 1) + "\n  $tag" + html.substring(headMatch.range.last + 1)
        } else {
            "<head>\n  $tag\n</head>\n$html"
        }
    }

    private fun buildRedirectIndex(appName: String, targetRelPath: String): String = """<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <title>${escapeHtml(appName)}</title>
  <meta http-equiv="refresh" content="0; url=${escapeHtml(targetRelPath)}">
</head>
<body style="background:#0E1116;color:#F2F5F9;font-family:sans-serif;display:flex;align-items:center;justify-content:center;height:100vh;margin:0;">
  <a href="${escapeHtml(targetRelPath)}" style="color:#00E5A0;text-decoration:none;font-weight:bold;">Open ${escapeHtml(appName)} →</a>
</body>
</html>"""

    private fun buildFallbackWebIndex(
        appName: String,
        pkg: String,
        version: String,
        jsFiles: List<String>,
        cssFiles: List<String>,
        allFiles: List<String>,
    ): String {
        val cssTags = cssFiles.joinToString("\n  ") { """<link rel="stylesheet" href="./$it">""" }
        val jsTags = jsFiles.joinToString("\n  ") { """<script src="./$it" defer></script>""" }
        val list = allFiles.take(30).joinToString("") { "<li><code>${escapeHtml(it)}</code></li>" }
        return """<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8">
  <meta name="viewport" content="width=device-width, initial-scale=1.0">
  <title>${escapeHtml(appName)}</title>
  $cssTags
</head>
<body style="margin:0;padding:24px;background:#0E1116;color:#F2F5F9;font-family:sans-serif;">
  <h1 style="color:#00E5A0;margin-top:0;">${escapeHtml(appName)}</h1>
  <p style="color:#9CA8BA;font-family:monospace;font-size:12px;">${escapeHtml(pkg)} · v${escapeHtml(version)}</p>
  <p>This entry file was automatically generated because the ZIP had no <code>index.html</code>.</p>
  <ul style="font-size:13px;line-height:1.7;">$list</ul>
  $jsTags
</body>
</html>"""
    }

    private fun generateAndroidManifest(appName: String, pkg: String): String = """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="$pkg">

    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />

    <application
        android:allowBackup="true"
        android:hardwareAccelerated="true"
        android:icon="@mipmap/ic_launcher"
        android:label="@string/app_name"
        android:theme="@style/Theme.App"
        android:usesCleartextTraffic="true">
        <activity
            android:name=".MainActivity"
            android:exported="true"
            android:configChanges="orientation|screenSize|keyboardHidden">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
"""

    private fun generateSettingsGradle(appName: String): String = """pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "${appName.replace("\"", "")}"
include(":app")
"""

    private fun generateRootBuildGradle(): String = """plugins {
    id("com.android.application") version "8.9.0" apply false
    id("org.jetbrains.kotlin.android") version "2.1.0" apply false
}
"""

    private fun generateAppBuildGradle(
        pkg: String,
        minSdk: Int,
        targetSdk: Int,
        versionCode: Int,
        versionName: String,
    ): String = """plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "$pkg"
    compileSdk = $targetSdk

    defaultConfig {
        applicationId = "$pkg"
        minSdk = $minSdk
        targetSdk = $targetSdk
        versionCode = $versionCode
        versionName = "$versionName"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
}
"""

    private fun generateGradleProperties(jvmArgs: String = "-Xmx2048m -Dfile.encoding=UTF-8"): String = """org.gradle.jvmargs=${jvmArgs.trim().ifBlank { "-Xmx2048m -Dfile.encoding=UTF-8" }}
android.useAndroidX=true
android.nonTransitiveRClass=true
kotlin.code.style=official
"""

    private fun generateGradleWrapperProps(): String = """distributionBase=GRADLE_USER_HOME
distributionPath=wrapper/dists
distributionUrl=https\://services.gradle.org/distributions/gradle-8.11.1-bin.zip
zipStoreBase=GRADLE_USER_HOME
zipStorePath=wrapper/dists
"""

    private fun generateMainActivity(pkg: String, appName: String, isWeb: Boolean): String = if (isWeb) {
        """package $pkg

import android.app.Activity
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient

class MainActivity : Activity() {
    private lateinit var webView: WebView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        webView = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            loadUrl("file:///android_asset/www/index.html")
        }
        setContentView(webView)
    }
    override fun onBackPressed() {
        if (webView.canGoBack()) webView.goBack() else super.onBackPressed()
    }
}
"""
    } else {
        """package $pkg

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(TextView(this).apply {
            text = "${escapeXml(appName)}"
            textSize = 22f
            gravity = Gravity.CENTER
        })
    }
}
"""
    }

    private fun generateBuildozerSpec(
        appName: String,
        pkg: String,
        versionName: String,
        minSdk: Int,
        targetSdk: Int,
    ): String = """[app]
title = $appName
package.name = ${pkg.substringAfterLast('.')}
package.domain = ${pkg.substringBeforeLast('.', "com.apkforge")}
source.dir = .
source.include_exts = py,png,jpg,kv,atlas,json
version = $versionName
requirements = python3,kivy
orientation = portrait
android.api = $targetSdk
android.minapi = $minSdk
android.archs = arm64-v8a
android.accept_sdk_license = True
"""

    private fun generateCiWorkflow(
        type: ProjectType,
        appName: String,
        packageName: String,
        versionName: String,
        versionCode: Int,
    ): String {
        return CloudWorkflowTemplates.generateWorkflowYaml(
            type = type,
            appName = appName,
            packageName = packageName,
            versionName = versionName,
            versionCode = versionCode,
        )
    }

    private fun escapeXml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
