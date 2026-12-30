package com.example

import com.example.engine.ApkEntryInput
import com.example.engine.ApkInspector
import com.example.engine.ApkSignerEngine
import com.example.engine.ArscEditor
import com.example.engine.AutoFixEngine
import com.example.engine.AxmlEditor
import com.example.engine.CreateKeystoreRequest
import com.example.engine.KeystoreEngine
import com.example.engine.ProjectAnalyzer
import com.example.engine.SampleZipGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.ZipInputStream

class ApkForgeEngineTest {

    @Test
    fun generatesAndVerifiesRealSignedApkFromSampleZip() {
        // 1. Analyze & auto-repair sample Web App ZIP
        val (zipName, zipBytes) = SampleZipGenerator.createSampleWebAppZip()
        val raw = ProjectAnalyzer.analyzeZipBytes(zipName, zipBytes)
        val repaired = AutoFixEngine.inspectAndRepair(
            project = raw,
            appName = "Pulse Calc Pro",
            packageName = "com.test.pulsecalc",
            versionName = "2.1.0",
            versionCode = 7,
            minSdk = 24,
            targetSdk = 35,
        )
        assertTrue("Should auto-fix HTML issues", repaired.autoFixedCount > 0)
        assertTrue("Should generate missing project files", repaired.autoCreatedCount > 0)
        assertTrue("Should strip __MACOSX junk", repaired.junkRemovedCount > 0)

        // 2. Generate real RSA-2048 X.509 v3 PKCS#12 keystore
        val tempDir = File("/tmp/apkforge_unit_test").apply { deleteRecursively(); mkdirs() }
        val ksInfo = KeystoreEngine.generateKeystore(
            outputDir = tempDir,
            request = CreateKeystoreRequest(
                label = "Test Release Key",
                alias = "testkey",
                password = "password123",
                commonName = "ApkForge Test",
            ),
        )
        val creds = KeystoreEngine.loadSigningCredentials(
            filePath = ksInfo.filePath,
            alias = ksInfo.alias,
            storePassword = "password123",
            formatHint = "PKCS12",
        )

        // 3. Load bundled compiled base_runtime.apk & classes.dex
        val baseApk = File("src/main/assets/apk_engine/base_runtime.apk").readBytes()
        val dexBytes = File("src/main/assets/apk_engine/classes.dex").readBytes()

        val entries = LinkedHashMap<String, ApkEntryInput>()
        ZipInputStream(baseApk.inputStream()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                if (!e.isDirectory) {
                    val data = zis.readBytes()
                    entries[e.name] = ApkEntryInput(
                        e.name,
                        data,
                        stored = e.name == "resources.arsc" || e.name.endsWith(".png"),
                    )
                }
                zis.closeEntry()
            }
        }

        // 4. Patch binary AndroidManifest.xml + resources.arsc
        val patchedAxml = AxmlEditor.patchManifest(
            axmlBytes = entries["AndroidManifest.xml"]!!.data,
            newPackageName = "com.test.pulsecalc",
            newVersionCode = 7,
            newVersionName = "2.1.0",
            newMinSdk = 24,
            newTargetSdk = 35,
        )
        entries["AndroidManifest.xml"] = ApkEntryInput("AndroidManifest.xml", patchedAxml, stored = false)

        val patchedArsc = ArscEditor.patchResources(
            arscBytes = entries["resources.arsc"]!!.data,
            newAppName = "Pulse Calc Pro",
            newPackageName = "com.test.pulsecalc",
        )
        entries["resources.arsc"] = ApkEntryInput("resources.arsc", patchedArsc, stored = true)
        entries["classes.dex"] = ApkEntryInput("classes.dex", dexBytes, stored = false)

        for (f in repaired.files) {
            entries["assets/www/${f.path}"] = ApkEntryInput("assets/www/${f.path}", f.content, stored = false)
        }
        entries["assets/apkforge_config.json"] = ApkEntryInput(
            "assets/apkforge_config.json",
            """{"appName":"Pulse Calc Pro","entryPoint":"www/index.html","enableJs":true}""".toByteArray(),
            stored = false,
        )

        // 5. Build, ZipAlign & Sign with v1 + v2
        val outApk = File("/tmp/apkforge_verified_output.apk")
        ApkSignerEngine.buildAndSignApk(entries.values.toList(), creds, outApk)
        assertTrue("Output APK should exist and be non-empty", outApk.length() > 15_000)

        // 6. Self-inspect generated APK
        val report = ApkInspector.inspect(outApk)
        assertEquals("com.test.pulsecalc", report.packageName)
        assertEquals(7, report.versionCode)
        assertEquals("2.1.0", report.versionName)
        assertTrue("Must have v1 signature", report.hasV1Signature)
        assertTrue("Must have v2 signature", report.hasV2Signature)
        assertTrue("v2 RSA signature and SHA-256 digest must cryptographically verify", report.v2SignatureValid)
        assertTrue("DEX magic header must be valid", report.dexMagicValid)
        assertTrue("Must be ZipAligned", report.isZipAligned)
        assertTrue("Must have DEX", report.hasDex)
        assertTrue("Must have Manifest", report.hasManifest)

