package com.example.engine

/**
 * Real readiness audit & non-destructive production host scaffolder for all 7 heavy
 * native/cross-platform Android ecosystems compiled in Cloud CI (GitHub Actions):
 *   1. Gradle / Jetpack Compose (Android)
 *   2. Flutter (Dart AOT)
 *   3. Rust (cargo-ndk + JNI host)
 *   4. C/C++ NDK + CMake (JNI host + 16 KB ELF alignment)
 *   5. Go (gomobile bind .aar + Kotlin/Gradle host)
 *   6. .NET 8/9 Android / MAUI & Unity (GameCI)
 *   7. Python (pip / Buildozer / Kivy)
 */
object HeavyProjectScaffolder {

    data class ReadinessCheck(
        val label: String,
        val present: Boolean,
        val detail: String,
    )

    data class HeavyReadinessReport(
        val projectType: ProjectType,
        val ecosystemTitle: String,
        val checks: List<ReadinessCheck>,
        val missingScaffoldCount: Int,
        val requiredSecrets: List<String>,
        val detectedNativeLibName: String = "",
        val isUnityProject: Boolean = false,
        val isMauiProject: Boolean = false,
        val detectedDotnetVersion: String = "8.0",
        val detectedGoVersion: String = "1.23",
    ) {
        val readyCount: Int get() = checks.count { it.present }
        val totalCount: Int get() = checks.size
        val isReadyForCloudApk: Boolean get() = missingScaffoldCount == 0
    }

    data class ScaffoldResult(
        val project: ScannedProject,
        val createdPaths: List<String>,
        val summary: String,
    )

    val RELEASE_SIGNING_SECRETS = listOf(
        "KEYSTORE_BASE64",
        "KEYSTORE_PASSWORD",
        "KEY_ALIAS",
        "KEY_PASSWORD",
    )

    val UNITY_ACTIVATION_SECRETS = listOf(
        "UNITY_LICENSE",
        "UNITY_EMAIL",
        "UNITY_PASSWORD",
    )

    fun isHeavyEcosystem(type: ProjectType): Boolean = type in setOf(
        ProjectType.ANDROID_PROJECT,
        ProjectType.FLUTTER,
        ProjectType.RUST,
        ProjectType.C_CPP,
        ProjectType.GO_LANG,
        ProjectType.CSHARP_UNITY,
        ProjectType.PYTHON,
    )

    fun isUnityProject(project: ScannedProject): Boolean {
        val paths = project.files.map { it.path.replace('\\', '/').trimStart('/').lowercase() }
        return paths.any { it == "projectsettings/projectversion.txt" || it.endsWith("/projectsettings/projectversion.txt") } ||
            (paths.any { it.startsWith("assets/") } && paths.any { it.endsWith(".unity") || it.endsWith(".meta") })
    }

    fun isMauiProject(project: ScannedProject): Boolean = project.files.any { f ->
        !f.isBinary && f.path.endsWith(".csproj", true) &&
            f.textContent().contains("<UseMaui>true</UseMaui>", ignoreCase = true)
    }

    fun detectDotnetVersion(project: ScannedProject): String {
        val csproj = project.files.firstOrNull { !it.isBinary && it.path.endsWith(".csproj", true) }
            ?.textContent().orEmpty()
        return if (csproj.contains("net9.0-android", ignoreCase = true)) "9.0" else "8.0"
    }

    fun detectGoVersion(project: ScannedProject): String {
        val goMod = project.files.firstOrNull { !it.isBinary && it.path.endsWith("go.mod", true) }
            ?.textContent().orEmpty()
        val match = Regex("""(?m)^\s*go\s+(\d+\.\d+)""").find(goMod)?.groupValues?.get(1)
        return match ?: "1.23"
    }

    private fun hasExportedGoSymbol(project: ScannedProject): Boolean {
        val exportRegex = Regex("""(?m)^func\s+[A-Z][A-Za-z0-9_]*\s*\(""")
        return project.files.any { f ->
            !f.isBinary && f.extension == "go" && exportRegex.containsMatchIn(f.textContent())
        }
    }

