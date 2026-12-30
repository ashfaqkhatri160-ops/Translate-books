package com.example.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Orchestrates the complete One-Click ZIP -> Real Signed APK build pipeline:
 *   1. Auto-fix & generate missing files
 *   2. Patch compiled AndroidManifest.xml (AXML)
 *   3. Patch compiled resources.arsc (app_name + package name)
 *   4. Resize & inject custom app launcher icons across mdpi..xxxhdpi
 *   5. Bundle compiled Dalvik classes.dex + user web/companion assets
 *   6. ZipAlign (4-byte/4KB) + Sign with APK Signature Scheme v1 & v2
 *   7. Verify output APK & export repaired Android project ZIP
 */
object ApkForgeBuilder {

    private const val BASE_APK_ASSET = "apk_engine/base_runtime.apk"
    private const val BASE_DEX_ASSET = "apk_engine/classes.dex"

    private val ICON_SPECS = listOf(
        "res/mipmap-mdpi-v4/ic_launcher.png" to 48,
        "res/mipmap-hdpi-v4/ic_launcher.png" to 72,
        "res/mipmap-xhdpi-v4/ic_launcher.png" to 96,
        "res/mipmap-xxhdpi-v4/ic_launcher.png" to 144,
        "res/mipmap-xxxhdpi-v4/ic_launcher.png" to 192,
    )

    fun buildsDir(context: Context): File = File(context.filesDir, "builds").apply { mkdirs() }
    fun exportsDir(context: Context): File = File(context.filesDir, "exports").apply { mkdirs() }

    fun buildApk(
        context: Context,
        project: ScannedProject,
        options: BuildConfigOptions,
        credentials: SigningCredentials,
        customGradleJvmArgs: String = "-Xmx2048m -Dfile.encoding=UTF-8",
        customProguardRules: String = "",
        onProgress: (stepIndex: Int, totalSteps: Int, log: BuildLogEntry) -> Unit = { _, _, _ -> },
    ): Pair<ScannedProject, ApkBuildResult> {
        val start = System.currentTimeMillis()
        val logs = mutableListOf<BuildLogEntry>()
        val totalSteps = 8

        fun emit(step: Int, stage: String, msg: String, warn: Boolean = false, err: Boolean = false) {
            val entry = BuildLogEntry(stage = stage, message = msg, isWarning = warn, isError = err)
            logs.add(entry)
            onProgress(step, totalSteps, entry)
        }

        return try {
            emit(1, "INSPECT", "Scanning ${project.files.size} files (${project.projectType.label})...")

            val repairedProject = if (options.autoFixEnabled) {
                emit(2, "AUTO-FIX", "Running missing-file generator & automatic error resolution...")
                AutoFixEngine.inspectAndRepair(
                    project = project,
                    appName = options.appName,
                    packageName = options.packageName,
                    versionName = options.versionName,
                    versionCode = options.versionCode,
                    minSdk = options.minSdk,
                    targetSdk = options.targetSdk,
                    customGradleJvmArgs = customGradleJvmArgs,
                    customProguardRules = customProguardRules,
                )
            } else {
                project
            }

            if (repairedProject.autoCreatedCount > 0 || repairedProject.autoFixedCount > 0) {
                emit(
                    2,
                    "AUTO-FIX",
                    "Created ${repairedProject.autoCreatedCount} missing file(s) & applied ${repairedProject.autoFixedCount} automatic fix(es).",
                )
            } else {
                emit(2, "AUTO-FIX", "Project passed all validation checks cleanly.")
            }

            val safePkg = ProjectAnalyzer.sanitizePackageName(options.packageName)
            val safeFileBase = options.appName
                .lowercase()
                .replace(Regex("[^a-z0-9]+"), "_")
                .trim('_')
                .ifBlank { "apkforge_app" }
            val buildTag = UUID.randomUUID().toString().take(6)

            // 3. Load pre-compiled Android runtime engine template (prefer verified offline copy if installed)
            emit(3, "ENGINE", "Loading pre-compiled Android runtime (AXML + ARSC + Dalvik DEX)...")
            val engineDir = ToolchainManager.engineDir(context)
            val localBaseApk = File(engineDir, "base_runtime.apk")
            val localDex = File(engineDir, "classes.dex")
            val baseApkBytes = if (localBaseApk.exists() && localBaseApk.length() > 1024) {
                runCatching { localBaseApk.readBytes() }.getOrElse {
                    context.assets.open(BASE_APK_ASSET).use { it.readBytes() }
                }
            } else {
                context.assets.open(BASE_APK_ASSET).use { it.readBytes() }
            }
            val dexBytes = if (localDex.exists() && localDex.length() > 1024) {
                runCatching { localDex.readBytes() }.getOrElse {
                    context.assets.open(BASE_DEX_ASSET).use { it.readBytes() }
                }
            } else {
                context.assets.open(BASE_DEX_ASSET).use { it.readBytes() }
            }

            val baseEntries = LinkedHashMap<String, ApkEntryInput>()
            ZipInputStream(baseApkBytes.inputStream()).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    if (!e.isDirectory) {
                        val bytes = zis.readBytes()
                        val mustStore = e.name == "resources.arsc" || e.name.endsWith(".png")
                        baseEntries[e.name] = ApkEntryInput(e.name, bytes, stored = mustStore)
                    }
                    zis.closeEntry()
                }
            }

