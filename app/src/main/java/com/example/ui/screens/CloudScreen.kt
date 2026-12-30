package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.engine.ApkForgeBuilder
import com.example.engine.CloudArtifact
import com.example.engine.CloudWorkflowRun
import com.example.engine.CloudWorkflowTemplates
import com.example.engine.DependencyEngine
import com.example.engine.HeavyProjectScaffolder
import com.example.engine.ProjectType
import com.example.ui.ApkForgeUiState
import com.example.ui.ApkForgeViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioActions
import com.example.ui.components.StudioCard
import com.example.ui.theme.MonoFontFamily

@Composable
fun CloudScreen(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshNetworkStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var tokenInput by remember(state.cloudAuth.githubToken) { mutableStateOf(state.cloudAuth.githubToken) }
    var showToken by remember { mutableStateOf(false) }
    var showRepoDropdown by remember { mutableStateOf(false) }
    var showBranchDropdown by remember { mutableStateOf(false) }
    var showNewRepoForm by remember { mutableStateOf(false) }
    var newRepoName by remember { mutableStateOf("") }
    var newRepoPrivate by remember { mutableStateOf(true) }
    var showYamlPreview by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.setNotifyCloudBuildDone(granted)
        viewModel.showMessage(
            if (granted) "Cloud build notifications enabled!" else "Notification permission denied — status bar alerts disabled.",
            isError = !granted,
        )
    }

    val project = state.scannedProject
    val projectType = project?.projectType ?: ProjectType.ANDROID_PROJECT
    val appName = state.config.appName.ifBlank { project?.detectedAppName ?: "ApkForgeApp" }
    val pkgName = state.config.packageName.ifBlank { project?.detectedPackageName ?: "com.apkforge.app" }
    val versionName = state.config.versionName.ifBlank { "1.0.0" }
    val versionCode = state.config.versionCode.coerceAtLeast(1)

    val cloudCfg = state.cloudBuildConfig
    val ecoInfo = remember(projectType, cloudCfg) { CloudWorkflowTemplates.ecosystemInfo(projectType, cloudCfg) }
    val detectedDeps = remember(project) {
        if (project != null) DependencyEngine.detectAll(project) else emptyList()
    }
    val generatedYaml = remember(
        projectType, appName, pkgName, versionName, versionCode, cloudCfg,
        state.selectedCiFramework, state.runnerConfig,
    ) {
        viewModel.resolveEffectiveWorkflowYaml()
    }
    val readiness = remember(project, state.heavyReadiness) {
        state.heavyReadiness ?: project?.let { HeavyProjectScaffolder.auditProjectReadiness(it) }
    }
    val isConnected = state.cloudAuth.githubToken.isNotBlank() && state.cloudAccount != null
    var showMatrixCard by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 0. Direct GitHub / GitLab Repository Importer
        item {
            GitUrlImportCard(state = state, viewModel = viewModel)
        }

        // 0b. Extended Frameworks (Expo/Capacitor/Tauri/Godot/KMP), Self-Hosted Docker Runner & Bundletool
        item {
            ExtendedRunnerConfigCard(state = state, viewModel = viewModel)
        }

        // 0c. Pre-Build Syntax Linter & Dry-Run Validator
        item {
            PreBuildLinterCard(state = state, viewModel = viewModel)
        }

        // 1. GitHub Cloud Connection & Repository Card
        item {
            StudioCard {
                SectionHeader(
                    title = "GitHub Actions Cloud",
                    icon = if (state.isOnline) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                    trailing = {
                        StatusPill(
                            text = if (state.isOnline) "ONLINE" else "OFFLINE",
                            color = if (state.isOnline) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                    },
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Compile heavy SDKs (Jetpack Compose/Gradle, Flutter AOT, Rust cargo-ndk, C/C++ NDK, Go gomobile, .NET 8/9 MAUI, Unity GameCI, Python Buildozer) on real ubuntu-latest cloud runners with signature & 16KB ELF verification.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))

                if (!isConnected) {
                    OutlinedTextField(
                        value = tokenInput,
                        onValueChange = { tokenInput = it },
                        label = { Text("GitHub Personal Access Token") },
                        placeholder = { Text("ghp_xxxxxxxxxxxx") },
                        singleLine = true,
                        visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                        leadingIcon = { Icon(Icons.Filled.Key, contentDescription = null) },
                        trailingIcon = {
                            IconButton(
                                onClick = { showToken = !showToken },
                                modifier = Modifier.testTag("toggle_token_visibility_button"),
                            ) {
                                Icon(
                                    imageVector = if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = if (showToken) "Hide token" else "Show token",
                                )
                            }
                        },
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("cloud_token_input"),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Token is encrypted with Android Keystore AES-256-GCM. Needs 'repo' and 'workflow' scopes.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { viewModel.connectGitHubToken(tokenInput) },
                            enabled = !state.isCloudBusy && tokenInput.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("verify_github_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            if (state.isCloudBusy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text("Save & Verify")
                        }
                        OutlinedButton(
                            onClick = {
                                StudioActions.openUrl(
                                    context,
                                    "https://github.com/settings/tokens/new?scopes=repo,workflow&description=ApkForge+Cloud+Build",
                                )
                            },
                            modifier = Modifier.testTag("create_github_token_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Get Token")
                        }
                    }
                } else {
                    val acct = state.cloudAccount
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.Verified,
                                contentDescription = "Connected GitHub account",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${acct.displayName} (@${acct.login})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "AES-256-GCM encrypted · ${acct.publicRepos} public · ${acct.privateRepos} private",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (acct.oauthScopes.isNotBlank()) {
                                    val scopes = acct.oauthScopes.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                                    val missing = listOf("repo", "workflow").filter { it !in scopes }
                                    if (missing.isNotEmpty()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = "⚠ Missing token scope(s): ${missing.joinToString(", ")} — builds may fail with 404/403",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = { viewModel.disconnectGitHub() },
                                modifier = Modifier.testTag("disconnect_github_button"),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.Logout,
                                    contentDescription = "Disconnect GitHub account",
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))
                    // Repository Dropdown + Refresh + New Repo
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showRepoDropdown = true }
                                    .testTag("cloud_repo_dropdown"),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Filled.Code, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (state.cloudAuth.selectedRepo.isNotBlank()) {
                                            "${state.cloudAuth.selectedOwner}/${state.cloudAuth.selectedRepo}"
                                        } else {
                                            "Select or create repository"
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(Icons.Filled.ExpandMore, contentDescription = "Choose repository")
                                }
                            }
                            DropdownMenu(
                                expanded = showRepoDropdown,
                                onDismissRequest = { showRepoDropdown = false },
                            ) {
                                if (state.cloudRepos.isEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("No repos yet — tap + to create") },
                                        onClick = { showRepoDropdown = false; showNewRepoForm = true },
                                    )
                                }
                                state.cloudRepos.forEach { repo ->
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(repo.fullName, style = MaterialTheme.typography.bodyMedium)
                                                Text(
                                                    "${if (repo.isPrivate) "Private" else "Public"} · branch: ${repo.defaultBranch}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        },
                                        onClick = {
                                            viewModel.selectCloudRepo(repo)
                                            showRepoDropdown = false
                                        },
                                    )
                                }
                            }
                        }
                        IconButton(
                            onClick = { viewModel.refreshCloudRepos() },
                            modifier = Modifier.testTag("refresh_repos_button"),
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh repositories")
                        }
                        IconButton(
                            onClick = { showNewRepoForm = !showNewRepoForm },
                            modifier = Modifier.testTag("toggle_new_repo_button"),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = "Create new repository")
                        }
                    }

                    if (state.cloudAuth.selectedRepo.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable { showBranchDropdown = true }
                                        .testTag("cloud_branch_dropdown"),
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Branch: ${state.cloudAuth.defaultBranch.ifBlank { "main" }}",
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Icon(Icons.Filled.ExpandMore, contentDescription = "Choose branch", modifier = Modifier.size(18.dp))
                                    }
                                }
                                DropdownMenu(
                                    expanded = showBranchDropdown,
                                    onDismissRequest = { showBranchDropdown = false },
                                ) {
                                    val branches = state.cloudBranches.ifEmpty {
                                        listOf(state.cloudAuth.defaultBranch.ifBlank { "main" })
                                    }
                                    branches.forEach { br ->
                                        DropdownMenuItem(
                                            text = { Text(br, style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily)) },
                                            onClick = {
                                                viewModel.selectCloudBranch(br)
                                                showBranchDropdown = false
                                            },
                                        )
                                    }
                                }
                            }
                            OutlinedIconButton(
                                onClick = {
                                    val currentlyOn = state.studioSettings.notifyCloudBuildDone
                                    if (!currentlyOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        viewModel.setNotifyCloudBuildDone(!currentlyOn)
                                        viewModel.showMessage(
                                            if (!currentlyOn) "Cloud build notifications enabled." else "Cloud build notifications muted."
                                        )
                                    }
                                },
                                modifier = Modifier.testTag("toggle_cloud_notify_button"),
                            ) {
                                Icon(
                                    Icons.Filled.NotificationsActive,
                                    contentDescription = "Toggle cloud build notifications",
                                    tint = if (state.studioSettings.notifyCloudBuildDone) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = showNewRepoForm, enter = expandVertically() + fadeIn()) {
                        Column(
                            modifier = Modifier.padding(top = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedTextField(
                                value = newRepoName,
                                onValueChange = { newRepoName = it },
                                label = { Text("New Repository Name") },
                                placeholder = { Text("my-apkforge-app") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("new_repo_name_input"),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Private Repository", style = MaterialTheme.typography.bodySmall)
                                    Spacer(Modifier.width(8.dp))
                                    Switch(checked = newRepoPrivate, onCheckedChange = { newRepoPrivate = it })
                                }
                                Button(
                                    onClick = {
                                        viewModel.createCloudRepo(newRepoName, newRepoPrivate)
                                        newRepoName = ""
                                        showNewRepoForm = false
                                    },
                                    enabled = !state.isCloudBusy && newRepoName.isNotBlank(),
                                    modifier = Modifier.testTag("create_repo_button"),
                                    shape = RoundedCornerShape(10.dp),
                                ) {
                                    Text("Create")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 1b. Heavy Ecosystem Readiness Audit & 1-Tap Android Host Scaffolder
        if (project != null && readiness != null && HeavyProjectScaffolder.isHeavyEcosystem(project.projectType)) {
            item {
                StudioCard {
                    SectionHeader(
                        title = "Host Readiness (${readiness.ecosystemTitle})",
                        icon = if (readiness.isReadyForCloudApk) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                        trailing = {
                            StatusPill(
                                text = "${readiness.readyCount}/${readiness.totalCount} READY",
                                color = if (readiness.isReadyForCloudApk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                            )
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        readiness.checks.forEach { check ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(
                                    imageVector = if (check.present) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                                    contentDescription = if (check.present) "Present" else "Missing",
                                    tint = if (check.present) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(15.dp),
                                )
                                Text(
                                    text = check.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    text = check.detail,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (!readiness.isReadyForCloudApk) {
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = { viewModel.applyHeavyScaffold() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("auto_scaffold_host_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Auto-Scaffold Android Host (${readiness.missingScaffoldCount} missing)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (readiness.requiredSecrets.isNotEmpty() && (readiness.isUnityProject || (cloudCfg.signFromSecrets && cloudCfg.isRelease))) {
                        Spacer(Modifier.height(8.dp))
                        val secretsLabel = if (readiness.isUnityProject) {
                            "Required Unity + Signing Secrets on GitHub (tap to copy)"
                        } else {
                            "Optional GitHub Secrets for Release Signing (tap to copy)"
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable {
                                    StudioActions.copyText(
                                        context,
                                        "GitHub Actions Secrets",
                                        readiness.requiredSecrets.joinToString("\n"),
                                    )
                                },
                        ) {
                            Text(
                                text = "$secretsLabel: ${readiness.requiredSecrets.joinToString(", ")}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            }
        }

        // 1c. Cloud Build Matrix & Signing Options Card
        item {
            StudioCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { showMatrixCard = !showMatrixCard }
                        .testTag("toggle_build_matrix_button"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Build Matrix & Signing",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "${cloudCfg.buildType.uppercase()} · ${cloudCfg.outputFormat.uppercase()} · JDK ${cloudCfg.jdkVersion} · ${cloudCfg.cleanAbis.size} ABI(s)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = if (showMatrixCard) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = "Expand build matrix",
                    )
                }

                AnimatedVisibility(visible = showMatrixCard, enter = expandVertically() + fadeIn()) {
                    Column(
                        modifier = Modifier.padding(top = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = cloudCfg.isRelease,
                                onClick = { viewModel.updateCloudBuildConfig { it.copy(buildType = "release") } },
                                label = { Text("Release") },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("matrix_release_chip"),
                            )
                            FilterChip(
                                selected = !cloudCfg.isRelease,
                                onClick = { viewModel.updateCloudBuildConfig { it.copy(buildType = "debug") } },
                                label = { Text("Debug") },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("matrix_debug_chip"),
                            )
                            Spacer(Modifier.weight(1f))
                            FilterChip(
                                selected = !cloudCfg.isAab,
                                onClick = { viewModel.updateCloudBuildConfig { it.copy(outputFormat = "apk") } },
                                label = { Text("APK") },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("matrix_apk_chip"),
                            )
                            FilterChip(
                                selected = cloudCfg.isAab,
                                onClick = { viewModel.updateCloudBuildConfig { it.copy(outputFormat = "aab") } },
                                label = { Text("AAB") },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("matrix_aab_chip"),
                            )
                        }

                        Text("Target ABIs", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf("arm64-v8a", "armeabi-v7a", "x86_64").forEach { abi ->
                                val selected = abi in cloudCfg.abis
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        viewModel.updateCloudBuildConfig { cur ->
                                            val next = if (selected && cur.abis.size > 1) cur.abis - abi else cur.abis + abi
                                            cur.copy(abis = next)
                                        }
                                    },
                                    label = { Text(abi, maxLines = 1, softWrap = false) },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("matrix_abi_$abi"),
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = cloudCfg.jdkVersion == 17,
                                onClick = { viewModel.updateCloudBuildConfig { it.copy(jdkVersion = 17) } },
                                label = { Text("JDK 17") },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                            FilterChip(
                                selected = cloudCfg.jdkVersion == 21,
                                onClick = { viewModel.updateCloudBuildConfig { it.copy(jdkVersion = 21) } },
                                label = { Text("JDK 21") },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                            FilterChip(
                                selected = cloudCfg.ndkVersion.startsWith("26"),
                                onClick = { viewModel.updateCloudBuildConfig { it.copy(ndkVersion = "26.3.11579264") } },
                                label = { Text("NDK r26") },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                            FilterChip(
                                selected = cloudCfg.ndkVersion.startsWith("27"),
                                onClick = { viewModel.updateCloudBuildConfig { it.copy(ndkVersion = "27.2.12479018") } },
                                label = { Text("NDK r27") },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }

                        MatrixSwitchRow("Build Cache (Gradle / Cargo / Go / NuGet / pip / Buildozer)", cloudCfg.enableCache) { v ->
                            viewModel.updateCloudBuildConfig { it.copy(enableCache = v) }
                        }
                        MatrixSwitchRow("16 KB ELF Page Alignment (Android 15/16)", cloudCfg.align16Kb) { v ->
                            viewModel.updateCloudBuildConfig { it.copy(align16Kb = v) }
                        }
                        MatrixSwitchRow("Sign Release from GitHub Secrets", cloudCfg.signFromSecrets) { v ->
                            viewModel.updateCloudBuildConfig { it.copy(signFromSecrets = v) }
                        }
                        MatrixSwitchRow("R8 / ProGuard Minify / Dart Obfuscate", cloudCfg.enableProguard) { v ->
                            viewModel.updateCloudBuildConfig { it.copy(enableProguard = v) }
                        }
                        if (projectType == ProjectType.ANDROID_PROJECT || projectType == ProjectType.FLUTTER) {
                            MatrixSwitchRow("Run Unit Tests Before Packaging", cloudCfg.runTests) { v ->
                                viewModel.updateCloudBuildConfig { it.copy(runTests = v) }
                            }
                        }
                        if (projectType == ProjectType.FLUTTER && !cloudCfg.isAab) {
                            MatrixSwitchRow("Flutter --split-per-abi Smaller APKs", cloudCfg.splitPerAbi) { v ->
                                viewModel.updateCloudBuildConfig { it.copy(splitPerAbi = v) }
                            }
                        }
                        if (projectType == ProjectType.CSHARP_UNITY) {
                            Text("C# / Game Engine Mode", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterChip(
                                    selected = !cloudCfg.unityMode && !cloudCfg.isMaui,
                                    onClick = { viewModel.updateCloudBuildConfig { it.copy(unityMode = false, isMaui = false) } },
                                    label = { Text(".NET Android") },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("matrix_dotnet_android_chip"),
                                )
                                FilterChip(
                                    selected = !cloudCfg.unityMode && cloudCfg.isMaui,
                                    onClick = { viewModel.updateCloudBuildConfig { it.copy(unityMode = false, isMaui = true) } },
                                    label = { Text(".NET MAUI") },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("matrix_dotnet_maui_chip"),
                                )
                                FilterChip(
                                    selected = cloudCfg.unityMode,
                                    onClick = { viewModel.updateCloudBuildConfig { it.copy(unityMode = true) } },
                                    label = { Text("Unity GameCI") },
                                    modifier = Modifier.heightIn(min = 48.dp).testTag("matrix_unity_gameci_chip"),
                                )
                                if (!cloudCfg.unityMode) {
                                    FilterChip(
                                        selected = cloudCfg.cleanDotnetVersion == "8.0",
                                        onClick = { viewModel.updateCloudBuildConfig { it.copy(dotnetVersion = "8.0") } },
                                        label = { Text(".NET 8") },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    )
                                    FilterChip(
                                        selected = cloudCfg.cleanDotnetVersion == "9.0",
                                        onClick = { viewModel.updateCloudBuildConfig { it.copy(dotnetVersion = "9.0") } },
                                        label = { Text(".NET 9") },
                                        modifier = Modifier.heightIn(min = 48.dp),
                                    )
                                }
                            }
                        }
                        if (projectType == ProjectType.PYTHON) {
                            Text("Buildozer Target Mode", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf("" to "Auto", "debug" to "Debug APK", "release" to "Release APK", "aab" to "Play AAB").forEach { (mode, label) ->
                                    FilterChip(
                                        selected = cloudCfg.pythonBuildMode == mode,
                                        onClick = { viewModel.updateCloudBuildConfig { it.copy(pythonBuildMode = mode) } },
                                        label = { Text(label, maxLines = 1, softWrap = false) },
                                        modifier = Modifier.heightIn(min = 48.dp).testTag("matrix_py_${mode.ifBlank { "auto" }}"),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. One-Tap Cloud Build Card
        item {
            StudioCard {
                SectionHeader(
                    title = "1-Tap Cloud Build",
                    icon = Icons.Filled.CloudUpload,
                    trailing = {
                        StatusPill(text = ecoInfo.badge, color = MaterialTheme.colorScheme.secondary)
                    },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (project != null) {
                        "Loaded: ${project.detectedAppName} (${project.primaryLanguage} · ${project.files.size} files)"
                    } else {
                        "No project loaded yet. Open Forge tab and pick a ZIP or sample language."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Runner: ${ecoInfo.runnerSummary} → Output: ${ecoInfo.artifactHint}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { showYamlPreview = !showYamlPreview },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("toggle_yaml_preview_button"),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            if (showYamlPreview) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (showYamlPreview) "Hide YAML" else "Workflow YAML",
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    OutlinedIconButton(
                        onClick = { StudioActions.copyText(context, "Cloud Workflow YAML", generatedYaml) },
                        modifier = Modifier.testTag("copy_yaml_button"),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy workflow YAML", modifier = Modifier.size(18.dp))
                    }
                    OutlinedIconButton(
                        onClick = { StudioActions.shareText(context, "ApkForge Workflow YAML", generatedYaml) },
                        modifier = Modifier.testTag("share_yaml_button"),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = "Share workflow YAML", modifier = Modifier.size(18.dp))
                    }
                }

                AnimatedVisibility(visible = showYamlPreview, enter = expandVertically() + fadeIn()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 10.dp),
                    ) {
                        Text(
                            text = generatedYaml,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .padding(10.dp)
                                .horizontalScroll(rememberScrollState()),
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { viewModel.pushAndBuildInCloud(generatedYaml) },
                    enabled = isConnected && project != null && state.cloudAuth.selectedRepo.isNotBlank() && !state.isCloudBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("push_build_cloud_button"),
                    shape = RoundedCornerShape(14.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    if (state.isCloudBusy && state.cloudPushProgress > 0f) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Pushing & Triggering…", textAlign = TextAlign.Center)
                    } else {
                        Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Push & Build Real APK Online",
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        )
                    }
                }

                if (state.cloudPushStatus.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    if (state.isCloudBusy && state.cloudPushProgress > 0f) {
                        LinearProgressIndicator(
                            progress = { state.cloudPushProgress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp)),
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        text = state.cloudPushStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (state.cloudPushStatus.startsWith("Failed")) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }
            }
        }

        // 3. Downloaded Cloud Artifact Installer Card
        state.lastCloudDownload?.let { dl ->
            item {
                StudioCard(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                ) {
                    SectionHeader(
                        title = when {
                            dl.isApk -> "Cloud APK Ready & Verified"
                            dl.isAab -> "Play App Bundle (.aab) Ready"
                            else -> "Cloud Bundle Saved"
                        },
                        icon = Icons.Filled.CloudDownload,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${dl.file.name} · ${ApkForgeBuilder.formatBytes(dl.file.length())}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    dl.report?.let { rep ->
                        Text(
                            text = "${rep.packageName} · v${rep.versionName} (${rep.versionCode}) · v2=${if (rep.v2SignatureValid) "VALID" else "CHECK"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (dl.isApk) {
                            Button(
                                onClick = { StudioActions.installApk(context, dl.file.absolutePath) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("install_cloud_apk_button"),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Icon(Icons.Filled.InstallMobile, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Install")
                            }
                            OutlinedButton(
                                onClick = { viewModel.inspectApkFile(dl.file) },
                                modifier = Modifier.testTag("inspect_cloud_apk_button"),
                                shape = RoundedCornerShape(10.dp),
                            ) {
                                Text("Inspect")
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                StudioActions.shareFile(
                                    context,
                                    dl.file.absolutePath,
                                    if (dl.isApk) "application/vnd.android.package-archive" else "application/zip",
                                    "Share Cloud Build",
                                )
                            },
                            modifier = Modifier.testTag("share_cloud_artifact_button"),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = "Share artifact", modifier = Modifier.size(16.dp))
                        }
                    }
                    if (dl.isApk) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = { viewModel.compareOfflineVsOnlineApks() },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cloud_compare_offline_online_button"),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Filled.CompareArrows, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Compare vs Offline APK", maxLines = 1)
                        }
                    }
                }
            }
        }

        // 4. Live Cloud Runs & Artifacts Polling Card
        if (isConnected && state.cloudAuth.selectedRepo.isNotBlank()) {
            item {
                StudioCard {
                    SectionHeader(
                        title = "Live Cloud Runs",
                        icon = Icons.Filled.Terminal,
                        trailing = {
                            IconButton(
                                onClick = { viewModel.refreshCloudRuns() },
                                modifier = Modifier.testTag("refresh_cloud_runs_button"),
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Refresh cloud runs")
                            }
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    if (state.cloudRuns.isEmpty()) {
                        Text(
                            text = "No workflow runs yet for ${state.cloudAuth.selectedOwner}/${state.cloudAuth.selectedRepo}. Push a project above to launch your first real cloud build!",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.cloudRuns.forEach { run ->
                                CloudRunRow(
                                    run = run,
                                    expanded = state.expandedRunId == run.id,
                                    steps = state.runSteps[run.id].orEmpty(),
                                    artifacts = state.runArtifacts[run.id].orEmpty(),
                                    logText = state.runLogs[run.id],
                                    isLoadingLog = state.loadingLogRunId == run.id,
                                    isAiFixing = state.isAiAutoFixingRunId == run.id,
                                    aiFixNote = state.aiFixExplanation,
                                    isBusy = state.isCloudBusy,
                                    onToggle = { viewModel.toggleRunDetails(run.id) },
                                    onOpenBrowser = { StudioActions.openUrl(context, run.htmlUrl) },
                                    onDownloadArtifact = { viewModel.downloadCloudArtifact(it) },
                                    onFetchLogs = { viewModel.fetchCloudRunLogs(run.id) },
                                    onAiAutoFix = { viewModel.aiAutoFixCloudRun(run.id, autoRetryPush = true) },
                                    onCopyLogs = { txt -> StudioActions.copyText(context, "Cloud Build Log", txt) },
                                    onShareLogs = { txt -> StudioActions.shareText(context, "ApkForge Run #${run.runNumber} Log", txt) },
                                    onExportLogFile = {
                                        scope.launch {
                                            val f = viewModel.saveCloudRunLogFile(run.id, run.runNumber)
                                            if (f != null) {
                                                StudioActions.shareFile(context, f.absolutePath, "text/plain", "Cloud Run #${run.runNumber} Log File")
                                            } else {
                                                viewModel.showMessage("Could not export log file.", isError = true)
                                            }
                                        }
                                    },
                                    onCancel = { viewModel.cancelCloudRun(run.id) },
                                    onRerun = { failedOnly -> viewModel.rerunCloudRun(run.id, failedOnly) },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Auto-Detected Dependencies & Cloud Install Card
        if (detectedDeps.isNotEmpty()) {
            item {
                StudioCard {
                    SectionHeader(
                        title = "Auto-Install Dependencies",
                        icon = Icons.Filled.Code,
                        trailing = {
                            StatusPill(
                                text = "${detectedDeps.sumOf { it.packages.size }} PKGS",
                                color = MaterialTheme.colorScheme.primary,
                            )
                        },
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Detected manifests are auto-repaired offline (including Python import scanning & buildozer.spec sync) and really installed during Cloud Build on GitHub Actions.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        detectedDeps.forEach { dep ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        StudioActions.copyText(context, "Install Command", dep.installCommand)
                                    },
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = dep.path,
                                            style = MaterialTheme.typography.labelMedium.copy(fontFamily = MonoFontFamily),
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        StatusPill(
                                            text = if (dep.autoGenerated) "AUTO" else dep.ecosystem.substringBefore(' '),
                                            color = if (dep.autoGenerated) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                                        )
                                    }
                                    if (dep.packages.isNotEmpty()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = dep.packages.take(8).joinToString(", ") +
                                                if (dep.packages.size > 8) " +${dep.packages.size - 8} more" else "",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = "$ ${dep.installCommand}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 6. Real Local / Cloud CLI Commands Card
        item {
            StudioCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            ) {
                SectionHeader(
                    title = "Real CLI Commands (${ecoInfo.badge})",
                    icon = Icons.Filled.Terminal,
                    trailing = {
                        IconButton(
                            onClick = {
                                StudioActions.copyText(
                                    context,
                                    "CLI Commands",
                                    ecoInfo.cliCommands.joinToString("\n"),
                                )
                            },
                            modifier = Modifier.testTag("copy_cli_commands_button"),
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy all CLI commands", modifier = Modifier.size(18.dp))
                        }
                    },
                )
                Spacer(Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ecoInfo.cliCommands.forEach { cmd ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { StudioActions.copyText(context, "Command", cmd) },
                        ) {
                            Text(
                                text = cmd,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(12.dp)) }
    }
}

@Composable
private fun MatrixSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun CloudRunRow(
    run: CloudWorkflowRun,
    expanded: Boolean,
    steps: List<com.example.engine.CloudBuildStep>,
    artifacts: List<CloudArtifact>,
    logText: String?,
    isLoadingLog: Boolean,
    isAiFixing: Boolean,
    aiFixNote: String,
    isBusy: Boolean,
    onToggle: () -> Unit,
    onOpenBrowser: () -> Unit,
    onDownloadArtifact: (CloudArtifact) -> Unit,
    onFetchLogs: () -> Unit,
    onAiAutoFix: () -> Unit,
    onCopyLogs: (String) -> Unit,
    onShareLogs: (String) -> Unit,
    onExportLogFile: () -> Unit,
    onCancel: () -> Unit,
    onRerun: (Boolean) -> Unit,
) {
    val badgeColor = when {
        run.conclusion.equals("success", true) -> MaterialTheme.colorScheme.primary
        run.conclusion.equals("failure", true) || run.conclusion.equals("cancelled", true) -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.tertiary
    }
    val statusLabel = if (run.status == "completed" && run.conclusion.isNotBlank()) {
        run.conclusion.uppercase()
    } else {
        run.status.uppercase()
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "#${run.runNumber} · ${run.title}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "branch: ${run.branch} · ${run.createdAt.take(16).replace('T', ' ')}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                StatusPill(text = statusLabel, color = badgeColor)
                Icon(
                    imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = "Toggle run details",
                )
            }

            AnimatedVisibility(visible = expanded, enter = expandVertically() + fadeIn()) {
                Column(
                    modifier = Modifier.padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (steps.isEmpty()) {
                        Text(
                            text = "Loading runner steps…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        steps.forEach { step ->
                            val icon = when {
                                step.conclusion == "success" -> Icons.Filled.CheckCircle
                                step.conclusion == "failure" -> Icons.Filled.Cancel
                                else -> Icons.Filled.Refresh
                            }
                            val tint = when {
                                step.conclusion == "success" -> MaterialTheme.colorScheme.primary
                                step.conclusion == "failure" -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.tertiary
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Icon(icon, contentDescription = step.conclusion.ifBlank { step.status }, tint = tint, modifier = Modifier.size(14.dp))
                                Text(
                                    text = step.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }

                    if (artifacts.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Artifacts",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        artifacts.forEach { art ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = art.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = ApkForgeBuilder.formatBytes(art.sizeBytes) + if (art.expired) " · expired" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Button(
                                    onClick = { onDownloadArtifact(art) },
                                    enabled = !art.expired && !isBusy,
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                    modifier = Modifier.testTag("download_artifact_${art.id}"),
                                ) {
                                    Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Download")
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = onFetchLogs,
                            enabled = !isLoadingLog,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("fetch_run_logs_${run.id}"),
                        ) {
                            if (isLoadingLog) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                            } else {
                                Icon(Icons.Filled.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(if (logText != null) "Refresh Log" else "View Logs", maxLines = 1, softWrap = false)
                        }

                        if (run.status != "completed") {
                            OutlinedButton(
                                onClick = onCancel,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("cancel_run_${run.id}"),
                            ) {
                                Icon(Icons.Filled.StopCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.error)
                                Spacer(Modifier.width(4.dp))
                                Text("Cancel", color = MaterialTheme.colorScheme.error, maxLines = 1, softWrap = false)
                            }
                        } else {
                            if (run.conclusion.equals("failure", true)) {
                                Button(
                                    onClick = onAiAutoFix,
                                    enabled = !isAiFixing && !isBusy,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("ai_autofix_run_${run.id}"),
                                ) {
                                    if (isAiFixing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("AI Fixing…", maxLines = 1, softWrap = false)
                                    } else {
                                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("AI Auto-Fix & Retry", maxLines = 1, softWrap = false)
                                    }
                                }
                                OutlinedButton(
                                    onClick = { onRerun(true) },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("rerun_failed_${run.id}"),
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Retry Failed", maxLines = 1, softWrap = false)
                                }
                            }
                            OutlinedButton(
                                onClick = { onRerun(false) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("rerun_all_${run.id}"),
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Re-Run", maxLines = 1, softWrap = false)
                            }
                        }

                        TextButton(
                            onClick = onOpenBrowser,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("open_run_browser_button"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Browser", maxLines = 1, softWrap = false)
                        }
                    }

                    if (aiFixNote.isNotBlank()) {
                        Text(
                            text = "AI Patch: $aiFixNote",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    if (logText != null) {
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "Compiler / Runner Log",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Row {
                                        IconButton(onClick = { onCopyLogs(logText) }) {
                                            Icon(Icons.Filled.ContentCopy, contentDescription = "Copy log", modifier = Modifier.size(16.dp))
                                        }
                                        IconButton(onClick = onExportLogFile, modifier = Modifier.testTag("export_log_file_${run.id}")) {
                                            Icon(Icons.Filled.Save, contentDescription = "Save & share .txt log file", modifier = Modifier.size(16.dp))
                                        }
                                        IconButton(onClick = { onShareLogs(logText) }) {
                                            Icon(Icons.Filled.Share, contentDescription = "Share log", modifier = Modifier.size(16.dp))
                                        }
                                    }
                                }
                                Text(
                                    text = logText,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
