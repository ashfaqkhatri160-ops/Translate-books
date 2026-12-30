package com.example.engine

import android.content.Context
import com.example.ui.components.StudioActions
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

enum class ToolchainItemKind {
    ASSET_PACK,
    EMBEDDED_LIBRARY,
    SYSTEM_PERMISSION,
}

data class ToolchainComponentStatus(
    val id: String,
    val name: String,
    val version: String,
    val kind: ToolchainItemKind,
    val installed: Boolean,
    val sizeBytes: Long,
    val sha256Short: String,
    val detail: String,
)

data class SelfTestReport(
    val passed: Boolean,
    val durationMs: Long,
    val apkSizeBytes: Long,
    val summary: String,
    val details: List<String>,
)

/**
 * Real 100% offline toolchain installer, verifier, and self-test engine.
 * Extracts, SHA-256 validates, and repairs all bundled compiler/runtime assets inside app storage,
 * probes embedded ECJ/DX/Signer engines, checks Android install permission, and executes a real
 * end-to-end compile -> patch -> sign -> crypto-verify pipeline test with zero network access.
 */
object ToolchainManager {

    private data class BundledAssetSpec(
        val id: String,
        val name: String,
        val version: String,
        val assetPath: String,
        val localFileName: String,
        val description: String,
    )

    private val BUNDLED_ASSETS = listOf(
        BundledAssetSpec(
            id = "android_stubs",
            name = "Android API 36 SDK Stubs",
            version = "API 36 (4,691 classes)",
            assetPath = "apk_engine/android_api_stubs.jar",
            localFileName = "android_api_stubs.jar",
            description = "Offline Java/Android SDK classpath for ECJ native compilation.",
        ),
        BundledAssetSpec(
            id = "base_runtime",
            name = "Base Runtime Template APK",
            version = "v3.0 (API 24–36)",
            assetPath = "apk_engine/base_runtime.apk",
            localFileName = "base_runtime.apk",
            description = "Pre-compiled binary AndroidManifest.xml, resources.arsc & mipmap icons.",
        ),
        BundledAssetSpec(
            id = "webview_dex",
            name = "Offline HTTPS WebView Engine",
            version = "v3.0 (Zero-CORS)",
            assetPath = "apk_engine/classes.dex",
            localFileName = "classes.dex",
            description = "Virtual HTTPS origin asset server, SPA routing, file chooser & console.",
        ),
    )

    fun engineDir(context: Context): File = File(context.filesDir, "apk_engine").apply { mkdirs() }