            // 4. Patch compiled binary AndroidManifest.xml (including any <uses-permission> declared in user source!)
            val preRes = runCatching {
                AndroidResourceCompiler.compileProjectResources(
                    project = repairedProject,
                    rPackage = safePkg,
                    appName = options.appName.ifBlank { "Forged App" },
                )
            }.getOrNull()
            val extraPerms = preRes?.manifestPermissions.orEmpty()
            emit(
                4,
                "MANIFEST",
                "Patching binary AndroidManifest.xml -> $safePkg (v${options.versionName} / ${options.versionCode})" +
                    if (extraPerms.isNotEmpty()) " + ${extraPerms.size} permission(s)" else "",
            )
            val origAxml = baseEntries["AndroidManifest.xml"]?.data
                ?: throw IllegalStateException("Engine template missing AndroidManifest.xml")
            val hasPrebuiltSo = repairedProject.files.any { f ->
                val lower = f.path.replace('\\', '/').lowercase()
                lower.endsWith(".so") && (lower.contains("/jnilibs/") || lower.contains("/lib/"))
            }
            val patchedAxml = AxmlEditor.patchManifest(
                axmlBytes = origAxml,
                newPackageName = safePkg,
                newVersionCode = options.versionCode.coerceAtLeast(1),
                newVersionName = options.versionName.ifBlank { "1.0.0" },
                newMinSdk = options.minSdk.coerceIn(21, 35),
                newTargetSdk = options.targetSdk.coerceIn(24, 36),
                extraPermissions = extraPerms,
                forceDebuggable = options.debugConsole,
                forceExtractNativeLibs = if (hasPrebuiltSo) false else null,
            )
            baseEntries["AndroidManifest.xml"] = ApkEntryInput("AndroidManifest.xml", patchedAxml, stored = false)

            // 5. Patch compiled resources.arsc
            emit(5, "RESOURCES", "Patching resources.arsc app label -> \"${options.appName}\"")
            val origArsc = baseEntries["resources.arsc"]?.data
                ?: throw IllegalStateException("Engine template missing resources.arsc")
            val patchedArsc = ArscEditor.patchResources(
                arscBytes = origArsc,
                newAppName = options.appName.ifBlank { "Forged App" },
                newPackageName = safePkg,
            )
            // resources.arsc MUST be STORED (uncompressed) & 4-byte ZipAligned for Android 11+
            baseEntries["resources.arsc"] = ApkEntryInput("resources.arsc", patchedArsc, stored = true)

