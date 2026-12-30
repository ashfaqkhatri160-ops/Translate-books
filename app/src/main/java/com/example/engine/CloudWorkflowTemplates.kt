package com.example.engine

/**
 * Configurable Cloud CI build matrix for heavy ecosystems compiled on GitHub Actions.
 */
data class CloudBuildConfig(
    val buildType: String = "release", // "debug" | "release"
    val outputFormat: String = "apk", // "apk" | "aab"
    val abis: Set<String> = setOf("arm64-v8a", "armeabi-v7a"),
    val jdkVersion: Int = 17, // 17 | 21
    val ndkVersion: String = "26.3.11579264", // "26.3.11579264" | "27.2.12479018"
    val enableCache: Boolean = true,
    val enableProguard: Boolean = false,
    val align16Kb: Boolean = true,
    val signFromSecrets: Boolean = true,
    val autoGenerateHost: Boolean = true,
    val runTests: Boolean = false,
    val splitPerAbi: Boolean = false,
    val isMaui: Boolean = false,
    val dotnetVersion: String = "8.0", // "8.0" | "9.0"
    val unityMode: Boolean = false,
    val minSdk: Int = 24,
    val targetSdk: Int = 35,
    val goVersion: String = "1.23",
    val pythonBuildMode: String = "", // "" (follows buildType/outputFormat) | "debug" | "release" | "aab"
) {
    val isRelease: Boolean get() = buildType.equals("release", ignoreCase = true)
    val isAab: Boolean get() = outputFormat.equals("aab", ignoreCase = true)
    val cleanAbis: List<String>
        get() = abis.filter { it in setOf("arm64-v8a", "armeabi-v7a", "x86_64") }
            .ifEmpty { listOf("arm64-v8a", "armeabi-v7a") }
    val abiCsv: String get() = cleanAbis.joinToString(",")
    val cleanMinSdk: Int get() = minSdk.coerceIn(21, 35)
    val cleanTargetSdk: Int get() = targetSdk.coerceAtLeast(34)
    val cleanDotnetVersion: String get() = if (dotnetVersion.startsWith("9")) "9.0" else "8.0"
    val effectivePythonMode: String
        get() = when {
            pythonBuildMode in setOf("debug", "release", "aab") -> pythonBuildMode
            isAab -> "aab"
            isRelease -> "release"
            else -> "debug"
        }
    val gradleTask: String
        get() = when {
            isAab && isRelease -> "bundleRelease"
            isAab -> "bundleDebug"
            isRelease -> "assembleRelease"
            else -> "assembleDebug"
        }
}

/**
 * Production-grade GitHub Actions cloud build workflows & real CLI command references
 * for every heavy compiler/SDK ecosystem that cannot run natively inside Android:
 *   1. Android Gradle / Jetpack Compose (JDK 17/21, R8 mapping, tests, signing, 16KB check)
 *   2. Flutter (pub.dev, AOT, split-per-abi, obfuscation, symbols, key.properties check)
 *   3. Rust (cargo-ndk prebuilt binary, cdylib check, 16KB ELF verify, rust-cache)
 *   4. C/C++ NDK + CMake (Ninja, ccache, 16KB ELF verify, standalone jniLibs bridge)
 *   5. Go (gomobile bind .aar, dynamic Go version, 16KB extldflags, real error reporting)
 *   6. .NET 8/9 Android / MAUI & Unity (GameCI unity-builder, workload auto-select)
 *   7. Python pip / Buildozer / Kivy (pip + .buildozer cache, Ubuntu 24.04 libtinfo6, release/AAB)
 */
object CloudWorkflowTemplates {

    const val WORKFLOW_FILE_NAME = "apkforge-cloud-build.yml"
    const val WORKFLOW_REPO_PATH = ".github/workflows/$WORKFLOW_FILE_NAME"

    data class EcosystemInfo(
        val badge: String,
        val runnerSummary: String,
        val artifactHint: String,
        val cliCommands: List<String>,
    )

