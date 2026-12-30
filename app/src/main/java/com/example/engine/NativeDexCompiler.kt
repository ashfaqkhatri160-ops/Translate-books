package com.example.engine

import android.content.Context
import com.android.dx.cf.direct.DirectClassFile
import com.android.dx.cf.direct.StdAttributeFactory
import com.android.dx.dex.DexOptions
import com.android.dx.dex.cf.CfOptions
import com.android.dx.dex.cf.CfTranslator
import com.android.dx.dex.code.PositionList
import com.android.dx.dex.file.DexFile
import com.android.dx.command.dexer.DxContext
import org.eclipse.jdt.internal.compiler.batch.Main as EcjMain
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

data class NativeDexCompileResult(
    val success: Boolean,
    val dexBytes: ByteArray? = null,
    val extraDexEntries: Map<String, ByteArray> = emptyMap(),
    val compiledClassCount: Int = 0,
    val javaFileCount: Int = 0,
    val kotlinTranspiledCount: Int = 0,
    val compiledLayoutCount: Int = 0,
    val compiledValueCount: Int = 0,
    val bundledJarCount: Int = 0,
    val manifestPermissions: List<String> = emptyList(),
    val launcherClassName: String = "",
    val compilerLog: String = "",
    val errorSummary: String = "",
)

/**
 * REAL 100% in-app Android Java/Kotlin -> JVM Bytecode (.class) -> Dalvik DEX (classes.dex)
 * compiler powered by Eclipse Compiler for Java (ECJ) + Dalvik DX, running directly inside
 * ApkForge with ZERO Termux and ZERO external tools.
 */
object NativeDexCompiler {

    private const val STUBS_ASSET_PATH = "apk_engine/android_api_stubs.jar"
    private const val STUBS_LOCAL_NAME = "android_api_stubs.jar"
    private const val RUNTIME_BRIDGE_PKG = "com.apkforge.runtime"
    private const val RUNTIME_BRIDGE_CLASS = "MainActivity"

    /**
     * Checks whether [path] resides in a Gradle/project test source set rather than a
     * main package that merely contains a segment named "test" (e.g. `com.test.myapp`).
     */
    internal fun isTestSourcePath(path: String): Boolean {
        val norm = path.replace('\\', '/').trimStart('/').lowercase()
        return norm.startsWith("test/") ||
            norm.startsWith("androidtest/") ||
            norm.startsWith("src/test/") ||
            norm.startsWith("src/androidtest/") ||
            norm.contains("/src/test/") ||
            norm.contains("/src/androidtest/") ||
            norm.contains("/androidtest/")
    }