            // Inject custom launcher icon across all densities (including round icon variants if present)
            if (options.customIconPngBytes != null) {
                emit(5, "ICON", "Resizing & injecting custom adaptive PNG icons (mdpi..xxxhdpi)...")
                val resizedIcons = resizeIconForAllDensities(options.customIconPngBytes)
                for ((entryPath, pngBytes) in resizedIcons) {
                    baseEntries[entryPath] = ApkEntryInput(entryPath, pngBytes, stored = true)
                    val roundPath = entryPath.replace("ic_launcher.png", "ic_launcher_round.png")
                    if (baseEntries.containsKey(roundPath)) {
                        baseEntries[roundPath] = ApkEntryInput(roundPath, pngBytes, stored = true)
                    }
                }
            }

            // 6. Real In-App Native DEX Compilation (ECJ + Dalvik DX) or Bundled v3 Offline HTTPS Runtime
            var usedNativeDex = false
            var buildModeLabel = "Offline HTTPS WebView Runtime"
            var compilerDiagnostics = ""
            var extraDexMap: Map<String, ByteArray> = emptyMap()
            val finalDexBytes: ByteArray = if (
                repairedProject.runtimeMode == ApkRuntimeMode.NATIVE_DEX_COMPILER ||
                NativeDexCompiler.canAttemptNativeCompile(repairedProject)
            ) {
                emit(6, "COMPILE", "Running FULL in-app ECJ + XML Resource Compiler + Dalvik DX (zero Termux)...")
                val stubsJar = NativeDexCompiler.ensureAndroidStubsJar(context)
                val workDir = File(context.cacheDir, "dex_build_$buildTag")
                val compileRes = try {
                    NativeDexCompiler.compileProjectToDex(
                        stubsJar = stubsJar,
                        project = repairedProject,
                        appName = options.appName,
                        packageName = safePkg,
                        versionName = options.versionName,
                        minSdk = options.minSdk,
                        workDir = workDir,
                        precompiledRes = preRes,
                    )
                } finally {
                    workDir.deleteRecursively()
                }
                if (compileRes.success && compileRes.dexBytes != null) {
                    usedNativeDex = true
                    extraDexMap = compileRes.extraDexEntries
                    buildModeLabel = if (extraDexMap.isNotEmpty()) {
                        "Full Multi-DEX Native (${1 + extraDexMap.size} DEX)"
                    } else {
                        "Native Dalvik DEX (ECJ+DX)"
                    }
                    compilerDiagnostics = compileRes.compilerLog
                    val detailParts = buildList {
                        add("${compileRes.compiledClassCount} class(es)")
                        if (compileRes.compiledLayoutCount > 0) add("${compileRes.compiledLayoutCount} XML layout(s)")
                        if (compileRes.bundledJarCount > 0) add("${compileRes.bundledJarCount} JAR(s)")
                        if (extraDexMap.isNotEmpty()) add("${1 + extraDexMap.size} DEX")
                        add("launcher=${compileRes.launcherClassName}")
                    }
                    emit(
                        6,
                        "DEX",
                        "COMPILED REAL native classes.dex (${formatBytes(compileRes.dexBytes.size.toLong())}) · ${detailParts.joinToString(" · ")}",
                    )
                    compileRes.dexBytes
                } else {
                    buildModeLabel = "Source Studio Fallback"
                    compilerDiagnostics = buildString {
                        if (compileRes.errorSummary.isNotBlank()) appendLine(compileRes.errorSummary)
                        if (compileRes.compilerLog.isNotBlank()) appendLine(compileRes.compilerLog.take(1200))
                    }.trim()
                    emit(
                        6,
                        "FALLBACK",
                        "Native compile skipped (${compileRes.errorSummary.ifBlank { "external dependencies" }}); packaging interactive Source Studio APK.",
                        warn = true,
                    )
                    dexBytes
                }
            } else {
                buildModeLabel = when (repairedProject.runtimeMode) {
                    ApkRuntimeMode.DIRECT_EXECUTABLE -> "Offline HTTPS WebView Runtime"
                    ApkRuntimeMode.TRANSPILER_LIVE -> "Live Transpiled Runner"
                    else -> "Source Studio APK"
                }
                dexBytes
            }