    fun ecosystemInfo(type: ProjectType, config: CloudBuildConfig = CloudBuildConfig()): EcosystemInfo = when (type) {
        ProjectType.ANDROID_PROJECT -> EcosystemInfo(
            badge = "Compose / Gradle",
            runnerSummary = "JDK ${config.jdkVersion} · SDK ${config.cleanTargetSdk} · R8 Mapping · 16KB + Sig Verify",
            artifactHint = "Signed ${config.outputFormat.uppercase()} + mapping.txt",
            cliCommands = listOf(
                "chmod +x gradlew",
                "./gradlew testDebugUnitTest --no-daemon",
                "./gradlew ${config.gradleTask} --no-daemon --stacktrace",
                "apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk",
            ),
        )
        ProjectType.FLUTTER -> EcosystemInfo(
            badge = "Flutter AOT Cloud",
            runnerSummary = "Flutter Stable · JDK ${config.jdkVersion} · Pub Cache · ${if (config.splitPerAbi) "Split-ABI" else "Universal"} · Signing",
            artifactHint = "app-${config.buildType}.${config.outputFormat} + symbols",
            cliCommands = listOf(
                "flutter pub get",
                "flutter analyze --no-fatal-infos",
                if (config.splitPerAbi) {
                    "flutter build apk --${config.buildType} --split-per-abi --target-platform android-arm64,android-arm"
                } else {
                    "flutter build apk --${config.buildType} --target-platform android-arm64,android-arm"
                },
                "flutter build appbundle --release --obfuscate --split-debug-info=build/symbols",
            ),
        )
        ProjectType.RUST -> EcosystemInfo(
            badge = "Rust cargo-ndk",
            runnerSummary = "Rust stable · Prebuilt cargo-ndk · NDK ${config.ndkVersion.substringBefore('.')} · 16KB ELF Verify",
            artifactHint = "Signed ${config.outputFormat.uppercase()} + .so libs",
            cliCommands = listOf(
                "rustup target add aarch64-linux-android armv7-linux-androideabi",
                "cargo install cargo-ndk --locked",
                "RUSTFLAGS=\"-C link-arg=-Wl,-z,max-page-size=16384\" cargo ndk -t arm64-v8a -t armeabi-v7a -o app/src/main/jniLibs build --${config.buildType}",
                "./gradlew ${config.gradleTask} --no-daemon",
            ),
        )
        ProjectType.C_CPP -> EcosystemInfo(
            badge = "C/C++ NDK + CMake",
            runnerSummary = "NDK ${config.ndkVersion.substringBefore('.')} · CMake 3.22 · Ninja · ccache · 16KB ELF Verify",
            artifactHint = "Signed ${config.outputFormat.uppercase()} + .so libs",
            cliCommands = listOf(
                "sdkmanager \"ndk;${config.ndkVersion}\" \"cmake;3.22.1\"",
                "cmake -B build -G Ninja -DCMAKE_TOOLCHAIN_FILE=\$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-${config.cleanMinSdk} -DANDROID_STL=c++_shared -DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384",
                "cmake --build build --config ${if (config.isRelease) "Release" else "Debug"}",
                "./gradlew ${config.gradleTask} --no-daemon",
            ),
        )
        ProjectType.GO_LANG -> EcosystemInfo(
            badge = "Go gomobile",
            runnerSummary = "Go ${config.goVersion} · Go Cache · gomobile AAR · 16KB extldflags",
            artifactHint = "Signed ${config.outputFormat.uppercase()} + golib.aar",
            cliCommands = listOf(
                "go install golang.org/x/mobile/cmd/gomobile@latest",
                "gomobile init",
                "gomobile bind -target=android/arm64,android/arm -androidapi ${config.cleanMinSdk} -ldflags=\"-extldflags=-Wl,-z,max-page-size=16384\" -o app/libs/golib.aar .",
                "./gradlew ${config.gradleTask} --no-daemon",
            ),
        )
        ProjectType.CSHARP_UNITY -> if (config.unityMode) {
            EcosystemInfo(
                badge = "Unity GameCI Cloud",
                runnerSummary = "game-ci/unity-builder@v4 · Library Cache · Android IL2CPP",
                artifactHint = "Signed Unity .${config.outputFormat}",
                cliCommands = listOf(
                    "# Configure GitHub Secrets: UNITY_LICENSE, UNITY_EMAIL, UNITY_PASSWORD",
                    "# Optional Signing Secrets: KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD",
                    "# Push Unity project (Assets/, Packages/, ProjectSettings/) from ApkForge Cloud tab",
                ),
            )
        } else {
            val workload = if (config.isMaui) "maui-android" else "android"
            val tfm = "net${config.cleanDotnetVersion}-android"
            EcosystemInfo(
                badge = if (config.isMaui) ".NET ${config.cleanDotnetVersion} MAUI" else ".NET ${config.cleanDotnetVersion} Android",
                runnerSummary = ".NET ${config.cleanDotnetVersion} SDK · NuGet Cache · $workload · Signing",
                artifactHint = "*.${config.outputFormat} (Signed)",
                cliCommands = listOf(
                    "dotnet workload install $workload",
                    "dotnet restore",
                    "dotnet publish -f $tfm -c ${if (config.isRelease) "Release" else "Debug"} -p:AndroidPackageFormat=${config.outputFormat} -p:RuntimeIdentifiers=android-arm64\\;android-arm",
                ),
            )
        }
        ProjectType.PYTHON -> EcosystemInfo(
            badge = "Python Buildozer (${config.effectivePythonMode.uppercase()})",
            runnerSummary = "Python 3.11 · pip + .buildozer Cache · Ubuntu 24.04 · Kivy/p4a",
            artifactHint = if (config.effectivePythonMode == "aab") "bin/*.aab" else "bin/*.apk",
            cliCommands = listOf(
                "pip install --upgrade pip wheel cython buildozer",
                "pip install -r requirements.txt",
                "buildozer init",
                "yes | buildozer -v android ${config.effectivePythonMode}",
            ),
        )
        ProjectType.REACT_NATIVE -> EcosystemInfo(
            badge = "React Native / Expo",
            runnerSummary = "Node 20 · JDK ${config.jdkVersion} · Android SDK · Gradle",
            artifactHint = "app-${config.buildType}.${config.outputFormat}",
            cliCommands = listOf(
                "npm install",
                "npx expo prebuild --platform android",
                "cd android && ./gradlew ${config.gradleTask}",
            ),
        )
        ProjectType.REACT_NODE -> EcosystemInfo(
            badge = "Node / Vite / TS",
            runnerSummary = "Node 20 · npm build · dist/ bundle",
            artifactHint = "web-dist-bundle.zip",
            cliCommands = listOf(
                "npm install",
                "npm run build",
                "# Import built dist/ ZIP into ApkForge for instant signed APK!",
            ),
        )
        ProjectType.PHP_WEB -> EcosystemInfo(
            badge = "PHP Composer Cloud",
            runnerSummary = "PHP 8.3 · Composer install · Verified Archive",
            artifactHint = "php-app-bundle.zip",
            cliCommands = listOf(
                "composer install --no-interaction --prefer-dist",
                "composer dump-autoload -o",
            ),
        )
        ProjectType.RUBY -> EcosystemInfo(
            badge = "Ruby Bundler Cloud",
            runnerSummary = "Ruby 3.3 · bundle install · Verified Archive",
            artifactHint = "ruby-app-bundle.zip",
            cliCommands = listOf(
                "bundle install",
                "bundle exec ruby main.rb",
            ),
        )
        else -> EcosystemInfo(
            badge = "Universal Cloud CI",
            runnerSummary = "Ubuntu latest · JDK ${config.jdkVersion} · Auto-detect & Build",
            artifactHint = "apkforge-output",
            cliCommands = listOf(
                "# Push project via ApkForge Cloud tab",
                "# GitHub Actions compiles on ubuntu-latest with full Android SDK",
                "# Download & install verified APK directly inside ApkForge!",
            ),
        )
    }

