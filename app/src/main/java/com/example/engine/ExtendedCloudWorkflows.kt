package com.example.engine

/**
 * Extended Online Cloud CI framework templates (React Native/Expo, Ionic/Capacitor,
 * Tauri v2 Mobile, Godot 4, Kotlin Multiplatform), Play bundletool Universal APK converter,
 * and Self-Hosted / Docker container runner support.
 */
enum class ExtendedCiFramework(
    val id: String,
    val label: String,
    val badge: String,
    val summary: String,
) {
    AUTO("auto", "Auto-Detect", "AUTO", "Uses active project's detected ecosystem"),
    REACT_NATIVE_EXPO("expo", "React Native / Expo", "RN / EXPO", "Node 20 · expo prebuild · Gradle APK/AAB"),
    IONIC_CAPACITOR("capacitor", "Ionic / Capacitor", "CAPACITOR", "Node 20 · cap sync android · Gradle APK/AAB"),
    TAURI_MOBILE("tauri", "Tauri v2 Mobile", "TAURI v2", "Rust + Node 20 · cargo tauri android build"),
    GODOT_4("godot", "Godot 4 Engine", "GODOT 4", "Headless Godot 4 · Android Export Template"),
    KMP_COMPOSE("kmp", "Kotlin Multiplatform", "KMP", "JDK 17/21 · :composeApp assembleRelease"),
}

data class RunnerConfig(
    val useSelfHosted: Boolean = false,
    val runnerLabels: String = "self-hosted, linux, x64",
    val dockerImage: String = "",
    val includeBundletoolUniversalApk: Boolean = false,
)

object ExtendedCloudWorkflows {

    fun generateWorkflow(
        framework: ExtendedCiFramework,
        appName: String,
        packageName: String,
        config: CloudBuildConfig,
        runner: RunnerConfig = RunnerConfig(),
    ): String {
        val safeArtifact = appName.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "apkforge-app" }
        val runsOnBlock = buildRunsOnBlock(runner)
        val bundletoolStep = if (config.isAab && runner.includeBundletoolUniversalApk) {
            buildBundletoolStep(safeArtifact)
        } else ""
        val jdk = if (config.jdkVersion == 21) "21" else "17"
        val task = config.gradleTask
        val ext = if (config.isAab) "aab" else "apk"