            baseEntries["classes.dex"] = ApkEntryInput("classes.dex", finalDexBytes, stored = false)
            for ((dexName, bytes) in extraDexMap) {
                baseEntries[dexName] = ApkEntryInput(dexName, bytes, stored = false)
            }

            // Bundle any prebuilt native .so libraries (stored uncompressed & 16 KB page-aligned by ApkSignerEngine!)
            var bundledSoCount = 0
            val validAbis = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            for (f in repairedProject.files) {
                if (f.extension != "so") continue
                val norm = f.path.replace('\\', '/').trimStart('/')
                if (norm.contains("..")) continue
                val parts = norm.split('/')
                val abiIdx = parts.indexOfFirst { it.lowercase() in validAbis }
                if (abiIdx >= 0 && abiIdx + 1 < parts.size) {
                    val abi = parts[abiIdx].lowercase()
                    val soName = parts.last()
                    val libPath = "lib/$abi/$soName"
                    if (!baseEntries.containsKey(libPath)) {
                        baseEntries[libPath] = ApkEntryInput(libPath, f.content, stored = true)
                        bundledSoCount++
                    }
                }
            }
            if (bundledSoCount > 0) {
                emit(6, "NATIVE", "Packed $bundledSoCount prebuilt .so native library(s) with 16 KB alignment.")
            }