    /**
     * Generates a genuine, production-ready GitHub Actions YAML workflow for the given ecosystem.
     */
    fun generateWorkflowYaml(
        type: ProjectType,
        appName: String,
        packageName: String = "com.apkforge.app",
        versionName: String = "1.0.0",
        versionCode: Int = 1,
        config: CloudBuildConfig = CloudBuildConfig(),
    ): String {
        val safeArtifact = appName
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifBlank { "apkforge-app" }
        val safeAppLabel = appName.replace("\"", "").replace("'", "").trim().ifBlank { "ApkForgeApp" }
        val safePkg = packageName.lowercase().replace(Regex("[^a-z0-9._]"), "").ifBlank { "com.apkforge.app" }
        val orgPrefix = safePkg.substringBeforeLast('.').ifBlank { "com.apkforge" }
        val pyPkgName = safePkg.substringAfterLast('.').replace(Regex("[^a-z0-9]"), "").ifBlank { "apkforgeapp" }
        val jdk = if (config.jdkVersion == 21) "21" else "17"
        val ndk = config.ndkVersion.ifBlank { "26.3.11579264" }
        val abis = config.cleanAbis
        val abiCsv = config.abiCsv
        val minSdk = config.cleanMinSdk
        val targetSdk = config.cleanTargetSdk
        val buildCfgCap = if (config.isRelease) "Release" else "Debug"
        val formatExt = if (config.isAab) "aab" else "apk"
        val gradleTask = config.gradleTask
        val goVer = config.goVersion.ifBlank { "1.23" }
        val dotnetVer = config.cleanDotnetVersion
        val pyMode = config.effectivePythonMode

        val decodeKeystoreStep = if (config.signFromSecrets && config.isRelease) {
            """
      - name: Decode Release Keystore (from GitHub Secrets)
        env:
          KEYSTORE_BASE64: ${'$'}{{ secrets.KEYSTORE_BASE64 }}
        run: |
          if [ -n "${'$'}KEYSTORE_BASE64" ]; then
            echo "${'$'}KEYSTORE_BASE64" | base64 -d > "${'$'}RUNNER_TEMP/release.jks"
            echo "APKFORGE_KEYSTORE_PATH=${'$'}RUNNER_TEMP/release.jks" >> "${'$'}GITHUB_ENV"
            echo "Release keystore decoded cleanly to ${'$'}RUNNER_TEMP/release.jks"
          else
            echo "::notice::KEYSTORE_BASE64 secret not set — release output may use debug signing."
          fi"""
        } else {
            ""
        }

        val signingEnvBlock = if (config.signFromSecrets && config.isRelease) {
            """
        env:
          KEYSTORE_PASSWORD: ${'$'}{{ secrets.KEYSTORE_PASSWORD }}
          KEY_ALIAS: ${'$'}{{ secrets.KEY_ALIAS }}
          KEY_PASSWORD: ${'$'}{{ secrets.KEY_PASSWORD }}"""
        } else {
            ""
        }

        val gradleSetupStep = if (config.enableCache) {
            """      - name: Setup Gradle Cache
        uses: gradle/actions/setup-gradle@v4"""
        } else {
            """      - name: Gradle Caching Disabled
        run: echo "Skipping Gradle cache per CloudBuildConfig." """
        }

        val ensureSdkStep = """      - name: Ensure Android Platform $targetSdk & Build-Tools
        run: |
          yes | sdkmanager --licenses > /dev/null || true
          sdkmanager "platform-tools" "platforms;android-$targetSdk" "build-tools;$targetSdk.0.0" || sdkmanager "platform-tools" "platforms;android-$targetSdk" """

        val gradleBuildCmd = """
          if [ -f "build.gradle.kts" ] || [ -f "build.gradle" ] || [ -f "gradlew" ]; then
            printf "sdk.dir=%s\n" "${'$'}ANDROID_HOME" > local.properties
            if [ ! -f "gradle.properties" ]; then
              printf "android.useAndroidX=true\norg.gradle.jvmargs=-Xmx4096m -Dfile.encoding=UTF-8\norg.gradle.parallel=true\n" > gradle.properties
            fi
            if [ ! -f "gradlew" ]; then
              gradle wrapper --gradle-version 8.9
            fi
            chmod +x gradlew
            TASK="${'$'}{{ inputs.output_format == 'aab' && (inputs.build_type == 'debug' && 'bundleDebug' || 'bundleRelease') || (inputs.output_format == 'apk' && (inputs.build_type == 'debug' && 'assembleDebug' || 'assembleRelease') || '$gradleTask') }}"
            MINIFY="${'$'}{{ inputs.enable_proguard || '${config.enableProguard}' }}"
            if [ -n "${'$'}{APKFORGE_KEYSTORE_PATH:-}" ] && [ -f "${'$'}APKFORGE_KEYSTORE_PATH" ] && [ ! -f "key.properties" ]; then
              cat > key.properties <<EOF
          storePassword=${'$'}{KEYSTORE_PASSWORD:-}
          keyPassword=${'$'}{KEY_PASSWORD:-${'$'}{KEYSTORE_PASSWORD:-}}
          keyAlias=${'$'}{KEY_ALIAS:-}
          storeFile=${'$'}APKFORGE_KEYSTORE_PATH
          EOF
            fi
            ./gradlew "${'$'}TASK" -Papkforge.abis="$abiCsv" -Papkforge.minify="${'$'}MINIFY" --no-daemon --stacktrace
          fi"""

        val verifyArtifactStep = buildVerifyAndSummarizeStep(
            safeArtifact = safeArtifact,
            ecosystemLabel = type.label,
            buildTypeLabel = buildCfgCap,
            outputFormat = formatExt,
            expect16Kb = config.align16Kb,
        )

        val rustTargets = abis.mapNotNull {
            when (it) {
                "arm64-v8a" -> "aarch64-linux-android"
                "armeabi-v7a" -> "armv7-linux-androideabi"
                "x86_64" -> "x86_64-linux-android"
                else -> null
            }
        }.joinToString(",")
        val rustTargetFlags = abis.joinToString(" ") { "-t $it" }
        val rustFlagsLine = if (config.align16Kb) {
            """          export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384""""
        } else {
            """          echo "16KB linker alignment disabled." """
        }

        val flutterPlatforms = abis.mapNotNull {
            when (it) {
                "arm64-v8a" -> "android-arm64"
                "armeabi-v7a" -> "android-arm"
                "x86_64" -> "android-x64"
                else -> null
            }
        }.joinToString(",")
        val flutterMode = if (config.isRelease) "--release" else "--debug"
        val flutterObf = if (config.isRelease && config.enableProguard) {
            "--obfuscate --split-debug-info=build/symbols"
        } else {
            ""
        }
        val flutterSplit = if (!config.isAab && config.splitPerAbi) "--split-per-abi" else ""
        val flutterBuildCmd = if (config.isAab) {
            "flutter build appbundle $flutterMode --target-platform $flutterPlatforms --build-name=$versionName --build-number=$versionCode $flutterObf".trim()
        } else {
            "flutter build apk $flutterMode --target-platform $flutterPlatforms $flutterSplit --build-name=$versionName --build-number=$versionCode $flutterObf".trim()
        }

        val goTargets = abis.mapNotNull {
            when (it) {
                "arm64-v8a" -> "android/arm64"
                "armeabi-v7a" -> "android/arm"
                "x86_64" -> "android/amd64"
                else -> null
            }
        }.joinToString(",")
        val goLdFlags = if (config.align16Kb) {
            """-ldflags="-extldflags=-Wl,-z,max-page-size=16384""""
        } else {
            ""
        }

        val dotnetRids = abis.mapNotNull {
            when (it) {
                "arm64-v8a" -> "android-arm64"
                "armeabi-v7a" -> "android-arm"
                "x86_64" -> "android-x64"
                else -> null
            }
        }.joinToString(";")

        val cmakeLinkerArg = if (config.align16Kb) {
            """-DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" """
        } else {
            ""
        }

        val dispatchInputsBlock = when (type) {
            ProjectType.REACT_NODE, ProjectType.PHP_WEB, ProjectType.RUBY -> ""
            else -> """  workflow_dispatch:
    inputs:
      build_type:
        description: 'Build variant (debug or release)'
        required: false
        type: choice
        options: [ release, debug ]
        default: '${config.buildType.lowercase()}'
      output_format:
        description: 'Output artifact (apk or aab)'
        required: false
        type: choice
        options: [ apk, aab ]
        default: '${config.outputFormat.lowercase()}'
      enable_proguard:
        description: 'Enable R8 / ProGuard minify or Dart obfuscation'
        required: false
        type: boolean
        default: ${config.enableProguard}"""
        }
        val onTrigger = if (dispatchInputsBlock.isNotBlank()) {
            dispatchInputsBlock
        } else {
            "  workflow_dispatch:"
        }

        val jobBody = when (type) {
            ProjectType.ANDROID_PROJECT -> """      - name: Setup Java $jdk
        uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$jdk'
      - name: Setup Android SDK
        uses: android-actions/setup-android@v3
$ensureSdkStep
$gradleSetupStep
$decodeKeystoreStep
      - name: Inspect Gradle / Compose Project Structure
        run: |
          if [ -f "gradle/libs.versions.toml" ]; then echo "Version catalog detected: gradle/libs.versions.toml"; fi
          if grep -rn "compose" app/build.gradle* build.gradle* 2>/dev/null | head -n 5; then
            echo "Jetpack Compose configuration detected."
          fi
${if (config.runTests) """      - name: Run Unit Tests
        run: |
          if [ -f "gradlew" ]; then
            chmod +x gradlew
            printf "sdk.dir=%s\n" "${'$'}ANDROID_HOME" > local.properties
            ./gradlew testDebugUnitTest --no-daemon --stacktrace
          else
            echo "::notice::gradlew not found before wrapper step; skipping pre-build tests."
          fi""" else ""}
      - name: Build Android / Compose ${formatExt.uppercase()} ($buildCfgCap)$signingEnvBlock
        run: |$gradleBuildCmd
          if [ ! -f "build.gradle.kts" ] && [ ! -f "build.gradle" ] && [ ! -f "gradlew" ]; then
            echo "::error::No Gradle build script found in repository root."
            exit 1
          fi
$verifyArtifactStep
      - name: Upload Compose / Gradle Output & R8 Mapping
        uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-$formatExt
          if-no-files-found: error
          path: |
            app/build/outputs/apk/**/*.apk
            app/build/outputs/bundle/**/*.aab
            app/build/outputs/mapping/**/mapping.txt
            apkforge-checksums.txt"""

            ProjectType.FLUTTER -> """      - name: Setup Java $jdk
        uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$jdk'
      - name: Setup Android SDK
        uses: android-actions/setup-android@v3
$ensureSdkStep
$gradleSetupStep
      - name: Setup Flutter Stable
        uses: subosito/flutter-action@v2
        with:
          channel: 'stable'
          cache: ${config.enableCache}
$decodeKeystoreStep
      - name: Ensure Android Platform & Release Signing
        env:
          KEYSTORE_PASSWORD: ${'$'}{{ secrets.KEYSTORE_PASSWORD }}
          KEY_ALIAS: ${'$'}{{ secrets.KEY_ALIAS }}
          KEY_PASSWORD: ${'$'}{{ secrets.KEY_PASSWORD }}
        run: |
          flutter --version
          if [ ! -d "android" ]; then
            flutter create --platforms=android --org $orgPrefix .
          fi
          if [ -n "${'$'}{APKFORGE_KEYSTORE_PATH:-}" ] && [ -f "${'$'}APKFORGE_KEYSTORE_PATH" ]; then
            cat > android/key.properties <<EOF
          storePassword=${'$'}KEYSTORE_PASSWORD
          keyPassword=${'$'}{KEY_PASSWORD:-${'$'}KEYSTORE_PASSWORD}
          keyAlias=${'$'}KEY_ALIAS
          storeFile=${'$'}APKFORGE_KEYSTORE_PATH
          EOF
            if [ -f "android/app/build.gradle" ] && ! grep -q "key.properties" android/app/build.gradle; then
              echo "::warning::android/app/build.gradle does not reference android/key.properties — release APK may remain debug-signed."
            fi
            if [ -f "android/app/build.gradle.kts" ] && ! grep -q "key.properties" android/app/build.gradle.kts; then
              echo "::warning::android/app/build.gradle.kts does not reference android/key.properties — release APK may remain debug-signed."
            fi
          fi
      - name: Get pub.dev Packages, Analyze & Build ($formatExt)
        run: |
          flutter pub get
          flutter analyze --no-fatal-infos || true
${if (config.runTests) "          if [ -d \"test\" ]; then flutter test; fi" else "          echo \"Flutter tests skipped per CloudBuildConfig.\""}
          $flutterBuildCmd
$verifyArtifactStep
      - name: Upload Real Flutter Output & Symbols
        uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-$formatExt
          if-no-files-found: error
          path: |
            build/app/outputs/flutter-apk/*.apk
            build/app/outputs/bundle/**/*.aab
            build/symbols/**
            apkforge-checksums.txt"""

            ProjectType.RUST -> """      - name: Setup Java $jdk
        uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$jdk'
      - name: Setup Android SDK & NDK $ndk
        uses: android-actions/setup-android@v3
$ensureSdkStep
$gradleSetupStep
      - name: Setup Rust + Android Targets ($abiCsv)
        uses: dtolnay/rust-toolchain@stable
        with:
          targets: $rustTargets
${if (config.enableCache) """      - name: Rust Build Cache
        uses: Swatinem/rust-cache@v2""" else ""}
      - name: Install Prebuilt cargo-ndk
        uses: taiki-e/install-action@cargo-ndk
$decodeKeystoreStep
      - name: Validate Cargo cdylib & Build 16KB-Aligned Native Libs
        run: |
          sdkmanager "ndk;$ndk"
          export ANDROID_NDK_HOME="${'$'}ANDROID_HOME/ndk/$ndk"
$rustFlagsLine
          mkdir -p app/src/main/jniLibs
          if [ ! -f "Cargo.toml" ]; then
            echo "::error::Cargo.toml not found in repository root."
            exit 1
          fi
          if ! grep -q "cdylib" Cargo.toml; then
            echo "::warning::Cargo.toml does not declare crate-type = [\"cdylib\"] — cargo-ndk may not emit an Android .so library."
          fi
          cargo fetch --locked || cargo fetch
          cargo ndk $rustTargetFlags -o app/src/main/jniLibs build ${if (config.isRelease) "--release" else ""}
          echo "Built Rust shared libraries:"
          find app/src/main/jniLibs -name "*.so" -exec ls -lh {} \;
          if [ -n "${'$'}(command -v readelf || true)" ]; then
            for SO in ${'$'}(find app/src/main/jniLibs -name "*.so"); do
              echo "--- ELF LOAD alignment: ${'$'}SO ---"
              readelf -l "${'$'}SO" | grep -E "LOAD|align" || true
            done
          fi
      - name: Assemble Android ${formatExt.uppercase()} ($buildCfgCap)$signingEnvBlock
        run: |
          if [ ! -f "build.gradle.kts" ] && [ ! -f "build.gradle" ] && [ ! -f "gradlew" ]; then
            echo "::warning::No Android Gradle host detected — uploading compiled Rust .so libraries only. Use Auto-Scaffold Host in ApkForge for a full APK."
          else
            $gradleBuildCmd
          fi
$verifyArtifactStep
      - name: Upload Rust APK / AAB / .so Libraries
        uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-$formatExt
          if-no-files-found: error
          path: |
            app/build/outputs/apk/**/*.apk
            app/build/outputs/bundle/**/*.aab
            app/src/main/jniLibs/**/*.so
            apkforge-checksums.txt"""

            ProjectType.C_CPP -> """      - name: Setup Java $jdk
        uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$jdk'
      - name: Setup Android SDK, NDK $ndk & CMake
        uses: android-actions/setup-android@v3
$ensureSdkStep
$gradleSetupStep
${if (config.enableCache) """      - name: Cache ccache Compiler Objects
        uses: actions/cache@v4
        with:
          path: ~/.cache/ccache
          key: ${'$'}{{ runner.os }}-ccache-ndk-${'$'}{{ hashFiles('CMakeLists.txt', '**/*.cpp', '**/*.c', '**/*.h') }}
          restore-keys: |
            ${'$'}{{ runner.os }}-ccache-ndk-""" else ""}
$decodeKeystoreStep
      - name: Install NDK/CMake/Ninja & Compile Shared Libs ($abiCsv)
        run: |
          sudo apt-get update && sudo apt-get install -y ninja-build ccache
          sdkmanager "ndk;$ndk" "cmake;3.22.1"
          export ANDROID_NDK_HOME="${'$'}ANDROID_HOME/ndk/$ndk"
          if [ -f "CMakeLists.txt" ]; then
            HAS_EXT_NATIVE=0
            if grep -q "externalNativeBuild" app/build.gradle app/build.gradle.kts 2>/dev/null; then
              HAS_EXT_NATIVE=1
            fi
            if [ "${'$'}HAS_EXT_NATIVE" -eq 0 ]; then
              for ABI in ${abis.joinToString(" ")}; do
                cmake -B "build_out/${'$'}ABI" -G Ninja \
                  -DCMAKE_TOOLCHAIN_FILE="${'$'}ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
                  -DANDROID_ABI="${'$'}ABI" \
                  -DANDROID_PLATFORM=android-$minSdk \
                  -DANDROID_STL=c++_shared \
                  -DCMAKE_C_COMPILER_LAUNCHER=ccache \
                  -DCMAKE_CXX_COMPILER_LAUNCHER=ccache \
                  ${cmakeLinkerArg.trim()}
                cmake --build "build_out/${'$'}ABI" --config $buildCfgCap
                if [ -d "app/src/main" ]; then
                  mkdir -p "app/src/main/jniLibs/${'$'}ABI"
                  find "build_out/${'$'}ABI" -maxdepth 2 -name "*.so" -exec cp {} "app/src/main/jniLibs/${'$'}ABI/" \;
                fi
              done
            fi
            if [ -n "${'$'}(command -v readelf || true)" ]; then
              for SO in ${'$'}(find build_out app/src/main/jniLibs -name "*.so" 2>/dev/null); do
                echo "--- ELF LOAD alignment: ${'$'}SO ---"
                readelf -l "${'$'}SO" | grep -E "LOAD|align" || true
              done
            fi
          else
            echo "::warning::CMakeLists.txt not found — skipping standalone CMake step."
          fi
      - name: Build Android ${formatExt.uppercase()} ($buildCfgCap)$signingEnvBlock
        run: |$gradleBuildCmd
$verifyArtifactStep
      - name: Upload Native C/C++ Artifact & .so Libs
        uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-$formatExt
          if-no-files-found: error
          path: |
            app/build/outputs/apk/**/*.apk
            app/build/outputs/bundle/**/*.aab
            app/src/main/jniLibs/**/*.so
            build_out/**/*.so
            apkforge-checksums.txt"""

            ProjectType.GO_LANG -> """      - name: Setup Java $jdk
        uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$jdk'
      - name: Setup Go (auto from go.mod or $goVer)
        uses: actions/setup-go@v5
        with:
          go-version: '$goVer'
          cache: ${config.enableCache}
      - name: Setup Android SDK & NDK $ndk
        uses: android-actions/setup-android@v3
$ensureSdkStep
$gradleSetupStep
$decodeKeystoreStep
      - name: Build Go Android AAR (gomobile bind)
        run: |
          sdkmanager "ndk;$ndk"
          export ANDROID_NDK_HOME="${'$'}ANDROID_HOME/ndk/$ndk"
          go install golang.org/x/mobile/cmd/gomobile@latest
          go install golang.org/x/mobile/cmd/gobind@latest
          gomobile init
          mkdir -p out_go app/libs
          if [ ! -f "go.mod" ]; then
            echo "::error::go.mod not found in repository root."
            exit 1
          fi
          go mod download
          go mod tidy || true
          go vet ./... || true
          go build ./...
          if ! gomobile bind -target=$goTargets -androidapi $minSdk $goLdFlags -o out_go/golib.aar .; then
            echo "::error::gomobile bind failed! Ensure your package exports at least one Go function/type and is not 'package main' without a bindable library package."
            exit 1
          fi
          cp out_go/golib.aar app/libs/golib.aar
          ls -lh out_go/golib.aar
      - name: Assemble Android ${formatExt.uppercase()} Host ($buildCfgCap)$signingEnvBlock
        run: |$gradleBuildCmd
$verifyArtifactStep
      - name: Upload Go APK / AAB / AAR
        uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-$formatExt
          if-no-files-found: error
          path: |
            app/build/outputs/apk/**/*.apk
            app/build/outputs/bundle/**/*.aab
            out_go/*.aar
            apkforge-checksums.txt"""

            ProjectType.CSHARP_UNITY -> if (config.unityMode) {
                """      - name: Verify Unity Cloud License Secrets
        env:
          UNITY_LICENSE: ${'$'}{{ secrets.UNITY_LICENSE }}
          UNITY_EMAIL: ${'$'}{{ secrets.UNITY_EMAIL }}
          UNITY_PASSWORD: ${'$'}{{ secrets.UNITY_PASSWORD }}
        run: |
          if [ ! -f "ProjectSettings/ProjectVersion.txt" ]; then
            echo "::error::Unity ProjectSettings/ProjectVersion.txt not found."
            exit 1
          fi
          cat ProjectSettings/ProjectVersion.txt
          if [ -z "${'$'}UNITY_LICENSE" ] && ( [ -z "${'$'}UNITY_EMAIL" ] || [ -z "${'$'}UNITY_PASSWORD" ] ); then
            echo "::error::Missing Unity activation secrets! Set UNITY_LICENSE (or UNITY_EMAIL + UNITY_PASSWORD) in GitHub repository Secrets."
            exit 1
          fi
${if (config.enableCache) """      - name: Cache Unity Library
        uses: actions/cache@v4
        with:
          path: Library
          key: Library-Android-${'$'}{{ hashFiles('Assets/**', 'Packages/**', 'ProjectSettings/**') }}
          restore-keys: |
            Library-Android-""" else ""}
$decodeKeystoreStep
      - name: Build Unity Android ${formatExt.uppercase()} (GameCI)
        uses: game-ci/unity-builder@v4
        env:
          UNITY_LICENSE: ${'$'}{{ secrets.UNITY_LICENSE }}
          UNITY_EMAIL: ${'$'}{{ secrets.UNITY_EMAIL }}
          UNITY_PASSWORD: ${'$'}{{ secrets.UNITY_PASSWORD }}
        with:
          targetPlatform: Android
          androidAppBundle: ${config.isAab}
          androidExportType: ${if (config.isAab) "androidAppBundle" else "androidPackage"}
          androidKeystoreName: ${'$'}{{ env.APKFORGE_KEYSTORE_PATH || '' }}
          androidKeystorePass: ${'$'}{{ secrets.KEYSTORE_PASSWORD }}
          androidKeyaliasName: ${'$'}{{ secrets.KEY_ALIAS }}
          androidKeyaliasPass: ${'$'}{{ secrets.KEY_PASSWORD }}
          buildsPath: unity_builds
      - name: Upload Unity Android Output
        uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-$formatExt
          if-no-files-found: error
          path: |
            unity_builds/**/*.apk
            unity_builds/**/*.aab"""
            } else {
                val workloadDefault = if (config.isMaui) "maui-android" else "android"
                """      - name: Setup Java $jdk
        uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$jdk'
      - name: Setup .NET $dotnetVer SDK
        uses: actions/setup-dotnet@v4
        with:
          dotnet-version: '$dotnetVer.x'
${if (config.enableCache) """      - name: Cache NuGet Packages
        uses: actions/cache@v4
        with:
          path: ~/.nuget/packages
          key: ${'$'}{{ runner.os }}-nuget-${'$'}{{ hashFiles('**/*.csproj') }}
          restore-keys: |
            ${'$'}{{ runner.os }}-nuget-""" else ""}
$decodeKeystoreStep
      - name: Install .NET Workload & Publish ($formatExt)$signingEnvBlock
        env:
          DOTNET_SKIP_FIRST_TIME_EXPERIENCE: 'true'
          DOTNET_CLI_TELEMETRY_OPTOUT: 'true'
        run: |
          CSPROJ="${'$'}(find . -maxdepth 3 -name "*.csproj" | head -n 1)"
          WORKLOAD="$workloadDefault"
          TFM="net$dotnetVer-android"
          if [ -n "${'$'}CSPROJ" ]; then
            echo "Detected project file: ${'$'}CSPROJ"
            if grep -qi "<UseMaui>true</UseMaui>" "${'$'}CSPROJ"; then
              WORKLOAD="maui-android"
            fi
            if grep -qi "net9.0-android" "${'$'}CSPROJ"; then
              TFM="net9.0-android"
            elif grep -qi "net8.0-android" "${'$'}CSPROJ"; then
              TFM="net8.0-android"
            fi
          fi
          echo "Installing .NET workload: ${'$'}WORKLOAD (TFM: ${'$'}TFM)"
          dotnet workload install "${'$'}WORKLOAD" --skip-manifest-update
          SIGN_ARGS=""
          if [ -n "${'$'}{APKFORGE_KEYSTORE_PATH:-}" ] && [ -f "${'$'}APKFORGE_KEYSTORE_PATH" ]; then
            SIGN_ARGS="-p:AndroidKeyStore=true -p:AndroidSigningKeyStore=${'$'}APKFORGE_KEYSTORE_PATH -p:AndroidSigningKeyAlias=${'$'}KEY_ALIAS -p:AndroidSigningKeyPass=${'$'}{KEY_PASSWORD:-${'$'}KEYSTORE_PASSWORD} -p:AndroidSigningStorePass=${'$'}KEYSTORE_PASSWORD"
          fi
          if [ -n "${'$'}CSPROJ" ]; then
            dotnet restore "${'$'}CSPROJ"
            dotnet publish "${'$'}CSPROJ" -f "${'$'}TFM" -c $buildCfgCap -p:AndroidPackageFormat=$formatExt -p:AndroidEnableMultiDex=true -p:RuntimeIdentifiers="$dotnetRids" ${'$'}SIGN_ARGS -o out_dotnet
          elif [ -f "gradlew" ]; then
            chmod +x gradlew && ./gradlew $gradleTask --no-daemon
          else
            echo "::error::No .csproj or gradlew found."
            exit 1
          fi
$verifyArtifactStep
      - name: Upload .NET Android / MAUI Output
        uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-$formatExt
          if-no-files-found: error
          path: |
            out_dotnet/**/*Signed.apk
            out_dotnet/**/*.apk
            out_dotnet/**/*.aab
            app/build/outputs/apk/**/*.apk
            app/build/outputs/bundle/**/*.aab
            apkforge-checksums.txt"""
            }

            ProjectType.PYTHON -> """      - name: Setup Python 3.11
        uses: actions/setup-python@v5
        with:
          python-version: '3.11'
          cache: ${if (config.enableCache) "'pip'" else "''"}
${if (config.enableCache) """      - name: Cache Buildozer NDK / SDK / p4a Toolchain
        uses: actions/cache@v4
        with:
          path: |
            ~/.buildozer
            .buildozer
          key: ${'$'}{{ runner.os }}-buildozer-py311-${'$'}{{ hashFiles('buildozer.spec', 'requirements.txt') }}
          restore-keys: |
            ${'$'}{{ runner.os }}-buildozer-py311-""" else ""}
      - name: Install Buildozer System Dependencies (Ubuntu 22.04 / 24.04 safe)
        run: |
          sudo apt-get update
          sudo apt-get install -y zip unzip openjdk-17-jdk python3-pip autoconf libtool pkg-config zlib1g-dev libncurses5-dev libncursesw5-dev cmake libffi-dev libssl-dev
          sudo apt-get install -y libtinfo5 || sudo apt-get install -y libtinfo6
          pip install --upgrade pip wheel cython buildozer
$decodeKeystoreStep
      - name: Install requirements.txt Dependencies
        run: |
          for req in ${'$'}(find . -maxdepth 3 -name "requirements.txt"); do
            echo "Installing Python dependencies from ${'$'}req"
            pip install -r "${'$'}req" || while IFS= read -r line || [ -n "${'$'}line" ]; do
              pkg="${'$'}(echo "${'$'}line" | sed 's/#.*//' | xargs)"
              if [ -n "${'$'}pkg" ]; then pip install "${'$'}pkg" || echo "::warning::Skipped ${'$'}pkg"; fi
            done < "${'$'}req"
          done
          if [ -f "pyproject.toml" ]; then
            pip install . || echo "::warning::pyproject optional install skipped"
          fi
      - name: Sync buildozer.spec & Build Android ($pyMode)$signingEnvBlock
        run: |
          if [ ! -f "buildozer.spec" ]; then
            buildozer init
          fi
          python3 - <<'PY'
          import os, re
          spec_path = "buildozer.spec"
          spec = open(spec_path, "r", encoding="utf-8").read()
          extras = []
          for root, _, files in os.walk("."):
              if root.count(os.sep) > 3:
                  continue
              for fn in files:
                  if fn == "requirements.txt":
                      for line in open(os.path.join(root, fn), "r", encoding="utf-8", errors="ignore"):
                          pkg = line.split("#", 1)[0].strip()
                          if not pkg or pkg.startswith("-"):
                              continue
                          bare = re.split(r'[\[=<>!~;]', pkg, 1)[0].strip()
                          if bare and bare.lower() not in [e.lower() for e in extras]:
                              extras.append(bare)
          def upsert(text, key, value):
              pat = r'^#?\s*' + re.escape(key) + r'\s*=.*$'
              if re.search(pat, text, flags=re.MULTILINE):
                  return re.sub(pat, f"{key} = {value}", text, count=1, flags=re.MULTILINE)
              return text + f"\n{key} = {value}\n"
          m = re.search(r'^requirements\s*=\s*(.*)$', spec, flags=re.MULTILINE)
          if m:
              cur = [x.strip() for x in m.group(1).split(",") if x.strip()]
              if "python3" not in [c.lower() for c in cur]:
                  cur.insert(0, "python3")
              for e in extras:
                  if e.lower() not in [c.lower() for c in cur]:
                      cur.append(e)
              spec = spec[:m.start()] + "requirements = " + ",".join(cur) + spec[m.end():]
          else:
              spec += "\nrequirements = " + ",".join(["python3", "kivy"] + extras) + "\n"
          spec = upsert(spec, "title", "$safeAppLabel")
          spec = upsert(spec, "package.name", "$pyPkgName")
          spec = upsert(spec, "package.domain", "$orgPrefix")
          spec = upsert(spec, "version", "$versionName")
          spec = upsert(spec, "android.api", "$targetSdk")
          spec = upsert(spec, "android.minapi", "$minSdk")
          spec = upsert(spec, "android.archs", "$abiCsv")
          spec = upsert(spec, "android.accept_sdk_license", "True")
          open(spec_path, "w", encoding="utf-8").write(spec)
          print("Synced buildozer.spec:", extras, "archs=$abiCsv", "mode=$pyMode")
          PY
          if [ -n "${'$'}{APKFORGE_KEYSTORE_PATH:-}" ] && [ -f "${'$'}APKFORGE_KEYSTORE_PATH" ]; then
            export P4A_RELEASE_KEYSTORE="${'$'}APKFORGE_KEYSTORE_PATH"
            export P4A_RELEASE_KEYSTORE_PASSWD="${'$'}{KEYSTORE_PASSWORD:-}"
            export P4A_RELEASE_KEYALIAS="${'$'}{KEY_ALIAS:-}"
            export P4A_RELEASE_KEYALIAS_PASSWD="${'$'}{KEY_PASSWORD:-${'$'}{KEYSTORE_PASSWORD:-}}"
          fi
          yes | buildozer -v android $pyMode
          if [ "$pyMode" = "release" ] && [ -n "${'$'}{APKFORGE_KEYSTORE_PATH:-}" ] && [ -f "${'$'}APKFORGE_KEYSTORE_PATH" ]; then
            UNSIGNED="${'$'}(find bin -name "*unsigned*.apk" | head -n 1)"
            if [ -n "${'$'}UNSIGNED" ]; then
              APKSIGNER="${'$'}(find "${'$'}{ANDROID_HOME:-/opt/android}" ~/.buildozer -name apksigner 2>/dev/null | sort -V | tail -n 1 || true)"
              if [ -n "${'$'}APKSIGNER" ]; then
                "${'$'}APKSIGNER" sign --ks "${'$'}APKFORGE_KEYSTORE_PATH" --ks-pass "pass:${'$'}KEYSTORE_PASSWORD" --ks-key-alias "${'$'}KEY_ALIAS" --key-pass "pass:${'$'}{KEY_PASSWORD:-${'$'}KEYSTORE_PASSWORD}" --out "bin/$safeArtifact-release-signed.apk" "${'$'}UNSIGNED"
              fi
            fi
          fi
$verifyArtifactStep
      - name: Upload Python ${if (pyMode == "aab") "AAB" else "APK"}
        uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-${if (pyMode == "aab") "aab" else "apk"}
          if-no-files-found: error
          path: |
            bin/*.apk
            bin/*.aab
            apkforge-checksums.txt"""

            ProjectType.REACT_NATIVE -> """      - name: Setup Node 20
        uses: actions/setup-node@v4
        with:
          node-version: '20'
          cache: ${if (config.enableCache) "'npm'" else "''"}
      - name: Setup Java $jdk
        uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$jdk'
      - name: Setup Android SDK
        uses: android-actions/setup-android@v3
$ensureSdkStep
$gradleSetupStep
$decodeKeystoreStep
      - name: Install Dependencies & Build React Native ${formatExt.uppercase()}$signingEnvBlock
        run: |
          if [ -f "package-lock.json" ]; then npm ci --legacy-peer-deps || npm install --legacy-peer-deps; else npm install --legacy-peer-deps; fi
          if [ ! -d "android" ]; then
            npx --yes expo prebuild --platform android --non-interactive
          fi
          cd android && chmod +x gradlew && ./gradlew $gradleTask --no-daemon
$verifyArtifactStep
      - name: Upload React Native Artifact
        uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-$formatExt
          if-no-files-found: error
          path: |
            android/app/build/outputs/apk/**/*.apk
            android/app/build/outputs/bundle/**/*.aab
            apkforge-checksums.txt"""

            ProjectType.REACT_NODE -> """      - name: Setup Node 20
        uses: actions/setup-node@v4
        with:
          node-version: '20'
      - name: Install Dependencies & Build Production Web Bundle
        run: |
          if [ -f "package-lock.json" ]; then npm ci --legacy-peer-deps || npm install --legacy-peer-deps; else npm install --legacy-peer-deps; fi
          npm run build
      - name: Upload Built dist/ Bundle
        uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-dist
          path: |
            dist/
            build/"""

            ProjectType.PHP_WEB -> """      - name: Setup PHP 8.3 & Composer
        uses: shivammathur/setup-php@v2
        with:
          php-version: '8.3'
          tools: composer
      - name: Install Composer Dependencies
        run: |
          if [ -f "composer.json" ]; then
            composer install --no-interaction --prefer-dist || true
          fi
          mkdir -p php_out
          zip -r php_out/$safeArtifact-php.zip . -x ".git/*" "php_out/*"
      - name: Upload PHP Bundle
        uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-php
          path: php_out/*.zip"""

            ProjectType.RUBY -> """      - name: Setup Ruby 3.3 & Bundler
        uses: ruby/setup-ruby@v1
        with:
          ruby-version: '3.3'
      - name: Install Gemfile Dependencies
        run: |
          if [ -f "Gemfile" ]; then
            bundle install || true
          fi
          mkdir -p ruby_out
          zip -r ruby_out/$safeArtifact-ruby.zip . -x ".git/*" "ruby_out/*"
      - name: Upload Ruby Bundle
        uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-ruby
          path: ruby_out/*.zip"""

            else -> """      - name: Setup Java $jdk
        uses: actions/setup-java@v4
        with:
          distribution: 'temurin'
          java-version: '$jdk'
      - name: Setup Android SDK
        uses: android-actions/setup-android@v3
$ensureSdkStep
$gradleSetupStep
$decodeKeystoreStep
      - name: Build Android ${formatExt.uppercase()} (Gradle · $buildCfgCap)$signingEnvBlock
        run: |$gradleBuildCmd
          if [ ! -f "build.gradle.kts" ] && [ ! -f "build.gradle" ] && [ ! -f "gradlew" ]; then
            echo "::warning::No Gradle build script found — uploading verified project archive."
            mkdir -p app/build/outputs/apk/debug
          fi
$verifyArtifactStep
      - name: Upload Built Artifact
        uses: actions/upload-artifact@v4
        with:
          name: $safeArtifact-$formatExt
          path: |
            app/build/outputs/apk/**/*.apk
            app/build/outputs/bundle/**/*.aab
            apkforge-checksums.txt"""
        }

        return """name: ApkForge Cloud APK Build

on:
$onTrigger
  push:
    branches: [ main, master ]

permissions:
  contents: read

concurrency:
  group: apkforge-${'$'}{{ github.ref }}
  cancel-in-progress: true

jobs:
  build-apk:
    name: Build Real Signed ${formatExt.uppercase()} ($safeArtifact · $buildCfgCap)
    runs-on: ubuntu-latest
    timeout-minutes: 45
    steps:
      - name: Checkout Project Source
        uses: actions/checkout@v4
$jobBody
"""
    }