        val baseYaml = when (framework) {
            ExtendedCiFramework.REACT_NATIVE_EXPO -> """
name: ApkForge React Native / Expo CI

on:
  push:
    branches: [ main, master, develop ]
  workflow_dispatch:

jobs:
  build-expo:
$runsOnBlock
    timeout-minutes: 45
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-node@v4
        with:
          node-version: '20'
          cache: 'npm'
      - uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$jdk'
      - name: Install JS Dependencies
        run: npm ci || npm install --legacy-peer-deps
      - name: Expo Prebuild (if no android/ folder)
        run: |
          if [ ! -d "android" ]; then
            npx expo prebuild --platform android --non-interactive
          fi
      - name: Decode Keystore (Optional)
        env:
          KEYSTORE_BASE64: ${'$'}{{ secrets.KEYSTORE_BASE64 }}
        run: |
          if [ -n "${'$'}KEYSTORE_BASE64" ]; then
            echo "${'$'}KEYSTORE_BASE64" | base64 -d > android/app/release.keystore
          fi
      - name: Compile Android $ext
        working-directory: android
        run: |
          chmod +x gradlew
          ./gradlew $task --no-daemon --stacktrace
$bundletoolStep
      - uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-expo-$ext
          path: |
            android/app/build/outputs/apk/**/*.apk
            android/app/build/outputs/bundle/**/*.aab
            apkforge-universal/*.apk
          if-no-files-found: error
""".trimIndent()

            ExtendedCiFramework.IONIC_CAPACITOR -> """
name: ApkForge Ionic / Capacitor CI

on:
  push:
    branches: [ main, master, develop ]
  workflow_dispatch:

jobs:
  build-capacitor:
$runsOnBlock
    timeout-minutes: 35
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-node@v4
        with:
          node-version: '20'
      - uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$jdk'
      - name: Install & Build Web Assets
        run: |
          npm ci || npm install
          npm run build --if-present
      - name: Sync Capacitor Android
        run: |
          if [ ! -d "android" ]; then npx cap add android; fi
          npx cap sync android
      - name: Build Android $ext
        working-directory: android
        run: |
          chmod +x gradlew
          ./gradlew $task --no-daemon
$bundletoolStep
      - uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-capacitor-$ext
          path: |
            android/app/build/outputs/apk/**/*.apk
            android/app/build/outputs/bundle/**/*.aab
            apkforge-universal/*.apk
          if-no-files-found: error
""".trimIndent()

            ExtendedCiFramework.TAURI_MOBILE -> """
name: ApkForge Tauri v2 Mobile CI

on:
  push:
    branches: [ main, master, develop ]
  workflow_dispatch:

jobs:
  build-tauri:
$runsOnBlock
    timeout-minutes: 50
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-node@v4
        with:
          node-version: '20'
      - uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$jdk'
      - uses: dtolnay/rust-toolchain@stable
        with:
          targets: aarch64-linux-android,armv7-linux-androideabi
      - name: Setup Android NDK
        env:
          NDK_VER: '${config.ndkVersion}'
        run: |
          yes | sdkmanager "ndk;${'$'}NDK_VER" || true
          echo "NDK_HOME=${'$'}ANDROID_HOME/ndk/${'$'}NDK_VER" >> ${'$'}GITHUB_ENV
      - name: Build Tauri Android
        run: |
          npm ci || npm install
          npx tauri android init --ci || true
          npx tauri android build ${if (config.isAab) "--aab" else "--apk"} --target aarch64
      - uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-tauri-$ext
          path: |
            src-tauri/gen/android/app/build/outputs/**/*.apk
            src-tauri/gen/android/app/build/outputs/**/*.aab
          if-no-files-found: warn
""".trimIndent()

            ExtendedCiFramework.GODOT_4 -> """
name: ApkForge Godot 4 Android CI

on:
  push:
    branches: [ main, master, develop ]
  workflow_dispatch:

jobs:
  export-godot:
$runsOnBlock
    timeout-minutes: 40
    container:
      image: barichello/godot-ci:4.3
    steps:
      - uses: actions/checkout@v4
      - name: Export Android Build
        run: |
          mkdir -p build/android
          godot --headless --export-${if (config.isRelease) "release" else "debug"} "Android" "build/android/$safeArtifact.$ext"
      - uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-godot-$ext
          path: build/android/*
          if-no-files-found: warn
""".trimIndent()

            ExtendedCiFramework.KMP_COMPOSE -> """
name: ApkForge Kotlin Multiplatform CI

on:
  push:
    branches: [ main, master, develop ]
  workflow_dispatch:

jobs:
  build-kmp:
$runsOnBlock
    timeout-minutes: 40
    steps:
      - uses: actions/checkout@v4
      - uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$jdk'
      - name: Gradle KMP Android Build ($packageName)
        run: |
          chmod +x gradlew
          ./gradlew :composeApp:$task --no-daemon --stacktrace || ./gradlew :androidApp:$task --no-daemon --stacktrace || ./gradlew $task --no-daemon --stacktrace
$bundletoolStep
      - uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-kmp-$ext
          path: |
            **/build/outputs/apk/**/*.apk
            **/build/outputs/bundle/**/*.aab
            apkforge-universal/*.apk
          if-no-files-found: error
""".trimIndent()

            ExtendedCiFramework.AUTO -> CloudWorkflowTemplates.generateWorkflowYaml(
                type = ProjectType.ANDROID_PROJECT,
                appName = appName,
                packageName = packageName,
                config = config,
            )
        }
        return baseYaml
    }

    /**
     * Patches any generated workflow YAML with custom self-hosted/Docker runner settings
     * and optional Play `bundletool` Universal APK conversion step.
     */
    fun applyRunnerAndBundletool(
        yaml: String,
        safeArtifact: String,
        runner: RunnerConfig,
        isAab: Boolean,
    ): String {
        var out = yaml
        if (runner.useSelfHosted || runner.dockerImage.isNotBlank()) {
            val replacement = buildRunsOnBlock(runner)
            out = out.replace(Regex("(?m)^    runs-on:.*$"), replacement)
        }
        if (isAab && runner.includeBundletoolUniversalApk && !out.contains("bundletool.jar")) {
            val step = buildBundletoolStep(safeArtifact)
            val marker = "      - uses: actions/upload-artifact@v4"
            out = if (out.contains(marker)) {
                out.replaceFirst(marker, "$step\n$marker")
            } else {
                "$out\n$step"
            }
        }
        return out
    }

    private fun buildRunsOnBlock(runner: RunnerConfig): String = buildString {
        if (runner.useSelfHosted) {
            val labels = runner.runnerLabels.split(',')
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .ifEmpty { listOf("self-hosted", "linux") }
            append("    runs-on: [${labels.joinToString(", ")}]")
        } else {
            append("    runs-on: ubuntu-latest")
        }
        val img = runner.dockerImage.trim()
        if (img.isNotBlank()) {
            appendLine()
            append("    container:\n      image: $img")
        }
    }

    private fun buildBundletoolStep(safeArtifact: String): String = """      - name: Convert AAB to Universal APK (bundletool)
        run: |
          mkdir -p apkforge-universal
          curl -sSL -o /tmp/bundletool.jar https://github.com/google/bundletool/releases/download/1.17.2/bundletool-all-1.17.2.jar
          AAB_FILE="${'$'}(find . -name '*.aab' -type f | head -n 1)"
          if [ -n "${'$'}AAB_FILE" ]; then
            java -jar /tmp/bundletool.jar build-apks --bundle="${'$'}AAB_FILE" --output=/tmp/out.apks --mode=universal
            unzip -o /tmp/out.apks universal.apk -d apkforge-universal
            mv apkforge-universal/universal.apk "apkforge-universal/$safeArtifact-universal.apk"
          fi"""
}