    fun auditProjectReadiness(project: ScannedProject): HeavyReadinessReport {
        val paths = project.files.map { it.path.replace('\\', '/').trimStart('/').lowercase() }.toSet()
        val hasFile = { name: String -> paths.any { it == name.lowercase() || it.endsWith("/${name.lowercase()}") } }
        val hasRootGradle = hasFile("build.gradle.kts") || hasFile("build.gradle")
        val hasSettingsGradle = hasFile("settings.gradle.kts") || hasFile("settings.gradle")
        val hasGradleProps = hasFile("gradle.properties")
        val hasAppGradle = paths.any { it == "app/build.gradle.kts" || it == "app/build.gradle" }
        val hasManifest = paths.any { it.endsWith("androidmanifest.xml") }
        val hasGradlew = paths.any { it == "gradlew" || it.endsWith("/gradlew") }
        val hasWrapperProps = paths.any { it.endsWith("gradle-wrapper.properties") }

        return when (project.projectType) {
            ProjectType.ANDROID_PROJECT -> {
                val hasCompose = project.files.any { f ->
                    !f.isBinary && (f.extension == "kts" || f.extension == "gradle") &&
                        f.textContent().contains("compose", ignoreCase = true)
                }
                val hasVersionCatalog = hasFile("libs.versions.toml")
                val hasKotlinOrJava = project.files.any { it.extension == "kt" || it.extension == "java" }
                val has16Kb = project.files.any { f ->
                    !f.isBinary && (f.path.endsWith("build.gradle.kts", true) || f.path.endsWith("build.gradle", true)) &&
                        f.textContent().contains("useLegacyPackaging", ignoreCase = false)
                }
                val manifestText = project.files.firstOrNull {
                    !it.isBinary && it.path.replace('\\', '/').endsWith("androidmanifest.xml", true)
                }?.textContent().orEmpty()
                val hasExportedOk = !hasManifest ||
                    !manifestText.contains("<intent-filter", ignoreCase = true) ||
                    manifestText.contains("android:exported=", ignoreCase = true)
                val checks = listOf(
                    ReadinessCheck("Root build.gradle(.kts)", hasRootGradle, if (hasRootGradle) "Found" else "Will auto-scaffold AGP + Kotlin + Compose"),
                    ReadinessCheck("settings.gradle(.kts)", hasSettingsGradle, if (hasSettingsGradle) "Found" else "Will auto-scaffold repositories & :app"),
                    ReadinessCheck("app/build.gradle(.kts)", hasAppGradle, if (hasAppGradle) "Found" else "Will auto-scaffold signing & 16KB packaging"),
                    ReadinessCheck("gradle.properties (AndroidX)", hasGradleProps, if (hasGradleProps) "Found" else "Will add AndroidX, parallel & heap flags"),
                    ReadinessCheck("AndroidManifest.xml", hasManifest, if (hasManifest) "Found" else "Will generate launcher manifest"),
                    ReadinessCheck("Source Entrypoint (.kt/.java)", hasKotlinOrJava, if (hasKotlinOrJava) "Found" else "Will add Compose MainActivity.kt"),
                    ReadinessCheck("android:exported (API 31+)", hasExportedOk, if (hasExportedOk) "Present" else "Add android:exported on intent-filter components"),
                    ReadinessCheck("Gradle Wrapper", hasGradlew && hasWrapperProps, if (hasGradlew && hasWrapperProps) "gradlew ready" else "CI runs `gradle wrapper` automatically"),
                    ReadinessCheck("Jetpack Compose / UI", hasCompose, if (hasCompose) "Detected" else "Standard Views/XML or add Compose"),
                    ReadinessCheck("Version Catalog (TOML)", hasVersionCatalog, if (hasVersionCatalog) "libs.versions.toml" else "Optional — direct deps work"),
                    ReadinessCheck("16 KB Packaging Flag", has16Kb, if (has16Kb) "Configured" else "Recommended for Android 15/16"),
                )
                val missing = listOf(hasRootGradle, hasSettingsGradle, hasAppGradle, hasGradleProps, hasManifest, hasKotlinOrJava).count { !it }
                HeavyReadinessReport(
                    projectType = project.projectType,
                    ecosystemTitle = "Gradle / Jetpack Compose",
                    checks = checks,
                    missingScaffoldCount = missing,
                    requiredSecrets = RELEASE_SIGNING_SECRETS,
                )
            }

            ProjectType.FLUTTER -> {
                val hasPubspec = hasFile("pubspec.yaml")
                val hasPubspecLock = hasFile("pubspec.lock")
                val hasAndroidDir = paths.any { it.startsWith("android/") }
                val hasMainDart = paths.any { it == "lib/main.dart" || it.endsWith("/lib/main.dart") }
                val hasAnalysis = hasFile("analysis_options.yaml")
                val hasKeyPropsTemplate = paths.any { it.endsWith("android/key.properties.template") || it.endsWith("android/key.properties") }
                val androidGradleText = project.files.firstOrNull {
                    !it.isBinary && (it.path.endsWith("android/app/build.gradle", true) || it.path.endsWith("android/app/build.gradle.kts", true))
                }?.textContent().orEmpty()
                val signsFromKeyProps = !hasAndroidDir || androidGradleText.contains("key.properties")
                val checks = listOf(
                    ReadinessCheck("pubspec.yaml", hasPubspec, if (hasPubspec) "Found" else "Will scaffold Flutter manifest"),
                    ReadinessCheck("pubspec.lock", hasPubspecLock, if (hasPubspecLock) "Locked deps" else "CI resolves via pub.dev"),
                    ReadinessCheck("lib/main.dart", hasMainDart, if (hasMainDart) "Found" else "Will scaffold Material 3 entrypoint"),
                    ReadinessCheck("android/ Platform Host", hasAndroidDir, if (hasAndroidDir) "Present" else "CI runs `flutter create --platforms=android`"),
                    ReadinessCheck("analysis_options.yaml", hasAnalysis, if (hasAnalysis) "Found" else "Will add flutter_lints config"),
                    ReadinessCheck("Release Signing Template", hasKeyPropsTemplate, if (hasKeyPropsTemplate) "Present" else "Will add android/key.properties.template"),
                    ReadinessCheck("Gradle key.properties Hook", signsFromKeyProps, if (signsFromKeyProps) "Ready / CI creates host" else "Wire key.properties in android/app/build.gradle"),
                )
                val missing = listOf(hasPubspec, hasMainDart, hasAnalysis, hasKeyPropsTemplate).count { !it }
                HeavyReadinessReport(
                    projectType = project.projectType,
                    ecosystemTitle = "Flutter (Dart AOT)",
                    checks = checks,
                    missingScaffoldCount = missing,
                    requiredSecrets = RELEASE_SIGNING_SECRETS,
                )
            }

            ProjectType.RUST -> {
                val libName = detectRustLibName(project)
                val hasCargo = hasFile("Cargo.toml")
                val cargoText = project.files.firstOrNull { it.path.endsWith("Cargo.toml", true) }?.textContent().orEmpty()
                val hasCdylib = cargoText.contains("cdylib")
                val hasHost = hasAppGradle && hasManifest && hasRootGradle && hasSettingsGradle
                val checks = listOf(
                    ReadinessCheck("Cargo.toml", hasCargo, if (hasCargo) "Found (lib: $libName)" else "Will scaffold cdylib Cargo.toml"),
                    ReadinessCheck("crate-type = cdylib", hasCdylib, if (hasCdylib) "Shared .so target ready" else "Needed for Android JNI .so"),
                    ReadinessCheck("Android JNI Gradle Host", hasHost, if (hasHost) "Present" else "Will scaffold app/ + MainActivity.kt loading lib$libName.so"),
                    ReadinessCheck("gradle.properties", hasGradleProps, if (hasGradleProps) "Found" else "Will add AndroidX & build flags"),
                    ReadinessCheck("Prebuilt cargo-ndk + 16 KB", true, "CI uses prebuilt cargo-ndk & max-page-size=16384"),
                )
                val missing = listOf(hasCargo, hasHost, hasGradleProps).count { !it }
                HeavyReadinessReport(
                    projectType = project.projectType,
                    ecosystemTitle = "Rust (cargo-ndk + JNI)",
                    checks = checks,
                    missingScaffoldCount = missing,
                    requiredSecrets = RELEASE_SIGNING_SECRETS,
                    detectedNativeLibName = libName,
                )
            }

            ProjectType.C_CPP -> {
                val libName = detectCppLibName(project)
                val hasCmake = hasFile("CMakeLists.txt")
                val cmakeText = project.files.firstOrNull { it.path.endsWith("CMakeLists.txt", true) }?.textContent().orEmpty()
                val has16KbFlag = cmakeText.contains("max-page-size=16384")
                val hasHost = hasAppGradle && hasManifest && hasRootGradle && hasSettingsGradle
                val checks = listOf(
                    ReadinessCheck("CMakeLists.txt", hasCmake, if (hasCmake) "Found (lib: $libName)" else "Will scaffold shared CMake target + 16KB flag"),
                    ReadinessCheck("16 KB Linker Flag", has16KbFlag, if (has16KbFlag) "Present in CMake" else "CI injects -Wl,-z,max-page-size=16384"),
                    ReadinessCheck("Android NDK Gradle Host", hasHost, if (hasHost) "Present" else "Will scaffold externalNativeBuild + MainActivity.kt"),
                    ReadinessCheck("gradle.properties", hasGradleProps, if (hasGradleProps) "Found" else "Will add AndroidX & heap flags"),
                )
                val missing = listOf(hasCmake, hasHost, hasGradleProps).count { !it }
                HeavyReadinessReport(
                    projectType = project.projectType,
                    ecosystemTitle = "C/C++ NDK + CMake",
                    checks = checks,
                    missingScaffoldCount = missing,
                    requiredSecrets = RELEASE_SIGNING_SECRETS,
                    detectedNativeLibName = libName,
                )
            }

            ProjectType.GO_LANG -> {
                val hasGoMod = hasFile("go.mod")
                val goVer = detectGoVersion(project)
                val hasHost = hasAppGradle && hasManifest && hasRootGradle && hasSettingsGradle
                val hasGoEntry = project.files.any { it.extension == "go" }
                val hasExports = hasExportedGoSymbol(project)
                val checks = listOf(
                    ReadinessCheck("go.mod", hasGoMod, if (hasGoMod) "Found (Go $goVer)" else "Will scaffold Go module"),
                    ReadinessCheck("Go Package Source", hasGoEntry, if (hasGoEntry) "Found" else "Will add sample exported function"),
                    ReadinessCheck("Exported Bindable Func", hasExports, if (hasExports) "gomobile bind ready" else "Add capitalized func for AAR export"),
                    ReadinessCheck("Android Host (golib.aar)", hasHost, if (hasHost) "Present" else "Will scaffold Gradle host wrapping app/libs/golib.aar"),
                    ReadinessCheck("gradle.properties", hasGradleProps, if (hasGradleProps) "Found" else "Will add AndroidX & build flags"),
                )
                val missing = listOf(hasGoMod, hasHost, hasGradleProps).count { !it }
                HeavyReadinessReport(
                    projectType = project.projectType,
                    ecosystemTitle = "Go (gomobile + AAR Host)",
                    checks = checks,
                    missingScaffoldCount = missing,
                    requiredSecrets = RELEASE_SIGNING_SECRETS,
                    detectedGoVersion = goVer,
                )
            }

            ProjectType.CSHARP_UNITY -> {
                if (isUnityProject(project)) {
                    val verFile = project.files.firstOrNull {
                        !it.isBinary && it.path.replace('\\', '/').endsWith("projectsettings/projectversion.txt", true)
                    }?.textContent().orEmpty()
                    val unityVer = Regex("""m_EditorVersion:\s*(\S+)""").find(verFile)?.groupValues?.get(1) ?: "Detected"
                    val hasAssets = paths.any { it.startsWith("assets/") }
                    val hasPackages = hasFile("manifest.json")
                    val checks = listOf(
                        ReadinessCheck("ProjectVersion.txt", verFile.isNotBlank(), unityVer),
                        ReadinessCheck("Assets/ Directory", hasAssets, if (hasAssets) "Present" else "Required for Unity build"),
                        ReadinessCheck("Packages/manifest.json", hasPackages, if (hasPackages) "Present" else "Recommended for GameCI"),
                        ReadinessCheck("Unity License Secrets", false, "Set UNITY_LICENSE (or EMAIL+PASSWORD) on GitHub"),
                    )
                    HeavyReadinessReport(
                        projectType = project.projectType,
                        ecosystemTitle = "Unity Android (GameCI)",
                        checks = checks,
                        missingScaffoldCount = 0,
                        requiredSecrets = UNITY_ACTIVATION_SECRETS + RELEASE_SIGNING_SECRETS,
                        isUnityProject = true,
                    )
                } else {
                    val csproj = project.files.firstOrNull { it.path.endsWith(".csproj", true) }
                    val csprojText = csproj?.textContent().orEmpty()
                    val hasCsproj = csproj != null
                    val maui = isMauiProject(project)
                    val dotnetVer = detectDotnetVersion(project)
                    val targetsAndroid = csprojText.contains("net8.0-android", ignoreCase = true) ||
                        csprojText.contains("net9.0-android", ignoreCase = true)
                    val hasCsManifest = hasManifest
                    val hasMainCs = project.files.any { it.path.endsWith("MainActivity.cs", true) || it.path.endsWith("MauiProgram.cs", true) }
                    val checks = listOf(
                        ReadinessCheck(".csproj Project File", hasCsproj, if (csproj != null) csproj.displayName else "Will scaffold net$dotnetVer-android .csproj"),
                        ReadinessCheck("net$dotnetVer-android Target", targetsAndroid, if (targetsAndroid) "Configured" else "Needed for .NET Android publish"),
                        ReadinessCheck("Workload Mode", true, if (maui) "maui-android auto-selected" else "android workload"),
                        ReadinessCheck("AndroidManifest.xml", hasCsManifest, if (hasCsManifest) "Found" else "Will scaffold AndroidManifest.xml"),
                        ReadinessCheck("MainActivity / MauiProgram", hasMainCs, if (hasMainCs) "Found" else "Will scaffold launcher Activity"),
                    )
                    val missing = listOf(hasCsproj && targetsAndroid, hasCsManifest, hasMainCs).count { !it }
                    HeavyReadinessReport(
                        projectType = project.projectType,
                        ecosystemTitle = if (maui) ".NET $dotnetVer MAUI Android" else ".NET $dotnetVer Android",
                        checks = checks,
                        missingScaffoldCount = missing,
                        requiredSecrets = RELEASE_SIGNING_SECRETS,
                        isMauiProject = maui,
                        detectedDotnetVersion = dotnetVer,
                    )
                }
            }

            ProjectType.PYTHON -> {
                val hasMainPy = paths.any { it == "main.py" || it.endsWith("/main.py") }
                val hasReqs = hasFile("requirements.txt")
                val hasSpec = hasFile("buildozer.spec")
                val specText = project.files.firstOrNull { !it.isBinary && it.path.endsWith("buildozer.spec", true) }
                    ?.textContent().orEmpty()
                val hasSdkAccept = specText.contains("android.accept_sdk_license")
                val hasArchs = specText.contains("android.archs")
                val checks = listOf(
                    ReadinessCheck("main.py Entrypoint", hasMainPy, if (hasMainPy) "Found" else "Will scaffold Kivy/Android entrypoint"),
                    ReadinessCheck("requirements.txt", hasReqs, if (hasReqs) "Found" else "Will auto-generate requirements.txt"),
                    ReadinessCheck("buildozer.spec", hasSpec, if (hasSpec) "Found" else "Will scaffold full Buildozer spec"),
                    ReadinessCheck("SDK License Auto-Accept", hasSdkAccept, if (hasSdkAccept) "Present" else "CI injects android.accept_sdk_license = True"),
                    ReadinessCheck("android.archs Configured", hasArchs, if (hasArchs) "Present" else "CI syncs target ABIs from Build Matrix"),
                )
                val missing = listOf(hasMainPy, hasReqs, hasSpec).count { !it }
                HeavyReadinessReport(
                    projectType = project.projectType,
                    ecosystemTitle = "Python (pip / Buildozer)",
                    checks = checks,
                    missingScaffoldCount = missing,
                    requiredSecrets = RELEASE_SIGNING_SECRETS,
                )
            }

            else -> HeavyReadinessReport(
                projectType = project.projectType,
                ecosystemTitle = project.projectType.label,
                checks = listOf(
                    ReadinessCheck("Source Files", project.files.isNotEmpty(), "${project.files.size} file(s) ready"),
                ),
                missingScaffoldCount = 0,
                requiredSecrets = emptyList(),
            )
        }
    }