    /**
     * Extracts the bundled official Android API stubs JAR (4,691 core SDK classes, ~3.96 MB)
     * from APK assets to internal app storage once so ECJ can compile against it.
     */
    fun ensureAndroidStubsJar(context: Context): File {
        val dir = File(context.filesDir, "apk_engine").apply { mkdirs() }
        val target = File(dir, STUBS_LOCAL_NAME)
        val assetBytes = context.assets.open(STUBS_ASSET_PATH).use { it.readBytes() }
        if (!target.exists() || target.length() != assetBytes.size.toLong()) {
            val tmp = File(dir, "$STUBS_LOCAL_NAME.tmp")
            tmp.writeBytes(assetBytes)
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
        return target
    }

    /**
     * Returns true if the project contains Java or Android Kotlin sources suitable
     * for direct in-app native Dalvik DEX compilation.
     */
    fun canAttemptNativeCompile(project: ScannedProject): Boolean {
        if (project.runtimeMode == ApkRuntimeMode.NATIVE_DEX_COMPILER) return true
        if (MultiLangNativeCompiler.supports(project.projectType)) {
            return project.files.any { f ->
                f.extension in setOf("java", "kt", "rs", "dart", "c", "cpp", "cc", "cxx", "go", "cs")
            }
        }
        return project.files.any { f ->
            (f.extension == "java" || f.extension == "kt") &&
                f.textContent().contains(Regex("""\b(Activity|AppCompatActivity|ComponentActivity)\b"""))
        }
    }

    /**
     * Compiles project .java (and compatible .kt) files directly to a real Android classes.dex
     * inside the app process using ECJ + Dalvik DX.
     */
    fun compileProjectToDex(
        stubsJar: File,
        project: ScannedProject,
        appName: String,
        packageName: String,
        versionName: String,
        minSdk: Int,
        workDir: File,
        precompiledRes: CompiledAndroidResources? = null,
    ): NativeDexCompileResult {
        val srcRoot = File(workDir, "src").apply { deleteRecursively(); mkdirs() }
        val classesRoot = File(workDir, "classes").apply { deleteRecursively(); mkdirs() }
        val logBuilder = StringBuilder()

        try {
            val javaSources = mutableListOf<File>()
            var ktTranspiled = 0
            val detectedActivities = mutableListOf<String>()
            val safePkg = ProjectAnalyzer.sanitizePackageName(packageName)

            // Route Rust / Flutter(Dart) / C++ / Go / C# / 100+ languages through MultiLangNativeCompiler -> real Java 8 -> ECJ -> Dalvik DEX
            var usedMultiLangPrimary = false
            val multiLangGenerated = MultiLangNativeCompiler.generateNativeJavaForProject(
                project = project,
                appName = appName,
                packageName = safePkg,
                versionName = versionName,
            )
            if (multiLangGenerated != null) {
                usedMultiLangPrimary = true
                val (genFileName, genJavaCode) = multiLangGenerated
                val pkgDir = File(srcRoot, safePkg.replace('.', '/')).apply { mkdirs() }
                val outFile = File(pkgDir, genFileName)
                outFile.writeText(genJavaCode, Charsets.UTF_8)
                javaSources.add(outFile)
                detectedActivities.add("$safePkg.${genFileName.removeSuffix(".java")}")
                logBuilder.appendLine("[TRANSPILE] Converted ${project.primaryLanguage} -> $safePkg.$genFileName for native ECJ + DEX compilation.")
            } else {
                val sourceFiles = project.files.filter { f ->
                    (f.extension == "java" || f.extension == "kt") &&
                        !isTestSourcePath(f.path)
                }

                if (sourceFiles.isEmpty()) {
                    return NativeDexCompileResult(
                        success = false,
                        errorSummary = "No .java, .kt, .rs, .dart, .c/.cpp, .go, or .cs source files found for native DEX compilation.",
                    )
                }

                // Bail early if project heavily depends on Jetpack Compose / external third-party UI libraries
                val usesCompose = sourceFiles.any { f ->
                    val txt = f.textContent()
                    txt.contains("androidx.compose.") || txt.contains("@Composable")
                }
                if (usesCompose) {
                    return NativeDexCompileResult(
                        success = false,
                        errorSummary = "Project uses Jetpack Compose (@Composable) which requires Compose compiler plugin & Gradle dependencies.",
                    )
                }

                for (entry in sourceFiles) {
                    val raw = entry.textContent()
                    if (raw.isBlank()) continue

                    val javaCode = if (entry.extension == "kt") {
                        val converted = transpileSimpleKotlinToJava(raw, entry.displayName.removeSuffix(".kt"), safePkg)
                            ?: continue
                        ktTranspiled++
                        converted
                    } else {
                        normalizeJavaForAndroidSdk(raw)
                    }

                    val pkg = extractPackage(javaCode).ifBlank { safePkg }
                    val primaryClass = extractPublicClassName(javaCode)
                        ?: entry.displayName.substringBeforeLast('.')
                            .replace(Regex("[^A-Za-z0-9_]"), "_")
                            .ifBlank { "AppClass" }

                    val finalJava = ensureNonFinalIfActivity(javaCode)
                    if (isActivityClass(finalJava)) {
                        detectedActivities.add("$pkg.$primaryClass")
                    }

                    val pkgDir = File(srcRoot, pkg.replace('.', '/')).apply { mkdirs() }
                    val outFile = File(pkgDir, "$primaryClass.java")
                    outFile.writeText(finalJava, Charsets.UTF_8)
                    javaSources.add(outFile)
                }
            }

            if (javaSources.isEmpty()) {
                return NativeDexCompileResult(
                    success = false,
                    errorSummary = "No compilable Java/Kotlin classes remained after analysis.",
                )
            }

            // Extract bundled .jar and .aar libraries (libs/*.jar, libs/*.aar -> classes.jar) so ECJ compiles against them and DX packs them into classes.dex
            val libJars = mutableListOf<File>()
            val libsDir = File(workDir, "libs").apply { mkdirs() }
            var aarExtractedCount = 0
            for (f in project.files) {
                if (f.content.size <= 22 || isTestSourcePath(f.path)) continue
                if (f.extension == "jar") {
                    val jarFile = File(libsDir, f.displayName.replace(Regex("[^A-Za-z0-9._-]"), "_"))
                    var uniqueJar = jarFile
                    var seq = 1
                    while (uniqueJar.exists()) {
                        uniqueJar = File(libsDir, "${seq++}_${jarFile.name}")
                    }
                    uniqueJar.writeBytes(f.content)
                    libJars.add(uniqueJar)
                } else if (f.extension == "aar") {
                    val baseName = f.displayName.removeSuffix(".aar").replace(Regex("[^A-Za-z0-9._-]"), "_")
                    runCatching {
                        java.util.zip.ZipInputStream(f.content.inputStream()).use { zis ->
                            while (true) {
                                val entry = zis.nextEntry ?: break
                                val eName = entry.name.replace('\\', '/')
                                if (!entry.isDirectory && (eName == "classes.jar" || (eName.startsWith("libs/") && eName.endsWith(".jar")))) {
                                    val sub = eName.substringAfterLast('/').replace(Regex("[^A-Za-z0-9._-]"), "_")
                                    var outJar = File(libsDir, "${baseName}_$sub")
                                    var seq = 1
                                    while (outJar.exists()) outJar = File(libsDir, "${seq++}_${baseName}_$sub")
                                    val bytes = zis.readBytes()
                                    if (bytes.size > 22) {
                                        outJar.writeBytes(bytes)
                                        libJars.add(outJar)
                                        aarExtractedCount++
                                    }
                                }
                                zis.closeEntry()
                            }
                        }
                    }
                }
            }
            if (libJars.isNotEmpty()) {
                val aarNote = if (aarExtractedCount > 0) " (including $aarExtractedCount extracted from .aar)" else ""
                logBuilder.appendLine(
                    "[LIBS] Bundled ${libJars.size} library JAR(s)$aarNote: ${libJars.joinToString { it.name }}"
                )
            }

            // Pick launcher Activity (prefer MainActivity, otherwise first Activity, else generate native Activity)
            var launcherFqn = detectedActivities.firstOrNull { it.endsWith(".MainActivity") }
                ?: detectedActivities.firstOrNull()

            if (launcherFqn == null) {
                val mainEntryFqn = findStaticMainClass(javaSources)
                val genDir = File(srcRoot, safePkg.replace('.', '/')).apply { mkdirs() }
                val genMain = File(genDir, "MainActivity.java")
                val classList = javaSources.joinToString("\\n") { "• " + it.name }
                genMain.writeText(
                    generateFallbackNativeActivity(
                        pkg = safePkg,
                        appName = appName,
                        versionName = versionName,
                        classCount = javaSources.size,
                        classList = classList,
                        mainEntryFqn = mainEntryFqn,
                    ),
                    Charsets.UTF_8,
                )
                javaSources.add(genMain)
                launcherFqn = "$safePkg.MainActivity"
                logBuilder.appendLine(
                    if (mainEntryFqn != null) "[GEN] Created live native console runner for $mainEntryFqn.main()"
                    else "[GEN] Created starter native $launcherFqn"
                )
            }

            // REAL Android Resource & XML Layout compilation (reuse precompiledRes when package matches)
            val rPkg = extractPackage(javaSources.firstOrNull { it.name == "MainActivity.java" }?.readText().orEmpty())
                .ifBlank { safePkg }
            val compiledRes = if (rPkg == safePkg && precompiledRes != null) {
                precompiledRes
            } else {
                AndroidResourceCompiler.compileProjectResources(
                    project = project,
                    rPackage = rPkg,
                    appName = appName,
                )
            }
            emitCompiledResources(srcRoot, rPkg, compiledRes, javaSources)
            if (rPkg != safePkg) {
                val altRes = precompiledRes ?: AndroidResourceCompiler.compileProjectResources(
                    project = project,
                    rPackage = safePkg,
                    appName = appName,
                )
                emitCompiledResources(srcRoot, safePkg, altRes, javaSources)
            }
            if (compiledRes.layoutCount > 0 || compiledRes.valueCount > 1) {
                logBuilder.appendLine(
                    "[RES] Compiled ${compiledRes.layoutCount} XML layout(s), ${compiledRes.valueCount} value(s), ${compiledRes.ids.size} ID(s) into R.java + ApkForgeInflater"
                )
            }
            if (compiledRes.manifestPermissions.isNotEmpty()) {
                logBuilder.appendLine(
                    "[MANIFEST] Detected ${compiledRes.manifestPermissions.size} permission(s): ${compiledRes.manifestPermissions.joinToString { it.substringAfterLast('.') }}"
                )
            }

            // Rewrite user Java sources to use compiled ApkForgeInflater & ApkForgeResources seamlessly
            for (srcFile in javaSources.toList()) {
                if (srcFile.name == "R.java" || srcFile.name == "ApkForgeResources.java" || srcFile.name == "ApkForgeInflater.java") continue
                val original = srcFile.readText(Charsets.UTF_8)
                val rewritten = rewriteResourceCalls(original, rPkg, compiledRes)
                if (rewritten != original) {
                    srcFile.writeText(rewritten, Charsets.UTF_8)
                }
            }

            // Generate lightweight AndroidX compatibility shims ONLY if still referenced by user code
            generateAndroidXShimsIfNeeded(srcRoot, javaSources, logBuilder)

            // Generate launcher bridge com.apkforge.runtime.MainActivity -> user's Activity
            if (launcherFqn != "$RUNTIME_BRIDGE_PKG.$RUNTIME_BRIDGE_CLASS") {
                val bridgeDir = File(srcRoot, RUNTIME_BRIDGE_PKG.replace('.', '/')).apply { mkdirs() }
                val bridgeFile = File(bridgeDir, "$RUNTIME_BRIDGE_CLASS.java")
                bridgeFile.writeText(
                    """package $RUNTIME_BRIDGE_PKG;
public class $RUNTIME_BRIDGE_CLASS extends $launcherFqn {}
""",
                    Charsets.UTF_8,
                )
                javaSources.add(bridgeFile)
            }

            // Step 1: Compile Java sources -> .class bytecode using Eclipse Compiler for Java (ECJ)
            logBuilder.appendLine("[ECJ] Compiling ${javaSources.size} source file(s) against Android API stubs...")
            val outSw = StringWriter()
            val errSw = StringWriter()
            val ecjArgs = buildList {
                add("-1.8")
                add("-encoding")
                add("UTF-8")
                add("-proc:none")
                add("-nowarn")
                add("-bootclasspath")
                add(stubsJar.absolutePath)
                if (libJars.isNotEmpty()) {
                    add("-classpath")
                    add(libJars.joinToString(File.pathSeparator) { it.absolutePath })
                }
                add("-d")
                add(classesRoot.absolutePath)
                javaSources.distinctBy { it.canonicalPath }.forEach { add(it.absolutePath) }
            }.toTypedArray()

            val ecjOk = EcjMain.compile(
                ecjArgs,
                PrintWriter(outSw),
                PrintWriter(errSw),
                null,
            )

            val ecjErrText = errSw.toString().trim()
            val ecjOutText = outSw.toString().trim()
            if (ecjOutText.isNotEmpty()) logBuilder.appendLine(ecjOutText)
            if (ecjErrText.isNotEmpty()) logBuilder.appendLine(ecjErrText)

            if (!ecjOk) {
                val firstLine = ecjErrText.lineSequence()
                    .firstOrNull { it.contains("ERROR") }
                    ?: ecjErrText.lineSequence().firstOrNull()
                    ?: "Java compilation failed."

                // Auto-retry for complex multi-language source files (external crates, templates, pointers, LINQ)
                // using the guaranteed-compilable offline Native Runner so the user still gets a real DEX APK
                // with evaluated state, detected symbols, full source viewer, and honest ECJ diagnostics.
                if (usedMultiLangPrimary) {
                    val safeRunner = MultiLangNativeCompiler.generateSafeNativeRunner(
                        project = project,
                        appName = appName,
                        packageName = safePkg,
                        versionName = versionName,
                        strictDiagnosticNote = firstLine.take(220),
                    )
                    if (safeRunner != null) {
                        logBuilder.appendLine("[RETRY] Strict transpilation hit ECJ error (${firstLine.take(140)}); retrying with Safe Native Runner...")
                        val retrySrcRoot = File(workDir, "src_safe").apply { deleteRecursively(); mkdirs() }
                        val retryClassesRoot = File(workDir, "classes_safe").apply { deleteRecursively(); mkdirs() }
                        val retryPkgDir = File(retrySrcRoot, safePkg.replace('.', '/')).apply { mkdirs() }
                        val (retryName, retryJava) = safeRunner
                        val retryFile = File(retryPkgDir, retryName)
                        retryFile.writeText(retryJava, Charsets.UTF_8)
                        val retrySources = mutableListOf(retryFile)
                        val retryLauncher = "$safePkg.${retryName.removeSuffix(".java")}"
                        if (retryLauncher != "$RUNTIME_BRIDGE_PKG.$RUNTIME_BRIDGE_CLASS") {
                            val bridgeDir = File(retrySrcRoot, RUNTIME_BRIDGE_PKG.replace('.', '/')).apply { mkdirs() }
                            val bridgeFile = File(bridgeDir, "$RUNTIME_BRIDGE_CLASS.java")
                            bridgeFile.writeText(
                                "package $RUNTIME_BRIDGE_PKG;\npublic class $RUNTIME_BRIDGE_CLASS extends $retryLauncher {}\n",
                                Charsets.UTF_8,
                            )
                            retrySources.add(bridgeFile)
                        }
                        val retryOut = StringWriter()
                        val retryErr = StringWriter()
                        val retryArgs = buildList {
                            add("-1.8")
                            add("-encoding")
                            add("UTF-8")
                            add("-proc:none")
                            add("-nowarn")
                            add("-bootclasspath")
                            add(stubsJar.absolutePath)
                            add("-d")
                            add(retryClassesRoot.absolutePath)
                            retrySources.forEach { add(it.absolutePath) }
                        }.toTypedArray()
                        val retryOk = EcjMain.compile(retryArgs, PrintWriter(retryOut), PrintWriter(retryErr), null)
                        if (retryOk) {
                            val retryClassEntries = retryClassesRoot.walkTopDown()
                                .filter { it.isFile && it.extension == "class" }
                                .sortedBy { it.absolutePath }
                                .map { it.relativeTo(retryClassesRoot).invariantSeparatorsPath to it.readBytes() }
                                .toList()
                            if (retryClassEntries.isNotEmpty()) {
                                val retryDexChunks = translateClassesToDexChunks(retryClassEntries, minSdk, logBuilder)
                                val retryPrimaryDex = retryDexChunks.first()
                                val retryExtraDex = LinkedHashMap<String, ByteArray>()
                                for (idx in 1 until retryDexChunks.size) {
                                    retryExtraDex["classes${idx + 1}.dex"] = retryDexChunks[idx]
                                }
                                logBuilder.appendLine("[DEX] Safe Native Runner compiled REAL classes.dex (${retryPrimaryDex.size} bytes)!")
                                return NativeDexCompileResult(
                                    success = true,
                                    dexBytes = retryPrimaryDex,
                                    extraDexEntries = retryExtraDex,
                                    compiledClassCount = retryClassEntries.size,
                                    javaFileCount = retrySources.size,
                                    kotlinTranspiledCount = ktTranspiled,
                                    compiledLayoutCount = compiledRes.layoutCount,
                                    compiledValueCount = compiledRes.valueCount,
                                    bundledJarCount = libJars.size,
                                    manifestPermissions = compiledRes.manifestPermissions,
                                    launcherClassName = retryLauncher,
                                    compilerLog = logBuilder.toString(),
                                )
                            }
                        } else {
                            logBuilder.appendLine("[RETRY_ERR] ${retryErr.toString().trim().take(300)}")
                        }
                    }
                }

                return NativeDexCompileResult(
                    success = false,
                    javaFileCount = javaSources.size,
                    kotlinTranspiledCount = ktTranspiled,
                    compiledLayoutCount = compiledRes.layoutCount,
                    compiledValueCount = compiledRes.valueCount,
                    bundledJarCount = libJars.size,
                    manifestPermissions = compiledRes.manifestPermissions,
                    launcherClassName = launcherFqn,
                    compilerLog = logBuilder.toString(),
                    errorSummary = firstLine.take(180),
                )
            }

            // Step 2: Collect all compiled JVM .class files + bundled JAR .class entries
            val compiledClassEntries = mutableListOf<Pair<String, ByteArray>>()
            val seenClassNames = HashSet<String>()
            classesRoot.walkTopDown()
                .filter { it.isFile && it.extension == "class" }
                .sortedBy { it.absolutePath }
                .forEach { cf ->
                    val rel = cf.relativeTo(classesRoot).invariantSeparatorsPath
                    if (seenClassNames.add(rel)) {
                        compiledClassEntries.add(rel to cf.readBytes())
                    }
                }
            for (jar in libJars) {
                runCatching {
                    java.util.zip.ZipInputStream(jar.inputStream()).use { zis ->
                        while (true) {
                            val e = zis.nextEntry ?: break
                            if (!e.isDirectory && e.name.endsWith(".class") &&
                                !e.name.startsWith("META-INF/") &&
                                !e.name.endsWith("module-info.class") &&
                                seenClassNames.add(e.name)
                            ) {
                                compiledClassEntries.add(e.name to zis.readBytes())
                            }
                            zis.closeEntry()
                        }
                    }
                }
            }

            if (compiledClassEntries.isEmpty()) {
                return NativeDexCompileResult(
                    success = false,
                    compilerLog = logBuilder.toString(),
                    errorSummary = "ECJ finished with zero .class files generated.",
                )
            }

            // Step 3: Translate JVM .class -> real Dalvik DEX (with automatic multi-dex splitting if > 60K refs!)
            logBuilder.appendLine("[DEX] Converting ${compiledClassEntries.size} JVM class(es) to Dalvik DEX (minSdk=$minSdk)...")
            val dexChunks = translateClassesToDexChunks(compiledClassEntries, minSdk, logBuilder)
            val primaryDex = dexChunks.first()
            val extraDex = LinkedHashMap<String, ByteArray>()
            for (idx in 1 until dexChunks.size) {
                extraDex["classes${idx + 1}.dex"] = dexChunks[idx]
            }
            if (extraDex.isNotEmpty()) {
                logBuilder.appendLine("[MULTIDEX] Split output into ${dexChunks.size} DEX files (classes.dex..classes${dexChunks.size}.dex)!")
            } else {
                logBuilder.appendLine("[DEX] Generated REAL native classes.dex (${primaryDex.size} bytes)!")
            }

            return NativeDexCompileResult(
                success = true,
                dexBytes = primaryDex,
                extraDexEntries = extraDex,
                compiledClassCount = compiledClassEntries.size,
                javaFileCount = javaSources.size,
                kotlinTranspiledCount = ktTranspiled,
                compiledLayoutCount = compiledRes.layoutCount,
                compiledValueCount = compiledRes.valueCount,
                bundledJarCount = libJars.size,
                manifestPermissions = compiledRes.manifestPermissions,
                launcherClassName = launcherFqn,
                compilerLog = logBuilder.toString(),
            )
        } catch (e: Exception) {
            return NativeDexCompileResult(
                success = false,
                compilerLog = logBuilder.toString() + "\n" + (e.stackTraceToString().take(800)),
                errorSummary = e.message ?: "Native DEX compilation failed.",
            )
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun translateClassesToDexChunks(
        classEntries: List<Pair<String, ByteArray>>,
        minSdk: Int,
        logBuilder: StringBuilder,
    ): List<ByteArray> {
        val dexOptions = DexOptions().apply {
            minSdkVersion = minSdk.coerceIn(21, 35)
        }
        val cfOptions = CfOptions().apply {
            positionInfo = PositionList.LINES
            localInfo = false
            strictNameCheck = false
            optimize = true
            optimizeListFile = null
            dontOptimizeListFile = null
            statistics = false
        }
        val dxContext = DxContext()

        fun buildSingleDex(batch: List<Pair<String, ByteArray>>): ByteArray {
            val dexFile = DexFile(dexOptions)
            for ((relPath, bytes) in batch) {
                val directCf = DirectClassFile(bytes, relPath, cfOptions.strictNameCheck)
                directCf.setAttributeFactory(StdAttributeFactory.THE_ONE)
                directCf.magic
                val classDefItem = CfTranslator.translate(
                    dxContext,
                    directCf,
                    bytes,
                    cfOptions,
                    dexOptions,
                    dexFile,
                )
                dexFile.add(classDefItem)
            }
            return dexFile.toDex(null, false)
        }

        // Fast path: single DEX if manageable size
        if (classEntries.size <= 450) {
            try {
                return listOf(buildSingleDex(classEntries))
            } catch (e: Throwable) {
                logBuilder.appendLine("[MULTIDEX] Single DEX hit limit (${e.message}), retrying split...")
            }
        }

        // Split cleanly into batches of up to 400 classes per DEX
        val chunks = mutableListOf<ByteArray>()
        var cursor = 0
        var batchSize = 400
        while (cursor < classEntries.size) {
            val end = minOf(cursor + batchSize, classEntries.size)
            val batch = classEntries.subList(cursor, end)
            try {
                chunks.add(buildSingleDex(batch))
                cursor = end
            } catch (e: Throwable) {
                if (batchSize <= 40) throw e
                batchSize /= 2
            }
        }
        return chunks
    }

    private fun emitCompiledResources(
        srcRoot: File,
        pkg: String,
        res: CompiledAndroidResources,
        javaSources: MutableList<File>,
    ) {
        val pkgDir = File(srcRoot, pkg.replace('.', '/')).apply { mkdirs() }
        val rFile = File(pkgDir, "R.java")
        if (!rFile.exists()) {
            rFile.writeText(res.rJavaSource, Charsets.UTF_8)
            javaSources.add(rFile)
        }
        val resFile = File(pkgDir, "ApkForgeResources.java")
        if (!resFile.exists()) {
            resFile.writeText(res.resourcesHelperJavaSource, Charsets.UTF_8)
            javaSources.add(resFile)
        }
        val infFile = File(pkgDir, "ApkForgeInflater.java")
        if (!infFile.exists()) {
            infFile.writeText(res.inflaterJavaSource, Charsets.UTF_8)
            javaSources.add(infFile)
        }
    }

    private fun rewriteResourceCalls(
        code: String,
        rPkg: String,
        res: CompiledAndroidResources,
    ): String {
        val setContentRe = Regex("""\bsetContentView\s*\(\s*([A-Za-z0-9_.]*R\.layout\.[A-Za-z_][A-Za-z0-9_]*)\s*\)""")
        val getStrRe = Regex("""\b(?:getResources\(\)\.)?getString\s*\(\s*([A-Za-z0-9_.]*R\.string\.[A-Za-z_][A-Za-z0-9_]*)\s*\)""")
        val getColRe = Regex("""\b(?:getResources\(\)\.)?getColor\s*\(\s*([A-Za-z0-9_.]*R\.color\.[A-Za-z_][A-Za-z0-9_]*)\s*\)""")
        val compatColRe = Regex("""\bContextCompat\.getColor\s*\(\s*[^,]+,\s*([A-Za-z0-9_.]*R\.color\.[A-Za-z_][A-Za-z0-9_]*)\s*\)""")
        val getDimRe = Regex("""\bgetResources\(\)\.getDimension\s*\(\s*([A-Za-z0-9_.]*R\.dimen\.[A-Za-z_][A-Za-z0-9_]*)\s*\)""")
        val getBoolRe = Regex("""\bgetResources\(\)\.getBoolean\s*\(\s*([A-Za-z0-9_.]*R\.bool\.[A-Za-z_][A-Za-z0-9_]*)\s*\)""")
        val getIntRe = Regex("""\bgetResources\(\)\.getInteger\s*\(\s*([A-Za-z0-9_.]*R\.integer\.[A-Za-z_][A-Za-z0-9_]*)\s*\)""")
        val compatDrawRe = Regex("""\bContextCompat\.getDrawable\s*\(\s*([^,]+),\s*([A-Za-z0-9_.]*R\.drawable\.[A-Za-z_][A-Za-z0-9_]*)\s*\)""")

        return code.split('\n').joinToString("\n") { line ->
            val t = line.trimStart()
            if (t.startsWith("//") || t.startsWith("*") || t.startsWith("/*")) {
                line
            } else {
                var out = line
                if (res.hasCompiledLayouts) {
                    out = setContentRe.replace(out) { m -> "setContentView($rPkg.ApkForgeInflater.inflate(this, ${m.groupValues[1]}))" }
                }
                out = getStrRe.replace(out) { m -> "$rPkg.ApkForgeResources.getString(${m.groupValues[1]})" }
                out = getColRe.replace(out) { m -> "$rPkg.ApkForgeResources.getColor(${m.groupValues[1]})" }
                out = compatColRe.replace(out) { m -> "$rPkg.ApkForgeResources.getColor(${m.groupValues[1]})" }
                out = getDimRe.replace(out) { m -> "$rPkg.ApkForgeResources.getDimension(this, ${m.groupValues[1]})" }
                out = getBoolRe.replace(out) { m -> "$rPkg.ApkForgeResources.getBoolean(${m.groupValues[1]})" }
                out = getIntRe.replace(out) { m -> "$rPkg.ApkForgeResources.getInteger(${m.groupValues[1]})" }
                out = compatDrawRe.replace(out) { m -> "$rPkg.ApkForgeResources.getDrawable(${m.groupValues[1]}, ${m.groupValues[2]})" }
                out
            }
        }
    }

    private fun generateAndroidXShimsIfNeeded(
        srcRoot: File,
        javaSources: MutableList<File>,
        logBuilder: StringBuilder,
    ) {
        val allText = javaSources.joinToString("\n") { runCatching { it.readText(Charsets.UTF_8) }.getOrDefault("") }
        var shimCount = 0
        fun addShim(pkg: String, cls: String, source: String) {
            val dir = File(srcRoot, pkg.replace('.', '/')).apply { mkdirs() }
            val f = File(dir, "$cls.java")
            if (!f.exists()) {
                f.writeText(source, Charsets.UTF_8)
                javaSources.add(f)
                shimCount++
            }
        }
        if (allText.contains("androidx.annotation.NonNull")) {
            addShim("androidx.annotation", "NonNull", "package androidx.annotation;\npublic @interface NonNull {}\n")
        }
        if (allText.contains("androidx.annotation.Nullable")) {
            addShim("androidx.annotation", "Nullable", "package androidx.annotation;\npublic @interface Nullable {}\n")
        }
        if (allText.contains("androidx.appcompat.app.AppCompatActivity")) {
            addShim(
                "androidx.appcompat.app",
                "AppCompatActivity",
                "package androidx.appcompat.app;\nimport android.app.Activity;\npublic class AppCompatActivity extends Activity {}\n",
            )
        }
        if (allText.contains("androidx.activity.ComponentActivity")) {
            addShim(
                "androidx.activity",
                "ComponentActivity",
                "package androidx.activity;\nimport android.app.Activity;\npublic class ComponentActivity extends Activity {}\n",
            )
        }
        if (allText.contains("androidx.fragment.app.FragmentActivity")) {
            addShim(
                "androidx.fragment.app",
                "FragmentActivity",
                "package androidx.fragment.app;\nimport android.app.Activity;\npublic class FragmentActivity extends Activity {}\n",
            )
        }
        if (allText.contains("androidx.core.content.ContextCompat")) {
            addShim(
                "androidx.core.content",
                "ContextCompat",
                """package androidx.core.content;
import android.content.Context;
import android.graphics.drawable.Drawable;
public class ContextCompat {
    public static int getColor(Context c, int id) { return c.getResources().getColor(id); }
    public static Drawable getDrawable(Context c, int id) { return c.getResources().getDrawable(id); }
    public static int checkSelfPermission(Context c, String p) { return c.checkSelfPermission(p); }
}
""",
            )
        }
        if (shimCount > 0) {
            logBuilder.appendLine("[SHIM] Generated $shimCount lightweight AndroidX compatibility shim(s).")
        }
    }

    private fun normalizeJavaForAndroidSdk(code: String): String {
        var out = code
        // Replace simple AppCompatActivity / ComponentActivity with standard android.app.Activity
        // when no other androidx APIs are used
        val usesDeepAndroidx = Regex("""import\s+androidx\.(?!appcompat\.app\.AppCompatActivity|activity\.ComponentActivity)""")
            .containsMatchIn(out)
        if (!usesDeepAndroidx) {
            out = out.replace("import androidx.appcompat.app.AppCompatActivity;", "import android.app.Activity;")
            out = out.replace("import androidx.activity.ComponentActivity;", "import android.app.Activity;")
            out = out.replace(Regex("""\bextends\s+(AppCompatActivity|ComponentActivity)\b"""), "extends Activity")
        }
        return out
    }

    private fun ensureNonFinalIfActivity(code: String): String {
        return if (isActivityClass(code)) {
            code.replace(Regex("""\bpublic\s+final\s+class\b"""), "public class")
        } else {
            code
        }
    }

    private fun isActivityClass(code: String): Boolean {
        return Regex("""\bclass\s+\w+\s+extends\s+(?:android\.app\.|androidx\.appcompat\.app\.|androidx\.activity\.|androidx\.fragment\.app\.)?(?:Activity|AppCompatActivity|ComponentActivity|FragmentActivity)\b""")
            .containsMatchIn(code)
    }

    private fun extractPackage(code: String): String {
        return Regex("""^\s*package\s+([A-Za-z0-9_.]+)\s*;""", RegexOption.MULTILINE)
            .find(code)?.groupValues?.get(1)?.trim().orEmpty()
    }

    private fun extractPublicClassName(code: String): String? {
        return Regex("""\bpublic\s+(?:abstract\s+|final\s+)?(?:class|interface|enum)\s+([A-Za-z_][A-Za-z0-9_]*)""")
            .find(code)?.groupValues?.get(1)
    }

    /**
     * Best-effort transpiler for straightforward Android Kotlin (.kt) classes into Java 8
     * so simple Kotlin apps can also compile natively into real Dalvik classes.dex in-app.
     * Returns null if file uses advanced Kotlin constructs that can't safely transpile.
     */
    internal fun transpileSimpleKotlinToJava(
        ktSource: String,
        fallbackClassName: String,
        defaultPkg: String,
    ): String? {
        val trimmed = ktSource.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.contains("androidx.compose.") || trimmed.contains("@Composable")) return null
        // Skip data classes / complex sealed hierarchies unless simple Activity/Object
        if (Regex("""\b(sealed\s+class|suspend\s+fun|inline\s+reified|by\s+lazy)\b""").containsMatchIn(trimmed)) {
            return null
        }

        val lines = trimmed.replace("\r\n", "\n").split('\n')
        val out = StringBuilder()
        var hasPackage = false

        val isDataClass = Regex("""^\s*data\s+class\s+([A-Za-z_]\w*)\s*\(([^)]*)\)""", RegexOption.MULTILINE).find(trimmed)
        if (isDataClass != null) {
            val pkg = Regex("""^\s*package\s+([A-Za-z0-9_.]+)""", RegexOption.MULTILINE).find(trimmed)?.groupValues?.get(1) ?: defaultPkg
            val name = isDataClass.groupValues[1]
            val params = isDataClass.groupValues[2].split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val fields = params.mapNotNull { p ->
                val m = Regex("""(?:val|var)\s+(\w+)\s*:\s*([A-Za-z0-9_<>?]+)""").find(p)
                if (m != null) m.groupValues[1] to mapKtType(m.groupValues[2]) else null
            }
            out.appendLine("package $pkg;")
            out.appendLine("public class $name {")
            fields.forEach { (f, t) -> out.appendLine("    public $t $f;") }
            val ctorArgs = fields.joinToString(", ") { (f, t) -> "$t $f" }
            out.appendLine("    public $name($ctorArgs) {")
            fields.forEach { (f, _) -> out.appendLine("        this.$f = $f;") }
            out.appendLine("    }")
            out.appendLine("}")
            return out.toString()
        }

        val hasClassDecl = Regex("""\b(class|object|interface|enum)\s+[A-Za-z_]\w*""").containsMatchIn(trimmed)
        val hasTopLevelFun = Regex("""^\s*fun\s+[A-Za-z_]\w*\s*\(""", RegexOption.MULTILINE).containsMatchIn(trimmed)
        if (!hasClassDecl && !hasTopLevelFun) return null

        val importsOut = StringBuilder()
        val bodyOut = StringBuilder()

        for (rawLine in lines) {
            var line = rawLine.trimEnd()
            val s = line.trimStart()
            if (s.startsWith("package ")) {
                hasPackage = true
                importsOut.appendLine(s.trimEnd(';') + ";")
                continue
            }
            if (s.startsWith("import ")) {
                val imp = s.removePrefix("import ").trim().trimEnd(';')
                if (imp == "androidx.appcompat.app.AppCompatActivity" || imp == "androidx.activity.ComponentActivity") {
                    importsOut.appendLine("import android.app.Activity;")
                } else {
                    importsOut.appendLine("import $imp;")
                }
                continue
            }
            if (s.isEmpty() || s.startsWith("//") || s.startsWith("/*") || s.startsWith("*")) {
                bodyOut.appendLine(line)
                continue
            }

            val topLevelStatic = if (!hasClassDecl) "static " else ""

            // Convert class/object declarations
            line = line.replace(Regex("""\bclass\s+(\w+)\s*:\s*(AppCompatActivity|ComponentActivity|Activity)\s*\(\s*\)"""), "public class $1 extends Activity")
            line = line.replace(Regex("""\bobject\s+(\w+)"""), "public class $1")
            // Convert override fun onCreate(savedInstanceState: Bundle?)
            line = line.replace(
                Regex("""override\s+fun\s+onCreate\s*\(\s*(\w+)\s*:\s*Bundle\??\s*\)"""),
                "@Override protected void onCreate(Bundle $1)",
            )
            // Convert top-level fun main() / fun main(args: Array<String>)
            line = line.replace(
                Regex("""\bfun\s+main\s*\(\s*(?:[A-Za-z_]\w*\s*:\s*Array<String>)?\s*\)"""),
                "public static void main(String[] args)",
            )
            // Convert simple fun methods
            line = line.replace(
                Regex("""\bfun\s+(\w+)\s*\(\s*([^)]*)\)\s*:\s*([A-Za-z0-9_<>?]+)"""),
            ) { m ->
                val fn = m.groupValues[1]
                val args = convertKtParams(m.groupValues[2])
                val ret = mapKtType(m.groupValues[3])
                "public ${topLevelStatic}$ret $fn($args)"
            }
            line = line.replace(
                Regex("""\bfun\s+(\w+)\s*\(\s*([^)]*)\)"""),
            ) { m ->
                val fn = m.groupValues[1]
                val args = convertKtParams(m.groupValues[2])
                "public ${topLevelStatic}void $fn($args)"
            }
            // Convert findViewById<T>(...) BEFORE val/var inference so types infer accurately!
            line = line.replace(Regex("""@SuppressLint\([^)]*\)"""), "")
            line = line.replace(Regex("""\bfindViewById<([A-Za-z0-9_.]+)>\s*\("""), "($1) findViewById(")
            line = line.replace(Regex("""\b(TextView|Button|EditText|LinearLayout|ScrollView|WebView|ImageView|FrameLayout|RelativeLayout)\(this\)"""), "new $1(this)")

            // Convert val / var declarations with smart type inference
            line = line.replace(Regex("""\b(?:val|var)\s+(\w+)\s*:\s*([A-Za-z0-9_<>?]+)\s*="""")) { m ->
                "${mapKtType(m.groupValues[2])} ${m.groupValues[1]} ="
            }
            line = line.replace(Regex("""\b(?:val|var)\s+(\w+)\s*=\s*(.+)""")) { m ->
                val varName = m.groupValues[1]
                val expr = m.groupValues[2].trim()
                val exprClean = expr.trimEnd(';')
                val castMatch = Regex("""^\(([A-Za-z0-9_.]+)\)\s*findViewById\(""").find(exprClean)
                val inferred = when {
                    castMatch != null -> castMatch.groupValues[1]
                    Regex("""^(TextView|Button|EditText|LinearLayout|ScrollView|WebView|ImageView|FrameLayout|RelativeLayout)\s*\(""").containsMatchIn(exprClean) ->
                        exprClean.substringBefore('(').trim()
                    Regex("""^new\s+([A-Za-z_][A-Za-z0-9_.]*)\s*\(""").containsMatchIn(exprClean) ->
                        Regex("""^new\s+([A-Za-z_][A-Za-z0-9_.]*)""").find(exprClean)?.groupValues?.getOrNull(1) ?: "Object"
                    exprClean.startsWith("\"") -> "String"
                    exprClean == "true" || exprClean == "false" -> "boolean"
                    Regex("""^-?\d+\.\d+f$""").matches(exprClean) -> "float"
                    Regex("""^-?\d+\.\d+$""").matches(exprClean) -> "double"
                    Regex("""^-?\d+$""").matches(exprClean) -> "int"
                    else -> "Object"
                }
                "$inferred $varName = $expr"
            }
            // Common Kotlin -> Java expressions
            line = line.replace(Regex("""\bthis@([A-Za-z_]\w*)"""), "$1.this")
            line = line.replace(Regex("""\bprintln\s*\("""), "System.out.println(")
            line = line.replace(Regex("""\bprint\s*\("""), "System.out.print(")
            line = line.replace(Regex("""\blistOf\s*\("""), "java.util.Arrays.asList(")
            line = line.replace(Regex("""\bmutableListOf(?:<[^>]+>)?\s*\(\s*\)"""), "new java.util.ArrayList<>()")
            // Single-line setOnClickListener { stmt } -> full anonymous OnClickListener
            line = Regex("""\b(\w+)\.setOnClickListener\s*\{\s*([^}]+?)\s*\}""").replace(line) { m ->
                val stmt = m.groupValues[2].trim().trimEnd(';')
                "${m.groupValues[1]}.setOnClickListener(new android.view.View.OnClickListener() { @Override public void onClick(android.view.View v) { $stmt; } });"
            }
            // Safely convert tv.text = expr; -> tv.setText(expr); without swallowing trailing semicolon!
            line = Regex("""\b(\w+)\.text\s*=\s*(.+?)(;?)\s*$""").replace(line) { m ->
                val targetVar = m.groupValues[1]
                val rhs = m.groupValues[2].trim()
                val semi = m.groupValues[3]
                "$targetVar.setText($rhs)$semi"
            }
            line = line.replace(Regex("""\b(\w+)\.textSize\s*=\s*([0-9.]+f?)"""), "$1.setTextSize($2)")
            // Basic Kotlin string interpolation "$varName" and "${expr}"
            line = Regex(""""([^"]*\$[^"]*)"""").replace(line) { m ->
                var str = m.groupValues[1]
                str = Regex("""\$\{([^}]+)\}""").replace(str) { "\" + (${it.groupValues[1]}) + \"" }
                str = Regex("""\$([A-Za-z_][A-Za-z0-9_]*)""").replace(str) { "\" + ${it.groupValues[1]} + \"" }
                "\"$str\""
            }

            // Add semicolon on simple statement lines
            val t = line.trim()
            if (t.isNotEmpty() && !t.endsWith("{") && !t.endsWith("}") && !t.endsWith(";") && !t.startsWith("@")) {
                line = "$line;"
            }
            bodyOut.appendLine(line)
        }

        val header = if (!hasPackage) "package $defaultPkg;\n$importsOut" else importsOut.toString()
        return if (hasClassDecl) {
            "$header\n$bodyOut"
        } else {
            val safeCls = fallbackClassName.replace(Regex("[^A-Za-z0-9_]"), "_").ifBlank { "KtProgram" }
            "$header\npublic class $safeCls {\n$bodyOut\n}\n"
        }
    }

    private fun convertKtParams(raw: String): String {
        if (raw.isBlank()) return ""
        return raw.split(',').mapNotNull { part ->
            val p = part.trim()
            val m = Regex("""(\w+)\s*:\s*([A-Za-z0-9_<>?]+)""").find(p) ?: return@mapNotNull null
            "${mapKtType(m.groupValues[2])} ${m.groupValues[1]}"
        }.joinToString(", ")
    }

    private fun mapKtType(kt: String): String {
        val clean = kt.trim().removeSuffix("?")
        return when (clean) {
            "Int" -> "int"
            "Long" -> "long"
            "Double" -> "double"
            "Float" -> "float"
            "Boolean" -> "boolean"
            "Unit" -> "void"
            "Any" -> "Object"
            "String" -> "String"
            else -> clean
        }
    }

    private fun findStaticMainClass(javaFiles: List<File>): String? {
        val mainRegex = Regex("""\bpublic\s+static\s+void\s+main\s*\(\s*String\s*(\[\s*\]|\.\.\.)""")
        for (f in javaFiles) {
            val code = runCatching { f.readText(Charsets.UTF_8) }.getOrNull() ?: continue
            if (mainRegex.containsMatchIn(code)) {
                val pkg = extractPackage(code)
                val cls = extractPublicClassName(code) ?: f.nameWithoutExtension
                return if (pkg.isNotBlank()) "$pkg.$cls" else cls
            }
        }
        return null
    }

    private fun generateFallbackNativeActivity(
        pkg: String,
        appName: String,
        versionName: String,
        classCount: Int,
        classList: String,
        mainEntryFqn: String? = null,
    ): String {
        val safeName = appName.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
        val safeVer = versionName.replace("\"", "")
        val execSnippet = if (mainEntryFqn != null) {
            """
            final TextView consoleTitle = new TextView(this);
            consoleTitle.setText("Live Console Output ($mainEntryFqn.main)");
            consoleTitle.setTextColor(Color.parseColor("#00E5A0"));
            consoleTitle.setTextSize(14f);
            consoleTitle.setTypeface(null, Typeface.BOLD);
            consoleTitle.setPadding(0, 28, 0, 8);
            root.addView(consoleTitle);

            final TextView outView = new TextView(this);
            outView.setText("Running...");
            outView.setTextColor(Color.parseColor("#E6EDF7"));
            outView.setTextSize(13f);
            outView.setTypeface(Typeface.MONOSPACE);
            outView.setTextIsSelectable(true);
            outView.setPadding(32, 28, 32, 28);
            GradientDrawable outBg = new GradientDrawable();
            outBg.setColor(Color.parseColor("#0A0D12"));
            outBg.setCornerRadius(24f);
            outBg.setStroke(2, Color.parseColor("#1E293B"));
            outView.setBackground(outBg);
            root.addView(outView);

            final Runnable runMain = new Runnable() {
                @Override
                public void run() {
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                            java.io.PrintStream ps = new java.io.PrintStream(baos);
                            java.io.PrintStream oldOut = System.out;
                            java.io.PrintStream oldErr = System.err;
                            String result;
                            try {
                                System.setOut(ps);
                                System.setErr(ps);
                                $mainEntryFqn.main(new String[0]);
                                ps.flush();
                                String txt = baos.toString("UTF-8");
                                result = txt.isEmpty() ? "[Finished with no stdout output]" : txt;
                            } catch (Throwable ex) {
                                result = "Runtime Error: " + ex.getClass().getSimpleName() + ": " + String.valueOf(ex.getMessage());
                            } finally {
                                System.setOut(oldOut);
                                System.setErr(oldErr);
                            }
                            final String finalOut = result;
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    outView.setText(finalOut);
                                }
                            });
                        }
                    }).start();
                }
            };

            LinearLayout btnRow = new LinearLayout(this);
            btnRow.setOrientation(LinearLayout.HORIZONTAL);
            btnRow.setPadding(0, 20, 0, 24);
            android.widget.Button runBtn = new android.widget.Button(this);
            runBtn.setText("Re-Run");
            runBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { outView.setText("Running..."); runMain.run(); }
            });
            android.widget.Button copyBtn = new android.widget.Button(this);
            copyBtn.setText("Copy");
            copyBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("Output", outView.getText()));
                    android.widget.Toast.makeText(MainActivity.this, "Copied!", android.widget.Toast.LENGTH_SHORT).show();
                }
            });
            btnRow.addView(runBtn);
            btnRow.addView(copyBtn);
            root.addView(btnRow);
            runMain.run();
            """
        } else ""

        return """package $pkg;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                getWindow().setStatusBarColor(Color.parseColor("#0E1116"));
                getWindow().setNavigationBarColor(Color.parseColor("#0E1116"));
            }
        } catch (Throwable ignored) {}

        try {
            final ScrollView scroll = new ScrollView(this);
            scroll.setBackgroundColor(Color.parseColor("#0E1116"));

            final LinearLayout root = new LinearLayout(this);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setPadding(48, 72, 48, 72);

            scroll.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    root.setPadding(
                        48 + insets.getSystemWindowInsetLeft(),
                        48 + insets.getSystemWindowInsetTop(),
                        48 + insets.getSystemWindowInsetRight(),
                        48 + insets.getSystemWindowInsetBottom()
                    );
                    return insets;
                }
            });

            TextView badge = new TextView(this);
            badge.setText("NATIVE DALVIK DEX · COMPILED IN APKFORGE");
            badge.setTextColor(Color.parseColor("#00E5A0"));
            badge.setTextSize(11f);
            badge.setTypeface(null, Typeface.BOLD);
            root.addView(badge);

            TextView title = new TextView(this);
            title.setText("$safeName");
            title.setTextColor(Color.WHITE);
            title.setTextSize(28f);
            title.setTypeface(null, Typeface.BOLD);
            title.setPadding(0, 18, 0, 8);
            root.addView(title);

            TextView meta = new TextView(this);
            meta.setText("$pkg · v$safeVer · $classCount compiled class(es)");
            meta.setTextColor(Color.parseColor("#38BDF8"));
            meta.setTextSize(13f);
            meta.setPadding(0, 0, 0, 18);
            root.addView(meta);

            $execSnippet

            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(36, 36, 36, 36);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(Color.parseColor("#151A22"));
            bg.setCornerRadius(32f);
            bg.setStroke(2, Color.parseColor("#2E3849"));
            card.setBackground(bg);

            TextView cardTitle = new TextView(this);
            cardTitle.setText("Compiled Native Source Modules");
            cardTitle.setTextColor(Color.WHITE);
            cardTitle.setTextSize(16f);
            cardTitle.setTypeface(null, Typeface.BOLD);
            card.addView(cardTitle);

            TextView list = new TextView(this);
            list.setText("$classList");
            list.setTextColor(Color.parseColor("#B4BFCE"));
            list.setTextSize(13f);
            list.setPadding(0, 18, 0, 0);
            list.setGravity(Gravity.START);
            card.addView(list);

            root.addView(card);
            scroll.addView(root);
            setContentView(scroll);
        } catch (Throwable t) {
            TextView err = new TextView(this);
            err.setPadding(48, 96, 48, 96);
            err.setTextColor(Color.RED);
            err.setText("Startup Guard: " + t.getClass().getSimpleName() + ": " + String.valueOf(t.getMessage()));
            setContentView(err);
        }
    }
}
"""
    }
}