            if (usedNativeDex) {
                // Bundle user assets/, res/drawable/*, and res/raw/* directly so ApkForgeInflater & ApkForgeResources load real files!
                for (f in repairedProject.files) {
                    val normPath = f.path.replace('\\', '/').trimStart('/')
                    if (normPath.contains("..")) continue
                    val lower = normPath.lowercase()
                    val assetsIdx = lower.indexOf("/assets/")
                    val resIdx = lower.indexOf("/res/")
                    val rel = when {
                        assetsIdx >= 0 -> normPath.substring(assetsIdx + 1)
                        lower.startsWith("assets/") -> normPath
                        resIdx >= 0 || lower.startsWith("res/") -> {
                            val resRel = if (resIdx >= 0) normPath.substring(resIdx + 5) else normPath.substring(4)
                            val folder = resRel.substringBefore('/').lowercase()
                            val fileName = resRel.substringAfterLast('/')
                            val baseName = fileName.substringBeforeLast('.').lowercase().replace(Regex("[^a-z0-9_]"), "_").trim('_')
                            val ext = f.extension
                            when {
                                (folder == "drawable" || folder.startsWith("drawable-")) &&
                                    ext in setOf("png", "jpg", "jpeg", "webp") && baseName.isNotBlank() ->
                                    "assets/res_drawable/$baseName.$ext"
                                folder == "raw" && baseName.isNotBlank() ->
                                    "assets/res_raw/$fileName"
                                else -> null
                            }
                        }
                        else -> null
                    }
                    if (rel != null && !baseEntries.containsKey(rel)) {
                        baseEntries[rel] = ApkEntryInput(
                            name = rel,
                            data = f.content,
                            stored = f.extension in setOf("png", "jpg", "jpeg", "webp", "mp3", "mp4", "ogg", "wav"),
                        )
                    }
                }
                emit(6, "PACKAGE", "Packed ${baseEntries.size} entries with freshly compiled native DEX (zero WebView wrapper)!")
            } else {
                val entryPointRel = if (repairedProject.runtimeMode != ApkRuntimeMode.DIRECT_EXECUTABLE) {
                    emit(6, "TRANSPILE", "Running UniversalTranspiler for ${repairedProject.primaryLanguage} (${repairedProject.runtimeMode.label})...")
                    val appHtml = UniversalTranspiler.buildRunnableAppHtml(
                        project = repairedProject,
                        appName = options.appName,
                        packageName = safePkg,
                        versionName = options.versionName,
                        accentHex = options.accentColorHex,
                        bgHex = options.bgColorHex,
                    )
                    baseEntries["assets/www/index.html"] = ApkEntryInput(
                        "assets/www/index.html",
                        appHtml.toByteArray(Charsets.UTF_8),
                        stored = false,
                    )
                    // Also bundle original static files (images/css/js/data) inside assets/www/
                    for (f in repairedProject.files) {
                        val normPath = f.path.replace('\\', '/').trimStart('/')
                        if (normPath.contains("..")) continue
                        val assetPath = "assets/www/$normPath"
                        if (assetPath != "assets/www/index.html") {
                            baseEntries[assetPath] = ApkEntryInput(
                                name = assetPath,
                                data = f.content,
                                stored = f.extension in setOf("png", "jpg", "jpeg", "webp", "mp3", "mp4", "ogg", "wav"),
                            )
                        }
                    }
                    "www/index.html"
                } else {
                    for (f in repairedProject.files) {
                        val normPath = f.path.replace('\\', '/').trimStart('/')
                        if (normPath.contains("..")) continue
                        val assetPath = "assets/www/$normPath"
                        baseEntries[assetPath] = ApkEntryInput(
                            name = assetPath,
                            data = f.content,
                            stored = f.extension in setOf("png", "jpg", "jpeg", "webp", "mp3", "mp4", "ogg", "wav"),
                        )
                    }
                    "www/${repairedProject.detectedEntryPoint.replace('\\', '/').trimStart('/')}"
                }

                val configJson = JSONObject().apply {
                    put("appName", options.appName)
                    put("packageName", safePkg)
                    put("entryPoint", entryPointRel)
                    put("enableJs", options.enableJs)
                    put("enableDomStorage", options.enableDomStorage)
                    put("allowZoom", options.allowZoom)
                    put("fullscreen", options.fullscreen)
                    put("showSplash", options.showSplash)
                    put("debugConsole", options.debugConsole)
                    put("confirmExit", options.confirmExit)
                    put("orientation", options.orientation)
                    put("bgColor", options.bgColorHex)
                    put("accentColor", options.accentColorHex)
                }.toString(2)
                baseEntries["assets/apkforge_config.json"] = ApkEntryInput(
                    "assets/apkforge_config.json",
                    configJson.toByteArray(Charsets.UTF_8),
                    stored = false,
                )

                emit(6, "PACKAGE", "Packed ${baseEntries.size} entries including classes.dex & app assets.")
            }

            // 7. ZipAlign + Sign with v1 JAR + v2 APK Signature Scheme
            emit(7, "SIGN", "Aligning (4-byte/4KB) & signing with alias '${credentials.alias}' (v1 + v2)...")
            val apkFile = File(buildsDir(context), "${safeFileBase}_v${options.versionCode}_$buildTag.apk")
            ApkSignerEngine.buildAndSignApk(
                entries = baseEntries.values.toList(),
                credentials = credentials,
                outputFile = apkFile,
            )

            // Also save repaired project ZIP for export
            val repairedZipFile = File(exportsDir(context), "${safeFileBase}_repaired_project_$buildTag.zip")
            ApkSignerEngine.writeStandardZip(
                entries = repairedProject.files.map { it.path to it.content },
                outputFile = repairedZipFile,
            )

            // 8. Self-verify generated APK (structure + real cryptographic v2 digest & RSA check)
            emit(8, "VERIFY", "Verifying APK integrity, DEX magic, ZipAlign & v2 cryptographic signature...")
            val report = ApkInspector.inspect(apkFile)
            val duration = System.currentTimeMillis() - start
            val cryptoOk = report.hasV2Signature && report.v2SignatureValid && report.dexMagicValid && report.hasManifest