        // Verify v3 offline HTTPS WebView runtime is bundled
        val dexText = String(dexBytes, Charsets.ISO_8859_1)
        assertTrue("v3 classes.dex must serve via virtual HTTPS origin", dexText.contains("appassets.androidplatform.net"))
        assertTrue("v3 classes.dex must intercept requests for CORS/ES modules", dexText.contains("shouldInterceptRequest"))
    }

    @Test
    fun repairsBrokenAndroidSourceProject() {
        val (name, bytes) = SampleZipGenerator.createBrokenAndroidProjectZip()
        val raw = ProjectAnalyzer.analyzeZipBytes(name, bytes)
        val repaired = AutoFixEngine.inspectAndRepair(
            project = raw,
            appName = raw.detectedAppName,
            packageName = raw.detectedPackageName,
            versionName = "1.0.0",
            versionCode = 1,
            minSdk = 24,
            targetSdk = 35,
        )
        val paths = repaired.files.map { it.path }.toSet()
        assertTrue("settings.gradle.kts" in paths)
        assertTrue("build.gradle.kts" in paths)
        assertTrue("app/build.gradle.kts" in paths)
        assertTrue("gradle.properties" in paths)
        assertTrue(paths.any { it.endsWith("MainActivity.kt") })
        assertTrue(paths.any { it.endsWith("themes.xml") })
        assertTrue(paths.any { it.endsWith("ic_launcher.xml") })

        val manifestText = repaired.files.first { it.path.endsWith("AndroidManifest.xml") }.textContent()
        assertTrue(manifestText.contains("xmlns:android"))
        assertTrue(manifestText.contains("android:exported=\"true\""))

        val stringsText = repaired.files.first { it.path.endsWith("strings.xml") }.textContent()
        assertTrue(stringsText.contains("&amp;"))
    }

    @Test
    fun detectsAndScaffoldsPythonProject() {
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("my_py_app/utils.py"))
            zos.write("def greet(): return 'hi'\n".toByteArray())
            zos.closeEntry()
        }
        val raw = ProjectAnalyzer.analyzeZipBytes("my_py_app.zip", baos.toByteArray())
        assertEquals(com.example.engine.ProjectType.PYTHON, raw.projectType)
        assertEquals(com.example.engine.ApkRuntimeMode.TRANSPILER_LIVE, raw.runtimeMode)
        val repaired = AutoFixEngine.inspectAndRepair(
            project = raw,
            appName = "Py Helper",
            packageName = "com.demo.pyhelper",
            versionName = "1.0.0",
            versionCode = 1,
            minSdk = 24,
            targetSdk = 35,
        )
        val paths = repaired.files.map { it.path }.toSet()
        assertTrue("main.py" in paths)
        assertTrue("requirements.txt" in paths)
        assertTrue("buildozer.spec" in paths)
        assertTrue(".github/workflows/apkforge-build.yml" in paths)
    }

    @Test
    fun transpilesPythonAndTypeScriptAndBuildsLiveHtml() {
        val pyJs = com.example.engine.UniversalTranspiler.transpilePythonToJs(
            """
            # Sample Python
            def add(a, b):
                return a + b

            total = add(2, 3)
            print("Total:", total)
            """.trimIndent()
        )
        assertTrue("Python def should transpile to JS function", pyJs.contains("function add(a, b)"))
        assertTrue("Python print should invoke print runtime", pyJs.contains("print(\"Total:\", total)"))

        val tsJs = com.example.engine.UniversalTranspiler.transpileTsJsxToJs(
            """
            export const greet = (name: string): string => {
                return `Hello, ${'$'}{name}`;
            };
            """.trimIndent()
        )
        assertTrue("TS type annotations should be stripped", !tsJs.contains(": string"))
        assertTrue("TS body should remain intact", tsJs.contains("return"))

        val (pyName, pyBytes) = SampleZipGenerator.createPythonSampleZip()
        val pyProj = ProjectAnalyzer.analyzeZipBytes(pyName, pyBytes)
        assertEquals(com.example.engine.ProjectType.PYTHON, pyProj.projectType)
        assertEquals(com.example.engine.ApkRuntimeMode.TRANSPILER_LIVE, pyProj.runtimeMode)
        val pyHtml = com.example.engine.UniversalTranspiler.buildRunnableAppHtml(
            project = pyProj,
            appName = "SplitSmart",
            packageName = "com.demo.splitsmart",
            versionName = "1.0.0",
        )
        assertTrue("Python live HTML should include runtime console", pyHtml.contains("SplitSmart"))

        val (tsName, tsBytes) = SampleZipGenerator.createTypeScriptSampleZip()
        val tsProj = ProjectAnalyzer.analyzeZipBytes(tsName, tsBytes)
        assertEquals(com.example.engine.ProjectType.REACT_NODE, tsProj.projectType)
        assertEquals(com.example.engine.ApkRuntimeMode.TRANSPILER_LIVE, tsProj.runtimeMode)
        val tsHtml = com.example.engine.UniversalTranspiler.buildRunnableAppHtml(
            project = tsProj,
            appName = "TaskPulse",
            packageName = "com.demo.taskpulse",
            versionName = "1.0.0",
        )
        assertTrue("TS live HTML should include app title", tsHtml.contains("TaskPulse"))
    }

    @Test
    fun compilesNativeJavaAndroidAppToRealDalvikDexAndSignedApk() {
        val (zipName, zipBytes) = SampleZipGenerator.createNativeJavaSampleZip()
        val raw = ProjectAnalyzer.analyzeZipBytes(zipName, zipBytes)
        assertEquals(com.example.engine.ProjectType.ANDROID_PROJECT, raw.projectType)
        assertEquals(com.example.engine.ApkRuntimeMode.NATIVE_DEX_COMPILER, raw.runtimeMode)

        val stubsJar = File("src/main/assets/apk_engine/android_api_stubs.jar")
        assertTrue("Bundled Android API stubs JAR must exist", stubsJar.exists() && stubsJar.length() > 1_000_000)

        val workDir = File("/tmp/apkforge_dex_unit_test").apply { deleteRecursively(); mkdirs() }
        val result = com.example.engine.NativeDexCompiler.compileProjectToDex(
            stubsJar = stubsJar,
            project = raw,
            appName = "Native Counter",
            packageName = "com.demo.nativecounter",
            versionName = "1.0.0",
            minSdk = 24,
            workDir = workDir,
        )
        assertTrue(
            "In-app ECJ + Dalvik DX compilation must succeed. Log:\n${result.compilerLog}\nErr: ${result.errorSummary}",
            result.success,
        )
        val dexBytes = result.dexBytes!!
        val magic = dexBytes.copyOfRange(0, 4).toString(Charsets.US_ASCII)
        assertEquals("dex\n", magic)
        assertTrue("Should compile MainActivity + anonymous listeners + bridge", result.compiledClassCount >= 4)

        // Package real freshly-compiled native classes.dex into a real signed APK!
        val baseApk = File("src/main/assets/apk_engine/base_runtime.apk").readBytes()
        val entries = LinkedHashMap<String, ApkEntryInput>()
        ZipInputStream(baseApk.inputStream()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                if (!e.isDirectory) {
                    val data = zis.readBytes()
                    entries[e.name] = ApkEntryInput(
                        e.name,
                        data,
                        stored = e.name == "resources.arsc" || e.name.endsWith(".png"),
                    )
                }
                zis.closeEntry()
            }
        }
        entries["AndroidManifest.xml"] = ApkEntryInput(
            "AndroidManifest.xml",
            AxmlEditor.patchManifest(
                axmlBytes = entries["AndroidManifest.xml"]!!.data,
                newPackageName = "com.demo.nativecounter",
                newVersionCode = 1,
                newVersionName = "1.0.0",
                newMinSdk = 24,
                newTargetSdk = 35,
            ),
            stored = false,
        )
        entries["resources.arsc"] = ApkEntryInput(
            "resources.arsc",
            ArscEditor.patchResources(
                arscBytes = entries["resources.arsc"]!!.data,
                newAppName = "Native Counter",
                newPackageName = "com.demo.nativecounter",
            ),
            stored = true,
        )
        entries["classes.dex"] = ApkEntryInput("classes.dex", dexBytes, stored = false)

        val tempKsDir = File("/tmp/apkforge_native_ks").apply { deleteRecursively(); mkdirs() }
        val ksInfo = KeystoreEngine.generateKeystore(
            outputDir = tempKsDir,
            request = CreateKeystoreRequest(
                label = "Native Key",
                alias = "nativekey",
                password = "password123",
                commonName = "ApkForge Native",
            ),
        )
        val creds = KeystoreEngine.loadSigningCredentials(
            filePath = ksInfo.filePath,
            alias = ksInfo.alias,
            storePassword = "password123",
            formatHint = "PKCS12",
        )
        val outApk = File("/tmp/apkforge_native_java_output.apk")
        ApkSignerEngine.buildAndSignApk(entries.values.toList(), creds, outApk)

        val report = ApkInspector.inspect(outApk)
        assertEquals("com.demo.nativecounter", report.packageName)
        assertTrue("v1 signature required", report.hasV1Signature)
        assertTrue("v2 signature required", report.hasV2Signature)
        assertTrue("v2 RSA signature and SHA-256 digest must cryptographically verify", report.v2SignatureValid)
        assertTrue("DEX magic header must be valid", report.dexMagicValid)
        assertTrue("Must be ZipAligned", report.isZipAligned)
        assertTrue("Must contain compiled DEX", report.hasDex)
    }

    @Test
    fun compilesAllSixLanguagesToRealDalvikDex() {
        val stubsJar = File("src/main/assets/apk_engine/android_api_stubs.jar")
        assertTrue("Android API stubs JAR must exist", stubsJar.exists())

        val cases = listOf(
            "Kotlin" to SampleZipGenerator.createKotlinSampleZip(),
            "Rust" to SampleZipGenerator.createRustSampleZip(),
            "Flutter/Dart" to SampleZipGenerator.createFlutterSampleZip(),
            "C++" to SampleZipGenerator.createCppSampleZip(),
            "Go" to SampleZipGenerator.createGoSampleZip(),
            "C#" to SampleZipGenerator.createCSharpSampleZip(),
        )

        for ((label, pair) in cases) {
            val (zipName, zipBytes) = pair
            val raw = ProjectAnalyzer.analyzeZipBytes(zipName, zipBytes)
            assertEquals("$label should use NATIVE_DEX_COMPILER", com.example.engine.ApkRuntimeMode.NATIVE_DEX_COMPILER, raw.runtimeMode)

            val workDir = File("/tmp/apkforge_ml_${label.replace(Regex("[^A-Za-z0-9]"), "_")}")
                .apply { deleteRecursively(); mkdirs() }
            val res = com.example.engine.NativeDexCompiler.compileProjectToDex(
                stubsJar = stubsJar,
                project = raw,
                appName = "$label App",
                packageName = raw.detectedPackageName,
                versionName = "1.0.0",
                minSdk = 24,
                workDir = workDir,
            )
            assertTrue(
                "$label FAILED to compile to native DEX!\nError: ${res.errorSummary}\nLog:\n${res.compilerLog}",
                res.success && res.dexBytes != null,
            )
            val dexBytes = res.dexBytes!!
            val magic = dexBytes.copyOfRange(0, 4).toString(Charsets.US_ASCII)
            assertEquals("$label output must be valid Dalvik DEX", "dex\n", magic)
            assertTrue("$label should compile >= 2 classes", res.compiledClassCount >= 2)
            if (label != "Kotlin") {
                val dexLatin = String(dexBytes, Charsets.ISO_8859_1)
                assertTrue("$label DEX must include WindowInsets Edge-to-Edge guard", dexLatin.contains("setOnApplyWindowInsetsListener"))
                assertTrue("$label DEX must include startup crash guard", dexLatin.contains("Throwable") || dexLatin.contains("Startup"))
            }
        }
    }

    @Test
    fun top100LanguageRegistryAndAutoScaffoldingTest() {
        val all = com.example.engine.LanguageRegistry.ALL
        assertTrue("Registry must contain at least 100 languages (found ${all.size})", all.size >= 100)

        val uniqueIds = all.map { it.id }.toSet()
        assertEquals("All language IDs must be unique", all.size, uniqueIds.size)
        for (p in all) {
            assertTrue("id blank for ${p.name}", p.id.isNotBlank())
            assertTrue("name blank for ${p.id}", p.name.isNotBlank())
            assertTrue("extensions empty for ${p.id}", p.extensions.isNotEmpty())
            assertTrue("entryFileName blank for ${p.id}", p.entryFileName.isNotBlank())
            assertTrue("manifestFileName blank for ${p.id}", p.manifestFileName.isNotBlank())
            assertTrue("keystoreAlias blank for ${p.id}", p.keystoreAlias.isNotBlank())
            assertTrue("signingOu blank for ${p.id}", p.signingOu.isNotBlank())
            assertTrue("snippets empty for ${p.id}", p.snippets.isNotEmpty())
        }

        // Verify auto-scaffolding & JSON trailing comma repair for diverse languages
        val scaffoldTargets = listOf("zig", "mojo", "solidity", "elixir", "swift", "sql", "cobol")
        for (id in scaffoldTargets) {
            val profile = com.example.engine.LanguageRegistry.findById(id)
                ?: throw AssertionError("Missing expected language profile: $id")
            val (zipName, zipBytes) = SampleZipGenerator.createZipForLanguage(profile)
            // Also inject a broken JSON config file with a trailing comma
            val augmentedBaos = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(augmentedBaos).use { zos ->
                ZipInputStream(zipBytes.inputStream()).use { zis ->
                    while (true) {
                        val e = zis.nextEntry ?: break
                        if (!e.isDirectory) {
                            zos.putNextEntry(java.util.zip.ZipEntry(e.name))
                            zos.write(zis.readBytes())
                            zos.closeEntry()
                        }
                        zis.closeEntry()
                    }
                }
                zos.putNextEntry(java.util.zip.ZipEntry("config.json"))
                zos.write("""{"app": "${profile.name}", "debug": true,}""".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val raw = ProjectAnalyzer.analyzeZipBytes(zipName, augmentedBaos.toByteArray())
            val repaired = AutoFixEngine.inspectAndRepair(
                project = raw,
                appName = "${profile.name} App",
                packageName = raw.detectedPackageName,
                versionName = "1.0.0",
                versionCode = 1,
                minSdk = 24,
                targetSdk = 35,
            )
            val paths = repaired.files.map { it.path }.toSet()
            assertTrue("$id should generate missing ${profile.manifestFileName}", paths.any { it.equals(profile.manifestFileName, ignoreCase = true) || it.endsWith("/${profile.manifestFileName}", ignoreCase = true) })
            assertTrue("$id should generate .gitignore", ".gitignore" in paths)
            assertTrue("$id should generate README.md", "README.md" in paths)

            val fixedJson = repaired.files.firstOrNull { it.path == "config.json" }?.textContent() ?: ""
            assertTrue("$id trailing comma in config.json must be stripped: $fixedJson", !fixedJson.contains(",}"))
        }

        // Verify real ECJ + Dalvik DX compilation via universal native runner for diverse non-core languages
        val stubsJar = File("src/main/assets/apk_engine/android_api_stubs.jar")
        val runnerTargets = listOf("swift", "zig", "ruby", "elixir", "julia")
        for (id in runnerTargets) {
            val profile = com.example.engine.LanguageRegistry.findById(id)
                ?: throw AssertionError("Missing expected runner profile: $id")
            val (zipName, zipBytes) = SampleZipGenerator.createZipForLanguage(profile)
            val raw = ProjectAnalyzer.analyzeZipBytes(zipName, zipBytes)
            assertEquals(
                "$id should route to NATIVE_DEX_COMPILER",
                com.example.engine.ApkRuntimeMode.NATIVE_DEX_COMPILER,
                raw.runtimeMode,
            )
            val workDir = File("/tmp/apkforge_u100_$id").apply { deleteRecursively(); mkdirs() }
            val res = com.example.engine.NativeDexCompiler.compileProjectToDex(
                stubsJar = stubsJar,
                project = raw,
                appName = "${profile.name} Runner",
                packageName = raw.detectedPackageName,
                versionName = "1.0.0",
                minSdk = 24,
                workDir = workDir,
            )
            assertTrue(
                "$id universal runner FAILED!\nErr: ${res.errorSummary}\nLog:\n${res.compilerLog}",
                res.success && res.dexBytes != null,
            )
            val magic = res.dexBytes!!.copyOfRange(0, 4).toString(Charsets.US_ASCII)
            assertEquals("$id output must be valid Dalvik DEX", "dex\n", magic)
        }
    }

    @Test
    fun worldwideUnicodeAnd16KbAlignmentAndApkDiffTest() {
        val baseApk = File("src/main/assets/apk_engine/base_runtime.apk").readBytes()
        val dexBytes = File("src/main/assets/apk_engine/classes.dex").readBytes()
        val tempDir = File("/tmp/apkforge_ww_test").apply { deleteRecursively(); mkdirs() }
        val ksInfo = KeystoreEngine.generateKeystore(
            outputDir = tempDir,
            request = CreateKeystoreRequest(
                label = "WW Key",
                alias = "wwkey",
                password = "password123",
                commonName = "ApkForge WW",
            ),
        )
        val creds = KeystoreEngine.loadSigningCredentials(
            filePath = ksInfo.filePath,
            alias = ksInfo.alias,
            storePassword = "password123",
            formatHint = "PKCS12",
        )

        fun buildWith(appName: String, versionCode: Int, versionName: String, extraSo: Boolean): File {
            val entries = LinkedHashMap<String, ApkEntryInput>()
            ZipInputStream(baseApk.inputStream()).use { zis ->
                while (true) {
                    val e = zis.nextEntry ?: break
                    if (!e.isDirectory) {
                        entries[e.name] = ApkEntryInput(
                            e.name,
                            zis.readBytes(),
                            stored = e.name == "resources.arsc" || e.name.endsWith(".png"),
                        )
                    }
                    zis.closeEntry()
                }
            }
            entries["AndroidManifest.xml"] = ApkEntryInput(
                "AndroidManifest.xml",
                AxmlEditor.patchManifest(entries["AndroidManifest.xml"]!!.data, "com.ww.demo", versionCode, versionName, 24, 35),
                stored = false,
            )
            entries["resources.arsc"] = ApkEntryInput(
                "resources.arsc",
                ArscEditor.patchResources(entries["resources.arsc"]!!.data, appName, "com.ww.demo"),
                stored = true,
            )
            entries["classes.dex"] = ApkEntryInput("classes.dex", dexBytes, stored = false)
            if (extraSo) {
                entries["lib/arm64-v8a/libdemo.so"] = ApkEntryInput(
                    "lib/arm64-v8a/libdemo.so",
                    ByteArray(256) { 0x7F },
                    stored = true,
                )
            }
            val out = File(tempDir, "ww_v$versionCode.apk")
            ApkSignerEngine.buildAndSignApk(entries.values.toList(), creds, out)
            return out
        }

        // Test non-ASCII Urdu + Emoji app name & 16 KB .so alignment
        val v1Apk = buildWith("میرا ایپ 🚀", 1, "1.0.0", extraSo = false)
        val v2Apk = buildWith("میرا ایپ 🚀 Pro", 2, "1.1.0", extraSo = true)

        val rep1 = ApkInspector.inspect(v1Apk)
        val rep2 = ApkInspector.inspect(v2Apk)

        assertTrue("v1 must be crypto-verified", rep1.v2SignatureValid && rep1.hasV1Signature)
        assertTrue("v1 resources.arsc must be STORED", rep1.arscStored)
        assertTrue("v1 DEX header stats must parse", rep1.dexCount == 1 && rep1.dexClassCount > 0 && rep1.dexMethodCount > 0)
        assertTrue("v2 must be crypto-verified", rep2.v2SignatureValid && rep2.hasV1Signature)
        assertTrue("v2 arm64-v8a .so must be detected", "arm64-v8a" in rep2.abis)
        assertTrue("v2 .so must be 16 KB aligned for Android 15/16", rep2.nativeLibs16KbAligned)
        assertTrue("Formatted report must contain SHA-256", rep2.toFormattedReport().contains("APK SHA-256:"))

        val diff = com.example.engine.ApkDiffAnalyzer.compare(rep1, rep2)
        assertTrue("Same pkg + same cert + higher versionCode must allow in-place update", diff.canUpdateInPlace)
        assertTrue("Added libdemo.so entry must be counted", diff.addedEntryCount >= 1)
        assertTrue("arm64-v8a must be in addedAbis", "arm64-v8a" in diff.addedAbis)

        tempDir.deleteRecursively()
    }

    @Test
    fun pythonScopeAndJavaMainAndUniversalEvalTest() {
        // 1. Python string preservation + __main__ guard + scoped variables
        val pyJs = com.example.engine.UniversalTranspiler.transpilePythonToJs(
            """
            def calc(x):
                msg = "Order and Delivery"
                x += 5
                return msg + " " + str(x)

            if __name__ == "__main__":
                msg = "Top and Safe"
                print(calc(10), msg)
            """.trimIndent()
        )
        assertTrue("Keywords inside quotes must NOT be replaced: $pyJs", pyJs.contains("\"Order and Delivery\""))
        assertTrue("Top-level string must stay intact: $pyJs", pyJs.contains("\"Top and Safe\""))
        assertTrue("__name__ == __main__ must be lowered safely: $pyJs", pyJs.contains("if (true)"))
        assertTrue("Compound assignment += must be preserved: $pyJs", pyJs.contains("x += 5;"))

        // 2. Pure Java console project with main(String[] args) compiles with live stdout runner
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("HelloApp.java"))
            zos.write(
                """
                package com.demo.console;
                public class HelloApp {
                    public static void main(String[] args) {
                        System.out.println("REAL_JAVA_MAIN_OK: " + (6 * 7));
                    }
                }
                """.trimIndent().toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()
        }
        val javaProj = ProjectAnalyzer.analyzeZipBytes("HelloApp.zip", baos.toByteArray())
        val stubsJar = File("src/main/assets/apk_engine/android_api_stubs.jar")
        val workDir = File("/tmp/apkforge_javamain_test").apply { deleteRecursively(); mkdirs() }
        val res = com.example.engine.NativeDexCompiler.compileProjectToDex(
            stubsJar = stubsJar,
            project = javaProj,
            appName = "Hello Console",
            packageName = "com.demo.console",
            versionName = "1.0.0",
            minSdk = 24,
            workDir = workDir,
        )
        assertTrue("Java main() app must compile cleanly to DEX! Log:\n${res.compilerLog}\nErr: ${res.errorSummary}", res.success && res.dexBytes != null)
        val dexLatin = String(res.dexBytes!!, Charsets.ISO_8859_1)
        assertTrue("Generated Activity must capture live stdout from main()", dexLatin.contains("Live Console Output") && dexLatin.contains("REAL_JAVA_MAIN_OK"))
        workDir.deleteRecursively()

        // 3. Universal multi-language runner evaluates variables & arithmetic (e.g. Swift)
        val swiftBaos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(swiftBaos).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("main.swift"))
            zos.write(
                """
                let a = 12
                let b = 30
                let total = a + b
                print("TOTAL =", total)
                """.trimIndent().toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()
        }
        val swiftProj = ProjectAnalyzer.analyzeZipBytes("SwiftMath.zip", swiftBaos.toByteArray())
        val generated = com.example.engine.MultiLangNativeCompiler.generateNativeJavaForProject(
            project = swiftProj,
            appName = "Swift Math",
            packageName = "com.demo.swiftmath",
            versionName = "1.0.0",
        )
        assertTrue("Universal Swift runner must generate Java Activity", generated != null)
        assertTrue("Evaluator must compute a + b = 42 in output: ${generated!!.second}", generated.second.contains("TOTAL = 42"))
    }

    @Test
    fun cloudWorkflowTemplatesCoverAllHeavyLanguagesTest() {
        val ecosystems = listOf(
            com.example.engine.ProjectType.FLUTTER,
            com.example.engine.ProjectType.RUST,
            com.example.engine.ProjectType.C_CPP,
            com.example.engine.ProjectType.GO_LANG,
            com.example.engine.ProjectType.CSHARP_UNITY,
            com.example.engine.ProjectType.PYTHON,
            com.example.engine.ProjectType.REACT_NATIVE,
            com.example.engine.ProjectType.REACT_NODE,
            com.example.engine.ProjectType.PHP_WEB,
            com.example.engine.ProjectType.RUBY,
            com.example.engine.ProjectType.ANDROID_PROJECT,
        )
        for (eco in ecosystems) {
            val yaml = com.example.engine.CloudWorkflowTemplates.generateWorkflowYaml(
                type = eco,
                appName = "Cloud Demo App",
                packageName = "com.demo.cloud",
                versionName = "2.1.0",
                versionCode = 7,
            )
            assertTrue("$eco YAML must have workflow name", yaml.contains("name: ApkForge Cloud APK Build"))
            assertTrue("$eco YAML must support workflow_dispatch", yaml.contains("workflow_dispatch:"))
            assertTrue("$eco YAML must checkout source", yaml.contains("actions/checkout@v4"))
            assertTrue("$eco YAML must upload artifact", yaml.contains("actions/upload-artifact@v4"))
            assertTrue("$eco YAML must use ubuntu-latest", yaml.contains("runs-on: ubuntu-latest"))
            assertTrue("$eco YAML must not contain broken \\\$ANDROID escape", !yaml.contains("\\\$ANDROID"))
            val info = com.example.engine.CloudWorkflowTemplates.ecosystemInfo(eco)
            assertTrue("$eco must provide non-empty badge", info.badge.isNotBlank())
            assertTrue("$eco must provide real CLI commands", info.cliCommands.isNotEmpty())
        }
        val pyYaml = com.example.engine.CloudWorkflowTemplates.generateWorkflowYaml(
            com.example.engine.ProjectType.PYTHON, "PyDemo"
        )
        assertTrue("Python CI must run pip install -r", pyYaml.contains("pip install -r"))
        assertTrue("Python CI must sync buildozer.spec", pyYaml.contains("android.accept_sdk_license"))
        assertTrue(
            "Rust CI must run cargo fetch",
            com.example.engine.CloudWorkflowTemplates.generateWorkflowYaml(com.example.engine.ProjectType.RUST, "R").contains("cargo fetch"),
        )
        assertTrue(
            "Go CI must run go mod download",
            com.example.engine.CloudWorkflowTemplates.generateWorkflowYaml(com.example.engine.ProjectType.GO_LANG, "G").contains("go mod download"),
        )
        assertTrue(
            "PHP CI must run composer install",
            com.example.engine.CloudWorkflowTemplates.generateWorkflowYaml(com.example.engine.ProjectType.PHP_WEB, "P").contains("composer install"),
        )
        assertTrue(
            "Ruby CI must run bundle install",
            com.example.engine.CloudWorkflowTemplates.generateWorkflowYaml(com.example.engine.ProjectType.RUBY, "Rb").contains("bundle install"),
        )
    }

    @Test
    fun dependencyEngineAndRequirementsSyncTest() {
        // 1. Python project WITHOUT requirements.txt -> import scan creates real requirements.txt & syncs buildozer.spec
        val baos1 = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos1).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("main.py"))
            zos.write(
                """
                import os
                import json
                import requests
                from PIL import Image
                import yaml

                print("Hello from Python")
                """.trimIndent().toByteArray(Charsets.UTF_8)
            )
            zos.closeEntry()
        }
        val pyRaw = ProjectAnalyzer.analyzeZipBytes("PyNoReqs.zip", baos1.toByteArray())
        val pyFixed = AutoFixEngine.inspectAndRepair(pyRaw, "PyDemo", "com.demo.py", "1.0.0", 1, 24, 35)
        val genReqs = pyFixed.files.firstOrNull { it.path == "requirements.txt" }?.textContent() ?: ""
        assertTrue("Auto-generated requirements.txt must include requests: $genReqs", genReqs.contains("requests"))
        assertTrue("Auto-generated requirements.txt must map PIL -> pillow: $genReqs", genReqs.contains("pillow"))
        assertTrue("Auto-generated requirements.txt must map yaml -> pyyaml: $genReqs", genReqs.contains("pyyaml"))
        assertTrue("Stdlib os must NOT appear in requirements.txt: $genReqs", !genReqs.contains("\nos\n"))

        val genSpec = pyFixed.files.firstOrNull { it.path == "buildozer.spec" }?.textContent() ?: ""
        assertTrue("buildozer.spec must sync requests: $genSpec", genSpec.contains("requests"))
        assertTrue("buildozer.spec must sync pillow: $genSpec", genSpec.contains("pillow"))
        assertTrue("buildozer.spec must accept SDK license: $genSpec", genSpec.contains("android.accept_sdk_license = True"))

        // 2. Messy requirements.txt with BOM + CRLF + duplicates gets normalized & synced
        val baos2 = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos2).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("main.py"))
            zos.write("print('ok')\n".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            zos.putNextEntry(java.util.zip.ZipEntry("requirements.txt"))
            zos.write("\uFEFFflask==3.0.0\r\nnumpy>=1.26 # math\r\nFlask==3.0.0\r\n".toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        val messyFixed = AutoFixEngine.inspectAndRepair(
            ProjectAnalyzer.analyzeZipBytes("PyMessy.zip", baos2.toByteArray()),
            "PyMessy", "com.demo.pymessy", "1.0.0", 1, 24, 35,
        )
        val cleanReqs = messyFixed.files.firstOrNull { it.path == "requirements.txt" }?.textContent() ?: ""
        assertTrue("BOM must be stripped", !cleanReqs.startsWith("\uFEFF"))
        assertTrue("Duplicates must be removed", cleanReqs.lowercase().split("flask").size - 1 == 1)
        val deps = com.example.engine.DependencyEngine.detectAll(messyFixed)
        val pyDep = deps.firstOrNull { it.path == "requirements.txt" }
        assertTrue("DependencyEngine must detect requirements.txt packages", pyDep != null && pyDep.packages.size == 2)
    }

    @Test
    fun studioSettingsAndCustomRulesAndAiInterfaceTest() {
        // 1. StudioSettings JSON round-trip + hex sanitization
        val orig = com.example.engine.StudioSettings(
            darkTheme = false,
            defaultPackagePrefix = "com.custom.studio",
            defaultAuthorOrg = "My Custom Org",
            defaultVersionName = "2.5.0",
            defaultMinSdk = 26,
            defaultTargetSdk = 36,
            defaultOrientation = "portrait",
            defaultBgColorHex = "#112233",
            defaultAccentColorHex = "not-a-color",
            customGradleJvmArgs = "-Xmx4096m -Dfile.encoding=UTF-8",
            customProguardRules = "-keep class com.custom.** { *; }",
            defaultCloudBranch = "develop",
        )
        val parsed = com.example.engine.StudioSettings.fromJson(orig.toJson())
        assertEquals(false, parsed.darkTheme)
        assertEquals("com.custom.studio", parsed.defaultPackagePrefix)
        assertEquals(26, parsed.defaultMinSdk)
        assertEquals(36, parsed.defaultTargetSdk)
        assertEquals("#00E5A0", parsed.defaultAccentColorHex)
        assertEquals("#112233", parsed.defaultBgColorHex)
        assertEquals("develop", parsed.defaultCloudBranch)

        // 2. AutoFixEngine embeds custom Gradle JVM args and custom ProGuard rules
        val (_, webZip) = SampleZipGenerator.createSampleWebAppZip()
        val raw = ProjectAnalyzer.analyzeZipBytes("WebCustom.zip", webZip)
        val fixed = AutoFixEngine.inspectAndRepair(
            project = raw,
            appName = "Custom App",
            packageName = "com.custom.studio.app",
            versionName = "2.5.0",
            versionCode = 3,
            minSdk = 26,
            targetSdk = 36,
            customGradleJvmArgs = parsed.customGradleJvmArgs,
            customProguardRules = parsed.customProguardRules,
        )
        val gradleProps = fixed.files.firstOrNull { it.path == "gradle.properties" }?.textContent().orEmpty()
        val proguard = fixed.files.firstOrNull { it.path == "app/proguard-rules.pro" }?.textContent().orEmpty()
        assertTrue("gradle.properties must include custom JVM args", gradleProps.contains("-Xmx4096m"))
        assertTrue("proguard-rules.pro must include custom keep rule", proguard.contains("-keep class com.custom.**"))

        // 3. PlaceholderAiRepository returns clearly labeled sample responses
        val ai = com.example.engine.PlaceholderAiRepository()
        assertTrue("Placeholder AI must report live Gemini disabled", !ai.isLiveGeminiEnabled)
        kotlinx.coroutines.runBlocking {
            for (mode in com.example.engine.AiTaskMode.entries) {
                val res = ai.runTask(mode, "test prompt", fixed, parsed)
                assertTrue("$mode must be flagged placeholder", res.isPlaceholder)
                assertTrue("$mode title must include SAMPLE label", res.title.contains("SAMPLE"))
                assertTrue("$mode notice must mention Firebase", res.notice.contains("Firebase"))
            }
        }
    }

    @Test
    fun multiLanguageSourceErrorFixerTest() {
        val fixer = com.example.engine.SourceErrorFixer

        // Python
        val py = fixer.repairSourceFile(
            "app/main.py",
            "\uFEFFimport os\r\nimport os\r\nimport urllib2\r\ndef run()\r\n\tprint \"hi\"\r\n\ttry\r\n\t\tx = raw_input('name')\r\n\t\tfor i in xrange(3):\r\n\t\t\tif x == None:\r\n\t\t\t\tpass\r\n\texcept ValueError, e:\r\n\t\tpass\r\n\texcept:\r\n\t\tpass",
        )
        assertTrue("Python BOM stripped", !py.repairedText.startsWith("\uFEFF"))
        assertTrue("Python CRLF normalized", !py.repairedText.contains('\r'))
        assertTrue("Python duplicate import removed", py.repairedText.split("import os").size - 1 == 1)
        assertTrue("Python def colon added", py.repairedText.contains("def run():"))
        assertTrue("Python tabs expanded", !py.repairedText.contains("\t"))
        assertTrue("Python2 print fixed", py.repairedText.contains("print(\"hi\")"))
        assertTrue("Python2 raw_input fixed", py.repairedText.contains("input('name')"))
        assertTrue("Python2 xrange fixed", py.repairedText.contains("range(3)"))
        assertTrue("Python == None fixed", py.repairedText.contains("x is None"))
        assertTrue("Python2 except fixed", py.repairedText.contains("except ValueError as e:"))
        assertTrue("Python bare except fixed", py.repairedText.contains("except Exception:"))
        assertTrue("Python removed urllib2 flagged unresolved", py.unresolvedIssues.any { !it.resolved && it.severity == com.example.engine.DiagnosticSeverity.ERROR })

        // JS / TS
        val js = fixer.repairSourceFile("src/app.js", "function f(x) { if (x === NaN && typeof x == 'undefind') { return 1;; }")
        assertTrue("JS === NaN fixed", js.repairedText.contains("Number.isNaN(x)"))
        assertTrue("JS typeof typo fixed", js.repairedText.contains("'undefined'"))
        assertTrue("JS stray double semi fixed", !js.repairedText.contains(";;"))
        assertTrue("JS missing closing brace added", js.repairedText.trimEnd().endsWith("}"))

        // JSON (preserves strings, strips comments, trailing comma, Python literals)
        val json = fixer.repairSourceFile("cfg.json", "\uFEFF{\n  // comment\n  \"url\": \"https://a.com,}\",\n  \"ok\": True,\n  \"empty\": None,\n}")
        assertTrue("JSON comment removed", !json.repairedText.contains("// comment"))
        assertTrue("JSON string preserved", json.repairedText.contains("\"https://a.com,}\""))
        assertTrue("JSON trailing comma removed", !json.repairedText.contains("\"empty\": None,"))
        assertTrue("JSON literals fixed", json.repairedText.contains("\"ok\": true") && json.repairedText.contains("\"empty\": null"))

        // XML (removes whitespace before <?xml, escapes bare &, preserves CDATA)
        val xml = fixer.repairSourceFile("res/values/strings.xml", "  \n<?xml version=\"1.0\"?><resources><a>Tom & Jerry</a><b><![CDATA[x & y]]></b></resources>")
        assertTrue("XML leading whitespace removed", xml.repairedText.startsWith("<?xml"))
        assertTrue("XML bare & escaped", xml.repairedText.contains("Tom &amp; Jerry"))
        assertTrue("XML CDATA untouched", xml.repairedText.contains("<![CDATA[x & y]]>"))

        // HTML & CSS
        val html = fixer.repairSourceFile("index.html", "<html><body><a href=\"https://x.com\" target=\"_blank\">Go</a>")
        assertTrue("HTML doctype added", html.repairedText.startsWith("<!DOCTYPE html>"))
        assertTrue("HTML rel noopener added", html.repairedText.contains("noopener noreferrer"))
        assertTrue("HTML closing tags added", html.repairedText.contains("</body>") && html.repairedText.contains("</html>"))
        val css = fixer.repairSourceFile("style.css", "body {\n  color: red\n  font-size: 14px;;\n/* open")
        assertTrue("CSS missing semicolon added", css.repairedText.contains("color: red;"))
        assertTrue("CSS double semi cleaned", !css.repairedText.contains(";;"))
        assertTrue("CSS unclosed comment closed", css.repairedText.contains("*/"))

        // C / C++
        val cRes = fixer.repairSourceFile("main.c", "void main() { char b[10]; gets(b); printf(\"%s\", b); }")
        assertTrue("C stdio added", cRes.repairedText.contains("#include <stdio.h>"))
        assertTrue("C void main fixed", cRes.repairedText.contains("int main("))
        assertTrue("C gets replaced", cRes.repairedText.contains("fgets(b, sizeof(b), stdin)"))
        val cppRes = fixer.repairSourceFile("main.cpp", "int main() { std::auto_ptr<int> p; std::cout << 1; }")
        assertTrue("C++ iostream & memory added", cppRes.repairedText.contains("#include <iostream>") && cppRes.repairedText.contains("#include <memory>"))
        assertTrue("C++ auto_ptr upgraded", cppRes.repairedText.contains("std::unique_ptr<"))

        // Kotlin, Java, Dart
        val kt = fixer.repairSourceFile("Main.kt", "package com.a;\nimport android.support.v7.app.AppCompatActivity;\nimport android.support.v7.app.AppCompatActivity;\nfun x(a: String?) = a!!")
        assertTrue("Kotlin stray semi removed", !kt.repairedText.contains("package com.a;"))
        assertTrue("Kotlin AndroidX migrated", kt.repairedText.contains("androidx.appcompat.app.AppCompatActivity"))
        assertTrue("Kotlin duplicate import removed", kt.repairedText.split("AppCompatActivity").size - 1 == 1)
        assertTrue("Kotlin !! warned", kt.unresolvedIssues.any { it.title.contains("!!") })

        val java = fixer.repairSourceFile("Main.java", "class A { boolean f(String s){ Integer n = new Integer(5); return s == \"\"; } }")
        assertTrue("Java boxed ctor fixed", java.repairedText.contains("Integer.valueOf(5)"))
        assertTrue("Java empty string ref fixed", java.repairedText.contains("\"\".equals(s)"))

        val dart = fixer.repairSourceFile("main.dart", "Widget b() => RaisedButton(onPressed: (){}, child: Text('hi', style: ThemeData.of(ctx).textTheme.headline6));")
        assertTrue("Flutter RaisedButton fixed", dart.repairedText.contains("ElevatedButton("))
        assertTrue("Flutter ThemeData.of fixed", dart.repairedText.contains("Theme.of("))
        assertTrue("Flutter headline6 fixed", dart.repairedText.contains(".titleLarge"))

        // Rust, Go, C#, PHP, Ruby, Swift, Shell, YAML, Gradle, Lua
        val rs = fixer.repairSourceFile("main.rs", "fn main() { println(\"hi\"); let _ = try!(foo()); }")
        assertTrue("Rust println! fixed", rs.repairedText.contains("println!(\"hi\")"))
        assertTrue("Rust try! fixed", rs.repairedText.contains("(foo())?"))

        val go = fixer.repairSourceFile("main.go", "func main() {}")
        assertTrue("Go missing package flagged", go.unresolvedIssues.any { !it.resolved && it.severity == com.example.engine.DiagnosticSeverity.ERROR })

        val cs = fixer.repairSourceFile("Program.cs", "using System;\nusing System;\nclass P { void M() { console.writeline(\"x\"); } }")
        assertTrue("C# dup using removed", cs.repairedText.split("using System;").size - 1 == 1)
        assertTrue("C# Console.WriteLine casing fixed", cs.repairedText.contains("Console.WriteLine("))

        val php = fixer.repairSourceFile("index.php", "<? echo 'hi'; mysql_query('SELECT 1'); ?>")
        assertTrue("PHP short tag expanded", php.repairedText.contains("<?php "))
        assertTrue("PHP removed mysql_query flagged", php.unresolvedIssues.any { !it.resolved && it.severity == com.example.engine.DiagnosticSeverity.ERROR })

        val rb = fixer.repairSourceFile("run.rb", "puts File.exists?('a')")
        assertTrue("Ruby File.exists? fixed", rb.repairedText.contains("File.exist?"))

        val sw = fixer.repairSourceFile("main.swift", "println(\"hi\")")
        assertTrue("Swift println fixed", sw.repairedText.contains("print(\"hi\")"))

        val sh = fixer.repairSourceFile("build.sh", "echo hi\r\necho bye")
        assertTrue("Shell shebang added", sh.repairedText.startsWith("#!/usr/bin/env bash"))
        assertTrue("Shell CRLF stripped", !sh.repairedText.contains('\r'))

        val yml = fixer.repairSourceFile("ci.yml", "name:ci\njobs:\n\tbuild:\n\t\turl:https://example.com")
        assertTrue("YAML tabs converted", !yml.repairedText.contains('\t'))
        assertTrue("YAML colon space inserted", yml.repairedText.contains("name: ci"))
        assertTrue("YAML URL preserved", yml.repairedText.contains("https://example.com"))

        val gradle = fixer.repairSourceFile("build.gradle", "repositories { jcenter() }\ndependencies { compile 'a:b:1' }")
        assertTrue("Gradle jcenter migrated", gradle.repairedText.contains("mavenCentral()"))
        assertTrue("Gradle compile migrated", gradle.repairedText.contains("implementation 'a:b:1'"))

        val lua = fixer.repairSourceFile("game.lua", "local n = table.getn(items)")
        assertTrue("Lua table.getn fixed", lua.repairedText.contains("#(items)"))

        // Merge conflict marker flagged honestly (never discarded)
        val conflict = fixer.repairSourceFile("app.kt", "<<<<<<< HEAD\nval a = 1\n=======\nval a = 2\n>>>>>>> main")
        assertTrue("Conflict preserved", conflict.repairedText.contains("<<<<<<< HEAD"))
        assertTrue("Conflict flagged unresolved ERROR", conflict.unresolvedIssues.any { !it.resolved && it.severity == com.example.engine.DiagnosticSeverity.ERROR })

        // Makefile tabs must NOT be destroyed
        val mk = fixer.repairSourceFile("Makefile", "all:\r\n\techo ok")
        assertTrue("Makefile CRLF fixed", !mk.repairedText.contains('\r'))
        assertTrue("Makefile recipe tab preserved", mk.repairedText.contains("\techo ok"))
    }

    @Test
    fun semanticAnalyzerPackagePinAndSandboxTest() {
        // 1. SemanticTypeAnalyzer catches real cross-file & logic/type bugs
        val files = listOf(
            com.example.engine.ProjectFileEntry(
                path = "index.html",
                content = "<html><head><script src=\"./missing.js\"></script></head><body></body></html>".toByteArray(),
            ),
            com.example.engine.ProjectFileEntry(
                path = "src/app.kt",
                content = """
                    val count: Int = "not_a_number"
                    fun calc(x: Int): Int {
                        if (x == x) {
                            val y = x / 0
                            return y
                            val dead = 123
                        }
                        while (true) {
                            val z = 1
                        }
                        try { val a = 1 } catch (e: Exception) {}
                    }
                """.trimIndent().toByteArray(),
            ),
            com.example.engine.ProjectFileEntry(
                path = "src/app.js",
                content = "import './nope.js';\nfunction f() { return 1; }\nfunction f() { return 2; }\nif (a = 5) {}\nx = x;\n".toByteArray(),
            ),
            com.example.engine.ProjectFileEntry(
                path = "main.c",
                content = "#include \"missing_header.h\"\nint main() { return 0; }\n".toByteArray(),
            ),
        )
        val sem = com.example.engine.SemanticTypeAnalyzer.analyzeProject(files)
        assertTrue("Semantic analyzer indexed symbols", sem.symbolsIndexed >= 2)
        assertTrue("Missing HTML asset caught", sem.findings.any { it.category == "Missing Asset" && it.title.contains("missing.js") })
        assertTrue("Missing JS import caught", sem.findings.any { it.category == "Module Import" && it.title.contains("./nope.js") })
        assertTrue("Missing C header caught", sem.findings.any { it.category == "Missing Header" && it.title.contains("missing_header.h") })
        assertTrue("Type mismatch caught", sem.findings.any { it.category == "Type Error" })
        assertTrue("Division by zero caught", sem.findings.any { it.category == "Runtime Crash" })
        assertTrue("Unreachable code caught", sem.findings.any { it.category == "Unreachable Code" })
        assertTrue("Infinite loop caught", sem.findings.any { it.category == "Infinite Loop" })
        assertTrue("Empty catch caught", sem.findings.any { it.category == "Error Handling" })
        assertTrue("Duplicate JS symbol caught", sem.findings.any { it.category == "Duplicate Symbol" })
        assertTrue("Assignment in condition caught", sem.findings.any { it.title.contains("assignment inside condition") })
        assertTrue("Self-assignment caught", sem.findings.any { it.title.contains("Self-assignment") })

        // 2. PackageInstallerEngine ecosystem detection & requirements.txt exact pinning
        assertEquals(com.example.engine.PackageEcosystem.PYPI, com.example.engine.PackageInstallerEngine.ecosystemForManifest("requirements.txt"))
        assertEquals(com.example.engine.PackageEcosystem.NPM, com.example.engine.PackageInstallerEngine.ecosystemForManifest("web/package.json"))
        assertEquals(com.example.engine.PackageEcosystem.CARGO, com.example.engine.PackageInstallerEngine.ecosystemForManifest("Cargo.toml"))
        assertEquals(com.example.engine.PackageEcosystem.PUB, com.example.engine.PackageInstallerEngine.ecosystemForManifest("pubspec.yaml"))
        assertEquals(com.example.engine.PackageEcosystem.GO, com.example.engine.PackageInstallerEngine.ecosystemForManifest("go.mod"))
        assertEquals(com.example.engine.PackageEcosystem.PACKAGIST, com.example.engine.PackageInstallerEngine.ecosystemForManifest("composer.json"))
        assertEquals(com.example.engine.PackageEcosystem.RUBYGEMS, com.example.engine.PackageInstallerEngine.ecosystemForManifest("Gemfile"))
        assertEquals(com.example.engine.PackageEcosystem.NUGET, com.example.engine.PackageInstallerEngine.ecosystemForManifest("MyApp.csproj"))

        val pinned = com.example.engine.PackageInstallerEngine.pinRequirementsTxt(
            "# deps\nrequests>=2.0\nPillow\nflask\n",
            mapOf("requests" to "2.32.3", "pillow" to "11.0.0"),
        )
        assertTrue("requests pinned", pinned.contains("requests==2.32.3"))
        assertTrue("Pillow pinned case-insensitively", pinned.contains("Pillow==11.0.0"))
        assertTrue("unmatched line preserved", pinned.contains("\nflask\n"))
        assertTrue("comment preserved", pinned.startsWith("# deps\n"))

        // 3. ApkSandboxTester static verification rejects corrupt/empty APK and validates missing entries honestly
        val badApk = java.io.File.createTempFile("bad_test_", ".apk")
        try {
            badApk.writeBytes(ByteArray(0))
            val emptyChecks = com.example.engine.ApkSandboxTester.runStaticVerification(badApk)
            assertTrue("Empty APK fails static verification", emptyChecks.any { !it.passed })

            java.util.zip.ZipOutputStream(badApk.outputStream()).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("AndroidManifest.xml"))
                zos.write(byteArrayOf(3, 0, 8, 0))
                zos.closeEntry()
                zos.putNextEntry(java.util.zip.ZipEntry("classes.dex"))
                zos.write("not_a_dex".toByteArray())
                zos.closeEntry()
            }
            val checks = com.example.engine.ApkSandboxTester.runStaticVerification(badApk)
            assertTrue("Invalid DEX magic caught", checks.any { it.name == "classes.dex Integrity" && !it.passed })
            assertTrue("Missing resources.arsc caught", checks.any { it.name == "resources.arsc" && !it.passed })
            assertTrue("Missing signature caught", checks.any { it.name == "APK Signature Entries" && !it.passed })
        } finally {
            badApk.delete()
        }
    }

    @Test
    fun screenshotBugRegressionTest() {
        // 1. Binary .apk with PK magic & null bytes must be classified binary and untouched by SourceErrorFixer
        val fakeApkBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x00, 0x0A, 0x0D, 0x01, 0x02, 0x00, 0x00)
        val baos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(java.util.zip.ZipEntry("app/src/main/assets/apk_engine/base_runtime.apk"))
            zos.write(fakeApkBytes)
            zos.closeEntry()
            zos.putNextEntry(java.util.zip.ZipEntry("app/src/main/assets/apk_engine/mystery_blob.dat"))
            zos.write(fakeApkBytes)
            zos.closeEntry()
        }
        val proj = ProjectAnalyzer.analyzeZipBytes("self.zip", baos.toByteArray())
        val apkEntry = proj.files.first { it.path.endsWith("base_runtime.apk") }
        val blobEntry = proj.files.first { it.path.endsWith("mystery_blob.dat") }
        assertTrue("APK file must be marked binary", apkEntry.isBinary)
        assertTrue("Unknown binary blob with PK/null bytes must be marked binary", blobEntry.isBinary)

        val map = LinkedHashMap<String, com.example.engine.ProjectFileEntry>()
        proj.files.forEach { map[it.path] = it }
        // Even if caller mistakenly passed isBinary = false, SourceErrorFixer must still skip binary bytes!
        map["forced.dat"] = blobEntry.copy(path = "forced.dat", isBinary = false)
        val report = com.example.engine.SourceErrorFixer.repairProject(map, mutableListOf(), 0)
        assertEquals("Binary files must NEVER be repaired/corrupted", 0, report.filesFixed)
        assertTrue("Binary bytes must stay byte-identical", report.files.first { it.path == "forced.dat" }.content.contentEquals(fakeApkBytes))

        // 2. Valid Kotlin file with triple-quoted raw strings, template imports, char literals '}', and '!!' in string/comment
        val kotlinSource = """
            package com.example.gen

            import java.io.File

            object Generator {
                // Note: do not use !! in comments either
                fun buildTemplate(): String {
                    val brace = '}'
                    val tick = '\''
                    val note = "Sample !! inside string"
                    val template = ${"\"\"\""}
                        package demo.sub;
                        import java.util.*;
                        import java.util.*;
                        public class Gen {
                            void run() {
                                if (a != b) { String x = "unclosed { [ ("; }
                                // trailing !! inside raw string
                            }
                    ${"\"\"\""}.trimIndent()
                    return template + brace + tick + note
                }
            }
        """.trimIndent() + "\n"
        val ktRes = com.example.engine.SourceErrorFixer.repairSourceFile("Generator.kt", kotlinSource)
        assertTrue(
            "Valid Kotlin raw string file must have ZERO auto-edits, got: ${ktRes.fixesApplied}",
            ktRes.fixesApplied.isEmpty() && ktRes.repairedText == kotlinSource,
        )
        assertTrue(
            "Valid Kotlin raw string file must have ZERO unresolved errors/warnings, got: ${ktRes.unresolvedIssues.map { it.title }}",
            ktRes.unresolvedIssues.isEmpty(),
        )

        // 3. GitHub Cloud Build 404/403 actionable error message checks
        val classicErr = com.example.engine.CloudBuildEngine.formatWritePermissionError(
            action = "Blob upload",
            owner = "ashfaqkhatri160-ops",
            repo = "Translate-books",
            code = 404,
            oauthScopesHeader = "read:user",
            rawBody = """{"message":"Not Found"}""",
        )
        assertTrue("Should flag missing repo scope: $classicErr", classicErr.contains("repo"))
        assertTrue("Should flag missing workflow scope: $classicErr", classicErr.contains("workflow"))

        val fineGrainedErr = com.example.engine.CloudBuildEngine.formatWritePermissionError(
            action = "Blob upload",
            owner = "ashfaqkhatri160-ops",
            repo = "Translate-books",
            code = 404,
            oauthScopesHeader = "",
            rawBody = """{"message":"Not Found"}""",
        )
        assertTrue("Should mention Fine-grained PAT Contents permission: $fineGrainedErr", fineGrainedErr.contains("Contents: Read & write"))

        // 4. HTML Studio Explorer overflow/XSS guards
        val rustZip = SampleZipGenerator.createZipForLanguage(com.example.engine.LanguageRegistry.findById("rust")!!)
        val rustRaw = ProjectAnalyzer.analyzeZipBytes(rustZip.first, rustZip.second)
        val rustRepaired = AutoFixEngine.inspectAndRepair(
            project = rustRaw,
            appName = "LongPkgApp",
            packageName = "com.apkforge.verylongpackagename1234567890",
            versionName = "1.0.0",
            versionCode = 1,
            minSdk = 24,
            targetSdk = 35,
        )
        val studioHtml = com.example.engine.UniversalTranspiler.buildRunnableAppHtml(
            project = rustRepaired,
            appName = "LongPkgApp",
            packageName = "com.apkforge.verylongpackagename1234567890",
            versionName = "1.0.0",
        )
        assertTrue("Explorer HTML should be generated", studioHtml.contains("Interactive Source Explorer"))
        assertTrue("Explorer CSS must wrap long paths", studioHtml.contains("overflow-wrap:anywhere"))
        assertTrue("Explorer badges must not collide", studioHtml.contains("flex-shrink:0"))
        assertTrue("Explorer must avoid raw innerHTML path injection", studioHtml.contains("pathSpan.textContent = f.path"))
    }

    @Test
    fun fullXmlResourcesJarAndManifestCompilerTest() {
        val stubsJar = File("src/main/assets/apk_engine/android_api_stubs.jar")
        val workDir = File("/tmp/apkforge_full_xml_test").apply { deleteRecursively(); mkdirs() }

        // 1. Compile a tiny external helper .jar using ECJ to simulate libs/helper.jar
        val libSrcDir = File(workDir, "libsrc/com/helper").apply { mkdirs() }
        val libClassesDir = File(workDir, "libcls").apply { mkdirs() }
        val libJava = File(libSrcDir, "Greeter.java")
        libJava.writeText(
            """package com.helper;
public class Greeter {
    public static String greet(String name) { return "Salam, " + name + "!"; }
}
""".trimIndent(),
            Charsets.UTF_8,
        )
        val okLib = org.eclipse.jdt.internal.compiler.batch.Main.compile(
            arrayOf("-1.8", "-proc:none", "-nowarn", "-d", libClassesDir.absolutePath, libJava.absolutePath),
            java.io.PrintWriter(java.io.StringWriter()),
            java.io.PrintWriter(java.io.StringWriter()),
            null,
        )
        assertTrue("Helper library must compile with ECJ", okLib)
        val helperJarBaos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(helperJarBaos).use { zos ->
            val clsFile = File(libClassesDir, "com/helper/Greeter.class")
            zos.putNextEntry(java.util.zip.ZipEntry("com/helper/Greeter.class"))
            zos.write(clsFile.readBytes())
            zos.closeEntry()
        }

        // 2. Build a real Android XML + AndroidX + libs/helper.jar + permissions project ZIP
        val projBaos = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(projBaos).use { zos ->
            fun add(path: String, bytes: ByteArray) {
                zos.putNextEntry(java.util.zip.ZipEntry(path))
                zos.write(bytes)
                zos.closeEntry()
            }
            add(
                "app/src/main/AndroidManifest.xml",
                """<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.fullxml.demo">
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.VIBRATE" />
    <application android:label="@string/app_name" />
</manifest>""".toByteArray(Charsets.UTF_8),
            )
            add(
                "app/src/main/res/values/strings.xml",
                """<resources>
    <string name="app_name">FullXmlApp</string>
    <string name="welcome_msg">Real XML Compiled!</string>
    <string name="btn_label">Tap Me</string>
</resources>""".toByteArray(Charsets.UTF_8),
            )
            add(
                "app/src/main/res/values/colors.xml",
                """<resources>
    <color name="brand_primary">#00E5A0</color>
    <color name="surface_dark">#0E1116</color>
</resources>""".toByteArray(Charsets.UTF_8),
            )
            add(
                "app/src/main/res/values/dimens.xml",
                """<resources>
    <dimen name="card_pad">16dp</dimen>
</resources>""".toByteArray(Charsets.UTF_8),
            )
            add(
                "app/src/main/res/layout/activity_main.xml",
                """<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:background="@color/surface_dark"
    android:padding="@dimen/card_pad">
    <TextView
        android:id="@+id/tvTitle"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:text="@string/welcome_msg"
        android:textColor="@color/brand_primary"
        android:textSize="22sp"
        android:textStyle="bold" />
    <androidx.cardview.widget.CardView
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginTop="12dp">
        <Button
            android:id="@+id/btnCount"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:text="@string/btn_label"
            android:onClick="onBtnTap" />
    </androidx.cardview.widget.CardView>
</LinearLayout>""".toByteArray(Charsets.UTF_8),
            )
            add("app/libs/helper.jar", helperJarBaos.toByteArray())
            add(
                "app/src/main/java/com/fullxml/demo/MainActivity.java",
                """package com.fullxml.demo;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.helper.Greeter;

public class MainActivity extends AppCompatActivity {
    private TextView tv;
    private int count = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        tv = (TextView) findViewById(R.id.tvTitle);
        Button btn = (Button) findViewById(R.id.btnCount);
        int accent = ContextCompat.getColor(this, R.color.brand_primary);
        String msg = getString(R.string.welcome_msg);
        if (tv != null) {
            tv.setTextColor(accent);
            tv.setText(Greeter.greet(msg));
        }
        if (btn != null) {
            btn.setText(getString(R.string.btn_label));
        }
    }

    public void onBtnTap(View v) {
        count++;
        if (tv != null) tv.setText("Taps: " + count);
    }
}
""".toByteArray(Charsets.UTF_8),
            )
        }

        val proj = ProjectAnalyzer.analyzeZipBytes("FullXmlApp.zip", projBaos.toByteArray())
        val compileRes = com.example.engine.NativeDexCompiler.compileProjectToDex(
            stubsJar = stubsJar,
            project = proj,
            appName = "FullXmlApp",
            packageName = "com.fullxml.demo",
            versionName = "2.0.0",
            minSdk = 24,
            workDir = File(workDir, "build"),
        )
        assertTrue(
            "Full XML + AndroidX + JAR project MUST compile natively to DEX!\nErr: ${compileRes.errorSummary}\nLog:\n${compileRes.compilerLog}",
            compileRes.success && compileRes.dexBytes != null,
        )
        assertEquals("Should compile 1 XML layout", 1, compileRes.compiledLayoutCount)
        assertTrue("Should parse values (strings+colors+dimens)", compileRes.compiledValueCount >= 5)
        assertEquals("Should bundle 1 external JAR", 1, compileRes.bundledJarCount)
        assertTrue("Should detect INTERNET permission", "android.permission.INTERNET" in compileRes.manifestPermissions)
        assertTrue("Should detect VIBRATE permission", "android.permission.VIBRATE" in compileRes.manifestPermissions)

        val dexLatin = String(compileRes.dexBytes!!, Charsets.ISO_8859_1)
        assertEquals("Output must be valid Dalvik DEX", "dex\n", compileRes.dexBytes!!.copyOfRange(0, 4).toString(Charsets.US_ASCII))
        assertTrue("DEX must contain compiled ApkForgeInflater", dexLatin.contains("ApkForgeInflater"))
        assertTrue("DEX must contain compiled ApkForgeResources", dexLatin.contains("ApkForgeResources"))
        assertTrue("DEX must contain bundled JAR class com/helper/Greeter", dexLatin.contains("com/helper/Greeter"))

        // 3. Verify binary AXML permission injection round-trip on real base_runtime.apk manifest
        val baseApk = File("src/main/assets/apk_engine/base_runtime.apk").readBytes()
        var baseAxml: ByteArray? = null
        ZipInputStream(baseApk.inputStream()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                if (e.name == "AndroidManifest.xml") baseAxml = zis.readBytes()
                zis.closeEntry()
            }
        }
        val patchedAxml = AxmlEditor.patchManifest(
            axmlBytes = baseAxml!!,
            newPackageName = "com.fullxml.demo",
            newVersionCode = 2,
            newVersionName = "2.0.0",
            newMinSdk = 24,
            newTargetSdk = 35,
            extraPermissions = compileRes.manifestPermissions,
        )
        val parsed = AxmlEditor.parseManifest(patchedAxml)
        assertEquals("com.fullxml.demo", parsed.packageName)
        assertEquals(2, parsed.versionCode)
        assertTrue("Injected INTERNET must parse back from binary AXML: ${parsed.permissions}", "android.permission.INTERNET" in parsed.permissions)
        assertTrue("Injected VIBRATE must parse back from binary AXML: ${parsed.permissions}", "android.permission.VIBRATE" in parsed.permissions)

        workDir.deleteRecursively()
    }

    @Test
    fun heavyEcosystemScaffoldingAndWorkflowTest() {
        val scaffolder = com.example.engine.HeavyProjectScaffolder
        val templates = com.example.engine.CloudWorkflowTemplates

        fun makeProject(type: com.example.engine.ProjectType, name: String, files: List<Pair<String, String>>) =
            com.example.engine.ScannedProject(
                sourceZipName = "$name.zip",
                projectType = type,
                detectedAppName = name,
                detectedPackageName = "com.heavy.demo",
                detectedVersionName = "1.2.3",
                detectedEntryPoint = files.firstOrNull()?.first ?: "",
                files = files.map { (p, c) ->
                    com.example.engine.ProjectFileEntry(path = p, content = c.toByteArray(Charsets.UTF_8))
                },
                issues = emptyList(),
            )

        // 1. Bare Rust project -> scaffolds JNI host loading libmy_crypto.so without overwriting Cargo.toml
        val customCargo = "[package]\nname = \"my-crypto\"\nversion = \"1.0.0\"\n[lib]\nname = \"my_crypto\"\ncrate-type = [\"cdylib\"]\n"
        val rustProj = makeProject(com.example.engine.ProjectType.RUST, "RustDemo", listOf("Cargo.toml" to customCargo, "src/lib.rs" to "// user rust"))
        val rustAuditBefore = scaffolder.auditProjectReadiness(rustProj)
        assertTrue("Bare Rust should report missing host", !rustAuditBefore.isReadyForCloudApk)
        val rustScaf = scaffolder.scaffoldMissingHostFiles(rustProj, "RustDemo", "com.heavy.rust", "1.2.3", 4)
        assertEquals("User Cargo.toml MUST NOT be overwritten", customCargo, rustScaf.project.files.first { it.path == "Cargo.toml" }.textContent())
        val rustAct = rustScaf.project.files.firstOrNull { it.path.endsWith("MainActivity.kt") }?.textContent().orEmpty()
        assertTrue("Rust host MainActivity must load my_crypto", rustAct.contains("System.loadLibrary(\"my_crypto\")"))
        assertTrue("Rust audit after scaffold must be ready", scaffolder.auditProjectReadiness(rustScaf.project).isReadyForCloudApk)

        // 2. Bare C/C++ project -> scaffolds CMakeLists.txt with 16KB flag & Gradle externalNativeBuild host
        val cppProj = makeProject(com.example.engine.ProjectType.C_CPP, "CppDemo", listOf("src/main/cpp/native.cpp" to "int add(int a,int b){return a+b;}"))
        val cppScaf = scaffolder.scaffoldMissingHostFiles(cppProj, "CppDemo", "com.heavy.cpp")
        assertTrue("CMakeLists must include 16KB linker flag", cppScaf.project.files.first { it.path == "CMakeLists.txt" }.textContent().contains("max-page-size=16384"))
        assertTrue("app/build.gradle.kts must configure cmake", cppScaf.project.files.first { it.path == "app/build.gradle.kts" }.textContent().contains("externalNativeBuild"))
        assertTrue("C++ audit after scaffold must be ready", scaffolder.auditProjectReadiness(cppScaf.project).isReadyForCloudApk)

        // 3. Bare Go project -> scaffolds go.mod & Gradle host wrapping app/libs/golib.aar
        val goProj = makeProject(com.example.engine.ProjectType.GO_LANG, "GoDemo", listOf("main.go" to "package main\nfunc Hello() string { return \"hi\" }"))
        val goScaf = scaffolder.scaffoldMissingHostFiles(goProj, "GoDemo", "com.heavy.go")
        assertTrue("Go host must include libs/*.aar", goScaf.project.files.first { it.path == "app/build.gradle.kts" }.textContent().contains("*.aar"))
        assertTrue("Go audit after scaffold must be ready", scaffolder.auditProjectReadiness(goScaf.project).isReadyForCloudApk)

        // 4. Bare .NET project -> scaffolds net8.0-android .csproj, AndroidManifest.xml, MainActivity.cs
        val csProj = makeProject(com.example.engine.ProjectType.CSHARP_UNITY, "DotNetDemo", listOf("Logic.cs" to "class Logic {}"))
        val csScaf = scaffolder.scaffoldMissingHostFiles(csProj, "DotNetDemo", "com.heavy.dotnet")
        val csprojTxt = csScaf.project.files.first { it.path.endsWith(".csproj") }.textContent()
        assertTrue(".csproj must target net8.0-android", csprojTxt.contains("net8.0-android"))
        assertTrue(".NET audit after scaffold must be ready", scaffolder.auditProjectReadiness(csScaf.project).isReadyForCloudApk)

        // 5. Bare Flutter & Gradle/Compose projects
        val flProj = makeProject(com.example.engine.ProjectType.FLUTTER, "FlDemo", listOf("lib/main.dart" to "void main(){}"))
        val flScaf = scaffolder.scaffoldMissingHostFiles(flProj, "FlDemo", "com.heavy.fl")
        assertTrue("Flutter scaffold must preserve lib/main.dart", flScaf.project.files.first { it.path == "lib/main.dart" }.textContent() == "void main(){}")
        assertTrue("Flutter audit after scaffold must be ready", scaffolder.auditProjectReadiness(flScaf.project).isReadyForCloudApk)

        val grProj = makeProject(com.example.engine.ProjectType.ANDROID_PROJECT, "ComposeDemo", listOf("app/src/main/java/A.kt" to "class A"))
        val grScaf = scaffolder.scaffoldMissingHostFiles(grProj, "ComposeDemo", "com.heavy.compose")
        val grBuild = grScaf.project.files.first { it.path == "app/build.gradle.kts" }.textContent()
        assertTrue("Compose scaffold must enable compose plugin", grBuild.contains("kotlin.plugin.compose"))
        assertTrue("Compose scaffold must disable legacy JNI packaging (16KB)", grBuild.contains("useLegacyPackaging = false"))
        assertTrue("Compose scaffold must hook KEYSTORE_PASSWORD signing", grBuild.contains("KEYSTORE_PASSWORD"))
        assertTrue("Gradle/Compose audit after scaffold must be ready", scaffolder.auditProjectReadiness(grScaf.project).isReadyForCloudApk)

        // 6. Workflow YAML matrix test for all 6 heavy ecosystems (Release AAB, JDK 21, NDK r27, 16KB, Cache, Secrets)
        val matrixCfg = com.example.engine.CloudBuildConfig(
            buildType = "release",
            outputFormat = "aab",
            abis = setOf("arm64-v8a", "x86_64"),
            jdkVersion = 21,
            ndkVersion = "27.2.12479018",
            enableCache = true,
            enableProguard = true,
            align16Kb = true,
            signFromSecrets = true,
        )
        val heavyTypes = listOf(
            com.example.engine.ProjectType.ANDROID_PROJECT,
            com.example.engine.ProjectType.FLUTTER,
            com.example.engine.ProjectType.RUST,
            com.example.engine.ProjectType.C_CPP,
            com.example.engine.ProjectType.GO_LANG,
            com.example.engine.ProjectType.CSHARP_UNITY,
        )
        for (eco in heavyTypes) {
            val yml = templates.generateWorkflowYaml(eco, "HeavyApp", "com.heavy.app", "3.0.0", 9, matrixCfg)
            assertTrue("$eco YAML must use JDK 21", yml.contains("java-version: '21'"))
            assertTrue("$eco YAML must decode KEYSTORE_BASE64", yml.contains("KEYSTORE_BASE64"))
            assertTrue("$eco YAML must include concurrency cancel", yml.contains("cancel-in-progress: true"))
            assertTrue("$eco YAML must include .aab upload path", yml.contains(".aab"))
        }
        val rustYml = templates.generateWorkflowYaml(com.example.engine.ProjectType.RUST, "R", config = matrixCfg)
        assertTrue("Rust YAML must pass 16KB RUSTFLAGS", rustYml.contains("max-page-size=16384"))
        assertTrue("Rust YAML must cache with Swatinem/rust-cache", rustYml.contains("Swatinem/rust-cache@v2"))
        assertTrue("Rust YAML must target x86_64", rustYml.contains("x86_64-linux-android"))
        val cppYml = templates.generateWorkflowYaml(com.example.engine.ProjectType.C_CPP, "C", config = matrixCfg)
        assertTrue("C++ YAML must use NDK r27", cppYml.contains("27.2.12479018"))
        assertTrue("C++ YAML must pass 16KB linker flag", cppYml.contains("max-page-size=16384"))
        val flYml = templates.generateWorkflowYaml(com.example.engine.ProjectType.FLUTTER, "F", config = matrixCfg)
        assertTrue("Flutter YAML must build appbundle", flYml.contains("flutter build appbundle --release"))
        assertTrue("Flutter YAML must obfuscate when ProGuard enabled", flYml.contains("--obfuscate"))
        val dotnetYml = templates.generateWorkflowYaml(com.example.engine.ProjectType.CSHARP_UNITY, "D", config = matrixCfg)
        assertTrue(".NET YAML must cache NuGet", dotnetYml.contains(".nuget/packages"))
        assertTrue(".NET YAML must set AndroidPackageFormat=aab", dotnetYml.contains("AndroidPackageFormat=aab"))

        // 7. Smart artifact selection & compiler log error summary
        val bestApk = com.example.engine.CloudBuildEngine.pickBestArtifactEntry(
            listOf(
                "app-debug-androidTest.apk",
                "app-armeabi-v7a-unsigned.apk",
                "app-arm64-v8a-release-signed.apk",
                "app-release.aab",
            )
        )
        assertEquals("app-arm64-v8a-release-signed.apk", bestApk)
        val bestAab = com.example.engine.CloudBuildEngine.pickBestArtifactEntry(listOf("bundle/app-release.aab", "../evil.apk"))
        assertEquals("bundle/app-release.aab", bestAab)

        val logSummary = com.example.engine.CloudBuildEngine.extractErrorSummaryFromLogs(
            "2026-12-29T01:00:00.000Z Starting build\n2026-12-29T01:00:02.000Z error[E0425]: cannot find value `x`\n2026-12-29T01:00:03.000Z FAILURE: Build failed with an exception."
        )
        assertTrue("Log summary must highlight Rust error[E0425]", logSummary.contains("error[E0425]"))
        assertTrue("Log summary must highlight Gradle FAILURE", logSummary.contains("FAILURE:"))
    }

    @Test
    fun professionalApkHardeningAndSourceFixSafetyTest() {
        // 1. JAR MANIFEST.MF 72-byte UTF-8 folding
        val longEntry = "Name: assets/very/deep/folder/name/with/unicode_\u0627\u0631\u062f\u0648/and/a/really/long/filename_for_android_signing_spec_check.dat"
        val folded = com.example.engine.ApkSignerEngine.wrapManifestLine72(longEntry)
        assertTrue("Folded manifest header must end with CRLF", folded.endsWith("\r\n"))
        val foldedLines = folded.removeSuffix("\r\n").split("\r\n")
        assertTrue("Long Name header must fold across lines", foldedLines.size >= 2)
        for ((idx, fl) in foldedLines.withIndex()) {
            assertTrue("Folded line $idx exceeds 72 UTF-8 bytes (${fl.toByteArray(Charsets.UTF_8).size})", fl.toByteArray(Charsets.UTF_8).size <= 72)
            if (idx > 0) assertTrue("Continuation line must begin with single space", fl.startsWith(" "))
        }

        // 2. writeStandardZip skips Zip-Slip & duplicate entries cleanly
        val tmpZip = File("/tmp/apkforge_hardened_zip_test.zip").apply { delete() }
        com.example.engine.ApkSignerEngine.writeStandardZip(
            listOf(
                "res/ok.txt" to "v1".toByteArray(),
                "res/ok.txt" to "v2".toByteArray(),
                "../evil.txt" to "bad".toByteArray(),
                "a/../../evil2.txt" to "bad2".toByteArray(),
            ),
            tmpZip,
        )
        java.util.zip.ZipFile(tmpZip).use { zf ->
            val names = zf.entries().asSequence().map { it.name }.toList()
            assertEquals(listOf("res/ok.txt"), names)
            assertEquals("v1", zf.getInputStream(zf.getEntry("res/ok.txt")).bufferedReader().readText())
        }
        tmpZip.delete()

        // 3. ELF64 PT_LOAD 16 KB alignment checker
        fun makeSyntheticElf64(pAlign: Long): ByteArray {
            val buf = java.nio.ByteBuffer.allocate(128).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            buf.put(0, 0x7F.toByte())
            buf.put(1, 'E'.code.toByte())
            buf.put(2, 'L'.code.toByte())
            buf.put(3, 'F'.code.toByte())
            buf.put(4, 2.toByte()) // ELFCLASS64
            buf.put(5, 1.toByte()) // ELFDATA2LSB
            buf.putLong(32, 64L) // e_phoff
            buf.putShort(54, 56.toShort()) // e_phentsize
            buf.putShort(56, 1.toShort()) // e_phnum
            buf.putInt(64, 1) // PT_LOAD
            buf.putLong(64 + 48, pAlign) // p_align
            return buf.array()
        }
        assertTrue("ELF64 16KB PT_LOAD must pass", com.example.engine.ApkInspector.checkElfLoadAlignment16Kb(makeSyntheticElf64(16384L)))
        assertTrue("ELF64 64KB PT_LOAD must pass", com.example.engine.ApkInspector.checkElfLoadAlignment16Kb(makeSyntheticElf64(65536L)))
        assertTrue("ELF64 4KB PT_LOAD must fail 16KB check", !com.example.engine.ApkInspector.checkElfLoadAlignment16Kb(makeSyntheticElf64(4096L)))

        // 4. AxmlEditor handles truncated/corrupt manifest bytes without throwing
        val corruptAxml = ByteArray(48) { 0xFF.toByte() }
        val safeParsed = com.example.engine.AxmlEditor.parseManifest(corruptAxml)
        assertTrue("Corrupt AXML must not crash parseManifest", safeParsed.packageName.isNotBlank() || safeParsed.packageName.isEmpty())

        // 5. SourceErrorFixer: single-quoted strings in JS/TS/Dart/CSS MUST NOT trigger delimiter errors
        val fixer = com.example.engine.SourceErrorFixer
        val jsQuotes = fixer.repairSourceFile(
            "src/parser.js",
            "const bad = [']', '}', ')'];\nfunction check(s) { return s === 'x } y' && x == NaN; }\n// const y = x === NaN;\nconst msg = \"a == NaN\";",
        )
        assertTrue("JS single-quoted ']'/'}'/')' must produce ZERO delimiter errors: ${jsQuotes.unresolvedIssues}", jsQuotes.unresolvedIssues.none { it.title.contains("Unexpected") || it.title.contains("Unclosed") })
        assertTrue("JS code == NaN must be fixed", jsQuotes.repairedText.contains("Number.isNaN(x)"))
        assertTrue("JS comment/string NaN must be untouched", jsQuotes.repairedText.contains("// const y = x === NaN;") && jsQuotes.repairedText.contains("\"a == NaN\""))

        // 6. SourceErrorFixer: Kotlin escaped char literal '\\'' and raw """"""" MUST NOT corrupt delimiters!
        val ktEscaped = fixer.repairSourceFile(
            "Parser.kt",
            "fun test(c: Char): Boolean {\n  val raw = \"\"\"hello { }\"\"\"\"\n  return c == '\\'' || c == ']' || c == '}'\n}\nimport kotlinx.android.synthetic.main.activity_main.*",
        )
        assertTrue("Kotlin escaped '\\'' and ']'/'}' must produce ZERO delimiter errors: ${ktEscaped.unresolvedIssues}", ktEscaped.unresolvedIssues.none { it.title.contains("Unexpected") || it.title.contains("Unclosed") })
        assertTrue("Kotlin kotlinx.android.synthetic must be flagged ERROR", ktEscaped.unresolvedIssues.any { it.severity == com.example.engine.DiagnosticSeverity.ERROR && it.title.contains("kotlin-android-extensions") })

        // 7. SourceErrorFixer: Rust must NOT corrupt `fn format(...)`, `"print(x)"`, or `// panic(x)`, while fixing bare println("hi")
        val rsSafe = fixer.repairSourceFile(
            "lib.rs",
            "fn format(x: i32) -> i32 { x }\n// panic(\"nope\")\nfn main() {\n  let s = \"print(hello)\";\n  println(\"hi\");\n}",
        )
        assertTrue("Rust fn format(...) must stay intact", rsSafe.repairedText.contains("fn format(x: i32)"))
        assertTrue("Rust comment panic(...) must stay intact", rsSafe.repairedText.contains("// panic(\"nope\")"))
        assertTrue("Rust string print(...) must stay intact", rsSafe.repairedText.contains("\"print(hello)\""))
        assertTrue("Rust bare println must become println!", rsSafe.repairedText.contains("println!(\"hi\")"))

        // 8. SourceErrorFixer: Java must NOT corrupt comments or string literals
        val javaSafe = fixer.repairSourceFile(
            "Check.java",
            "class Check {\n  // old: x == \"\"\n  String doc = \"new Integer(1) and a == \\\"\\\"\";\n  boolean ok(String s) { return s == \"\"; }\n}",
        )
        assertTrue("Java comment must stay untouched", javaSafe.repairedText.contains("// old: x == \"\""))
        assertTrue("Java string must stay untouched", javaSafe.repairedText.contains("new Integer(1)"))
        assertTrue("Java real s == \"\" must be fixed", javaSafe.repairedText.contains("\"\".equals(s)"))

        // 9. SourceErrorFixer: Python string protection + mutable default argument warning
        val pySafe = fixer.repairSourceFile(
            "tool.py",
            "def bad(items=[]):\n    msg = \"never use raw_input() or xrange(5)\"\n    return raw_input(msg)\n",
        )
        assertTrue("Python string must keep raw_input() & xrange(5)", pySafe.repairedText.contains("\"never use raw_input() or xrange(5)\""))
        assertTrue("Python code raw_input must become input", pySafe.repairedText.contains("return input(msg)"))
        assertTrue("Python mutable default must warn", pySafe.unresolvedIssues.any { it.title.contains("Mutable default") })

        // 10. SourceErrorFixer: Dart Flutter 3.x migration + WillPopScope warning + C++ headers
        val dartSafe = fixer.repairSourceFile(
            "ui.dart",
            "final note = 'RaisedButton( and MaterialStateProperty';\nfinal p = MaterialStateProperty.all(MaterialState.selected);\nWidget w() => WillPopScope(onWillPop: () async => true, child: SizedBox());",
        )
        assertTrue("Dart string literal must stay intact", dartSafe.repairedText.contains("'RaisedButton( and MaterialStateProperty'"))
        assertTrue("Dart MaterialStateProperty must migrate", dartSafe.repairedText.contains("WidgetStateProperty.all(WidgetState.selected)"))
        assertTrue("Dart WillPopScope must warn", dartSafe.unresolvedIssues.any { it.title.contains("WillPopScope") })

        val cppHeaders = fixer.repairSourceFile(
            "algo.cpp",
            "// std::cout << ignored\nint run() { std::vector<int> v; std::sort(v.begin(), v.end()); std::unordered_map<int, int> m; return 0; }",
        )
        assertTrue("C++ must add <vector>, <algorithm>, <unordered_map>", cppHeaders.repairedText.contains("#include <vector>") && cppHeaders.repairedText.contains("#include <algorithm>") && cppHeaders.repairedText.contains("#include <unordered_map>"))
        assertTrue("C++ comment std::cout must NOT pull <iostream>", !cppHeaders.repairedText.contains("#include <iostream>"))

        // 11. Flutter Cloud YAML has Gradle Cache & key.properties warning; C++ scaffold has target_include_directories
        val flYml = com.example.engine.CloudWorkflowTemplates.generateWorkflowYaml(com.example.engine.ProjectType.FLUTTER, "FlPro")
        assertTrue("Flutter YAML must include Gradle cache step", flYml.contains("setup-gradle@v4"))
        assertTrue("Flutter YAML must warn if key.properties missing in build.gradle", flYml.contains("does not reference android/key.properties"))
        val cppScaf = com.example.engine.HeavyProjectScaffolder.scaffoldMissingHostFiles(
            com.example.engine.ScannedProject(
                sourceZipName = "Native.zip",
                projectType = com.example.engine.ProjectType.C_CPP,
                detectedAppName = "Native",
                detectedPackageName = "com.test.native",
                detectedVersionName = "1.0.0",
                detectedEntryPoint = "src/main/cpp/native.cpp",
                files = listOf(com.example.engine.ProjectFileEntry("src/main/cpp/native.cpp", "int ok(){return 1;}".toByteArray())),
                issues = emptyList(),
            ),
            appName = "Native",
            packageName = "com.test.native",
        )
        val cmakeText = cppScaf.project.files.first { it.path == "CMakeLists.txt" }.textContent()
        assertTrue("C++ CMake scaffold must include target_include_directories", cmakeText.contains("target_include_directories"))
    }

    @Test
    fun realEndToEndMultiLangAndKotlinPipelineFixesTest() {
        val stubsJar = File("src/main/assets/apk_engine/android_api_stubs.jar")
        assertTrue("Bundled Android API stubs JAR must exist", stubsJar.exists())

        fun assertValidDex(label: String, res: com.example.engine.NativeDexCompileResult) {
            assertTrue("$label compile failed: ${res.errorSummary}\n${res.compilerLog}", res.success)
            val dex = res.dexBytes
            org.junit.Assert.assertNotNull("$label dexBytes must be non-null", dex)
            assertTrue("$label dex header must start with dex\\n", dex!!.size > 112 && String(dex.copyOfRange(0, 4)) == "dex\n")
        }

        fun makeProj(name: String, type: com.example.engine.ProjectType, files: List<Pair<String, String>>, lang: String = ""): com.example.engine.ScannedProject {
            return com.example.engine.ScannedProject(
                sourceZipName = "$name.zip",
                projectType = type,
                detectedAppName = name,
                detectedPackageName = "com.test.${name.lowercase()}",
                detectedVersionName = "1.0.0",
                detectedEntryPoint = files.first().first,
                files = files.map { com.example.engine.ProjectFileEntry(it.first, it.second.toByteArray(Charsets.UTF_8)) },
                issues = emptyList(),
                primaryLanguage = lang,
                runtimeMode = com.example.engine.ApkRuntimeMode.NATIVE_DEX_COMPILER,
            )
        }

        val tmpRoot = File("/tmp/apkforge_multilang_e2e_test").apply { deleteRecursively(); mkdirs() }
        try {
            // 1. Kotlin Activity: findViewById<TextView> MUST infer TextView AND tv.text = "Hello"; MUST NOT swallow ';'
            val ktActivityCode = """
                package com.test.ktui
                import android.app.Activity
                import android.os.Bundle
                import android.widget.TextView
                class MainActivity : Activity() {
                    override fun onCreate(savedInstanceState: Bundle?) {
                        super.onCreate(savedInstanceState)
                        val tv = findViewById<TextView>(R.id.tv_title)
                        tv.text = "Hello ApkForge";
                        setContentView(R.layout.activity_main)
                    }
                }
            """.trimIndent()
            val ktRes = com.example.engine.NativeDexCompiler.compileProjectToDex(
                stubsJar = stubsJar,
                project = makeProj(
                    "KtUi",
                    com.example.engine.ProjectType.ANDROID_PROJECT,
                    listOf(
                        "src/main/java/com/test/ktui/MainActivity.kt" to ktActivityCode,
                        "src/main/res/layout/activity_main.xml" to "<LinearLayout xmlns:android=\"http://schemas.android.com/apk/res/android\"><TextView android:id=\"@+id/tv_title\" android:text=\"Init\"/></LinearLayout>",
                    ),
                    "Kotlin",
                ),
                appName = "KtUi",
                packageName = "com.test.ktui",
                versionName = "1.0.0",
                minSdk = 24,
                workDir = File(tmpRoot, "kt_ui"),
            )
            assertValidDex("Kotlin Activity", ktRes)

            // 2. Orphan top-level Kotlin fun main() script (no class declaration)
            val ktMainCode = """
                fun add(a: Int, b: Int): Int {
                    return a + b
                }
                fun main() {
                    val sum = add(10, 32)
                    println("Sum = ${'$'}sum")
                }
            """.trimIndent()
            val ktMainRes = com.example.engine.NativeDexCompiler.compileProjectToDex(
                stubsJar = stubsJar,
                project = makeProj("KtMain", com.example.engine.ProjectType.ANDROID_PROJECT, listOf("Main.kt" to ktMainCode), "Kotlin"),
                appName = "KtMain",
                packageName = "com.test.ktmain",
                versionName = "1.0.0",
                minSdk = 24,
                workDir = File(tmpRoot, "kt_main"),
            )
            assertValidDex("Kotlin top-level fun main()", ktMainRes)

            // 3. Rust: single-line fn, format!, single-line if, as usize cast, eprintln!
            val rustCode = """
                fn add(a: i32, b: i32) -> i32 { a + b }
                fn main() {
                    let x = add(7, 8);
                    let msg = format!("Total is {}", x);
                    let y = x as usize;
                    if y > 10 { println!("{}", msg); }
                    eprintln!("done={}", y);
                }
            """.trimIndent()
            val rustRes = com.example.engine.NativeDexCompiler.compileProjectToDex(
                stubsJar = stubsJar,
                project = makeProj("RustPro", com.example.engine.ProjectType.RUST, listOf("src/main.rs" to rustCode), "Rust"),
                appName = "RustPro",
                packageName = "com.test.rustpro",
                versionName = "1.0.0",
                minSdk = 24,
                workDir = File(tmpRoot, "rust"),
            )
            assertValidDex("Rust upgraded", rustRes)

            // 4. C++: single-line fn, int64_t, std::max, std::cout with "<<" inside quotes
            val cppCode = """
                #include <iostream>
                int add(int a, int b) { return a + b; }
                int main() {
                    int64_t big = add(20, 22);
                    int m = std::max(10, 25);
                    std::cout << "A << B " << big << " max=" << m << std::endl;
                    return 0;
                }
            """.trimIndent()
            val cppRes = com.example.engine.NativeDexCompiler.compileProjectToDex(
                stubsJar = stubsJar,
                project = makeProj("CppPro", com.example.engine.ProjectType.C_CPP, listOf("main.cpp" to cppCode), "C++"),
                appName = "CppPro",
                packageName = "com.test.cpppro",
                versionName = "1.0.0",
                minSdk = 24,
                workDir = File(tmpRoot, "cpp"),
            )
            assertValidDex("C++ upgraded", cppRes)

            // 5. Go: single-line fn, grouped params (a, b int), fn return type inference for :=
            val goCode = """
                package main
                import "fmt"
                func greet(first, last string) string { return first + " " + last }
                func add(a, b int) int { return a + b }
                func main() {
                    full := greet("Apk", "Forge")
                    total := add(4, 5)
                    if total > 5 { fmt.Println(full, total, len(full)) }
                }
            """.trimIndent()
            val goRes = com.example.engine.NativeDexCompiler.compileProjectToDex(
                stubsJar = stubsJar,
                project = makeProj("GoPro", com.example.engine.ProjectType.GO_LANG, listOf("main.go" to goCode), "Go"),
                appName = "GoPro",
                packageName = "com.test.gopro",
                versionName = "1.0.0",
                minSdk = 24,
                workDir = File(tmpRoot, "go"),
            )
            assertValidDex("Go upgraded", goRes)

            // 6. C# 9-12 top-level statements with string interpolation & .Length
            val csCode = """
                using System;
                string name = "ApkForge";
                var len = name.Length;
                var score = Math.Max(10, 99);
                Console.WriteLine(${'$'}"App={name} len={len} score={score}");
            """.trimIndent()
            val csRes = com.example.engine.NativeDexCompiler.compileProjectToDex(
                stubsJar = stubsJar,
                project = makeProj("CsTop", com.example.engine.ProjectType.CSHARP_UNITY, listOf("Program.cs" to csCode), "C#"),
                appName = "CsTop",
                packageName = "com.test.cstop",
                versionName = "1.0.0",
                minSdk = 24,
                workDir = File(tmpRoot, "cs"),
            )
            assertValidDex("C# top-level", csRes)

            // 7. Complex Rust file with invalid Java-transpiled syntax triggers Safe Native Runner retry -> STILL produces real DEX!
            val complexRust = """
                fn main() {
                    let items: Vec<&str> = vec!["alpha", "beta"];
                    let name = "Forge";
                    println!("Hello " + name);
                    match items.len() {
                        2 => println!("Two items"),
                        _ => println!("Other"),
                    }
                }
            """.trimIndent()
            val complexRes = com.example.engine.NativeDexCompiler.compileProjectToDex(
                stubsJar = stubsJar,
                project = makeProj("RustComplex", com.example.engine.ProjectType.RUST, listOf("src/main.rs" to complexRust), "Rust"),
                appName = "RustComplex",
                packageName = "com.test.rustcomplex",
                versionName = "1.0.0",
                minSdk = 24,
                workDir = File(tmpRoot, "rust_complex"),
            )
            assertValidDex("Complex Rust auto-retry Safe Runner", complexRes)
            assertTrue("Retry diagnostic must be recorded transparently", complexRes.compilerLog.contains("[RETRY]"))

            // 8. Universal language string concatenation evaluation
            val luaProj = makeProj(
                "LuaConcat",
                com.example.engine.ProjectType.LUA,
                listOf(
                    "main.lua" to """
                        local name = "World"
                        local a = 12
                        local b = 30
                        local greeting = "Hello " + name + " = " + (a + b)
                        print(greeting)
                    """.trimIndent()
                ),
                "Lua",
            )
            val safeLua = com.example.engine.MultiLangNativeCompiler.generateSafeNativeRunner(
                project = luaProj,
                appName = "LuaConcat",
                packageName = "com.test.luaconcat",
                versionName = "1.0.0",
            )
            org.junit.Assert.assertNotNull("Safe native runner must generate Java for Lua", safeLua)
            assertTrue("Lua string concat must evaluate to 'Hello World = 42'", safeLua!!.second.contains("Hello World = 42"))
        } finally {
            tmpRoot.deleteRecursively()
        }
    }

    @Test
    fun allSevenHeavyCloudPipelinesAndScaffolderTest() {
        val tmpl = com.example.engine.CloudWorkflowTemplates
        val scaffolder = com.example.engine.HeavyProjectScaffolder

        // 1. Jetpack Compose / Gradle dedicated workflow + unit tests + R8 mapping + verify summary
        val composeCfg = com.example.engine.CloudBuildConfig(
            buildType = "release",
            outputFormat = "aab",
            jdkVersion = 21,
            enableProguard = true,
            runTests = true,
        )
        val composeYaml = tmpl.generateWorkflowYaml(
            com.example.engine.ProjectType.ANDROID_PROJECT, "Compose Pro", "com.demo.composepro", "2.0.0", 5, composeCfg
        )
        assertTrue("Compose workflow must install SDK platform", composeYaml.contains("platforms;android-35"))
        assertTrue("Compose workflow must run unit tests when enabled", composeYaml.contains("./gradlew testDebugUnitTest"))
        assertTrue("Compose workflow must upload mapping.txt", composeYaml.contains("mapping.txt"))
        assertTrue("Compose workflow must include apksigner + SHA-256 summary", composeYaml.contains("apksigner") && composeYaml.contains("GITHUB_STEP_SUMMARY") && composeYaml.contains("apkforge-checksums.txt"))
        assertTrue("Compose workflow must expose workflow_dispatch inputs", composeYaml.contains("inputs:"))

        // 2. Flutter: split-per-abi + obfuscate + symbols + tests + key.properties warning
        val flutterCfg = com.example.engine.CloudBuildConfig(
            buildType = "release",
            outputFormat = "apk",
            enableProguard = true,
            splitPerAbi = true,
            runTests = true,
        )
        val flutterYaml = tmpl.generateWorkflowYaml(
            com.example.engine.ProjectType.FLUTTER, "Flutter Pro", "com.demo.flutterpro", "1.2.0", 3, flutterCfg
        )
        assertTrue("Flutter must pass --split-per-abi", flutterYaml.contains("--split-per-abi"))
        assertTrue("Flutter must pass --obfuscate", flutterYaml.contains("--obfuscate --split-debug-info=build/symbols"))
        assertTrue("Flutter must upload debug symbols", flutterYaml.contains("build/symbols/**"))
        assertTrue("Flutter must run flutter test when enabled", flutterYaml.contains("flutter test"))
        assertTrue("Flutter must verify 16KB ELF alignment", flutterYaml.contains("check_elf_16kb"))

        // 3. Rust: prebuilt cargo-ndk + cdylib warning + 16KB RUSTFLAGS + readelf
        val rustYaml = tmpl.generateWorkflowYaml(
            com.example.engine.ProjectType.RUST, "Rust Native", "com.demo.rustnative", "1.0.0", 1,
            com.example.engine.CloudBuildConfig(align16Kb = true, enableCache = true),
        )
        assertTrue("Rust must install prebuilt cargo-ndk", rustYaml.contains("taiki-e/install-action@cargo-ndk"))
        assertTrue("Rust must check cdylib in Cargo.toml", rustYaml.contains("cdylib"))
        assertTrue("Rust must export 16KB RUSTFLAGS", rustYaml.contains("max-page-size=16384"))
        assertTrue("Rust must cache with rust-cache", rustYaml.contains("Swatinem/rust-cache@v2"))
        assertTrue("Rust must inspect ELF with readelf", rustYaml.contains("readelf -l"))

        // 4. C/C++ NDK: ninja-build + ccache + 16KB linker flag + copy .so to jniLibs
        val cppYaml = tmpl.generateWorkflowYaml(
            com.example.engine.ProjectType.C_CPP, "Cpp Engine", "com.demo.cppengine", "1.0.0", 1,
            com.example.engine.CloudBuildConfig(ndkVersion = "27.2.12479018", align16Kb = true, enableCache = true),
        )
        assertTrue("C++ must install ninja-build", cppYaml.contains("ninja-build"))
        assertTrue("C++ must cache ccache", cppYaml.contains("ccache-ndk"))
        assertTrue("C++ must use selected NDK r27", cppYaml.contains("ndk;27.2.12479018"))
        assertTrue("C++ must inject 16KB linker flag", cppYaml.contains("max-page-size=16384"))
        assertTrue("C++ must copy standalone .so into jniLibs", cppYaml.contains("app/src/main/jniLibs/"))

        // 5. Go gomobile: dynamic Go version + 16KB extldflags + NO silent failure swallowing
        val goYaml = tmpl.generateWorkflowYaml(
            com.example.engine.ProjectType.GO_LANG, "Go Lib", "com.demo.golib", "1.0.0", 1,
            com.example.engine.CloudBuildConfig(goVersion = "1.23", minSdk = 26, align16Kb = true),
        )
        assertTrue("Go must use configured Go 1.23", goYaml.contains("go-version: '1.23'"))
        assertTrue("Go must use minSdk 26 for -androidapi", goYaml.contains("-androidapi 26"))
        assertTrue("Go must pass 16KB extldflags", goYaml.contains("max-page-size=16384"))
        assertTrue("Go must NOT swallow gomobile bind error with '|| go build'", !goYaml.contains("|| go build"))

        // 6a. .NET 9 MAUI Android workload auto-detection
        val mauiYaml = tmpl.generateWorkflowYaml(
            com.example.engine.ProjectType.CSHARP_UNITY, "Maui App", "com.demo.maui", "1.0.0", 1,
            com.example.engine.CloudBuildConfig(isMaui = true, dotnetVersion = "9.0", outputFormat = "aab"),
        )
        assertTrue(".NET 9 MAUI must setup dotnet 9.0.x", mauiYaml.contains("dotnet-version: '9.0.x'"))
        assertTrue(".NET MAUI must install maui-android workload", mauiYaml.contains("maui-android"))
        assertTrue(".NET publish must enable multidex", mauiYaml.contains("AndroidEnableMultiDex=true"))

        // 6b. Unity GameCI workflow
        val unityYaml = tmpl.generateWorkflowYaml(
            com.example.engine.ProjectType.CSHARP_UNITY, "Unity Game", "com.demo.unitygame", "1.0.0", 1,
            com.example.engine.CloudBuildConfig(unityMode = true, outputFormat = "aab"),
        )
        assertTrue("Unity must use game-ci/unity-builder@v4", unityYaml.contains("game-ci/unity-builder@v4"))
        assertTrue("Unity must check UNITY_LICENSE secrets", unityYaml.contains("UNITY_LICENSE"))
        assertTrue("Unity must honor androidAppBundle: true", unityYaml.contains("androidAppBundle: true"))

        // 7. Python Buildozer: pip + .buildozer cache + Ubuntu 24.04 libtinfo6 + release/aab mode
        val pyReleaseYaml = tmpl.generateWorkflowYaml(
            com.example.engine.ProjectType.PYTHON, "Py Tool", "com.demo.pytool", "3.1.0", 4,
            com.example.engine.CloudBuildConfig(buildType = "release", outputFormat = "aab", abis = setOf("arm64-v8a", "x86_64")),
        )
        assertTrue("Python must cache .buildozer", pyReleaseYaml.contains("~/.buildozer"))
        assertTrue("Python must handle Ubuntu 24.04 libtinfo6", pyReleaseYaml.contains("libtinfo6"))
        assertTrue("Python must run buildozer android aab when AAB selected", pyReleaseYaml.contains("buildozer -v android aab"))
        assertTrue("Python must sync android.archs", pyReleaseYaml.contains("arm64-v8a,x86_64"))
        assertTrue("Python must wire P4A release signing env", pyReleaseYaml.contains("P4A_RELEASE_KEYSTORE"))

        // Verify HeavyProjectScaffolder supports all 7 heavy ecosystems including Python, Unity, MAUI, Compose
        assertTrue("Python must be recognized as heavy ecosystem", scaffolder.isHeavyEcosystem(com.example.engine.ProjectType.PYTHON))

        fun mkProj(type: com.example.engine.ProjectType, files: List<Pair<String, String>>): com.example.engine.ScannedProject =
            com.example.engine.ScannedProject(
                sourceZipName = "test.zip",
                projectType = type,
                detectedAppName = "DemoApp",
                detectedPackageName = "com.demo.app",
                detectedVersionName = "1.0.0",
                detectedEntryPoint = files.first().first,
                files = files.map { com.example.engine.ProjectFileEntry(it.first, it.second.toByteArray(Charsets.UTF_8)) },
                issues = emptyList(),
            )

        // Python scaffold creates main.py, requirements.txt, buildozer.spec with selected ABIs
        val pyProj = mkProj(com.example.engine.ProjectType.PYTHON, listOf("helper.py" to "def hi(): return 1\n"))
        val pyAuditBefore = scaffolder.auditProjectReadiness(pyProj)
        assertTrue("Incomplete Python project must report missing scaffold files", pyAuditBefore.missingScaffoldCount >= 2)
        val pyScaffold = scaffolder.scaffoldMissingHostFiles(pyProj, "PyApp", "com.demo.pyapp", "1.2.3", 2, 24, 35, abis = setOf("arm64-v8a", "x86_64"))
        val pyPaths = pyScaffold.project.files.map { it.path }.toSet()
        assertTrue("Scaffold must create main.py", "main.py" in pyPaths)
        assertTrue("Scaffold must create requirements.txt", "requirements.txt" in pyPaths)
        assertTrue("Scaffold must create buildozer.spec", "buildozer.spec" in pyPaths)
        val specContent = pyScaffold.project.files.first { it.path == "buildozer.spec" }.textContent()
        assertTrue("buildozer.spec must include android.archs = arm64-v8a,x86_64", specContent.contains("arm64-v8a,x86_64"))
        assertTrue("buildozer.spec must include android.accept_sdk_license = True", specContent.contains("android.accept_sdk_license = True"))
        assertTrue("Post-scaffold Python audit must be ready", scaffolder.auditProjectReadiness(pyScaffold.project).isReadyForCloudApk)

        // Unity detection & secrets
        val unityProj = mkProj(
            com.example.engine.ProjectType.CSHARP_UNITY,
            listOf(
                "ProjectSettings/ProjectVersion.txt" to "m_EditorVersion: 2022.3.42f1\n",
                "Assets/Scenes/Main.unity" to "%YAML 1.1\n",
            ),
        )
        val unityAudit = scaffolder.auditProjectReadiness(unityProj)
        assertTrue("Unity project must be detected", unityAudit.isUnityProject)
        assertTrue("Unity audit must list UNITY_LICENSE secret", "UNITY_LICENSE" in unityAudit.requiredSecrets)

        // .NET 9 MAUI detection
        val mauiProj = mkProj(
            com.example.engine.ProjectType.CSHARP_UNITY,
            listOf(
                "MyApp.csproj" to "<Project><PropertyGroup><TargetFramework>net9.0-android</TargetFramework><UseMaui>true</UseMaui></PropertyGroup></Project>",
            ),
        )
        val mauiAudit = scaffolder.auditProjectReadiness(mauiProj)
        assertTrue("MAUI project must be detected", mauiAudit.isMauiProject)
        assertEquals("net9.0 must be detected", "9.0", mauiAudit.detectedDotnetVersion)

        // Compose starter MainActivity.kt scaffold + dual key.properties signing
        val emptyAndroid = mkProj(com.example.engine.ProjectType.ANDROID_PROJECT, listOf("README.md" to "# Empty"))
        val androidScaffold = scaffolder.scaffoldMissingHostFiles(emptyAndroid, "ComposeApp", "com.demo.compose", "1.0.0", 1)
        assertTrue(
            "Scaffold must create Compose MainActivity.kt",
            androidScaffold.project.files.any { it.path.endsWith("MainActivity.kt") && it.textContent().contains("enableEdgeToEdge") },
        )
        val appGradle = androidScaffold.project.files.first { it.path == "app/build.gradle.kts" }.textContent()
        assertTrue("app/build.gradle.kts must support both env var and key.properties", appGradle.contains("APKFORGE_KEYSTORE_PATH") && appGradle.contains("key.properties"))
    }

    @Test
    fun gitHubSealedBoxEncryptDecryptRoundTripTest() {
        val recipientSecret = ByteArray(32) { (it * 7 + 13).toByte() }
        val recipientPublic = com.example.engine.GitHubSealedBox.publicKeyFromSecret(recipientSecret)
        val ephSeed = ByteArray(32) { (it * 11 + 5).toByte() }
        val secretMsg = "ApkForge-Signing-Secret-2026!@#\$%^&*()"
        val sealed = com.example.engine.GitHubSealedBox.sealBytes(
            message = secretMsg.toByteArray(Charsets.UTF_8),
            recipientPublicKey = recipientPublic,
            ephemeralSecretSeed = ephSeed,
        )
        assertEquals("Libsodium sealed box overhead must be exactly 48 bytes (32 epk + 16 tag)", secretMsg.toByteArray(Charsets.UTF_8).size + 48, sealed.size)
        val opened = com.example.engine.GitHubSealedBox.openBytes(sealed, recipientPublic, recipientSecret)
        assertEquals("Decrypted sealed box must match original secret exactly", secretMsg, String(opened, Charsets.UTF_8))

        // Base64 helper must decode cleanly with exact sealed length
        val pkB64 = java.util.Base64.getEncoder().encodeToString(recipientPublic)
        val sealedB64 = com.example.engine.GitHubSealedBox.sealToBase64("KEY_ALIAS_DEMO", pkB64)
        val decoded = java.util.Base64.getDecoder().decode(sealedB64)
        assertEquals("Base64 sealed box length check", "KEY_ALIAS_DEMO".length + 48, decoded.size)
        assertEquals("KEY_ALIAS_DEMO", String(com.example.engine.GitHubSealedBox.openBytes(decoded, recipientPublic, recipientSecret), Charsets.UTF_8))

        // Tampered ciphertext must fail Poly1305 verification
        val tampered = sealed.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 0xFF).toByte() }
        var rejected = false
        try {
            com.example.engine.GitHubSealedBox.openBytes(tampered, recipientPublic, recipientSecret)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("Tampered sealed box must be rejected by Poly1305 MAC", rejected)
    }

    @Test
    fun multiLanguageSettingsAndPlayChecklistTest() {
        // 1. All 4 languages exist with expected RTL flags and non-blank core strings
        val en = com.example.engine.AppLanguage.fromCode("en")
        val ur = com.example.engine.AppLanguage.fromCode("ur")
        val hi = com.example.engine.AppLanguage.fromCode("hi")
        val ar = com.example.engine.AppLanguage.fromCode("ar")
        assertTrue("EN must be LTR", !en.isRtl)
        assertTrue("UR must be RTL", ur.isRtl)
        assertTrue("HI must be LTR", !hi.isRtl)
        assertTrue("AR must be RTL", ar.isRtl)
        listOf(en, ur, hi, ar).forEach { lang ->
            val s = com.example.engine.AppStrings.of(lang)
            assertTrue("${lang.code} tabForge blank", s.tabForge.isNotBlank())
            assertTrue("${lang.code} buildOfflineCta blank", s.buildOfflineCta.isNotBlank())
            assertTrue("${lang.code} buildOnlineCta blank", s.buildOnlineCta.isNotBlank())
            assertTrue("${lang.code} aiInstruction blank", lang.aiInstruction().isNotBlank())
        }

        // 2. StudioSettings persists new fields cleanly
        val sOrig = com.example.engine.StudioSettings(
            appLanguage = "ur",
            lastBuildEngineMode = "ONLINE",
            autoSwitchOnlineForHeavySdks = true,
            notifyCloudBuildDone = false,
        )
        val sParsed = com.example.engine.StudioSettings.fromJson(sOrig.toJson())
        assertEquals("ur", sParsed.appLanguage)
        assertEquals("ONLINE", sParsed.lastBuildEngineMode)
        assertEquals(true, sParsed.autoSwitchOnlineForHeavySdks)
        assertEquals(false, sParsed.notifyCloudBuildDone)

        // 3. ReleasePlayChecklist scores & exports Markdown
        val cfg = com.example.engine.BuildConfigOptions(
            appName = "MyProApp",
            packageName = "com.mycompany.proapp",
            versionName = "2.1.0",
            versionCode = 12,
            targetSdk = 35,
            customIconPngBytes = byteArrayOf(1, 2, 3),
        )
        val checklist = com.example.engine.ReleasePlayChecklist.evaluate(null, cfg, null)
        assertTrue("Checklist must contain 7 checks", checklist.totalCount == 7)
        val md = com.example.engine.ReleasePlayChecklist.exportMarkdown(
            appName = cfg.appName,
            packageName = cfg.packageName,
            versionName = cfg.versionName,
            versionCode = cfg.versionCode,
            releaseNotes = "- Added multi-language support",
            report = checklist,
        )
        assertTrue("Markdown must include app name & version", md.contains("MyProApp — v2.1.0 (Build 12)"))
        assertTrue("Markdown must include release notes", md.contains("Added multi-language support"))
    }

    @Test
    fun proCiEnginesAndApkV3SigningTest() {
        // 1. GitRepoImporter URL parsing (GitHub, shorthand, /tree/branch, GitLab subgroup, invalid)
        val gh = com.example.engine.GitRepoImporter.parseRepoUrl("https://github.com/octocat/hello-world/tree/develop")
        assertTrue("GitHub URL must parse", gh != null && gh.host == com.example.engine.GitHost.GITHUB && gh.ownerPath == "octocat" && gh.repo == "hello-world" && gh.branch == "develop")
        val sh = com.example.engine.GitRepoImporter.parseRepoUrl("acme/mobile-app")
        assertTrue("Shorthand owner/repo must parse", sh != null && sh.host == com.example.engine.GitHost.GITHUB && sh.repo == "mobile-app")
        val gl = com.example.engine.GitRepoImporter.parseRepoUrl("https://gitlab.com/team/sub/my-app/-/tree/main")
        assertTrue("GitLab subgroup URL must parse", gl != null && gl.host == com.example.engine.GitHost.GITLAB && gl.ownerPath == "team/sub" && gl.repo == "my-app" && gl.branch == "main")
        assertTrue("Invalid URL must be rejected", com.example.engine.GitRepoImporter.parseRepoUrl("https://example.com/foo/bar") == null)

        // 2. ExtendedCloudWorkflows (Expo, Capacitor, Tauri, Godot, KMP + self-hosted Docker + bundletool)
        val cfg = com.example.engine.CloudBuildConfig(buildType = "release", outputFormat = "aab")
        val runner = com.example.engine.RunnerConfig(
            useSelfHosted = true,
            runnerLabels = "self-hosted, gpu",
            dockerImage = "ghcr.io/cirruslabs/flutter:stable",
            includeBundletoolUniversalApk = true,
        )
        for (fw in com.example.engine.ExtendedCiFramework.entries.filter { it != com.example.engine.ExtendedCiFramework.AUTO }) {
            val yaml = com.example.engine.ExtendedCloudWorkflows.generateWorkflow(fw, "MyApp", "com.demo.myapp", cfg, runner)
            assertTrue("${fw.id} must configure self-hosted runs-on", yaml.contains("runs-on: [self-hosted, gpu]"))
            assertTrue("${fw.id} must configure Docker container", yaml.contains("image: ghcr.io/cirruslabs/flutter:stable"))
            assertTrue("${fw.id} must be non-empty", yaml.length > 200)
        }
        val patched = com.example.engine.ExtendedCloudWorkflows.applyRunnerAndBundletool(
            yaml = "jobs:\n  build:\n    runs-on: ubuntu-latest\n    steps:\n      - uses: actions/upload-artifact@v4",
            safeArtifact = "my-app",
            runner = runner,
            isAab = true,
        )
        assertTrue("applyRunnerAndBundletool must replace runs-on", patched.contains("runs-on: [self-hosted, gpu]"))
        assertTrue("applyRunnerAndBundletool must inject bundletool step", patched.contains("bundletool.jar"))

        // 3. ManifestAndEnvEngine (permissions, cleartext, ViewBinding, extra Activity, deep link, .env injection)
        val baseProj = com.example.engine.ScannedProject(
            sourceZipName = "test.zip",
            projectType = com.example.engine.ProjectType.ANDROID_PROJECT,
            detectedAppName = "Demo",
            detectedPackageName = "com.demo.app",
            detectedVersionName = "1.0.0",
            detectedEntryPoint = "MainActivity.kt",
            files = listOf(
                com.example.engine.ProjectFileEntry(
                    "app/src/main/AndroidManifest.xml",
                    """<manifest package="com.demo.app"><application><activity android:name=".MainActivity"></activity></application></manifest>""".toByteArray(),
                ),
                com.example.engine.ProjectFileEntry(
                    "app/build.gradle.kts",
                    """android {\n    defaultConfig {\n    }\n}""".toByteArray(),
                ),
            ),
            issues = emptyList(),
            primaryLanguage = "Kotlin",
        )
        val updatedManifestProj = com.example.engine.ManifestAndEnvEngine.applyManifestConfig(
            baseProj,
            com.example.engine.ManifestConfigSnapshot(
                enabledPermissions = setOf("android.permission.INTERNET", "android.permission.CAMERA"),
                usesCleartextTraffic = true,
                viewBindingEnabled = true,
                extraActivityName = "SettingsActivity",
                deepLinkScheme = "apkforge",
            ),
        )
        val manifestText = updatedManifestProj.files.first { it.path.endsWith("AndroidManifest.xml") }.textContent()
        assertTrue("Manifest must include CAMERA permission", manifestText.contains("android.permission.CAMERA"))
        assertTrue("Manifest must enable cleartext", manifestText.contains("usesCleartextTraffic=\"true\""))
        assertTrue("Manifest must register extra activity", manifestText.contains(".SettingsActivity"))
        assertTrue("Manifest must add deep link scheme", manifestText.contains("android:scheme=\"apkforge\""))
        assertTrue("Extra activity XML layout must be created", updatedManifestProj.files.any { it.path.endsWith("activity_settingsactivity.xml") })
        val gradleText = updatedManifestProj.files.first { it.path.endsWith("build.gradle.kts") }.textContent()
        assertTrue("Gradle must enable viewBinding", gradleText.contains("viewBinding = true"))

        val envMap = com.example.engine.ManifestAndEnvEngine.parseEnv("# comment\nAPI_BASE_URL=https://api.test.io\nFLAG=true")
        assertEquals(2, envMap.size)
        val envProj = com.example.engine.ManifestAndEnvEngine.injectEnvIntoProject(updatedManifestProj, envMap)
        assertTrue("Must inject assets/apkforge_env.json", envProj.files.any { it.path == "assets/apkforge_env.json" })
        assertTrue("Must inject BuildConfig fields", envProj.files.first { it.path.endsWith("build.gradle.kts") }.textContent().contains("API_BASE_URL"))

        // 4. PreBuildLinter detects missing Cargo.toml, secret leak, unbalanced braces, and unescaped XML '&'
        val badProj = baseProj.copy(
            projectType = com.example.engine.ProjectType.RUST,
            files = listOf(
                com.example.engine.ProjectFileEntry("src/main.rs", "fn main() { let token = \"ghp_123456789012345678901234\";".toByteArray()),
                com.example.engine.ProjectFileEntry("res/strings.xml", "<resources><string name=\"a\">Tom & Jerry</string></resources>".toByteArray()),
            ),
        )
        val lint = com.example.engine.PreBuildLinter.validate(badProj, targetSdk = 33)
        assertTrue("Lint must flag errors", !lint.isReady && lint.errorCount >= 2)
        assertTrue("Lint must flag unescaped XML '&'", lint.findings.any { it.message.contains("Unescaped '&'") })
        assertTrue("Lint must flag secret leak", lint.findings.any { it.message.contains("secret") })

        // 5. BuildProfileStore JSON round-trip
        val profiles = listOf(
            com.example.engine.SavedBuildProfile(
                name = "Client Flutter",
                languageHint = "Flutter",
                packagePrefix = "com.client",
                buildMode = "ONLINE",
                buildType = "release",
                outputFormat = "aab",
                frameworkId = "kmp",
                useSelfHostedRunner = true,
                dockerImage = "openjdk:17",
            )
        )
        val parsedProfiles = com.example.engine.BuildProfileStore.fromJson(com.example.engine.BuildProfileStore.toJson(profiles))
        assertEquals(1, parsedProfiles.size)
        assertEquals("Client Flutter", parsedProfiles[0].name)
        assertEquals(true, parsedProfiles[0].useSelfHostedRunner)
        assertEquals("openjdk:17", parsedProfiles[0].dockerImage)

        // 6. CloudAiAutoFixer patching
        val patches = listOf(com.example.engine.AiFilePatch(path = "a.kt", content = "fun x() {}"))
        val patchedProj = com.example.engine.CloudAiAutoFixer.applyPatchesToProject(baseProj, patches)
        assertTrue("Patched file must appear in project", patchedProj.files.any { it.path == "a.kt" })

        // 7. APK Signature Scheme v3 block (0xf05368c0) must be embedded alongside verified v1 + v2!
        val tempDir = File("/tmp/apkforge_v3_test").apply { deleteRecursively(); mkdirs() }
        val ksInfo = KeystoreEngine.generateKeystore(
            outputDir = tempDir,
            request = CreateKeystoreRequest(
                label = "V3 Key",
                alias = "v3alias",
                password = "password123",
                commonName = "V3 Test",
            ),
        )
        val creds = KeystoreEngine.loadSigningCredentials(
            filePath = ksInfo.filePath,
            alias = ksInfo.alias,
            storePassword = "password123",
            formatHint = "PKCS12",
        )
        val apkEntries = listOf(
            ApkEntryInput("AndroidManifest.xml", "<manifest/>".toByteArray(), stored = false),
            ApkEntryInput("classes.dex", "dex\n035\u0000".toByteArray(), stored = false),
        )
        val outApk = File(tempDir, "signed_v3.apk")
        ApkSignerEngine.buildAndSignApk(apkEntries, creds, outApk)
        val rawBytes = outApk.readBytes()
        // APK Signature Scheme v3 block ID = 0xf05368c0 in little-endian: C0 68 53 F0
        val v3IdLe = byteArrayOf(0xC0.toByte(), 0x68, 0x53, 0xF0.toByte())
        val hasV3Id = rawBytes.indices.any { i ->
            i + 4 <= rawBytes.size &&
                rawBytes[i] == v3IdLe[0] &&
                rawBytes[i + 1] == v3IdLe[1] &&
                rawBytes[i + 2] == v3IdLe[2] &&
                rawBytes[i + 3] == v3IdLe[3]
        }
        assertTrue("Signed APK must contain APK Signature Scheme v3 block ID (0xf05368c0)", hasV3Id)
        val insp = ApkInspector.inspect(outApk)
        assertTrue("v1 and v2 signatures must remain valid alongside v3", insp.hasV1Signature && insp.v2SignatureValid)
        tempDir.deleteRecursively()
    }

    @Test
    fun offlineProSuiteTest() {
        // 1. WebAssetOptimizer: HTML/CSS/JS minify + string-safe local JS var obfuscation
        val html = "<!-- note -->\n<div>   <span>Hi</span>   </div>"
        val css = "/* c */\nbody { color : red ; margin : 0px ; }"
        val js = "// comment\nconst longCounterName = 42;\nconsole.log(\"longCounterName\", longCounterName);"
        val webProj = com.example.engine.ScannedProject(
            sourceZipName = "web.zip",
            projectType = com.example.engine.ProjectType.WEB_APP,
            detectedAppName = "WebOpt",
            detectedPackageName = "com.demo.webopt",
            detectedVersionName = "1.0.0",
            detectedEntryPoint = "index.html",
            files = listOf(
                com.example.engine.ProjectFileEntry("index.html", html.toByteArray()),
                com.example.engine.ProjectFileEntry("style.css", css.toByteArray()),
                com.example.engine.ProjectFileEntry("app.js", js.toByteArray()),
            ),
            issues = emptyList(),
        )
        val (optProj, minRep) = com.example.engine.WebAssetOptimizer.optimizeProject(webProj, obfuscateJsLocals = true)
        assertEquals(3, minRep.filesProcessed)
        assertTrue("Minifier must save bytes", minRep.bytesSaved > 0L)
        assertTrue("Obfuscator must rename local var", minRep.obfuscatedIdentifiers >= 1)
        val optJs = optProj.files.first { it.path == "app.js" }.textContent()
        assertTrue("String literal must stay preserved during obfuscation: $optJs", optJs.contains("\"longCounterName\""))

        // 2. OfflineCrashRuleEngine detect & auto-fix
        val riskyProj = webProj.copy(
            projectType = com.example.engine.ProjectType.ANDROID_PROJECT,
            files = listOf(
                com.example.engine.ProjectFileEntry("app/src/main/AndroidManifest.xml", "<manifest><application><activity android:name=\".Main\"><intent-filter/></activity></application></manifest>".toByteArray()),
                com.example.engine.ProjectFileEntry("app/src/main/Main.java", "new OkHttpClient(); String u = \"http://api.local\";".toByteArray()),
                com.example.engine.ProjectFileEntry("index.html", "<html><head></head><body>Hi</body></html>".toByteArray()),
            ),
        )
        val beforeCrash = com.example.engine.OfflineCrashRuleEngine.analyze(riskyProj, targetSdk = 34)
        assertTrue("Should flag HIGH risks", beforeCrash.risks.any { it.severity == "HIGH" } && beforeCrash.fixableCount >= 3)
        val (fixedCrashProj, fixedCnt) = com.example.engine.OfflineCrashRuleEngine.applyAutoFixes(riskyProj)
        assertTrue("Should auto-fix >=3 issues", fixedCnt >= 3)
        val afterCrash = com.example.engine.OfflineCrashRuleEngine.analyze(fixedCrashProj, targetSdk = 35)
        assertEquals(100, afterCrash.score)

        // 3. OfflineVisualLayoutEngine XML + Java generation
        val nodes = com.example.engine.OfflineVisualLayoutEngine.defaultNodes("Visual Demo")
        val xml = com.example.engine.OfflineVisualLayoutEngine.generateXml(nodes)
        val java = com.example.engine.OfflineVisualLayoutEngine.generateJavaActivity("com.demo.vis", nodes)
        assertTrue("XML must contain ScrollView & buttons", xml.contains("<ScrollView") && xml.contains("@+id/primaryBtn"))
        assertTrue("Java must contain setContentView & click handler", java.contains("setContentView(R.layout.activity_main)") && java.contains("setOnClickListener"))

        // 4. ProjectSnapshotStore JSON round-trip
        val snaps = listOf(com.example.engine.ProjectSnapshot("abcd1234", "Before Build", 1700000000L, 12, 4096L, "snap_abcd1234.zip"))
        val parsedSnaps = com.example.engine.ProjectSnapshotStore.parseIndex(com.example.engine.ProjectSnapshotStore.encodeIndex(snaps))
        assertEquals(1, parsedSnaps.size)
        assertEquals("Before Build", parsedSnaps[0].label)

        // 5. KeystoreBackupEngine real AES-256-GCM PBKDF2 round-trip + wrong password rejection
        val secret = "REAL_PKCS12_BYTES_123456".toByteArray()
        val enc = com.example.engine.KeystoreBackupEngine.encryptBytes(secret, "StrongPass#99")
        val dec = com.example.engine.KeystoreBackupEngine.decryptBytes(enc, "StrongPass#99")
        assertTrue("AES-256-GCM round-trip must match", dec.contentEquals(secret))
        var rejected = false
        try {
            com.example.engine.KeystoreBackupEngine.decryptBytes(enc, "WrongPass!!")
        } catch (_: Exception) {
            rejected = true
        }
        assertTrue("Wrong password must fail GCM authentication", rejected)

        // 6. OfflineResourceShrinker detects & cleans unused resource
        val resProj = webProj.copy(
            files = listOf(
                com.example.engine.ProjectFileEntry("app/src/main/java/A.java", "class A { int x = R.drawable.used_bg; }".toByteArray()),
                com.example.engine.ProjectFileEntry("app/src/main/res/drawable/used_bg.png", ByteArray(100)),
                com.example.engine.ProjectFileEntry("app/src/main/res/drawable/orphan_pic.png", ByteArray(250)),
            ),
        )
        val unused = com.example.engine.OfflineResourceShrinker.scanUnused(resProj)
        assertEquals(listOf("app/src/main/res/drawable/orphan_pic.png"), unused.unusedPaths)
        val (shrunk, savedBytes) = com.example.engine.OfflineResourceShrinker.removeUnused(resProj, unused.unusedPaths.toSet())
        assertEquals(250L, savedBytes)
        assertTrue("Orphan resource must be removed", shrunk.files.none { it.path.contains("orphan_pic") })

        // 7. Offline SQLite + SharedPreferences Android Java template compiles REAL classes.dex via ECJ + DX!
        val (tplName, tplBytes) = com.example.engine.OfflineSnippetLibrary.createSqlitePrefsTemplateZip()
        val tplProj = ProjectAnalyzer.analyzeZipBytes(tplName, tplBytes)
        val stubsJar = File("src/main/assets/apk_engine/android_api_stubs.jar")
        val wd = File("/tmp/apkforge_sqlite_tpl_test").apply { deleteRecursively(); mkdirs() }
        val compileRes = com.example.engine.NativeDexCompiler.compileProjectToDex(
            stubsJar = stubsJar,
            project = tplProj,
            appName = "Offline Notes",
            packageName = "com.demo.notes",
            versionName = "1.0.0",
            minSdk = 24,
            workDir = wd,
        )
        assertTrue("SQLite + SharedPreferences template must compile cleanly to DEX! Err: ${compileRes.errorSummary}\nLog:\n${compileRes.compilerLog}", compileRes.success && compileRes.dexBytes != null)
        wd.deleteRecursively()
    }
}


