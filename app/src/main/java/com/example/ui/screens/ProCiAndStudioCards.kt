package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.engine.ExtendedCiFramework
import com.example.engine.ManifestAndEnvEngine
import com.example.engine.ManifestConfigSnapshot
import com.example.engine.ScannedProject
import com.example.ui.ApkForgeUiState
import com.example.ui.ApkForgeViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioActions
import com.example.ui.components.StudioCard
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.launch

@Composable
fun GitUrlImportCard(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    var repoUrl by remember { mutableStateOf("") }
    var branch by remember { mutableStateOf("") }

    StudioCard {
        SectionHeader(
            title = "Import from GitHub / GitLab",
            icon = Icons.Filled.Link,
            trailing = {
                StatusPill(text = "HTTPS", color = MaterialTheme.colorScheme.secondary)
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Paste a GitHub URL, owner/repo shorthand, or GitLab repository URL to pull its live source archive straight into ApkForge.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = repoUrl,
            onValueChange = { repoUrl = it },
            label = { Text("Repository URL or owner/repo") },
            placeholder = { Text("https://github.com/user/app or gitlab.com/group/app") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("git_import_url_input"),
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = branch,
                onValueChange = { branch = it },
                label = { Text("Branch (optional)") },
                placeholder = { Text("main") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("git_import_branch_input"),
            )
            Button(
                onClick = { viewModel.importFromGitUrl(repoUrl, branch) },
                enabled = repoUrl.isNotBlank() && !state.isImportingRepo,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .heightIn(min = 52.dp)
                    .testTag("git_import_submit_button"),
            ) {
                if (state.isImportingRepo) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Pulling…")
                } else {
                    Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Import")
                }
            }
        }
    }
}

@Composable
fun ExtendedRunnerConfigCard(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    val runner = state.runnerConfig
    StudioCard {
        SectionHeader(
            title = "Frameworks, Runners & Bundletool",
            icon = Icons.Filled.DeveloperMode,
            trailing = {
                StatusPill(
                    text = state.selectedCiFramework.badge,
                    color = MaterialTheme.colorScheme.primary,
                )
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = state.selectedCiFramework.summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ExtendedCiFramework.entries.forEach { fw ->
                FilterChip(
                    selected = state.selectedCiFramework == fw,
                    onClick = { viewModel.setExtendedCiFramework(fw) },
                    label = { Text(fw.badge, maxLines = 1) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("ci_fw_chip_${fw.id}"),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Play bundletool Universal APK", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Convert AAB output to installable universal APK inside CI",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = runner.includeBundletoolUniversalApk,
                onCheckedChange = { checked ->
                    viewModel.updateRunnerConfig { it.copy(includeBundletoolUniversalApk = checked) }
                },
                modifier = Modifier.testTag("bundletool_toggle"),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Self-Hosted / Docker Runner", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Use your own Linux/macOS runner labels or container image",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = runner.useSelfHosted,
                onCheckedChange = { checked ->
                    viewModel.updateRunnerConfig { it.copy(useSelfHosted = checked) }
                },
                modifier = Modifier.testTag("self_hosted_runner_toggle"),
            )
        }
        if (runner.useSelfHosted) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = runner.runnerLabels,
                onValueChange = { v -> viewModel.updateRunnerConfig { it.copy(runnerLabels = v) } },
                label = { Text("Runner Labels (comma-separated)") },
                placeholder = { Text("self-hosted, linux, x64") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("runner_labels_input"),
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = runner.dockerImage,
            onValueChange = { v -> viewModel.updateRunnerConfig { it.copy(dockerImage = v) } },
            label = { Text("Docker Container Image (optional)") },
            placeholder = { Text("ghcr.io/cirruslabs/flutter:stable") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("runner_docker_image_input"),
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    Icons.Filled.NotificationsActive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text("Background Build Watcher", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "Polls Cloud CI every 15 min via JobScheduler",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Switch(
                checked = state.backgroundWatchEnabled,
                onCheckedChange = { viewModel.toggleBackgroundCloudWatcher(it) },
                modifier = Modifier.testTag("background_watcher_toggle"),
            )
        }
    }
}

@Composable
fun PreBuildLinterCard(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    val report = state.lintReport
    StudioCard {
        SectionHeader(
            title = "Pre-Build Linter & Dry-Run",
            icon = Icons.Filled.BugReport,
            trailing = {
                if (report != null) {
                    StatusPill(
                        text = if (report.isReady) "PASS" else "${report.errorCount} ERR",
                        color = if (report.isReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Checks missing manifests, leaked API keys, targetSdk, unbalanced brackets, XML '&' escapes, and Python indentation before pushing to Cloud CI.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { viewModel.runPreBuildLinter() },
            enabled = state.scannedProject != null,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("run_prebuild_lint_button"),
        ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Run Dry-Run Lint")
        }
        if (report != null) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusPill(text = "${report.errorCount} ERRORS", color = MaterialTheme.colorScheme.error)
                StatusPill(text = "${report.warnCount} WARNINGS", color = MaterialTheme.colorScheme.tertiary)
            }
            if (report.findings.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    report.findings.take(12).forEach { f ->
                        val tint = if (f.severity == "ERROR") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.tertiary
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(8.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = if (f.severity == "ERROR") Icons.Filled.ErrorOutline else Icons.Filled.WarningAmber,
                                    contentDescription = f.severity,
                                    tint = tint,
                                    modifier = Modifier.size(16.dp),
                                )
                                Column {
                                    Text(
                                        text = "${f.filePath}:${f.line}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = f.message,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AiProjectGeneratorCard(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    var prompt by remember { mutableStateOf("") }
    val stacks = listOf("HTML/JS/CSS", "Kotlin Android", "Flutter", "Python Kivy", "React/Vite", "Rust")
    var selectedStack by remember { mutableStateOf(stacks.first()) }

    StudioCard {
        SectionHeader(
            title = "AI Multi-File Project Generator",
            icon = Icons.Filled.AutoAwesome,
            trailing = {
                StatusPill(
                    text = if (state.isLiveGeminiEnabled) "GEMINI LIVE" else "SETUP",
                    color = MaterialTheme.colorScheme.primary,
                )
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Describe any app and let live Gemini generate a complete, runnable multi-file project ZIP straight into your Forge workspace.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            stacks.forEach { stack ->
                FilterChip(
                    selected = selectedStack == stack,
                    onClick = { selectedStack = stack },
                    label = { Text(stack, maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it },
            label = { Text("App idea / features") },
            placeholder = { Text("Expense tracker with charts, categories, and dark mode") },
            minLines = 2,
            maxLines = 4,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("ai_gen_prompt_input"),
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { viewModel.aiGenerateProjectFromPrompt(prompt, selectedStack) },
            enabled = prompt.isNotBlank() && !state.isAiGeneratingProject,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("ai_gen_submit_button"),
        ) {
            if (state.isAiGeneratingProject) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(8.dp))
                Text("Generating Project…")
            } else {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Generate Project ZIP")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ManifestEnvEditorCard(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val project = state.scannedProject
    val initialSnap = remember(project?.sourceZipName, project?.files?.size) {
        ManifestAndEnvEngine.readSnapshot(project)
    }
    var enabledPerms by remember(initialSnap) { mutableStateOf(initialSnap.enabledPermissions) }
    var cleartext by remember(initialSnap) { mutableStateOf(initialSnap.usesCleartextTraffic) }
    var viewBinding by remember(initialSnap) { mutableStateOf(initialSnap.viewBindingEnabled) }
    var extraActivity by remember(initialSnap) { mutableStateOf(initialSnap.extraActivityName) }
    var deepLink by remember(initialSnap) { mutableStateOf(initialSnap.deepLinkScheme) }
    var envText by remember(state.envDraftText) { mutableStateOf(state.envDraftText) }

    StudioCard {
        SectionHeader(
            title = "Manifest, Permissions & .env Injector",
            icon = Icons.Filled.Security,
            trailing = {
                StatusPill(text = "${enabledPerms.size} PERMS", color = MaterialTheme.colorScheme.secondary)
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Toggle Android permissions, ViewBinding, extra Activity XML, deep links, inject runtime .env API URLs, or export the fixed Android Studio Gradle ZIP.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ManifestAndEnvEngine.COMMON_PERMISSIONS.forEach { opt ->
                val checked = opt.manifestName in enabledPerms
                FilterChip(
                    selected = checked,
                    onClick = {
                        enabledPerms = if (checked) enabledPerms - opt.manifestName else enabledPerms + opt.manifestName
                    },
                    label = { Text(opt.label, maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Allow HTTP Cleartext Traffic", style = MaterialTheme.typography.labelLarge)
            Switch(checked = cleartext, onCheckedChange = { cleartext = it })
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Enable ViewBinding in Gradle", style = MaterialTheme.typography.labelLarge)
            Switch(checked = viewBinding, onCheckedChange = { viewBinding = it })
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = extraActivity,
                onValueChange = { extraActivity = it },
                label = { Text("Extra Activity") },
                placeholder = { Text("SettingsActivity") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = deepLink,
                onValueChange = { deepLink = it },
                label = { Text("Deep Link Scheme") },
                placeholder = { Text("myapp") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = {
                viewModel.applyManifestSnapshot(
                    ManifestConfigSnapshot(
                        enabledPermissions = enabledPerms,
                        usesCleartextTraffic = cleartext,
                        viewBindingEnabled = viewBinding,
                        extraActivityName = extraActivity,
                        deepLinkScheme = deepLink,
                    )
                )
            },
            enabled = project != null,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("apply_manifest_button"),
        ) {
            Text("Apply Manifest & Activity Changes")
        }

        Spacer(Modifier.height(12.dp))
        HorizontalDivider()
        Spacer(Modifier.height(10.dp))

        OutlinedTextField(
            value = envText,
            onValueChange = {
                envText = it
                viewModel.updateEnvDraft(it)
            },
            label = { Text("Build-time .env / API URLs") },
            placeholder = { Text("API_BASE_URL=https://api.example.com\nFEATURE_FLAG=true") },
            minLines = 2,
            maxLines = 5,
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
            modifier = Modifier.fillMaxWidth().testTag("env_editor_input"),
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { viewModel.applyEnvDraftToProject(envText) },
                enabled = project != null,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("inject_env_button"),
            ) {
                Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Inject .env")
            }
            OutlinedButton(
                onClick = {
                    scope.launch {
                        val zipFile = viewModel.exportFixedGradleProjectZip()
                        if (zipFile != null) {
                            StudioActions.shareFile(context, zipFile.absolutePath, "application/zip", "Export Android Studio Gradle ZIP")
                        } else {
                            viewModel.showMessage("Load a project ZIP first to export Gradle project.", isError = true)
                        }
                    }
                },
                enabled = project != null,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("export_gradle_zip_button"),
            ) {
                Icon(Icons.Filled.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Gradle ZIP")
            }
        }
    }
}

@Composable
fun SavedProfilesCard(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    var profileName by remember { mutableStateOf("") }
    StudioCard {
        SectionHeader(
            title = "Reusable Build Profiles",
            icon = Icons.Filled.BookmarkAdd,
            trailing = {
                StatusPill(text = "${state.savedProfiles.size} SAVED", color = MaterialTheme.colorScheme.primary)
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Save your current language, build mode, runner, and format settings as reusable client or project presets.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = profileName,
                onValueChange = { profileName = it },
                label = { Text("Profile name") },
                placeholder = { Text("Client Flutter Release") },
                singleLine = true,
                modifier = Modifier.weight(1f).testTag("profile_name_input"),
            )
            Button(
                onClick = {
                    viewModel.saveCurrentBuildProfile(profileName)
                    profileName = ""
                },
                enabled = profileName.isNotBlank(),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.heightIn(min = 52.dp).testTag("save_profile_button"),
            ) {
                Text("Save")
            }
        }
        if (state.savedProfiles.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                state.savedProfiles.forEach { p ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(p.name, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${p.buildMode} · ${p.buildType}/${p.outputFormat} · ${p.frameworkId.uppercase()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(
                                onClick = { viewModel.applyBuildProfile(p) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("Apply")
                            }
                            IconButton(onClick = { viewModel.deleteBuildProfile(p.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete profile", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LiveWebPreviewDialog(
    project: ScannedProject?,
    onDismiss: () -> Unit,
) {
    val logs = remember { mutableStateListOf<Pair<String, String>>() }
    val htmlBundle = remember(project) { buildInlineHtmlBundle(project) }

    LaunchedEffect(project) {
        logs.clear()
        if (htmlBundle == null) {
            logs.add("WARN" to "No index.html found in this project. Load an HTML/JS/CSS/React ZIP to preview live.")
        } else {
            logs.add("INFO" to "Loaded live WebView preview with console capture.")
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Live HTML/JS Preview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.testTag("close_live_web_preview")) {
                        Icon(Icons.Filled.Close, contentDescription = "Close preview")
                    }
                }
                Spacer(Modifier.height(6.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth().weight(1f),
                ) {
                    if (htmlBundle != null) {
                        AndroidView(
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    webViewClient = WebViewClient()
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
                                            val level = msg.messageLevel()?.name ?: "LOG"
                                            logs.add(level to "${msg.message()} (L${msg.lineNumber()})")
                                            return true
                                        }
                                    }
                                    loadDataWithBaseURL("https://apkforge.local/", htmlBundle, "text/html", "UTF-8", null)
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(Icons.Filled.Terminal, contentDescription = null, modifier = Modifier.size(40.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "No HTML entry point found for live WebView rendering.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("Live Runtime Console (${logs.size})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth().height(150.dp),
                ) {
                    LazyColumn(
                        contentPadding = PaddingValues(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(logs) { (level, msg) ->
                            val color = when {
                                level.contains("ERR", true) -> MaterialTheme.colorScheme.error
                                level.contains("WARN", true) -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.primary
                            }
                            Text(
                                text = "[$level] $msg",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = color,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun buildInlineHtmlBundle(project: ScannedProject?): String? {
    if (project == null) return null
    val indexFile = project.files.firstOrNull {
        it.path.endsWith("index.html", ignoreCase = true)
    } ?: project.files.firstOrNull {
        it.extension.equals("html", ignoreCase = true)
    } ?: return null
    var html = indexFile.textContent()
    val css = project.files.filter { it.extension.equals("css", true) }
        .joinToString("\n") { it.textContent() }
    val js = project.files.filter { it.extension.equals("js", true) }
        .take(5)
        .joinToString("\n") { it.textContent() }
    if (css.isNotBlank()) {
        val styleTag = "<style>\n$css\n</style>"
        html = if (html.contains("</head>", true)) html.replaceFirst("</head>", "$styleTag\n</head>", true) else "$styleTag\n$html"
    }
    if (js.isNotBlank()) {
        val scriptTag = "<script>\ntry{\n$js\n}catch(e){console.error(e.message||e);}\n</script>"
        html = if (html.contains("</body>", true)) html.replaceFirst("</body>", "$scriptTag\n</body>", true) else "$html\n$scriptTag"
    }
    return html
}
