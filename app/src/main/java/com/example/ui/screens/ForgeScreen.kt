package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.InstallMobile
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.KeystoreEntity
import com.example.engine.ApkForgeBuilder
import com.example.engine.ApkRuntimeMode
import com.example.engine.DependencyEngine
import com.example.engine.ProjectType
import com.example.engine.ScannedProject
import com.example.ui.ApkForgeUiState
import com.example.ui.ApkForgeViewModel
import com.example.ui.BuildEngineMode
import com.example.ui.BuildPreset
import com.example.ui.StudioTab
import com.example.ui.components.MetricTile
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioActions
import com.example.ui.components.StudioCard
import com.example.ui.theme.MonoFontFamily
import java.io.File

@Composable
fun ForgeScreen(
    state: ApkForgeUiState,
    keystores: List<KeystoreEntity>,
    viewModel: ApkForgeViewModel,
) {
    val context = LocalContext.current
    var showAdvanced by remember { mutableStateOf(false) }
    var showKeyDropdown by remember { mutableStateOf(false) }
    var pendingSavePath by remember { mutableStateOf<String?>(null) }

    val zipPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.loadZipFromUri(uri)
    }

    val expressZipPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.oneClickZipToApk(uri)
    }

    val iconPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.setCustomIconFromUri(uri)
    }

    val saveApkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/vnd.android.package-archive")
    ) { uri ->
        val src = pendingSavePath
        if (uri != null && src != null) {
            val ok = StudioActions.copyToUri(context, src, uri)
            viewModel.showMessage(if (ok) "APK saved successfully." else "Failed to save APK.", !ok)
        }
        pendingSavePath = null
    }

    val saveZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val src = pendingSavePath
        if (uri != null && src != null) {
            val ok = StudioActions.copyToUri(context, src, uri)
            viewModel.showMessage(if (ok) "Repaired project ZIP saved." else "Failed to save ZIP.", !ok)
        }
        pendingSavePath = null
    }

    val activeKeystore = keystores.firstOrNull { it.id == state.selectedKeystoreId }
        ?: keystores.firstOrNull { it.isDefault }
        ?: keystores.firstOrNull()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Hero Banner
        item {
            HeroBannerCard(
                projectLoaded = state.scannedProject != null,
                activeKeyAlias = activeKeystore?.alias ?: "Auto-Key",
                isOnline = state.isOnline,
            )
        }

        // 2. ZIP Selection Dropzone + True One-Click Express Build
        item {
            ZipDropzoneCard(
                project = state.scannedProject,
                isScanning = state.isScanning,
                onExpressOneClick = { expressZipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) },
                onPickZip = { zipPicker.launch(arrayOf("application/zip", "application/x-zip-compressed", "*/*")) },
                onTryNativeJava = { viewModel.loadSampleNativeJava() },
                onTryKotlin = { viewModel.loadSampleKotlin() },
                onTryRust = { viewModel.loadSampleRust() },
                onTryFlutter = { viewModel.loadSampleFlutter() },
                onTryCpp = { viewModel.loadSampleCpp() },
                onTryGo = { viewModel.loadSampleGo() },
                onTryCSharp = { viewModel.loadSampleCSharp() },
                onTryWebSample = { viewModel.loadSampleWebApp() },
                onTryPythonSample = { viewModel.loadSamplePython() },
                onTryTsSample = { viewModel.loadSampleTypeScript() },
                onTryBrokenAndroid = { viewModel.loadSampleBrokenAndroid() },
            )
        }

        // 2b. AI Multi-File Project Generator
        item {
            AiProjectGeneratorCard(state = state, viewModel = viewModel)
        }

        // 3. Project Health & Auto-Repair Summary
        if (state.scannedProject != null) {
            item {
                val p = state.scannedProject
                StudioCard {
                    SectionHeader(
                        title = "Auto-Scan & Repair Summary",
                        icon = Icons.Filled.AutoFixHigh,
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(
                                    onClick = { viewModel.clearWorkspace() },
                                    modifier = Modifier.testTag("clear_workspace_button"),
                                ) {
                                    Text("Clear", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (p.files.any { it.extension.equals("html", ignoreCase = true) }) {
                                    TextButton(
                                        onClick = { viewModel.openLiveWebPreview() },
                                        modifier = Modifier.testTag("open_live_web_preview_button"),
                                    ) {
                                        Text("Preview")
                                    }
                                }
                                TextButton(
                                    onClick = { viewModel.selectTab(StudioTab.FILES) },
                                    modifier = Modifier.testTag("inspect_files_button"),
                                ) {
                                    Text("Inspect")
                                    Spacer(Modifier.width(4.dp))
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        },
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MetricTile(
                            value = p.files.size.toString(),
                            label = "Files",
                            accent = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.weight(1f),
                        )
                        MetricTile(
                            value = p.autoCreatedCount.toString(),
                            label = "Created",
                            accent = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        MetricTile(
                            value = p.autoFixedCount.toString(),
                            label = "Auto-Fixed",
                            accent = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.weight(1f),
                        )
                        MetricTile(
                            value = p.junkRemovedCount.toString(),
                            label = "Cleaned",
                            accent = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val typeIcon = when (p.projectType) {
                            ProjectType.WEB_APP, ProjectType.REACT_NODE, ProjectType.PHP_WEB -> Icons.Outlined.Language
                            ProjectType.ANDROID_PROJECT, ProjectType.FLUTTER, ProjectType.REACT_NATIVE -> Icons.Outlined.Android
                            else -> Icons.Outlined.Code
                        }
                        StatusPill(
                            text = if (p.frameworkHint.isNotBlank()) p.frameworkHint.uppercase() else p.projectType.label.uppercase(),
                            color = MaterialTheme.colorScheme.secondary,
                            icon = typeIcon,
                        )
                        StatusPill(
                            text = p.runtimeMode.label.uppercase(),
                            color = when (p.runtimeMode) {
                                ApkRuntimeMode.NATIVE_DEX_COMPILER -> MaterialTheme.colorScheme.primary
                                ApkRuntimeMode.DIRECT_EXECUTABLE -> MaterialTheme.colorScheme.primary
                                ApkRuntimeMode.TRANSPILER_LIVE -> MaterialTheme.colorScheme.secondary
                                ApkRuntimeMode.COMPANION_AND_CI -> MaterialTheme.colorScheme.tertiary
                            },
                        )
                        if (p.unwrappedRootFolder.isNotEmpty()) {
                            StatusPill(
                                text = "UNWRAPPED ${p.unwrappedRootFolder}/",
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                    if (p.languages.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            p.languages.forEach { stat ->
                                StatusPill(
                                    text = "${stat.language.uppercase()} ${stat.percent}%",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    val depManifests = remember(p) { DependencyEngine.detectAll(p) }
                    if (depManifests.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        val totalPkgs = depManifests.sumOf { it.packages.size }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            StatusPill(
                                text = "DEPS: $totalPkgs PKG${if (totalPkgs == 1) "" else "S"}",
                                color = MaterialTheme.colorScheme.primary,
                            )
                            depManifests.take(4).forEach { dm ->
                                StatusPill(
                                    text = dm.path.substringAfterLast('/'),
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }
                        }
                    }
                    when (p.runtimeMode) {
                        ApkRuntimeMode.NATIVE_DEX_COMPILER -> {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Real In-App Compiler: ${p.primaryLanguage} compiles directly via MultiLangNativeCompiler + Eclipse ECJ + Dalvik DX into genuine native classes.dex right inside ApkForge (zero Termux, zero WebView!).",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        ApkRuntimeMode.TRANSPILER_LIVE -> {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Live Transpiled APK: ${p.primaryLanguage} source is compiled by ApkForge's on-device UniversalTranspiler to execute interactively inside the signed APK. Missing scaffolding + CI workflow are also added to Fixed ZIP.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        ApkRuntimeMode.COMPANION_AND_CI -> {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Note: ${p.primaryLanguage} requires external compiler/SDK dependencies. Build locally via Fixed ZIP or push directly to GitHub Actions Cloud Runners for a full native APK.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                            )
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { viewModel.selectTab(StudioTab.CLOUD) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("open_cloud_build_button"),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Build Online in Cloud (GitHub Actions)")
                            }
                        }
                        ApkRuntimeMode.DIRECT_EXECUTABLE -> Unit
                    }
                }
            }
        }

        // 4. App Config & Keystore Quick Selector
        item {
            StudioCard {
                SectionHeader(
                    title = "APK & Signing Config",
                    icon = Icons.Filled.Tune,
                    trailing = {
                        IconButton(
                            onClick = { showAdvanced = !showAdvanced },
                            modifier = Modifier.testTag("toggle_advanced_button"),
                        ) {
                            Icon(
                                imageVector = if (showAdvanced) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = "Toggle advanced settings",
                            )
                        }
                    },
                )
                Spacer(Modifier.height(12.dp))

                // Icon Picker + App Name row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val iconBitmap = remember(state.config.customIconPngBytes) {
                        state.config.customIconPngBytes?.let { bytes ->
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                        }
                    }
                    Box(modifier = Modifier.size(60.dp)) {
                        Surface(
                            modifier = Modifier
                                .size(60.dp)
                                .clickable {
                                    iconPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                }
                                .testTag("pick_app_icon_button"),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                        ) {
                            if (iconBitmap != null) {
                                Image(
                                    bitmap = iconBitmap,
                                    contentDescription = "Selected app icon",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AddPhotoAlternate,
                                        contentDescription = "Pick custom app icon",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Text(
                                        text = "Icon",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                        if (iconBitmap != null) {
                            IconButton(
                                onClick = { viewModel.clearCustomIcon() },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .testTag("clear_app_icon_button"),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(18.dp)
                                        .background(MaterialTheme.colorScheme.error, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Clear icon",
                                        tint = MaterialTheme.colorScheme.onError,
                                        modifier = Modifier.size(12.dp),
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = state.config.appName,
                        onValueChange = { v -> viewModel.updateConfig { it.copy(appName = v) } },
                        label = { Text("App Name") },
                        placeholder = { Text("My Forged App") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("app_name_input"),
                    )
                }

                Spacer(Modifier.height(10.dp))

                OutlinedTextField(
                    value = state.config.packageName,
                    onValueChange = { v -> viewModel.updateConfig { it.copy(packageName = v) } },
                    label = { Text("Package Name (Application ID)") },
                    placeholder = { Text("com.example.myapp") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("package_name_input"),
                )

                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedTextField(
                        value = state.config.versionName,
                        onValueChange = { v -> viewModel.updateConfig { it.copy(versionName = v) } },
                        label = { Text("Version") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("version_name_input"),
                    )
                    OutlinedTextField(
                        value = state.config.versionCode.toString(),
                        onValueChange = { v ->
                            val parsed = v.filter { it.isDigit() }.toIntOrNull() ?: 1
                            viewModel.updateConfig { it.copy(versionCode = parsed.coerceAtLeast(1)) }
                        },
                        label = { Text("Code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = MonoFontFamily),
                        trailingIcon = {
                            TextButton(
                                onClick = { viewModel.bumpVersionCode() },
                                contentPadding = PaddingValues(horizontal = 8.dp),
                                modifier = Modifier.testTag("bump_version_code_button"),
                            ) {
                                Text("+1", fontWeight = FontWeight.Bold)
                            }
                        },
                        modifier = Modifier
                            .weight(0.85f)
                            .testTag("version_code_input"),
                    )
                }

                Spacer(Modifier.height(12.dp))

                // Keystore Selector Pill
                Box(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showKeyDropdown = true }
                            .testTag("select_keystore_dropdown"),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeKeystore?.label ?: "Auto Debug Keystore (PKCS12)",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = activeKeystore?.let {
                                        "alias: ${it.alias} · ${it.format} · v1+v2 sign"
                                    } ?: "Generated automatically on first build",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.Filled.ExpandMore,
                                contentDescription = "Change keystore",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = showKeyDropdown,
                        onDismissRequest = { showKeyDropdown = false },
                    ) {
                        keystores.forEach { ks ->
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(ks.label, style = MaterialTheme.typography.bodyMedium)
                                        Text(
                                            "alias: ${ks.alias} · ${ks.format}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (ks.id == activeKeystore?.id) Icons.Filled.CheckCircle else Icons.Filled.Key,
                                        contentDescription = null,
                                        tint = if (ks.id == activeKeystore?.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                },
                                onClick = {
                                    viewModel.selectKeystore(ks.id)
                                    showKeyDropdown = false
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("Manage / Create Keystores…") },
                            leadingIcon = { Icon(Icons.Filled.Shield, contentDescription = null) },
                            onClick = {
                                showKeyDropdown = false
                                viewModel.selectTab(StudioTab.KEYS)
                            },
                        )
                    }
                }

                // Expandable Runtime, Presets & Auto-Fix Options
                AnimatedVisibility(
                    visible = showAdvanced,
                    enter = expandVertically() + fadeIn(),
                ) {
                    Column(
                        modifier = Modifier.padding(top = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Quick Presets", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            BuildPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = false,
                                    onClick = { viewModel.applyBuildPreset(preset) },
                                    label = { Text(preset.label) },
                                    modifier = Modifier.testTag("preset_${preset.name.lowercase()}"),
                                )
                            }
                        }
                        Text("Orientation & SDK", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf("auto", "portrait", "landscape").forEach { mode ->
                                FilterChip(
                                    selected = state.config.orientation == mode,
                                    onClick = { viewModel.updateConfig { it.copy(orientation = mode) } },
                                    label = { Text(mode.replaceFirstChar { it.uppercase() }) },
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            listOf(24, 26, 28).forEach { sdk ->
                                FilterChip(
                                    selected = state.config.minSdk == sdk,
                                    onClick = { viewModel.updateConfig { it.copy(minSdk = sdk) } },
                                    label = { Text("minSdk $sdk") },
                                )
                            }
                        }
                        Text("App Accent Color", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf("#00E5A0", "#38BDF8", "#FFB020", "#A78BFA", "#FF5D6C").forEach { hex ->
                                val parsed = remember(hex) {
                                    runCatching { Color(android.graphics.Color.parseColor(hex)) }
                                        .getOrDefault(Color(0xFF00E5A0))
                                }
                                val selected = state.config.accentColorHex.equals(hex, true)
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable { viewModel.updateConfig { it.copy(accentColorHex = hex) } },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Surface(
                                        modifier = Modifier.size(34.dp),
                                        shape = CircleShape,
                                        color = parsed,
                                        border = if (selected) BorderStroke(2.5.dp, MaterialTheme.colorScheme.onSurface) else null,
                                    ) {}
                                }
                            }
                        }
                        ToggleRow(
                            title = "Auto-Generate Missing Files & Error Fix",
                            checked = state.config.autoFixEnabled,
                            onChange = { v -> viewModel.updateConfig { it.copy(autoFixEnabled = v) } },
                        )
                        ToggleRow(
                            title = "Animated Splash Screen",
                            checked = state.config.showSplash,
                            onChange = { v -> viewModel.updateConfig { it.copy(showSplash = v) } },
                        )
                        ToggleRow(
                            title = "Floating Debug Console Log (LOG chip)",
                            checked = state.config.debugConsole,
                            onChange = { v -> viewModel.updateConfig { it.copy(debugConsole = v) } },
                        )
                        ToggleRow(
                            title = "Double-Back Exit Confirmation",
                            checked = state.config.confirmExit,
                            onChange = { v -> viewModel.updateConfig { it.copy(confirmExit = v) } },
                        )
                        ToggleRow(
                            title = "Enable JavaScript",
                            checked = state.config.enableJs,
                            onChange = { v -> viewModel.updateConfig { it.copy(enableJs = v) } },
                        )
                        ToggleRow(
                            title = "DOM LocalStorage",
                            checked = state.config.enableDomStorage,
                            onChange = { v -> viewModel.updateConfig { it.copy(enableDomStorage = v) } },
                        )
                        ToggleRow(
                            title = "Fullscreen Immersive Mode",
                            checked = state.config.fullscreen,
                            onChange = { v -> viewModel.updateConfig { it.copy(fullscreen = v) } },
                        )
                    }
                }
            }
        }

        // 4b. Dedicated Offline vs Online Build Mode Selector
        item {
            BuildEngineModeCard(
                mode = state.buildEngineMode,
                isOnline = state.isOnline,
                isCloudConnected = state.cloudAuth.githubToken.isNotBlank() && state.cloudAuth.selectedRepo.isNotBlank(),
                selectedRepo = if (state.cloudAuth.selectedRepo.isNotBlank()) {
                    "${state.cloudAuth.selectedOwner}/${state.cloudAuth.selectedRepo}"
                } else "",
                project = state.scannedProject,
                onSelectMode = { viewModel.setBuildEngineMode(it) },
                onOpenCloudTab = { viewModel.selectTab(StudioTab.CLOUD) },
            )
        }

        // 5. ONE-CLICK BUILD REAL APK BUTTON (Mode-aware: Offline In-App vs Online Cloud CI)
        item {
            val isOnlineMode = state.buildEngineMode == BuildEngineMode.ONLINE
            val cloudReady = state.cloudAuth.githubToken.isNotBlank() && state.cloudAuth.selectedRepo.isNotBlank()
            val canClick = when {
                state.isBuilding || state.isScanning || state.isCloudBusy -> false
                isOnlineMode -> state.scannedProject != null
                else -> state.scannedProject != null
            }
            Button(
                onClick = {
                    if (isOnlineMode) {
                        if (cloudReady) {
                            viewModel.pushAndBuildInCloud()
                            viewModel.selectTab(StudioTab.CLOUD)
                        } else {
                            viewModel.selectTab(StudioTab.CLOUD)
                        }
                    } else {
                        viewModel.buildRealApk()
                    }
                },
                enabled = canClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 58.dp)
                    .testTag("build_apk_button"),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isOnlineMode) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    contentColor = if (isOnlineMode) MaterialTheme.colorScheme.onSecondary else MaterialTheme.colorScheme.onPrimary,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            ) {
                if (state.isBuilding) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "BUILDING · ${state.buildStageLabel}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                } else if (isOnlineMode && state.isCloudBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp,
                        color = MaterialTheme.colorScheme.onSecondary,
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "PUSHING TO CLOUD…",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    Icon(
                        imageVector = if (isOnlineMode) Icons.Filled.CloudUpload else Icons.Filled.Bolt,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    val modeStrings = com.example.engine.AppStrings.of(state.studioSettings.appLanguage)
                    Text(
                        text = when {
                            state.scannedProject == null -> "Select a ZIP to Build APK"
                            isOnlineMode && cloudReady -> modeStrings.buildOnlineCta
                            isOnlineMode -> modeStrings.configureOnlineCta
                            else -> modeStrings.buildOfflineCta
                        },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (state.isBuilding) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { state.buildProgress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }

        // 6. Build Success Result Card
        val result = state.lastBuildResult
        if (result != null && result.success) {
            item {
                StudioCard(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Verified,
                            contentDescription = "Build verified",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Real Signed APK Ready!",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "${result.packageName} · v${result.versionName} (${result.versionCode})",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        StatusPill(
                            text = ApkForgeBuilder.formatBytes(result.apkSizeBytes),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        StatusPill(
                            text = result.signatureScheme,
                            color = MaterialTheme.colorScheme.secondary,
                            icon = Icons.Filled.VerifiedUser,
                        )
                        if (result.isZipAligned) {
                            StatusPill(
                                text = "ZIPALIGNED",
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        if (result.buildModeLabel.isNotBlank()) {
                            StatusPill(
                                text = result.buildModeLabel,
                                color = if (result.buildModeLabel.contains("Fallback", ignoreCase = true)) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                        }
                        StatusPill(
                            text = "${result.durationMs}ms",
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    if (result.compilerDiagnostics.isNotBlank() && result.buildModeLabel.contains("Fallback", ignoreCase = true)) {
                        Spacer(Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLowest,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.4f)),
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "Compiler Diagnostics:\n${result.compilerDiagnostics.take(420)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(6.dp))
                                TextButton(
                                    onClick = { viewModel.selectTab(StudioTab.CLOUD) },
                                    contentPadding = PaddingValues(horizontal = 4.dp),
                                    modifier = Modifier.testTag("fallback_open_cloud_button"),
                                ) {
                                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Compile Full SDK Online in Cloud →")
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { StudioActions.installApk(context, result.apkPath) },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("install_apk_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Filled.InstallMobile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Install APK")
                        }
                        OutlinedButton(
                            onClick = {
                                pendingSavePath = result.apkPath
                                saveApkLauncher.launch(File(result.apkPath).name)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("save_apk_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save APK")
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                StudioActions.shareFile(
                                    context,
                                    result.apkPath,
                                    "application/vnd.android.package-archive",
                                    "Share Signed APK",
                                )
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("share_apk_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share APK")
                        }
                        OutlinedButton(
                            onClick = {
                                pendingSavePath = result.repairedZipPath
                                saveZipLauncher.launch(File(result.repairedZipPath).name)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("export_repaired_zip_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Filled.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Fixed ZIP")
                        }
                    }
                    TextButton(
                        onClick = { viewModel.inspectApkFile(File(result.apkPath)) },
                        modifier = Modifier
                            .align(Alignment.End)
                            .testTag("verify_built_apk_button"),
                    ) {
                        Text("Open in APK Verifier →")
                    }
                }
            }
        }

        // 7. Live Build Log Console
        if (state.buildLogs.isNotEmpty()) {
            item {
                StudioCard(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                    borderColor = MaterialTheme.colorScheme.outlineVariant,
                ) {
                    SectionHeader(title = "Build Console", icon = Icons.Filled.Terminal)
                    Spacer(Modifier.height(10.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        state.buildLogs.forEach { log ->
                            val color = when {
                                log.isError -> MaterialTheme.colorScheme.error
                                log.isWarning -> MaterialTheme.colorScheme.tertiary
                                log.stage == "DONE" -> MaterialTheme.colorScheme.primary
                                else -> MaterialTheme.colorScheme.secondary
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "[${log.stage}]",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = color,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(78.dp),
                                )
                                Text(
                                    text = log.message,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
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
private fun HeroBannerCard(
    projectLoaded: Boolean,
    activeKeyAlias: String,
    isOnline: Boolean,
) {
    val previewPainter = if (LocalInspectionMode.current) {
        painterResource(R.drawable.img_forge_hero_1798384828950)
    } else {
        null
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            AsyncImage(
                model = R.drawable.img_forge_hero_1798384828950,
                contentDescription = "ApkForge Studio pipeline artwork",
                placeholder = previewPainter,
                error = previewPainter,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize(),
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xF00E1116),
                                Color(0xC80E1116),
                                Color(0x440E1116),
                            )
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    StatusPill(
                        text = if (isOnline) "ONLINE" else "LOCAL",
                        color = if (isOnline) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                    )
                    StatusPill(
                        text = "V1 + V2 + V3",
                        color = MaterialTheme.colorScheme.primary,
                        icon = Icons.Filled.VerifiedUser,
                    )
                    StatusPill(
                        text = if (projectLoaded) "PROJECT READY" else "AUTO-REPAIR",
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "ApkForge Studio",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "ZIP → Auto-Fix → Real Signed APK",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFB6C2D4),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "Key: $activeKeyAlias · In-App ECJ + DEX Compiler",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ZipDropzoneCard(
    project: com.example.engine.ScannedProject?,
    isScanning: Boolean,
    onExpressOneClick: () -> Unit,
    onPickZip: () -> Unit,
    onTryNativeJava: () -> Unit,
    onTryKotlin: () -> Unit,
    onTryRust: () -> Unit,
    onTryFlutter: () -> Unit,
    onTryCpp: () -> Unit,
    onTryGo: () -> Unit,
    onTryCSharp: () -> Unit,
    onTryWebSample: () -> Unit,
    onTryPythonSample: () -> Unit,
    onTryTsSample: () -> Unit,
    onTryBrokenAndroid: () -> Unit,
) {
    StudioCard(
        borderColor = if (project != null) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.outline
        },
    ) {
        if (isScanning) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                Spacer(Modifier.width(12.dp))
                Text("Scanning ZIP & resolving missing files…", style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                            RoundedCornerShape(14.dp),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (project != null) Icons.Filled.FolderZip else Icons.Filled.UploadFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = project?.sourceZipName ?: "Import Any Language ZIP",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (project != null) {
                            "${project.files.size} files · ${ApkForgeBuilder.formatBytes(project.totalSizeBytes)} · ${project.primaryLanguage}"
                        } else {
                            "24+ languages · HTML/JS, Python, TS/JSX, Flutter, Kotlin, Rust, Go & more"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onExpressOneClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("express_one_click_zip_button"),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) {
                Icon(Icons.Filled.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("1-Click Express: Pick ZIP → Build APK")
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onPickZip,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("select_zip_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (project == null) "Scan & Customize ZIP First" else "Replace ZIP File")
            }
            Spacer(Modifier.height(10.dp))
            Text("Try Built-In Projects:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onTryNativeJava,
                    modifier = Modifier.testTag("sample_native_java_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Android, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Java Native")
                }
                OutlinedButton(
                    onClick = onTryKotlin,
                    modifier = Modifier.testTag("sample_kotlin_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Android, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Kotlin")
                }
                OutlinedButton(
                    onClick = onTryRust,
                    modifier = Modifier.testTag("sample_rust_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Rust")
                }
                OutlinedButton(
                    onClick = onTryFlutter,
                    modifier = Modifier.testTag("sample_flutter_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Android, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Flutter/Dart")
                }
                OutlinedButton(
                    onClick = onTryCpp,
                    modifier = Modifier.testTag("sample_cpp_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("C++")
                }
                OutlinedButton(
                    onClick = onTryGo,
                    modifier = Modifier.testTag("sample_go_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Go")
                }
                OutlinedButton(
                    onClick = onTryCSharp,
                    modifier = Modifier.testTag("sample_csharp_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("C#")
                }
                OutlinedButton(
                    onClick = onTryWebSample,
                    modifier = Modifier.testTag("sample_web_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Language, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("HTML5 App")
                }
                OutlinedButton(
                    onClick = onTryPythonSample,
                    modifier = Modifier.testTag("sample_python_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Python Live")
                }
                OutlinedButton(
                    onClick = onTryTsSample,
                    modifier = Modifier.testTag("sample_ts_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Outlined.Code, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("TypeScript")
                }
                OutlinedButton(
                    onClick = onTryBrokenAndroid,
                    modifier = Modifier.testTag("sample_android_button"),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Icon(Icons.Filled.Build, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Broken Android")
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun BuildEngineModeCard(
    mode: BuildEngineMode,
    isOnline: Boolean,
    isCloudConnected: Boolean,
    selectedRepo: String,
    project: ScannedProject?,
    onSelectMode: (BuildEngineMode) -> Unit,
    onOpenCloudTab: () -> Unit,
) {
    val isOfflineSelected = mode == BuildEngineMode.OFFLINE
    val recommendOnline = project != null && (
        project.runtimeMode == ApkRuntimeMode.COMPANION_AND_CI ||
            project.projectType in setOf(ProjectType.FLUTTER, ProjectType.REACT_NATIVE)
        )

    StudioCard {
        SectionHeader(
            title = "Build Mode (Offline / Online)",
            icon = if (isOfflineSelected) Icons.Filled.Smartphone else Icons.Filled.Cloud,
            trailing = {
                StatusPill(
                    text = if (isOfflineSelected) "OFFLINE ENGINE" else "ONLINE CLOUD",
                    color = if (isOfflineSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                )
            },
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Offline Option Card
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 84.dp)
                    .clickable { onSelectMode(BuildEngineMode.OFFLINE) }
                    .testTag("build_mode_offline_card"),
                shape = RoundedCornerShape(14.dp),
                color = if (isOfflineSelected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                },
                border = BorderStroke(
                    width = if (isOfflineSelected) 1.5.dp else 1.dp,
                    color = if (isOfflineSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Smartphone,
                            contentDescription = null,
                            tint = if (isOfflineSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Offline",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (isOfflineSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = "109 languages",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isOfflineSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "In-app ECJ+DEX, Transpiler & WebView",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Online Option Card
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 84.dp)
                    .clickable { onSelectMode(BuildEngineMode.ONLINE) }
                    .testTag("build_mode_online_card"),
                shape = RoundedCornerShape(14.dp),
                color = if (!isOfflineSelected) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                },
                border = BorderStroke(
                    width = if (!isOfflineSelected) 1.5.dp else 1.dp,
                    color = if (!isOfflineSelected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
                ),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.CloudDone,
                            contentDescription = null,
                            tint = if (!isOfflineSelected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Online",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (!isOfflineSelected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = "11 Cloud CI · 7 SDKs",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (!isOfflineSelected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Full Gradle, Flutter, Rust, NDK, Go, .NET, Python",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusPill(text = "6 WEBVIEW", color = MaterialTheme.colorScheme.primary)
            StatusPill(text = "15 TRANSPILER", color = MaterialTheme.colorScheme.secondary)
            StatusPill(text = "9 ECJ+DEX", color = MaterialTheme.colorScheme.primary)
            StatusPill(text = "79 RUNNER", color = MaterialTheme.colorScheme.tertiary)
        }

        Spacer(Modifier.height(8.dp))
        if (!isOfflineSelected) {
            val statusMsg = when {
                !isOnline -> "Device is offline — connect internet to push to GitHub Actions."
                isCloudConnected -> "Ready to push to $selectedRepo via GitHub Actions Cloud CI."
                else -> "Connect your GitHub token & repo in the Cloud tab for real native builds."
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = statusMsg,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isOnline && isCloudConnected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = onOpenCloudTab,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("mode_open_cloud_button"),
                ) {
                    Text("Cloud Tab")
                }
            }
        } else if (recommendOnline && project != null) {
            Text(
                text = "Tip: ${project.primaryLanguage} full external SDK packages build best in Online mode (Cloud CI). Offline mode still compiles a signed starter/transpiled APK.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        } else {
            Text(
                text = "Offline mode builds a real v1+v2 signed APK directly on your phone with zero internet required.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