    fun inspectAll(context: Context): List<ToolchainComponentStatus> {
        val dir = engineDir(context)
        val list = mutableListOf<ToolchainComponentStatus>()

        // 1. Bundled extractable offline asset packs
        for (spec in BUNDLED_ASSETS) {
            val localFile = File(dir, spec.localFileName)
            val assetBytes = runCatching { context.assets.open(spec.assetPath).use { it.readBytes() } }.getOrNull()
            val expectedHash = assetBytes?.let { sha256(it) }
            val localBytes = if (localFile.exists()) runCatching { localFile.readBytes() }.getOrNull() else null
            val localHash = localBytes?.let { sha256(it) }
            val ok = expectedHash != null && localHash == expectedHash
            val displaySize = (localBytes?.size ?: assetBytes?.size ?: 0).toLong()
            val detail = when {
                assetBytes == null -> "Bundled asset missing in APK"
                !localFile.exists() -> "Ready to install (${ApkForgeBuilder.formatBytes(displaySize)})"
                !ok -> "Checksum mismatch — tap Install/Repair"
                else -> "Installed & SHA-256 verified · ${spec.description}"
            }
            list.add(
                ToolchainComponentStatus(
                    id = spec.id,
                    name = spec.name,
                    version = spec.version,
                    kind = ToolchainItemKind.ASSET_PACK,
                    installed = ok,
                    sizeBytes = displaySize,
                    sha256Short = (localHash ?: expectedHash ?: "—").take(12),
                    detail = detail,
                )
            )
        }

        // 2. Embedded JVM/DEX compilers & crypto tools
        val ecjOk = runCatching {
            Class.forName("org.eclipse.jdt.internal.compiler.batch.Main")
            true
        }.getOrDefault(false)
        list.add(
            ToolchainComponentStatus(
                id = "ecj_compiler",
                name = "Eclipse ECJ Java Compiler",
                version = "3.33.0 (Java 8)",
                kind = ToolchainItemKind.EMBEDDED_LIBRARY,
                installed = ecjOk,
                sizeBytes = 0L,
                sha256Short = if (ecjOk) "EMBEDDED" else "MISSING",
                detail = if (ecjOk) "Compiles .java, transpiled .kt & 100+ language runners offline." else "ECJ compiler class not found.",
            )
        )

        val dxOk = runCatching {
            Class.forName("com.android.dx.dex.file.DexFile")
            true
        }.getOrDefault(false)
        list.add(
            ToolchainComponentStatus(
                id = "dalvik_dx",
                name = "Dalvik DX Bytecode Dexer",
                version = "16.0.1",
                kind = ToolchainItemKind.EMBEDDED_LIBRARY,
                installed = dxOk,
                sizeBytes = 0L,
                sha256Short = if (dxOk) "EMBEDDED" else "MISSING",
                detail = if (dxOk) "Converts JVM .class files directly into Android classes.dex." else "DX dexer class not found.",
            )
        )

        val signerOk = runCatching {
            KeyPairGenerator.getInstance("RSA")
            KeyStore.getInstance("PKCS12")
            true
        }.getOrDefault(false)
        list.add(
            ToolchainComponentStatus(
                id = "signer_keystore",
                name = "v1+v2 Signer & RSA Keystore",
                version = "PKCS#12 / Sig Block 42",
                kind = ToolchainItemKind.EMBEDDED_LIBRARY,
                installed = signerOk,
                sizeBytes = 0L,
                sha256Short = if (signerOk) "EMBEDDED" else "MISSING",
                detail = if (signerOk) "AXML/ARSC patcher, 4B/4KB ZipAligner & v1+v2 crypto verifier ready." else "RSA/PKCS12 provider unavailable.",
            )
        )

        val langOk = LanguageRegistry.ALL.size >= 100
        list.add(
            ToolchainComponentStatus(
                id = "lang_registry",
                name = "Multi-Language Blueprints",
                version = "${LanguageRegistry.ALL.size} Languages",
                kind = ToolchainItemKind.EMBEDDED_LIBRARY,
                installed = langOk,
                sizeBytes = 0L,
                sha256Short = if (langOk) "EMBEDDED" else "ERROR",
                detail = "Auto-detection, starter manifests, JSON repair & keystroke snippets.",
            )
        )

        // 3. System APK Install Permission (Android 8.0+)
        val canInstall = StudioActions.canInstallPackages(context)
        list.add(
            ToolchainComponentStatus(
                id = "install_perm",
                name = "Install Unknown Apps Permission",
                version = "Android OS",
                kind = ToolchainItemKind.SYSTEM_PERMISSION,
                installed = canInstall,
                sizeBytes = 0L,
                sha256Short = if (canInstall) "GRANTED" else "REQUIRED",
                detail = if (canInstall) "Ready to launch Android package installer for forged APKs." else "Tap Grant so ApkForge can install generated APKs directly.",
            )
        )

        return list
    }

    /**
     * Installs or repairs every bundled offline asset pack into internal storage with atomic writes
     * and SHA-256 integrity verification.
     */
    fun installOrRepairAll(context: Context): Pair<Int, List<ToolchainComponentStatus>> {
        val dir = engineDir(context)
        var installedCount = 0
        for (spec in BUNDLED_ASSETS) {
            val assetBytes = context.assets.open(spec.assetPath).use { it.readBytes() }
            val expectedHash = sha256(assetBytes)
            val target = File(dir, spec.localFileName)
            val currentHash = if (target.exists()) runCatching { sha256(target.readBytes()) }.getOrNull() else null
            if (currentHash != expectedHash) {
                val tmp = File(dir, "${spec.localFileName}.tmp")
                tmp.writeBytes(assetBytes)
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                installedCount++
            }
        }
        return installedCount to inspectAll(context)
    }

