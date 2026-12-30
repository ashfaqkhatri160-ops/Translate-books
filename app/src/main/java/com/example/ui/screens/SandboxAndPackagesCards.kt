package com.example.ui.screens

import android.annotation.SuppressLint
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.engine.ApkForgeBuilder
import com.example.ui.ApkForgeUiState
import com.example.ui.ApkForgeViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioCard

@Composable
fun ApkSandboxTesterCard(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    val sandboxApkPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.runSandboxTestFromUri(uri)
    }

    val report = state.sandboxReport
    StudioCard(
        borderColor = when {
            report == null -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            report.overallPassed -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            else -> MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
        },
    ) {
        SectionHeader(
            title = "APK Runtime Sandbox Tester",
            icon = Icons.Filled.BugReport,
            trailing = {
                if (report != null) {
                    StatusPill(
                        text = if (report.overallPassed) "PASSED" else "ISSUES",
                        color = if (report.overallPassed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Verifies APK DEX magic/size, ARSC STORED, manifest, signatures, and executes assets/www/index.html inside an isolated WebView to catch real JS crashes & asset errors.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { viewModel.runSandboxTestOnLastBuild() },
                enabled = !state.isRunningSandboxTest && state.lastBuildResult != null,
                modifier = Modifier
                    .weight(1f)
                    .testTag("run_sandbox_last_build_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                if (state.isRunningSandboxTest) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Testing…")
                } else {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Test Last APK")
                }
            }
            OutlinedButton(
                onClick = { sandboxApkPicker.launch(arrayOf("application/vnd.android.package-archive", "*/*")) },
                enabled = !state.isRunningSandboxTest,
                modifier = Modifier
                    .weight(1f)
                    .testTag("pick_sandbox_apk_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                Text("Pick Any APK")
            }
        }

        if (report != null) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                report.checks.forEach { chk ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (chk.passed) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                            contentDescription = if (chk.passed) "Passed" else "Failed",
                            tint = if (chk.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = chk.name,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = chk.detail,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (report.runtimeErrors.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "Captured Runtime Errors (${report.runtimeErrors.size})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.Bold,
                        )
                        report.runtimeErrors.take(6).forEach { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            if (!report.previewHtmlPath.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { viewModel.openSandboxPreview() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_sandbox_preview_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open Live Interactive Sandbox")
                }
            }
        }
    }
}

@Composable
fun PackageCacheCard(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    val cachedCount = state.packageCacheEntries.size
    StudioCard(
        borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f),
    ) {
        SectionHeader(
            title = "Package Resolver & Offline Cache",
            icon = Icons.Filled.Inventory2,
            trailing = {
                StatusPill(
                    text = if (cachedCount == 0) "EMPTY" else "$cachedCount · ${ApkForgeBuilder.formatBytes(state.packageCacheBytes)}",
                    color = MaterialTheme.colorScheme.secondary,
                )
            },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Fetches real packages from PyPI, npm, crates.io, pub.dev, Go Proxy, Packagist, RubyGems & NuGet with SHA-256 verification. Cached wheels/tarballs can be pinned & bundled into vendor_offline/ inside your project ZIP.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = { viewModel.resolveAndCacheProjectPackages() },
                enabled = !state.isResolvingPackages && state.scannedProject != null,
                modifier = Modifier
                    .weight(1f)
                    .testTag("resolve_cache_packages_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                if (state.isResolvingPackages) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Fetching…")
                } else {
                    Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Resolve & Cache")
                }
            }
            OutlinedButton(
                onClick = { viewModel.clearPackageCache() },
                enabled = !state.isResolvingPackages && cachedCount > 0,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.testTag("clear_pkg_cache_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.Delete, contentDescription = "Clear cache", modifier = Modifier.size(16.dp))
            }
        }

        if (state.resolvedPackages.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { viewModel.pinResolvedVersionsToProject() },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("pin_versions_button"),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Filled.PushPin, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Pin Versions", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(
                    onClick = { viewModel.bundleCachedPackagesIntoProject() },
                    enabled = cachedCount > 0,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("bundle_vendor_offline_button"),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Icon(Icons.Filled.FolderZip, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Bundle Offline", style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                state.resolvedPackages.take(15).forEach { pkg ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = if (pkg.isResolved) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = if (pkg.isResolved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(15.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${pkg.name}${if (pkg.version.isNotBlank()) " == ${pkg.version}" else ""}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = when {
                                    pkg.isCached -> "${pkg.ecosystem.label} · ${ApkForgeBuilder.formatBytes(pkg.cachedBytes)} · SHA ${pkg.sha256Short}"
                                    pkg.errorMessage != null -> "${pkg.ecosystem.label} · ${pkg.errorMessage}"
                                    else -> "${pkg.ecosystem.label} · Resolved"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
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

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SandboxPreviewDialog(
    indexHtmlPath: String,
    onDismiss: () -> Unit,
) {
    BackHandler { onDismiss() }
    val consoleLogs = remember { mutableStateListOf<String>() }
    var showLogs by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Live APK Sandbox Preview",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { showLogs = !showLogs },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("toggle_sandbox_logs_button"),
                        ) {
                            Text("Logs (${consoleLogs.size})", style = MaterialTheme.typography.labelSmall)
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("close_sandbox_preview_button"),
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Close preview")
                        }
                    }
                }
                HorizontalDivider()
                AndroidView(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.allowFileAccess = true
                            webViewClient = WebViewClient()
                            webChromeClient = object : WebChromeClient() {
                                override fun onConsoleMessage(msg: ConsoleMessage): Boolean {
                                    if (consoleLogs.size < 40) {
                                        consoleLogs.add("[${msg.messageLevel().name}] ${msg.message()} (L${msg.lineNumber()})")
                                    }
                                    return true
                                }
                            }
                            loadUrl("file://$indexHtmlPath")
                        }
                    },
                )
                if (showLogs) {
                    HorizontalDivider()
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (consoleLogs.isEmpty()) {
                                Text(
                                    text = "No console messages yet.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else {
                                consoleLogs.takeLast(8).forEach { line ->
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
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
    }
}