            if (!cryptoOk || !report.hasV1Signature || !report.isZipAligned) {
                emit(8, "VERIFY", "Verification warnings: ${report.warnings.joinToString()}", warn = true)
            } else {
                emit(
                    8,
                    "DONE",
                    "CRYPTO-VERIFIED REAL APK (${formatBytes(apkFile.length())}) · $buildModeLabel · v1+v2 ✓ · ZipAligned ✓ in ${duration}ms!",
                )
            }

            repairedProject to ApkBuildResult(
                success = cryptoOk,
                apkPath = apkFile.absolutePath,
                repairedZipPath = repairedZipFile.absolutePath,
                appName = options.appName,
                packageName = safePkg,
                versionName = options.versionName,
                versionCode = options.versionCode,
                apkSizeBytes = apkFile.length(),
                durationMs = duration,
                keystoreAlias = credentials.alias,
                certSha256 = credentials.sha256Fingerprint,
                issuesFound = repairedProject.issues.size,
                issuesFixed = repairedProject.resolvedCount,
                filesAutoCreated = repairedProject.autoCreatedCount,
                signatureScheme = buildString {
                    if (report.hasV1Signature) append("v1")
                    if (report.hasV1Signature && report.hasV2Signature) append(" + ")
                    if (report.hasV2Signature) append("v2")
                }.ifBlank { "Unsigned" },
                isZipAligned = report.isZipAligned,
                logs = logs,
                errorMessage = if (cryptoOk) null else report.warnings.joinToString("; "),
                buildModeLabel = buildModeLabel,
                compilerDiagnostics = compilerDiagnostics,
            )
        } catch (e: Exception) {
            val duration = System.currentTimeMillis() - start
            emit(totalSteps, "ERROR", e.message ?: "Unexpected build failure.", err = true)
            project to ApkBuildResult(
                success = false,
                apkPath = "",
                repairedZipPath = "",
                appName = options.appName,
                packageName = options.packageName,
                versionName = options.versionName,
                versionCode = options.versionCode,
                apkSizeBytes = 0L,
                durationMs = duration,
                keystoreAlias = credentials.alias,
                certSha256 = credentials.sha256Fingerprint,
                issuesFound = project.issues.size,
                issuesFixed = project.resolvedCount,
                filesAutoCreated = project.autoCreatedCount,
                signatureScheme = "Failed",
                isZipAligned = false,
                logs = logs,
                errorMessage = e.message ?: "Build failed.",
            )
        }
    }

    private fun resizeIconForAllDensities(rawBytes: ByteArray): List<Pair<String, ByteArray>> {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return emptyList()

        // Downsample giant photos safely before allocating full ARGB bitmap
        var sample = 1
        while (bounds.outWidth / sample > 1024 && bounds.outHeight / sample > 1024) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val src = runCatching { BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, opts) }.getOrNull()
            ?: return emptyList()
        val cropSize = minOf(src.width, src.height)
        if (cropSize <= 0) {
            src.recycle()
            return emptyList()
        }
        val x = (src.width - cropSize) / 2
        val y = (src.height - cropSize) / 2
        val square = Bitmap.createBitmap(src, x, y, cropSize, cropSize)

        return ICON_SPECS.map { (path, size) ->
            val scaled = Bitmap.createScaledBitmap(square, size, size, true)
            val bos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.PNG, 100, bos)
            if (scaled != square) scaled.recycle()
            path to bos.toByteArray()
        }.also {
            if (square != src) square.recycle()
            src.recycle()
        }
    }

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "%.1f KB".format(bytes / 1024.0)
        else -> "%.2f MB".format(bytes / (1024.0 * 1024.0))
    }
}