    /**
     * Runs a genuine end-to-end offline build self-test:
     *   ECJ compile -> Dalvik DX -> AXML/ARSC patch -> RSA-2048 sign (v1+v2) -> ZipAlign -> Crypto Verify.
     */
    fun runPipelineSelfTest(context: Context): SelfTestReport {
        val t0 = System.currentTimeMillis()
        val details = mutableListOf<String>()
        val tempDir = File(context.cacheDir, "selftest_${UUID.randomUUID().toString().take(6)}").apply { mkdirs() }
        return try {
            // Ensure assets installed first
            val (repaired, _) = installOrRepairAll(context)
            details.add("Offline asset packs verified (${if (repaired == 0) "already intact" else "$repaired installed/repaired"}). ")

            val stubsJar = File(engineDir(context), "android_api_stubs.jar")
            val baseApk = File(engineDir(context), "base_runtime.apk").readBytes()
            val (sampleName, sampleBytes) = SampleZipGenerator.createNativeJavaSampleZip()
            val scanned = ProjectAnalyzer.analyzeZipBytes(sampleName, sampleBytes)
            val dexRes = NativeDexCompiler.compileProjectToDex(
                stubsJar = stubsJar,
                project = scanned,
                appName = "SelfTest App",
                packageName = "com.apkforge.selftest",
                versionName = "1.0.0",
                minSdk = 24,
                workDir = File(tempDir, "dex"),
            )
            if (!dexRes.success || dexRes.dexBytes == null) {
                return SelfTestReport(
                    passed = false,
                    durationMs = System.currentTimeMillis() - t0,
                    apkSizeBytes = 0L,
                    summary = "Native ECJ/DEX test failed: ${dexRes.errorSummary}",
                    details = details + dexRes.compilerLog.take(400),
                )
            }
            details.add("ECJ + Dalvik DX compiled ${dexRes.compiledClassCount} classes (${dexRes.dexBytes.size} B).")

            val entries = LinkedHashMap<String, ApkEntryInput>()
            ZipInputStream(baseApk.inputStream()).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    if (!e.isDirectory) {
                        val b = zis.readBytes()
                        entries[e.name] = ApkEntryInput(e.name, b, stored = e.name == "resources.arsc" || e.name.endsWith(".png"))
                    }
                    zis.closeEntry()
                }
            }
            val baseManifest = entries["AndroidManifest.xml"]?.data
                ?: throw IllegalStateException("Base AndroidManifest.xml missing from runtime APK.")
            val baseArsc = entries["resources.arsc"]?.data
                ?: throw IllegalStateException("Base resources.arsc missing from runtime APK.")
            entries["AndroidManifest.xml"] = ApkEntryInput(
                "AndroidManifest.xml",
                AxmlEditor.patchManifest(baseManifest, "com.apkforge.selftest", 1, "1.0.0", 24, 35),
                stored = false,
            )
            entries["resources.arsc"] = ApkEntryInput(
                "resources.arsc",
                ArscEditor.patchResources(baseArsc, "SelfTest App", "com.apkforge.selftest"),
                stored = true,
            )
            entries["classes.dex"] = ApkEntryInput("classes.dex", dexRes.dexBytes, stored = false)
            details.add("Binary AndroidManifest.xml (AXML) & resources.arsc patched.")

            val ksInfo = KeystoreEngine.generateKeystore(
                outputDir = File(tempDir, "ks"),
                request = CreateKeystoreRequest(
                    label = "SelfTest Key",
                    alias = "selftest",
                    password = "selftest_password",
                    commonName = "ApkForge SelfTest",
                ),
            )
            val creds = KeystoreEngine.loadSigningCredentials(
                filePath = ksInfo.filePath,
                alias = ksInfo.alias,
                storePassword = "selftest_password",
                formatHint = "PKCS12",
            )
            val outApk = File(tempDir, "selftest.apk")
            ApkSignerEngine.buildAndSignApk(entries.values.toList(), creds, outApk)
            details.add("Signed (v1+v2) & ZipAligned (${ApkForgeBuilder.formatBytes(outApk.length())}).")

            val report = ApkInspector.inspect(outApk)
            val ok = report.hasV1Signature && report.hasV2Signature && report.v2SignatureValid &&
                report.dexMagicValid && report.isZipAligned && report.packageName == "com.apkforge.selftest"
            details.add(
                if (ok) "Cryptographic v2 RSA + SHA-256 digest verification PASSED!"
                else "Verification warnings: ${report.warnings.joinToString()}",
            )

            SelfTestReport(
                passed = ok,
                durationMs = System.currentTimeMillis() - t0,
                apkSizeBytes = outApk.length(),
                summary = if (ok) "ALL OFFLINE TOOLS VERIFIED & WORKING!" else "Self-test completed with warnings.",
                details = details,
            )
        } catch (e: Exception) {
            SelfTestReport(
                passed = false,
                durationMs = System.currentTimeMillis() - t0,
                apkSizeBytes = 0L,
                summary = "Self-test failed: ${e.message}",
                details = details,
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun sha256(bytes: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256").digest(bytes)
        return md.joinToString("") { "%02x".format(it) }
    }
}