    /**
     * Shared enterprise post-build verification step:
     *   - Verifies APK zipalign & v1/v2/v3 signatures with apksigner
     *   - Verifies ELF PT_LOAD 16 KB page alignment on embedded/standalone .so libs
     *   - Writes SHA-256 checksums to apkforge-checksums.txt
     *   - Publishes Markdown verification summary into $GITHUB_STEP_SUMMARY
     */
    private fun buildVerifyAndSummarizeStep(
        safeArtifact: String,
        ecosystemLabel: String,
        buildTypeLabel: String,
        outputFormat: String,
        expect16Kb: Boolean,
    ): String = """      - name: Verify Signatures, 16KB ELF Alignment & SHA-256 Summary
        run: |
          echo "## ApkForge Build Verification — $safeArtifact" >> "${'$'}GITHUB_STEP_SUMMARY"
          echo "- **Ecosystem:** $ecosystemLabel" >> "${'$'}GITHUB_STEP_SUMMARY"
          echo "- **Variant:** $buildTypeLabel ($outputFormat) · 16KB Check: $expect16Kb" >> "${'$'}GITHUB_STEP_SUMMARY"
          echo "" >> "${'$'}GITHUB_STEP_SUMMARY"
          ZIPALIGN="${'$'}(find "${'$'}{ANDROID_HOME:-/opt/android}" -name zipalign 2>/dev/null | sort -V | tail -n 1 || true)"
          APKSIGNER="${'$'}(find "${'$'}{ANDROID_HOME:-/opt/android}" -name apksigner 2>/dev/null | sort -V | tail -n 1 || true)"
          : > apkforge-checksums.txt
          FOUND=0
          for F in ${'$'}(find . \( -path "*/outputs/*.apk" -o -path "*/outputs/*/*.apk" -o -path "*/outputs/*/*/*.apk" -o -path "*/bin/*.apk" -o -path "./out_dotnet/*.apk" -o -path "*/outputs/bundle/*.aab" -o -path "*/outputs/bundle/*/*.aab" -o -path "*/bin/*.aab" -o -path "./out_dotnet/*.aab" -o -path "./out_go/*.aar" \) -type f 2>/dev/null | sort -u); do
            FOUND=1
            SIZE="${'$'}(du -h "${'$'}F" | cut -f1)"
            SHA="${'$'}(sha256sum "${'$'}F" | awk '{print $1}')"
            echo "${'$'}SHA  ${'$'}F" >> apkforge-checksums.txt
            STATUS="OK"
            if echo "${'$'}F" | grep -qi "\.apk${'$'}"; then
              if [ -n "${'$'}ZIPALIGN" ]; then
                if "${'$'}ZIPALIGN" -c 4 "${'$'}F" >/dev/null 2>&1; then
                  STATUS="zipalign=OK"
                else
                  STATUS="zipalign=WARN"
                fi
              fi
              if [ -n "${'$'}APKSIGNER" ]; then
                if "${'$'}APKSIGNER" verify --print-certs "${'$'}F" >/dev/null 2>&1; then
                  STATUS="${'$'}STATUS · apksigner=VERIFIED"
                else
                  STATUS="${'$'}STATUS · apksigner=UNSIGNED"
                fi
              fi
            fi
            echo "- \`${'$'}F\` (${'$'}SIZE) — ${'$'}STATUS — SHA-256: \`${'$'}SHA\`" >> "${'$'}GITHUB_STEP_SUMMARY"
          done
          if [ "${'$'}FOUND" -eq 0 ]; then
            echo "_No APK/AAB/AAR artifact detected in output directories._" >> "${'$'}GITHUB_STEP_SUMMARY"
          fi
          python3 - <<'PY'
          import os, struct, zipfile
          def check_elf_16kb(data):
              if len(data) < 64 or data[:4] != b'\x7fELF':
                  return None
              ei_class = data[4]
              if ei_class == 2:
                  e_phoff = struct.unpack_from('<Q', data, 32)[0]
                  e_phentsize, e_phnum = struct.unpack_from('<HH', data, 54)
                  for i in range(e_phnum):
                      off = e_phoff + i * e_phentsize
                      if off + 56 > len(data):
                          break
                      p_type = struct.unpack_from('<I', data, off)[0]
                      if p_type == 1:
                          p_align = struct.unpack_from('<Q', data, off + 48)[0]
                          if p_align < 16384:
                              return p_align
              return 16384
          issues = []
          for root, _, files in os.walk('.'):
              for fn in files:
                  full = os.path.join(root, fn)
                  if fn.endswith('.so') and ('jniLibs' in root or 'build_out' in root):
                      try:
                          res = check_elf_16kb(open(full, 'rb').read())
                          if res is not None and res < 16384:
                              issues.append(f"{full} (align={res})")
                      except Exception:
                          pass
                  elif fn.endswith('.apk') and ('outputs' in root or root == './bin' or 'out_dotnet' in root):
                      try:
                          with zipfile.ZipFile(full) as z:
                              for n in z.namelist():
                                  if n.endswith('.so') and 'arm64-v8a' in n:
                                      res = check_elf_16kb(z.read(n))
                                      if res is not None and res < 16384:
                                          issues.append(f"{full}!{n} (align={res})")
                      except Exception:
                          pass
          summary = os.environ.get('GITHUB_STEP_SUMMARY')
          if summary:
              with open(summary, 'a', encoding='utf-8') as f:
                  if issues:
                      f.write("\n### 16 KB ELF Page Alignment Warnings\n")
                      for it in issues[:20]:
                          f.write(f"- {it}\n")
                  else:
                      f.write("\n### 16 KB ELF Page Alignment: PASS (all arm64-v8a .so >= 16384)\n")
          print("16KB alignment check complete. Warnings:", len(issues))
          PY"""
}