    /**
     * Non-destructively adds missing production host/build files for the project's heavy ecosystem.
     * Existing user files are NEVER overwritten.
     */
    fun scaffoldMissingHostFiles(
        project: ScannedProject,
        appName: String,
        packageName: String,
        versionName: String = "1.0.0",
        versionCode: Int = 1,
        minSdk: Int = 24,
        targetSdk: Int = 35,
        ndkVersion: String = "26.3.11579264",
        abis: Set<String> = setOf("arm64-v8a", "armeabi-v7a"),
    ): ScaffoldResult {
        val safePkg = sanitizePackage(packageName.ifBlank { project.detectedPackageName })
        val safeAppName = appName.ifBlank { project.detectedAppName }.ifBlank { "ApkForgeApp" }
        val safeVer = versionName.ifBlank { "1.0.0" }
        val safeCode = versionCode.coerceAtLeast(1)
        val pkgDir = safePkg.replace('.', '/')
        val abiCsv = abis.filter { it in setOf("arm64-v8a", "armeabi-v7a", "x86_64") }
            .ifEmpty { listOf("arm64-v8a", "armeabi-v7a") }
            .joinToString(",")

        val existingPaths = project.files.map { it.path.replace('\\', '/').trimStart('/').lowercase() }.toMutableSet()
        val additions = mutableListOf<ProjectFileEntry>()

        fun addIfMissing(path: String, content: String, note: String) {
            val norm = path.replace('\\', '/').trimStart('/')
            if (existingPaths.add(norm.lowercase())) {
                additions += ProjectFileEntry(
                    path = norm,
                    content = content.toByteArray(Charsets.UTF_8),
                    status = FileStatus.AUTO_CREATED,
                    note = note,
                )
            }
        }

        val hasAnySettings = existingPaths.contains("settings.gradle.kts") || existingPaths.contains("settings.gradle")
        val hasAnyRootBuild = existingPaths.contains("build.gradle.kts") || existingPaths.contains("build.gradle")
        val hasAnyAppBuild = existingPaths.contains("app/build.gradle.kts") || existingPaths.contains("app/build.gradle")
        val hasAnyManifest = existingPaths.any { it.endsWith("androidmanifest.xml") }

        when (project.projectType) {
            ProjectType.ANDROID_PROJECT -> {
                if (!hasAnySettings) addIfMissing("settings.gradle.kts", settingsGradleKts(safeAppName), "Auto-scaffolded Gradle settings")
                if (!hasAnyRootBuild) addIfMissing("build.gradle.kts", rootBuildGradleKts(includeCompose = true), "Auto-scaffolded AGP/Kotlin/Compose root build")
                addIfMissing("gradle.properties", gradleProperties(), "Auto-scaffolded AndroidX & JVM flags")
                if (!hasAnyAppBuild) {
                    addIfMissing(
                        "app/build.gradle.kts",
                        appBuildGradleKts(safePkg, safeVer, safeCode, minSdk, targetSdk, includeCompose = true),
                        "Auto-scaffolded app Gradle build with Secrets/key.properties signing & 16KB align",
                    )
                }
                if (!hasAnyManifest) addIfMissing("app/src/main/AndroidManifest.xml", androidManifestXml(safeAppName), "Auto-scaffolded AndroidManifest")
                if (project.files.none { it.extension == "kt" || it.extension == "java" }) {
                    addIfMissing(
                        "app/src/main/java/$pkgDir/MainActivity.kt",
                        composeStarterActivityKt(safePkg, safeAppName),
                        "Auto-scaffolded Jetpack Compose Material 3 MainActivity.kt",
                    )
                }
                addIfMissing("app/proguard-rules.pro", proguardRules(), "Auto-scaffolded R8/ProGuard keep rules")
            }

            ProjectType.FLUTTER -> {
                addIfMissing("pubspec.yaml", flutterPubspec(safeAppName, safeVer, safeCode), "Auto-scaffolded Flutter pubspec.yaml")
                addIfMissing("lib/main.dart", flutterMainDart(safeAppName), "Auto-scaffolded Flutter Material 3 entrypoint")
                addIfMissing("analysis_options.yaml", flutterAnalysisOptions(), "Auto-scaffolded Flutter lint config")
                addIfMissing(
                    "android/key.properties.template",
                    flutterKeyPropertiesTemplate(),
                    "Release signing template (populated in CI from GitHub Secrets)",
                )
            }

            ProjectType.RUST -> {
                val libName = detectRustLibName(project)
                addIfMissing("Cargo.toml", rustCargoToml(libName, safeVer), "Auto-scaffolded Rust cdylib Cargo.toml")
                if (!hasAnySettings) addIfMissing("settings.gradle.kts", settingsGradleKts(safeAppName), "Auto-scaffolded Gradle settings")
                if (!hasAnyRootBuild) addIfMissing("build.gradle.kts", rootBuildGradleKts(includeCompose = false), "Auto-scaffolded root build for Rust host")
                addIfMissing("gradle.properties", gradleProperties(), "Auto-scaffolded AndroidX & JVM flags")
                if (!hasAnyAppBuild) {
                    addIfMissing(
                        "app/build.gradle.kts",
                        appBuildGradleKts(safePkg, safeVer, safeCode, minSdk, targetSdk, ndkVersion = ndkVersion),
                        "Auto-scaffolded Android JNI host for Rust lib$libName.so",
                    )
                }
                if (!hasAnyManifest) addIfMissing("app/src/main/AndroidManifest.xml", androidManifestXml(safeAppName), "Auto-scaffolded AndroidManifest")
                addIfMissing(
                    "app/src/main/java/$pkgDir/MainActivity.kt",
                    nativeHostActivityKt(safePkg, safeAppName, "Rust cargo-ndk", libName),
                    "Auto-scaffolded JNI host loading lib$libName.so",
                )
                addIfMissing("app/proguard-rules.pro", proguardRules(), "Auto-scaffolded R8/ProGuard keep rules")
            }

            ProjectType.C_CPP -> {
                val libName = detectCppLibName(project)
                val firstCpp = project.files.firstOrNull {
                    it.extension in setOf("cpp", "cc", "cxx", "c")
                }?.path?.replace('\\', '/')?.trimStart('/') ?: "src/main/cpp/native-lib.cpp"
                addIfMissing("CMakeLists.txt", cppCMakeLists(libName, firstCpp), "Auto-scaffolded CMakeLists.txt with 16 KB ELF alignment")
                if (!hasAnySettings) addIfMissing("settings.gradle.kts", settingsGradleKts(safeAppName), "Auto-scaffolded Gradle settings")
                if (!hasAnyRootBuild) addIfMissing("build.gradle.kts", rootBuildGradleKts(includeCompose = false), "Auto-scaffolded root build for NDK host")
                addIfMissing("gradle.properties", gradleProperties(), "Auto-scaffolded AndroidX & JVM flags")
                if (!hasAnyAppBuild) {
                    addIfMissing(
                        "app/build.gradle.kts",
                        appBuildGradleKts(safePkg, safeVer, safeCode, minSdk, targetSdk, includeCmake = true, ndkVersion = ndkVersion),
                        "Auto-scaffolded Android NDK/CMake host",
                    )
                }
                if (!hasAnyManifest) addIfMissing("app/src/main/AndroidManifest.xml", androidManifestXml(safeAppName), "Auto-scaffolded AndroidManifest")
                addIfMissing(
                    "app/src/main/java/$pkgDir/MainActivity.kt",
                    nativeHostActivityKt(safePkg, safeAppName, "C/C++ NDK + CMake", libName),
                    "Auto-scaffolded JNI host loading lib$libName.so",
                )
                addIfMissing("app/proguard-rules.pro", proguardRules(), "Auto-scaffolded R8/ProGuard keep rules")
            }

            ProjectType.GO_LANG -> {
                val modName = safePkg.replace('.', '/')
                addIfMissing("go.mod", goMod(modName), "Auto-scaffolded go.mod (Go 1.23) for gomobile bind")
                if (project.files.none { it.extension == "go" }) {
                    addIfMissing("golib.go", goSampleSource(), "Auto-scaffolded Go library entrypoint")
                }
                if (!hasAnySettings) addIfMissing("settings.gradle.kts", settingsGradleKts(safeAppName), "Auto-scaffolded Gradle settings")
                if (!hasAnyRootBuild) addIfMissing("build.gradle.kts", rootBuildGradleKts(includeCompose = false), "Auto-scaffolded root build for Go host")
                addIfMissing("gradle.properties", gradleProperties(), "Auto-scaffolded AndroidX & JVM flags")
                if (!hasAnyAppBuild) {
                    addIfMissing(
                        "app/build.gradle.kts",
                        appBuildGradleKts(safePkg, safeVer, safeCode, minSdk, targetSdk, includeLibsAar = true),
                        "Auto-scaffolded Android host consuming app/libs/golib.aar",
                    )
                }
                if (!hasAnyManifest) addIfMissing("app/src/main/AndroidManifest.xml", androidManifestXml(safeAppName), "Auto-scaffolded AndroidManifest")
                addIfMissing(
                    "app/src/main/java/$pkgDir/MainActivity.kt",
                    goHostActivityKt(safePkg, safeAppName),
                    "Auto-scaffolded Go AAR host Activity",
                )
                addIfMissing("app/proguard-rules.pro", proguardRules(), "Auto-scaffolded R8/ProGuard keep rules")
            }

            ProjectType.CSHARP_UNITY -> if (!isUnityProject(project)) {
                val safeCsprojName = safeAppName.replace(Regex("[^A-Za-z0-9_]"), "").ifBlank { "ApkForgeNetApp" }
                if (project.files.none { it.path.endsWith(".csproj", true) }) {
                    addIfMissing(
                        "$safeCsprojName.csproj",
                        dotnetCsproj(safePkg, safeVer, safeCode, minSdk),
                        "Auto-scaffolded net8.0-android .csproj",
                    )
                }
                if (!hasAnyManifest) addIfMissing("AndroidManifest.xml", dotnetManifestXml(safePkg, safeAppName), "Auto-scaffolded .NET AndroidManifest.xml")
                if (project.files.none { it.path.endsWith("MainActivity.cs", true) || it.path.endsWith("MauiProgram.cs", true) }) {
                    addIfMissing("MainActivity.cs", dotnetMainActivityCs(safeCsprojName, safeAppName), "Auto-scaffolded .NET Android launcher Activity")
                }
            }

            ProjectType.PYTHON -> {
                if (existingPaths.none { it == "main.py" || it.endsWith("/main.py") }) {
                    addIfMissing("main.py", pythonKivyMain(safeAppName), "Auto-scaffolded Kivy Android entrypoint")
                }
                if (existingPaths.none { it == "requirements.txt" || it.endsWith("/requirements.txt") }) {
                    addIfMissing("requirements.txt", "kivy\n", "Auto-scaffolded requirements.txt")
                }
                if (existingPaths.none { it == "buildozer.spec" || it.endsWith("/buildozer.spec") }) {
                    addIfMissing(
                        "buildozer.spec",
                        pythonBuildozerSpec(safeAppName, safePkg, safeVer, minSdk, targetSdk, abiCsv),
                        "Auto-scaffolded Buildozer spec with ABIs & SDK license auto-accept",
                    )
                }
            }

            else -> Unit
        }

        val merged = (project.files + additions).sortedBy { it.path }
        val updatedProject = project.copy(
            files = merged,
            autoCreatedCount = project.autoCreatedCount + additions.size,
        )
        val summary = if (additions.isEmpty()) {
            "All required host/build files are already present for ${project.projectType.label}."
        } else {
            "Scaffolded ${additions.size} file(s) for ${project.projectType.label}: ${additions.take(4).joinToString { it.displayName }}" +
                if (additions.size > 4) " +${additions.size - 4} more" else ""
        }
        return ScaffoldResult(updatedProject, additions.map { it.path }, summary)
    }

