package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Compress
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.ApkForgeBuilder
import com.example.engine.OfflineSnippetLibrary
import com.example.engine.OfflineVisualLayoutEngine
import com.example.engine.UiNodeType
import com.example.engine.VisualLayoutNode
import com.example.ui.ApkForgeUiState
import com.example.ui.ApkForgeViewModel
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioActions
import com.example.ui.components.StudioCard
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.launch

@Composable
fun OfflineOptimizerAndProfilerCard(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    var obfuscateJs by remember { mutableStateOf(false) }
    val batchPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.enqueueBatchZipBuilds(uris)
    }

    StudioCard {
        SectionHeader(
            title = "Offline Optimizer, Shrinker & Batch",
            icon = Icons.Filled.Compress,
            trailing = {
                StatusPill(
                    text = if (state.autoFallbackOffline) "AUTO-OFFLINE" else "MANUAL",
                    color = MaterialTheme.colorScheme.primary,
                )
            },
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Auto-Fallback Online → Offline", style = MaterialTheme.typography.labelLarge)
                Text(
                    "Build offline automatically if there is no internet",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = state.autoFallbackOffline,
                onCheckedChange = { viewModel.setAutoFallbackOffline(it) },
                modifier = Modifier.testTag("auto_fallback_offline_toggle"),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Obfuscate JS local variables", style = MaterialTheme.typography.labelMedium)
            Switch(checked = obfuscateJs, onCheckedChange = { obfuscateJs = it })
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { viewModel.optimizeWebAssetsOffline(obfuscateJs) },
                enabled = state.scannedProject != null,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("minify_web_button"),
            ) {
                Icon(Icons.Filled.Compress, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Minify Web", maxLines = 1)
            }
            OutlinedButton(
                onClick = { viewModel.scanUnusedResources() },
                enabled = state.scannedProject != null,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("scan_unused_res_button"),
            ) {
                Icon(Icons.Filled.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Find Unused", maxLines = 1)
            }
        }
        state.webMinifyReport?.let { rep ->
            Spacer(Modifier.height(6.dp))
            Text(
                "Minified ${rep.filesProcessed} file(s) · saved ${ApkForgeBuilder.formatBytes(rep.bytesSaved)} · ${rep.obfuscatedIdentifiers} vars renamed",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        state.unusedResReport?.let { u ->
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "${u.unusedPaths.size} unused res · ${ApkForgeBuilder.formatBytes(u.reclaimableBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                )
                if (u.unusedPaths.isNotEmpty()) {
                    TextButton(onClick = { viewModel.shrinkUnusedResources() }) {
                        Text("Clean Now")
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = { batchPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) },
            enabled = !state.isBatchBuilding,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("batch_build_button"),
        ) {
            if (state.isBatchBuilding) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("Batch ${state.batchQueueDone}/${state.batchQueueTotal}…")
            } else {
                Icon(Icons.Filled.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Batch Queue: Multi-ZIP → APKs")
            }
        }
        if (state.batchQueueStatus.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(state.batchQueueStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }

        if (state.buildStageMetrics.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Icons.Filled.Speed, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.secondary)
                Text("Build Speed Profiler", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            }
            val totalMs = state.buildStageMetrics.sumOf { it.durationMs }.coerceAtLeast(1L)
            state.buildStageMetrics.forEach { m ->
                Spacer(Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(m.stage, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily))
                    Text("${m.durationMs} ms", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LinearProgressIndicator(
                    progress = { (m.durationMs.toFloat() / totalMs.toFloat()).coerceIn(0.03f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                )
            }
        }
    }
}

@Composable
fun OfflineVisualLayoutBuilderCard(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    val nodes = remember {
        mutableStateListOf<VisualLayoutNode>().apply {
            addAll(OfflineVisualLayoutEngine.defaultNodes(state.config.appName.ifBlank { "My Offline App" }))
        }
    }
    var newLabel by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf(UiNodeType.BUTTON) }
    var showXml by remember { mutableStateOf(false) }

    StudioCard {
        SectionHeader(
            title = "Visual UI Layout Builder (XML + Java)",
            icon = Icons.Filled.Code,
            trailing = { StatusPill(text = "${nodes.size} VIEWS", color = MaterialTheme.colorScheme.secondary) },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Build native Android screens offline without dragging—adds real XML layout + ECJ-compilable MainActivity.java.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            UiNodeType.entries.forEach { t ->
                FilterChip(
                    selected = selectedType == t,
                    onClick = { selectedType = t },
                    label = { Text(t.xmlTag, maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = newLabel,
                onValueChange = { newLabel = it },
                label = { Text("Widget text / hint") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    val idx = nodes.size + 1
                    val lbl = newLabel.ifBlank { "${selectedType.label} $idx" }
                    nodes.add(
                        VisualLayoutNode(
                            id = "${selectedType.xmlTag.lowercase()}_$idx",
                            type = selectedType,
                            text = if (selectedType == UiNodeType.EDIT_TEXT) "" else lbl,
                            hint = if (selectedType == UiNodeType.EDIT_TEXT) lbl else "",
                        )
                    )
                    newLabel = ""
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.heightIn(min = 52.dp).testTag("add_visual_widget_button"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = "Add widget")
            }
        }
        Spacer(Modifier.height(8.dp))
        nodes.forEachIndexed { idx, n ->
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${n.type.xmlTag}: ${n.text.ifBlank { n.hint }}",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = { if (nodes.size > 1) nodes.removeAt(idx) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Remove widget", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    viewModel.applyVisualLayoutToProject(
                        nodes.toList(),
                        state.config.bgColorHex.ifBlank { "#0E1116" },
                        state.config.accentColorHex.ifBlank { "#00E5A0" },
                    )
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("apply_visual_layout_button"),
            ) {
                Text("Generate XML + Java", maxLines = 1)
            }
            OutlinedButton(
                onClick = { showXml = !showXml },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(if (showXml) "Hide XML" else "Preview XML")
            }
        }
        if (showXml) {
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    OfflineVisualLayoutEngine.generateXml(nodes),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier.padding(8.dp).horizontalScroll(rememberScrollState()),
                )
            }
        }
    }
}

@Composable
fun OfflineCrashAndDeviceCheckCard(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    val crash = state.crashCheckReport
    val compat = state.deviceCompatResult
    StudioCard {
        SectionHeader(
            title = "Crash-Free Rules & Device Compat",
            icon = Icons.Filled.Shield,
            trailing = {
                if (crash != null) {
                    StatusPill(
                        text = "${crash.score}/100",
                        color = if (crash.score >= 85) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            },
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { viewModel.runCrashFreeCheck() },
                enabled = state.scannedProject != null,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("run_crash_check_button"),
            ) {
                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Check Risks", maxLines = 1)
            }
            OutlinedButton(
                onClick = { viewModel.runDeviceCompatCheck() },
                enabled = state.inspectedReport != null,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("run_device_compat_button"),
            ) {
                Icon(Icons.Filled.PhoneAndroid, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Device Check", maxLines = 1)
            }
        }
        crash?.let { c ->
            Spacer(Modifier.height(8.dp))
            c.risks.forEach { r ->
                Text(
                    "[${r.severity}] ${r.title}: ${r.detail}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (r.severity == "HIGH") MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (c.fixableCount > 0) {
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { viewModel.autoFixCrashRisks() },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("autofix_crash_risks_button"),
                ) {
                    Text("Auto-Fix ${c.fixableCount} Risk(s)")
                }
            }
        }
        compat?.let { d ->
            Spacer(Modifier.height(8.dp))
            d.checks.forEach { (ok, msg) ->
                Text(
                    "${if (ok) "OK" else "FAIL"} · $msg",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Composable
fun OfflineSnapshotsCard(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    var label by remember { mutableStateOf("") }
    StudioCard {
        SectionHeader(
            title = "Local Snapshots & Rollback",
            icon = Icons.Filled.History,
            trailing = { StatusPill(text = "${state.snapshots.size} SAVED", color = MaterialTheme.colorScheme.secondary) },
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = label,
                onValueChange = { label = it },
                label = { Text("Checkpoint label") },
                placeholder = { Text("Before refactor") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    viewModel.saveProjectSnapshot(label)
                    label = ""
                },
                enabled = state.scannedProject != null,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.heightIn(min = 52.dp).testTag("save_snapshot_button"),
            ) {
                Text("Save")
            }
        }
        state.snapshots.forEach { snap ->
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(snap.label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text("${snap.fileCount} files · ${ApkForgeBuilder.formatBytes(snap.totalBytes)}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = { viewModel.restoreProjectSnapshot(snap) }) {
                        Icon(Icons.Filled.Restore, contentDescription = "Rollback snapshot", tint = MaterialTheme.colorScheme.primary)
                    }
                    IconButton(onClick = { viewModel.deleteProjectSnapshot(snap.id) }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete snapshot", tint = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun OfflineSnippetsAndReplCard(
    state: ApkForgeUiState,
    viewModel: ApkForgeViewModel,
) {
    var replLang by remember { mutableStateOf("Python") }
    var replCode by remember { mutableStateOf("x = 12 + 30\nprint(\"Sum =\", x)") }
    StudioCard {
        SectionHeader(
            title = "Snippets, SQLite Template & REPL",
            icon = Icons.Filled.LibraryAdd,
        )
        Spacer(Modifier.height(6.dp))
        Button(
            onClick = { viewModel.loadSampleSqlitePrefsApp() },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("load_sqlite_template_button"),
        ) {
            Text("Load Offline SQLite + SharedPreferences App")
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OfflineSnippetLibrary.SNIPPETS.forEach { snip ->
                FilterChip(
                    selected = false,
                    onClick = { viewModel.insertSnippetIntoProject(snip) },
                    label = { Text("${snip.language}: ${snip.title}", maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("Python", "Rust", "Go", "C++").forEach { lang ->
                FilterChip(
                    selected = replLang == lang,
                    onClick = { replLang = lang },
                    label = { Text(lang) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
        OutlinedTextField(
            value = replCode,
            onValueChange = { replCode = it },
            label = { Text("Offline Script REPL ($replLang)") },
            minLines = 2,
            maxLines = 4,
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(6.dp))
        OutlinedButton(
            onClick = { viewModel.runOfflineScriptRepl(replLang, replCode) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("run_offline_repl_button"),
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Run Offline Check")
        }
        if (state.replOutput.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(modifier = Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Terminal, contentDescription = null, modifier = Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(state.replOutput, style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily))
                }
            }
        }
    }
}

@Composable
fun EncryptedKeystoreBackupCard(
    viewModel: ApkForgeViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pwd by remember { mutableStateOf("") }
    val restorePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            if (pwd.isBlank()) viewModel.showMessage("Enter the backup password first.", isError = true)
            else viewModel.restoreEncryptedKeystoreBackup(uri, pwd)
        }
    }

    StudioCard {
        SectionHeader(
            title = "Encrypted Keystore Backup (.afks)",
            icon = Icons.Filled.Backup,
            trailing = { StatusPill(text = "AES-256", color = MaterialTheme.colorScheme.primary) },
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Back up or restore all signing keystores offline with PBKDF2 (120k) + AES-256-GCM encryption.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = pwd,
            onValueChange = { pwd = it },
            label = { Text("Backup password (6+ chars)") },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth().testTag("keystore_backup_password_input"),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    scope.launch {
                        val f = viewModel.exportEncryptedKeystoreBackup(pwd)
                        if (f != null) {
                            StudioActions.shareFile(context, f.absolutePath, "application/octet-stream", "Save Encrypted Keystore Backup")
                        }
                    }
                },
                enabled = pwd.length >= 6,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("export_keystore_backup_button"),
            ) {
                Text("Export Backup", maxLines = 1)
            }
            OutlinedButton(
                onClick = { restorePicker.launch(arrayOf("*/*")) },
                enabled = pwd.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("restore_keystore_backup_button"),
            ) {
                Text("Restore", maxLines = 1)
            }
        }
    }
}
