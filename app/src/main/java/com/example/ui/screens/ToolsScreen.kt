package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BuildCircle
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.BuildHistoryEntity
import com.example.engine.ApkDiffReport
import com.example.engine.ApkForgeBuilder
import com.example.engine.ApkInspectionReport
import com.example.engine.LanguageProfile
import com.example.engine.LanguageRegistry
import com.example.engine.ToolchainItemKind
import com.example.ui.ApkForgeUiState
import com.example.ui.ApkForgeViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioActions
import com.example.ui.components.StudioCard
import com.example.ui.theme.MonoFontFamily
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ToolsScreen(
    state: ApkForgeUiState,
    history: List<BuildHistoryEntity>,
    viewModel: ApkForgeViewModel,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var showLanguagesCatalog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.refreshToolchain()
        viewModel.refreshPackageCache()
    }

    // Automatically refresh Unknown Sources permission badge when user returns from Android Settings
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshToolchain()
                viewModel.refreshPackageCache()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val apkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.inspectApkFromUri(uri)
    }

    val resignPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.resignExistingApk(uri)
    }

    val diffBasePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.setCompareBaseFromUri(uri)
    }

    val diffTargetPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.setCompareTargetFromUri(uri)
    }

    if (showLanguagesCatalog) {
        BackHandler { showLanguagesCatalog = false }
        LanguagesCatalogDialog(
            onDismiss = { showLanguagesCatalog = false },
            onBuildLanguage = { profile ->
                showLanguagesCatalog = false
                viewModel.forgeLanguageSample(profile, autoBuild = true)
            },
        )
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Real APK Runtime Sandbox Smoke Tester
        item {
            ApkSandboxTesterCard(state = state, viewModel = viewModel)
        }

        // Visual AndroidManifest, Permissions, ViewBinding, .env Injector & Gradle ZIP Export
        item {
            ManifestEnvEditorCard(state = state, viewModel = viewModel)
        }

        // Offline Optimizer, Shrinker, Auto-Fallback, Batch Queue & Build Speed Profiler
        item {
            OfflineOptimizerAndProfilerCard(state = state, viewModel = viewModel)
        }

        // Offline Crash-Free Rules Checker & Device Compatibility Checker
        item {
            OfflineCrashAndDeviceCheckCard(state = state, viewModel = viewModel)
        }

        // Offline Visual Drag-Free UI Layout Builder (XML + Java)
        item {
            OfflineVisualLayoutBuilderCard(state = state, viewModel = viewModel)
        }

        // Offline Git-Like Local Snapshots & Rollback
        item {
            OfflineSnapshotsCard(state = state, viewModel = viewModel)
        }

        // Offline Snippets Library, SQLite+SharedPreferences Template & Script REPL
        item {
            OfflineSnippetsAndReplCard(state = state, viewModel = viewModel)
        }

        // Reusable Per-Language / Client Build Profiles
        item {
            SavedProfilesCard(state = state, viewModel = viewModel)
        }

        // Real On-Device Package Resolver & Offline Cache
        item {
            PackageCacheCard(state = state, viewModel = viewModel)
        }

        // 0. Real Offline Toolchain Installer & Self-Test Card
        item {
            val components = state.toolchainComponents
            val readyCount = components.count { it.installed }
            StudioCard(
                borderColor = if (readyCount == components.size && components.isNotEmpty()) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)
                },
            ) {
                SectionHeader(
                    title = "Offline Toolchain & Installer",
                    icon = Icons.Filled.BuildCircle,
                    trailing = {
                        StatusPill(
                            text = if (components.isEmpty()) "SCAN…" else "$readyCount/${components.size} READY",
                            color = if (readyCount == components.size && components.isNotEmpty()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.tertiary
                            },
                        )
                    },
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Install, SHA-256 verify, and repair all offline compiler assets directly inside app storage. Zero network, zero Termux.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { viewModel.installOrRepairToolchain() },
                        enabled = !state.isInstallingToolchain,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("install_repair_tools_button"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        if (state.isInstallingToolchain) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Installing…")
                        } else {
                            Icon(Icons.Filled.BuildCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Install / Repair")
                        }
                    }
                    OutlinedButton(
                        onClick = { viewModel.runToolchainSelfTest() },
                        enabled = !state.isRunningSelfTest,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("run_selftest_button"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        if (state.isRunningSelfTest) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                            Text("Testing…")
                        } else {
                            Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Run Self-Test")
                        }
                    }
                }
                if (components.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        components.forEach { comp ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (comp.installed) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                                    contentDescription = if (comp.installed) "Installed" else "Action needed",
                                    tint = if (comp.installed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(16.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${comp.name} · ${comp.version}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = if (comp.sizeBytes > 0L) {
                                            "${ApkForgeBuilder.formatBytes(comp.sizeBytes)} · SHA ${comp.sha256Short}"
                                        } else {
                                            comp.detail
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (comp.kind == ToolchainItemKind.SYSTEM_PERMISSION && !comp.installed) {
                                    OutlinedButton(
                                        onClick = {
                                            StudioActions.openInstallPermissionSettings(context)
                                            viewModel.refreshToolchain()
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                        modifier = Modifier.testTag("grant_install_perm_button"),
                                    ) {
                                        Text("Grant", style = MaterialTheme.typography.labelSmall)
                                    }
                                } else {
                                    StatusPill(
                                        text = if (comp.installed) "OK" else "FIX",
                                        color = if (comp.installed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                                    )
                                }
                            }
                        }
                    }
                }
                val selfTest = state.selfTestReport
                if (selfTest != null) {
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(
                            1.dp,
                            if (selfTest.passed) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Text(
                                text = "${if (selfTest.passed) "✓" else "✗"} ${selfTest.summary} (${selfTest.durationMs}ms)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (selfTest.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            )
                            selfTest.details.forEach { d ->
                                Text(
                                    text = "• $d",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 0b. Top 100+ Languages Studio Card
        item {
            StudioCard(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
            ) {
                SectionHeader(
                    title = "Top ${LanguageRegistry.ALL.size} Languages Studio",
                    icon = Icons.Filled.Code,
                    trailing = {
                        StatusPill("${LanguageRegistry.ALL.size} LANGS", MaterialTheme.colorScheme.primary)
                    },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "${LanguageRegistry.ALL.size} Languages · Auto-Fix Missing Files · Per-Language Keystore Profiles · Keystroke Snippets · 1-Tap APK Build.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { showLanguagesCatalog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_languages_catalog_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Open ${LanguageRegistry.ALL.size} Languages Catalog")
                }
            }
        }

        // 1. APK Re-Signer & ZipAligner Pro Tool
        item {
            StudioCard(
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
            ) {
                SectionHeader(title = "APK Re-Signer & ZipAligner", icon = Icons.Filled.VerifiedUser)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Pick any unsigned or existing .apk file to strip old signatures, apply 4B/4KB ZipAlign, and sign with your active RSA keystore (v1 + v2).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { resignPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*")) },
                    enabled = !state.isResigning,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("resign_apk_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    if (state.isResigning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Aligning & Signing APK…")
                    } else {
                        Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Re-Sign & ZipAlign Any APK")
                    }
                }
            }
        }

        // 2. APK Verifier & Inspector Tool
        item {
            StudioCard(
                borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f),
            ) {
                SectionHeader(
                    title = "APK Verifier & Inspector",
                    icon = Icons.Filled.Policy,
                    trailing = if (state.inspectedReport != null) {
                        {
                            IconButton(onClick = { viewModel.clearInspectedReport() }) {
                                Icon(Icons.Filled.Close, contentDescription = "Close report", modifier = Modifier.size(18.dp))
                            }
                        }
                    } else null,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Inspect any .apk file to verify v1/v2 signature blocks, 4-byte ZipAlign, binary AndroidManifest.xml, SDK levels, permissions, and size breakdown.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { apkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*")) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pick_apk_inspect_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    if (state.inspectingApk) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Inspecting APK…")
                    } else {
                        Icon(Icons.Filled.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Inspect Any APK File")
                    }
                }

                val report = state.inspectedReport
                if (report != null) {
                    Spacer(Modifier.height(14.dp))
                    InspectionReportView(
                        report = report,
                        onCopy = { StudioActions.copyText(context, "APK Report", report.toFormattedReport()) },
                        onShare = { StudioActions.shareText(context, "APK Report: ${report.fileName}", report.toFormattedReport()) },
                    )
                }
            }
        }

        // 2b. APK Compare & Update Compatibility Checker
        item {
            StudioCard(
                borderColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f),
            ) {
                SectionHeader(
                    title = "APK Compare & Update Checker",
                    icon = Icons.Filled.CompareArrows,
                    trailing = if (state.diffBaseReport != null || state.diffTargetReport != null) {
                        {
                            IconButton(onClick = { viewModel.clearDiffReport() }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear compare", modifier = Modifier.size(18.dp))
                            }
                        }
                    } else null,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Compare two APKs to verify in-place Android update compatibility (same package, same RSA cert, higher versionCode), DEX deltas, and permission changes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(
                        onClick = { diffBasePicker.launch(arrayOf("application/vnd.android.package-archive", "*/*")) },
                        enabled = !state.isComparingApks,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pick_diff_base_button"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            text = state.diffBaseReport?.fileName?.take(12) ?: "Base APK",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedButton(
                        onClick = { diffTargetPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*")) },
                        enabled = !state.isComparingApks,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("pick_diff_target_button"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            text = state.diffTargetReport?.fileName?.take(12) ?: "New APK",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { viewModel.compareOfflineVsOnlineApks() },
                    enabled = !state.isComparingApks,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("compare_offline_vs_online_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Filled.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Compare Last Offline vs Online APK", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (state.isComparingApks) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        Text("Analyzing APK pair…", style = MaterialTheme.typography.labelSmall)
                    }
                }
                val diff = state.diffReport
                if (diff != null) {
                    Spacer(Modifier.height(12.dp))
                    DiffReportView(
                        diff = diff,
                        onCopy = { StudioActions.copyText(context, "APK Diff Report", diff.toFormattedText()) },
                        onShare = { StudioActions.shareText(context, "APK Diff Report", diff.toFormattedText()) },
                    )
                }
            }
        }

        // 1b. Build Analytics, Adaptive Icon & Splash Studio, Play Store Checklist
        item {
            BuildAnalyticsCard(
                history = history,
                appLanguageCode = state.studioSettings.appLanguage,
            )
        }
        item {
            IconSplashStudioCard(
                spec = state.customIconSpec,
                hasAppliedIcon = state.config.customIconPngBytes != null,
                appName = state.config.appName.ifBlank { state.scannedProject?.detectedAppName ?: "ApkForgeApp" },
                appLanguageCode = state.studioSettings.appLanguage,
                onSpecChange = { transform -> viewModel.updateCustomIconSpec(transform) },
                onGenerateAndApply = { viewModel.generateAndApplyCustomIcon() },
            )
        }
        item {
            PlayChecklistReleaseCard(
                state = state,
                onNotesChange = { viewModel.updateReleaseNotesDraft(it) },
            )
        }

        // 2. Build History
        item {
            SectionHeader(title = "Recent Builds (${history.size})", icon = Icons.Filled.History)
        }

        if (history.isEmpty()) {
            item {
                StudioCard {
                    Text(
                        text = "No APKs forged yet. Build your first project on the Forge tab!",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            items(history, key = { it.id }) { item ->
                BuildHistoryCard(
                    record = item,
                    onInstall = { StudioActions.installApk(context, item.apkPath) },
                    onShare = {
                        StudioActions.shareFile(
                            context,
                            item.apkPath,
                            "application/vnd.android.package-archive",
                            "Share ${item.appName} APK",
                        )
                    },
                    onInspect = { viewModel.inspectApkFile(File(item.apkPath)) },
                    onDelete = { viewModel.deleteBuild(item) },
                )
            }
        }

        // 3. Built-in Engine Stack Summary
        item {
            StudioCard {
                SectionHeader(title = "Included Offline Toolchain", icon = Icons.Filled.BuildCircle)
                Spacer(Modifier.height(10.dp))
                val tools = listOf(
                    "${LanguageRegistry.ALL.size} Languages Registry & Snippets" to "Auto-detection, starter manifests, .gitignore, README & editor keystroke snippets",
                    "Per-Language RSA Keystore Profiles" to "1-tap tailored RSA-2048 signing keys for any detected language",
                    "In-App ECJ Java Compiler" to "Compiles real .java & simple .kt sources to bytecode inside app",
                    "Multi-Language → Native DEX Engine" to "Rust, Flutter/Dart, C/C++, Go, C# & universal runners compiled to real classes.dex",
                    "In-App Dalvik DX Dexer" to "Translates JVM .class bytecode straight to Android classes.dex",
                    "Android API 36 Stubs (4,691 classes)" to "Bundled official SDK classpath for offline native builds",
                    "1-Click Express ZIP → APK Builder" to "Pick any ZIP and forge a signed APK automatically",
                    "JSON/XML/HTML Auto-Repair Engine" to "Strips trailing JSON commas, repairs manifests, fixes broken asset paths",
                    "AXML Binary Manifest Editor" to "Live package/version/SDK/orientation rewriter",
                    "ARSC Resource Patcher" to "Updates app_name & package tables",
                    "APK Re-Signer & ZipAligner" to "Strip, 4B/4KB align & re-sign existing .apk files",
                    "APK Signer (v1 + v2)" to "JAR PKCS#7 + APK Sig Block 42",
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    tools.forEach { (name, desc) ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(name, style = MaterialTheme.typography.titleSmall)
                                Text(desc, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun InspectionReportView(
    report: ApkInspectionReport,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = report.fileName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "${report.packageName} · v${report.versionName} (${report.versionCode})",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.secondary,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusPill(
                    text = if (report.hasV1Signature) "V1 ✓" else "NO V1",
                    color = if (report.hasV1Signature) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                StatusPill(
                    text = if (report.v2SignatureValid) "V2 CRYPTO ✓" else if (report.hasV2Signature) "V2 INVALID" else "NO V2",
                    color = if (report.v2SignatureValid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                StatusPill(
                    text = if (report.arscStored) "ARSC STORED ✓" else "ARSC COMPRESSED",
                    color = if (report.arscStored) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                StatusPill(
                    text = if (report.isZipAligned) "ALIGNED" else "UNALIGNED",
                    color = if (report.isZipAligned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                )
                if (report.abis.isNotEmpty()) {
                    StatusPill(
                        text = if (report.nativeLibs16KbAligned) "16KB .SO ✓" else "4KB .SO",
                        color = if (report.nativeLibs16KbAligned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                    )
                }
                StatusPill(
                    text = ApkForgeBuilder.formatBytes(report.fileSizeBytes),
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
            Text(
                text = "SDK: min ${report.minSdk} / target ${report.targetSdk} · ${report.entryCount} entries",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "DEX: ${report.dexCount} file(s) · ${report.dexClassCount} classes · ${report.dexMethodCount} methods · ${report.dexStringCount} strings",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (report.abis.isNotEmpty()) {
                Text(
                    text = "ABIs: ${report.abis.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
            Text(
                text = "Cert: ${report.certSubject}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "Cert SHA-256: ${report.certSha256}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "APK SHA-256: ${report.apkSha256}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            // Size breakdown bar
            val total = (report.dexBytes + report.resourceBytes + report.assetBytes + report.nativeLibBytes + report.otherBytes).coerceAtLeast(1L)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp)),
            ) {
                SizeSegment(report.dexBytes.toFloat() / total, MaterialTheme.colorScheme.primary)
                SizeSegment(report.resourceBytes.toFloat() / total, MaterialTheme.colorScheme.secondary)
                SizeSegment(report.assetBytes.toFloat() / total, MaterialTheme.colorScheme.tertiary)
                SizeSegment(report.nativeLibBytes.toFloat() / total, MaterialTheme.colorScheme.error)
                SizeSegment(report.otherBytes.toFloat() / total, MaterialTheme.colorScheme.outline)
            }
            Text(
                text = "DEX ${ApkForgeBuilder.formatBytes(report.dexBytes)} · Res ${ApkForgeBuilder.formatBytes(report.resourceBytes)} · Assets ${ApkForgeBuilder.formatBytes(report.assetBytes)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (report.permissions.isNotEmpty()) {
                Text(
                    text = "Permissions (${report.permissions.size}): ${report.permissions.joinToString(", ") { it.substringAfterLast('.') }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (report.warnings.isNotEmpty()) {
                report.warnings.forEach { w ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Filled.WarningAmber, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(14.dp))
                        Text(w, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onCopy,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("copy_inspect_report_button"),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy Report")
                }
                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("share_inspect_report_button"),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share Report")
                }
            }
        }
    }
}

@Composable
private fun DiffReportView(
    diff: ApkDiffReport,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            1.dp,
            if (diff.canUpdateInPlace) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
            else MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (diff.canUpdateInPlace) "In-Place Update Compatible ✓" else "Update Warning ✗",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = if (diff.canUpdateInPlace) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                val sign = if (diff.sizeDeltaBytes >= 0) "+" else "-"
                StatusPill(
                    text = "$sign${ApkForgeBuilder.formatBytes(kotlin.math.abs(diff.sizeDeltaBytes))}",
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusPill(
                    text = if (diff.packageMatches) "PKG MATCH" else "PKG MISMATCH",
                    color = if (diff.packageMatches) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                StatusPill(
                    text = if (diff.signatureMatches) "CERT MATCH" else "CERT MISMATCH",
                    color = if (diff.signatureMatches) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
                StatusPill(
                    text = if (diff.versionUpgradeValid) "VER UPGRADE ✓" else "VER NOT HIGHER",
                    color = if (diff.versionUpgradeValid) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                )
            }
            Text(
                text = "${diff.baseVersion}  →  ${diff.targetVersion}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "Entries: +${diff.addedEntryCount} / -${diff.removedEntryCount} · DEX classes ${if (diff.dexClassDelta >= 0) "+" else ""}${diff.dexClassDelta}, methods ${if (diff.dexMethodDelta >= 0) "+" else ""}${diff.dexMethodDelta}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (diff.addedPermissions.isNotEmpty()) {
                Text(
                    text = "+ Perms: ${diff.addedPermissions.joinToString(", ") { it.substringAfterLast('.') }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
            if (diff.removedPermissions.isNotEmpty()) {
                Text(
                    text = "- Perms: ${diff.removedPermissions.joinToString(", ") { it.substringAfterLast('.') }}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onCopy,
                    modifier = Modifier.weight(1f).testTag("copy_diff_report_button"),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Copy")
                }
                OutlinedButton(
                    onClick = onShare,
                    modifier = Modifier.weight(1f).testTag("share_diff_report_button"),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Share")
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.SizeSegment(fraction: Float, color: Color) {
    if (fraction > 0.01f) {
        Box(
            modifier = Modifier
                .weight(fraction)
                .fillMaxSize()
                .background(color),
        )
    }
}

@Composable
private fun BuildHistoryCard(
    record: BuildHistoryEntity,
    onInstall: () -> Unit,
    onShare: () -> Unit,
    onInspect: () -> Unit,
    onDelete: () -> Unit,
) {
    val fmt = remember { SimpleDateFormat("dd MMM · HH:mm", Locale.US) }
    StudioCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = record.appName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${record.packageName} · v${record.versionName}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${fmt.format(Date(record.builtAt))} · ${ApkForgeBuilder.formatBytes(record.apkSizeBytes)} · ${record.signatureScheme}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            StatusPill("${record.issuesFixed} FIX", MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onInspect) {
                Icon(Icons.Filled.Policy, contentDescription = "Verify APK", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onShare) {
                Icon(Icons.Filled.Share, contentDescription = "Share APK", modifier = Modifier.size(18.dp))
            }
            IconButton(onClick = onInstall) {
                Icon(
                    Icons.Filled.InstallMobile,
                    contentDescription = "Install APK",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "Delete build record",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun LanguagesCatalogDialog(
    onDismiss: () -> Unit,
    onBuildLanguage: (LanguageProfile) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    val categories = remember { LanguageRegistry.categories }
    val filtered = remember(query, selectedCategory) {
        LanguageRegistry.search(query, selectedCategory)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.background,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 8.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_languages_catalog_button"),
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close catalog")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${LanguageRegistry.ALL.size} Languages Catalog",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Showing ${filtered.size} language profile(s) · 1-tap starter APK",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    StatusPill("${filtered.size}", MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search language, extension (.zig, .rs, .swift)…") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = if (query.isNotEmpty()) {
                            {
                                IconButton(onClick = { query = "" }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                }
                            }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("languages_catalog_search_input"),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        categories.forEach { cat ->
                            FilterChip(
                                selected = selectedCategory == cat,
                                onClick = { selectedCategory = cat },
                                label = { Text(cat) },
                                modifier = Modifier.testTag("lang_cat_${cat.lowercase().replace(Regex("[^a-z0-9]"), "_")}"),
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (filtered.isEmpty()) {
                        item {
                            StudioCard {
                                Text(
                                    text = "No languages match '$query'.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    } else {
                        items(filtered, key = { it.id }) { profile ->
                            LanguageCatalogRow(
                                profile = profile,
                                onBuild = { onBuildLanguage(profile) },
                            )
                        }
                    }
                    item { Spacer(Modifier.height(10.dp)) }
                }
            }
        }
    }
}

@Composable
private fun LanguageCatalogRow(
    profile: LanguageProfile,
    onBuild: () -> Unit,
) {
    val badgeColor = when (profile.engineBadge) {
        "Native ECJ+DEX" -> MaterialTheme.colorScheme.primary
        "Native Runner" -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.tertiary
    }
    StudioCard(borderColor = badgeColor.copy(alpha = 0.35f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    StatusPill(profile.engineBadge, badgeColor)
                }
                Text(
                    text = profile.extensions.joinToString(", ") { ".$it" } + " · ${profile.category}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Manifest: ${profile.manifestFileName} · Key: ${profile.keystoreAlias}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onBuild,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("build_lang_${profile.id}"),
            ) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Build APK")
            }
        }
    }
}