    fun detectRustLibName(project: ScannedProject): String {
        val cargo = project.files.firstOrNull { it.path.endsWith("Cargo.toml", true) }?.textContent().orEmpty()
        val libMatch = Regex("""(?ms)\[lib\].*?name\s*=\s*"([^"]+)"""").find(cargo)?.groupValues?.get(1)
        val pkgMatch = Regex("""(?m)^\s*name\s*=\s*"([^"]+)"""").find(cargo)?.groupValues?.get(1)
        return (libMatch ?: pkgMatch ?: project.detectedAppName)
            .lowercase()
            .replace('-', '_')
            .replace(Regex("[^a-z0-9_]"), "")
            .ifBlank { "native_rust" }
    }

    fun detectCppLibName(project: ScannedProject): String {
        val cmake = project.files.firstOrNull { it.path.endsWith("CMakeLists.txt", true) }?.textContent().orEmpty()
        val match = Regex("""add_library\s*\(\s*([A-Za-z0-9_]+)\s+SHARED""", RegexOption.IGNORE_CASE)
            .find(cmake)?.groupValues?.get(1)
        return (match ?: "native_cpp").replace(Regex("[^A-Za-z0-9_]"), "").ifBlank { "native_cpp" }
    }

    private fun sanitizePackage(raw: String): String {
        val parts = raw.lowercase().split('.').map { p ->
            p.replace(Regex("[^a-z0-9_]"), "").ifBlank { "app" }
        }.filter { it.isNotBlank() }
        return if (parts.size >= 2) parts.joinToString(".") else "com.apkforge.${parts.firstOrNull() ?: "app"}"
    }

    private fun settingsGradleKts(appName: String): String = """
pluginManagement {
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
""".trimStart()

    private fun rootBuildGradleKts(includeCompose: Boolean): String = buildString {
        appendLine("plugins {")
        appendLine("""    id("com.android.application") version "8.7.2" apply false""")
        appendLine("""    id("org.jetbrains.kotlin.android") version "2.0.21" apply false""")
        if (includeCompose) {
            appendLine("""    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21" apply false""")
        }
        appendLine("}")
    }

    private fun gradleProperties(): String = """
org.gradle.jvmargs=-Xmx4096m -Dfile.encoding=UTF-8
org.gradle.parallel=true
org.gradle.caching=true
android.useAndroidX=true
android.nonTransitiveRClass=true
kotlin.code.style=official
""".trimStart()

    private fun appBuildGradleKts(
        pkg: String,
        versionName: String,
        versionCode: Int,
        minSdk: Int,
        targetSdk: Int,
        includeCompose: Boolean = false,
        includeCmake: Boolean = false,
        includeLibsAar: Boolean = false,
        ndkVersion: String = "26.3.11579264",
    ): String = buildString {
        appendLine("import java.util.Properties")
        appendLine()
        appendLine("plugins {")
        appendLine("""    id("com.android.application")""")
        appendLine("""    id("org.jetbrains.kotlin.android")""")
        if (includeCompose) {
            appendLine("""    id("org.jetbrains.kotlin.plugin.compose")""")
        }
        appendLine("}")
        appendLine()
        appendLine("val keyProps = Properties().apply {")
        appendLine("""    val kp = rootProject.file("key.properties")""")
        appendLine("""    if (kp.exists()) kp.inputStream().use { load(it) }""")
        appendLine("}")
        appendLine()
        appendLine("android {")
        appendLine("""    namespace = "$pkg"""")
        appendLine("    compileSdk = ${targetSdk.coerceAtLeast(35)}")
        if (includeCmake || ndkVersion.isNotBlank()) {
            appendLine("""    ndkVersion = "$ndkVersion"""")
        }
        appendLine()
        appendLine("    defaultConfig {")
        appendLine("""        applicationId = "$pkg"""")
        appendLine("        minSdk = ${minSdk.coerceIn(21, 35)}")
        appendLine("        targetSdk = ${targetSdk.coerceAtLeast(34)}")
        appendLine("        versionCode = $versionCode")
        appendLine("""        versionName = "$versionName"""")
        appendLine("        ndk {")
        appendLine("""            abiFilters += (project.findProperty("apkforge.abis") as String? ?: "arm64-v8a,armeabi-v7a").split(",").map { it.trim() }.filter { it.isNotEmpty() }""")
        appendLine("        }")
        if (includeCmake) {
            appendLine("        externalNativeBuild {")
            appendLine("            cmake {")
            appendLine("""                cppFlags += listOf("-std=c++17", "-O2")""")
            appendLine("""                arguments += listOf("-DANDROID_STL=c++_shared", "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384")""")
            appendLine("            }")
            appendLine("        }")
        }
        appendLine("    }")
        appendLine()
        appendLine("    signingConfigs {")
        appendLine("""        create("release") {""")
        appendLine("""            val ksPath = System.getenv("APKFORGE_KEYSTORE_PATH") ?: keyProps.getProperty("storeFile")""")
        appendLine("""            if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {""")
        appendLine("""                storeFile = file(ksPath)""")
        appendLine("""                storePassword = System.getenv("KEYSTORE_PASSWORD") ?: keyProps.getProperty("storePassword") ?: "" """)
        appendLine("""                keyAlias = System.getenv("KEY_ALIAS") ?: keyProps.getProperty("keyAlias") ?: "" """)
        appendLine("""                keyPassword = System.getenv("KEY_PASSWORD") ?: keyProps.getProperty("keyPassword") ?: storePassword""")
        appendLine("            }")
        appendLine("        }")
        appendLine("    }")
        appendLine()
        appendLine("    buildTypes {")
        appendLine("""        release {""")
        appendLine("""            isMinifyEnabled = (project.findProperty("apkforge.minify") as String? ?: "false").toBoolean()""")
        appendLine("""            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")""")
        appendLine("""            val ksPath = System.getenv("APKFORGE_KEYSTORE_PATH") ?: keyProps.getProperty("storeFile")""")
        appendLine("""            signingConfig = if (!ksPath.isNullOrBlank() && file(ksPath).exists()) signingConfigs.getByName("release") else signingConfigs.getByName("debug")""")
        appendLine("        }")
        appendLine("    }")
        if (includeCmake) {
            appendLine()
            appendLine("    externalNativeBuild {")
            appendLine("        cmake {")
            appendLine("""            path = file("../CMakeLists.txt")""")
            appendLine("""            version = "3.22.1"""")
            appendLine("        }")
            appendLine("    }")
        }
        appendLine()
        appendLine("    packaging {")
        appendLine("        jniLibs {")
        appendLine("            useLegacyPackaging = false")
        appendLine("        }")
        appendLine("    }")
        appendLine()
        appendLine("    compileOptions {")
        appendLine("        sourceCompatibility = JavaVersion.VERSION_17")
        appendLine("        targetCompatibility = JavaVersion.VERSION_17")
        appendLine("    }")
        appendLine("    kotlinOptions {")
        appendLine("""        jvmTarget = "17"""")
        appendLine("    }")
        if (includeCompose) {
            appendLine("    buildFeatures {")
            appendLine("        compose = true")
            appendLine("    }")
        }
        appendLine("}")
        appendLine()
        appendLine("dependencies {")
        if (includeLibsAar) {
            appendLine("""    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar", "*.jar"))))""")
        }
        appendLine("""    implementation("androidx.core:core-ktx:1.15.0")""")
        appendLine("""    implementation("androidx.appcompat:appcompat:1.7.0")""")
        if (includeCompose) {
            appendLine("""    implementation(platform("androidx.compose:compose-bom:2024.10.01"))""")
            appendLine("""    implementation("androidx.activity:activity-compose:1.9.3")""")
            appendLine("""    implementation("androidx.compose.material3:material3")""")
            appendLine("""    implementation("androidx.compose.ui:ui-tooling-preview")""")
            appendLine("""    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")""")
        }
        appendLine("}")
    }

    private fun composeStarterActivityKt(pkg: String, appName: String): String = """package $pkg

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                Scaffold { innerPadding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "${appName.replace("\"", "")}",
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Text(
                            text = "Built with Jetpack Compose Cloud CI",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        }
    }
}
"""

    private fun androidManifestXml(appName: String): String {
        val esc = appName.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;")
        return """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.INTERNET" />
    <application
        android:allowBackup="true"
        android:label="$esc"
        android:supportsRtl="true"
        android:theme="@style/Theme.AppCompat.DayNight.NoActionBar">
        <activity
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
"""
    }

    private fun nativeHostActivityKt(pkg: String, appName: String, tech: String, libName: String): String = """package $pkg

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private var nativeStatus: String = "Loaded lib$libName.so"

    init {
        try {
            System.loadLibrary("$libName")
        } catch (t: Throwable) {
            nativeStatus = "Load warning: ${'$'}{t.message}"
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }
        root.addView(TextView(this).apply {
            text = "${appName.replace("\"", "")}"
            textSize = 24f
        })
        root.addView(TextView(this).apply {
            text = "$tech · ${'$'}nativeStatus"
            textSize = 14f
            setPadding(0, 16, 0, 0)
        })
        setContentView(root)
    }
}
"""

    private fun goHostActivityKt(pkg: String, appName: String): String = """package $pkg

import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }
        root.addView(TextView(this).apply {
            text = "${appName.replace("\"", "")}"
            textSize = 24f
        })
        root.addView(TextView(this).apply {
            text = "Go gomobile AAR host ready (app/libs/golib.aar)"
            textSize = 14f
            setPadding(0, 16, 0, 0)
        })
        setContentView(root)
    }
}
"""

    private fun proguardRules(): String = """
# ApkForge default R8/ProGuard keep rules
-keepattributes *Annotation*,Signature,SourceFile,LineNumberTable
-keep class * extends androidx.appcompat.app.AppCompatActivity { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
""".trimStart()

    private fun rustCargoToml(libName: String, versionName: String): String = """
[package]
name = "$libName"
version = "$versionName"
edition = "2021"

[lib]
name = "$libName"
crate-type = ["cdylib", "rlib"]

[dependencies]
""".trimStart()

    private fun cppCMakeLists(libName: String, sourceRelPath: String): String = """
cmake_minimum_required(VERSION 3.22.1)
project("$libName")

add_library($libName SHARED
    $sourceRelPath
)

target_include_directories($libName PRIVATE
    ${'$'}{CMAKE_CURRENT_SOURCE_DIR}
    ${'$'}{CMAKE_CURRENT_SOURCE_DIR}/src/main/cpp
)

target_link_options($libName PRIVATE "-Wl,-z,max-page-size=16384")

find_library(log-lib log)
target_link_libraries($libName ${'$'}{log-lib})
""".trimStart()

    private fun goMod(modName: String): String = """
module $modName

go 1.23
""".trimStart()

    private fun goSampleSource(): String = """
package golib

// Greeting returns a simple message callable from Android via gomobile bind.
func Greeting(name string) string {
    if name == "" {
        name = "Android"
    }
    return "Hello from Go gomobile, " + name + "!"
}
""".trimStart()

    private fun dotnetCsproj(pkg: String, versionName: String, versionCode: Int, minSdk: Int): String = """
<Project Sdk="Microsoft.NET.Sdk">
  <PropertyGroup>
    <TargetFramework>net8.0-android</TargetFramework>
    <SupportedOSPlatformVersion>${minSdk.coerceIn(21, 35)}.0</SupportedOSPlatformVersion>
    <OutputType>Exe</OutputType>
    <Nullable>enable</Nullable>
    <ImplicitUsings>enable</ImplicitUsings>
    <ApplicationId>$pkg</ApplicationId>
    <ApplicationVersion>$versionCode</ApplicationVersion>
    <ApplicationDisplayVersion>$versionName</ApplicationDisplayVersion>
    <AndroidPackageFormat>apk</AndroidPackageFormat>
    <AndroidEnableMultiDex>true</AndroidEnableMultiDex>
    <RuntimeIdentifiers>android-arm64;android-arm</RuntimeIdentifiers>
  </PropertyGroup>
</Project>
""".trimStart()

    private fun dotnetManifestXml(pkg: String, appName: String): String = """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="$pkg">
  <uses-permission android:name="android.permission.INTERNET" />
  <application android:allowBackup="true" android:label="${appName.replace("&", "&amp;")}" />
</manifest>
"""

    private fun dotnetMainActivityCs(ns: String, appName: String): String = """using Android.App;
using Android.OS;
using Android.Widget;

namespace $ns;

[Activity(Label = "${appName.replace("\"", "")}", MainLauncher = true)]
public class MainActivity : Activity
{
    protected override void OnCreate(Bundle? savedInstanceState)
    {
        base.OnCreate(savedInstanceState);
        var tv = new TextView(this)
        {
            Text = "${appName.replace("\"", "")} (.NET 8 Android)",
            TextSize = 22f
        };
        tv.SetPadding(48, 96, 48, 48);
        SetContentView(tv);
    }
}
"""

    private fun pythonKivyMain(appName: String): String = """from kivy.app import App
from kivy.uix.label import Label


class MainApp(App):
    def build(self):
        return Label(text="${appName.replace("\"", "")}\\nBuilt with Buildozer Cloud CI")


if __name__ == "__main__":
    MainApp().run()
"""

    private fun pythonBuildozerSpec(
        appName: String,
        safePkg: String,
        versionName: String,
        minSdk: Int,
        targetSdk: Int,
        abiCsv: String,
    ): String {
        val pkgName = safePkg.substringAfterLast('.').replace(Regex("[^a-z0-9]"), "").ifBlank { "apkforgeapp" }
        val domain = safePkg.substringBeforeLast('.').ifBlank { "com.apkforge" }
        return """[app]
title = ${appName.replace("\n", " ").trim()}
package.name = $pkgName
package.domain = $domain
source.dir = .
source.include_exts = py,png,jpg,kv,atlas,json,txt
version = $versionName
requirements = python3,kivy
orientation = portrait
fullscreen = 0
android.api = ${targetSdk.coerceAtLeast(34)}
android.minapi = ${minSdk.coerceIn(21, 35)}
android.archs = $abiCsv
android.accept_sdk_license = True

[buildozer]
log_level = 2
warn_on_root = 1
"""
    }

    private fun flutterPubspec(appName: String, versionName: String, versionCode: Int): String {
        val pkgName = appName.lowercase().replace(Regex("[^a-z0-9_]"), "_").trim('_').ifBlank { "apkforge_flutter" }
        return """
name: $pkgName
description: Built by ApkForge Cloud Studio
publish_to: 'none'
version: $versionName+$versionCode

environment:
  sdk: '>=3.3.0 <4.0.0'

dependencies:
  flutter:
    sdk: flutter
  cupertino_icons: ^1.0.8

dev_dependencies:
  flutter_test:
    sdk: flutter
  flutter_lints: ^4.0.0

flutter:
  uses-material-design: true
""".trimStart()
    }

    private fun flutterMainDart(appName: String): String = """
import 'package:flutter/material.dart';

void main() => runApp(const ApkForgeFlutterApp());

class ApkForgeFlutterApp extends StatelessWidget {
  const ApkForgeFlutterApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: '${appName.replace("'", "")}',
      theme: ThemeData(colorSchemeSeed: Colors.teal, useMaterial3: true),
      home: Scaffold(
        appBar: AppBar(title: const Text('${appName.replace("'", "")}')),
        body: const Center(
          child: Text('Compiled with Flutter AOT Cloud Build!'),
        ),
      ),
    );
  }
}
""".trimStart()

    private fun flutterAnalysisOptions(): String = "include: package:flutter_lints/flutter.yaml\n"

    private fun flutterKeyPropertiesTemplate(): String = """
# Auto-populated during GitHub Actions release build when Secrets are configured:
#   KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD
storePassword=CHANGE_ME
keyPassword=CHANGE_ME
keyAlias=CHANGE_ME
storeFile=release.jks
""".trimStart()
}
