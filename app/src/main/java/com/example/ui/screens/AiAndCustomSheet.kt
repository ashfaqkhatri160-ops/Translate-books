package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.engine.AiResponse
import com.example.engine.AiTaskMode
import com.example.engine.AppLanguage
import com.example.engine.AppStrings
import com.example.engine.StudioSettings
import com.example.ui.ApkForgeUiState
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioActions
import com.example.ui.theme.MonoFontFamily

@Composable
fun CustomSettingsDialog(
    initial: StudioSettings,
    onDismiss: () -> Unit,
    onSave: (StudioSettings, Boolean) -> Unit,
    onReset: () -> Unit,
) {
    val context = LocalContext.current
    BackHandler { onDismiss() }

    var draft by remember(initial) { mutableStateOf(initial) }
    var applyToCurrent by remember { mutableStateOf(true) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 680.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Filled.Settings,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Full Custom Studio Settings",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_settings_button"),
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close settings")
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val draftStrings = AppStrings.of(draft.appLanguage)
                    Text(
                        draftStrings.languageSectionTitle,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AppLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = draft.appLanguage.equals(lang.code, ignoreCase = true),
                                onClick = { draft = draft.copy(appLanguage = lang.code) },
                                label = { Text(lang.nativeLabel, maxLines = 1, softWrap = false) },
                                modifier = Modifier.heightIn(min = 48.dp).testTag("settings_lang_${lang.code}"),
                            )
                        }
                    }
                    SettingSwitchRow(draftStrings.autoSwitchOnlineLabel, draft.autoSwitchOnlineForHeavySdks) {
                        draft = draft.copy(autoSwitchOnlineForHeavySdks = it)
                    }
                    SettingSwitchRow(draftStrings.cloudNotifyLabel, draft.notifyCloudBuildDone) {
                        draft = draft.copy(notifyCloudBuildDone = it)
                    }
                    SettingSwitchRow("Dark Theme Default", draft.darkTheme) { draft = draft.copy(darkTheme = it) }

                    OutlinedTextField(
                        value = draft.defaultPackagePrefix,
                        onValueChange = { draft = draft.copy(defaultPackagePrefix = it) },
                        label = { Text("Default Package Prefix") },
                        placeholder = { Text("com.yourname") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                        modifier = Modifier.fillMaxWidth().testTag("settings_pkg_prefix_input"),
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = draft.defaultAuthorOrg,
                            onValueChange = { draft = draft.copy(defaultAuthorOrg = it) },
                            label = { Text("Author / Org") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = draft.defaultVersionName,
                            onValueChange = { draft = draft.copy(defaultVersionName = it) },
                            label = { Text("Default Ver") },
                            singleLine = true,
                            modifier = Modifier.weight(0.7f),
                        )
                    }

                    Text("Default minSdk / targetSdk", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(24, 26, 28).forEach { sdk ->
                            FilterChip(
                                selected = draft.defaultMinSdk == sdk,
                                onClick = { draft = draft.copy(defaultMinSdk = sdk) },
                                label = { Text("min $sdk") },
                            )
                        }
                        listOf(34, 35, 36).forEach { sdk ->
                            FilterChip(
                                selected = draft.defaultTargetSdk == sdk,
                                onClick = { draft = draft.copy(defaultTargetSdk = sdk) },
                                label = { Text("target $sdk") },
                            )
                        }
                    }

                    Text("Default Orientation", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("auto", "portrait", "landscape").forEach { mode ->
                            FilterChip(
                                selected = draft.defaultOrientation == mode,
                                onClick = { draft = draft.copy(defaultOrientation = mode) },
                                label = { Text(mode.replaceFirstChar { it.uppercase() }) },
                            )
                        }
                    }

                    Text("Default Accent Color", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("#00E5A0", "#38BDF8", "#FFB020", "#A78BFA", "#FF5D6C", "#22C55E").forEach { hex ->
                            val parsed = remember(hex) {
                                runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(Color(0xFF00E5A0))
                            }
                            val selected = draft.defaultAccentColorHex.equals(hex, true)
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable { draft = draft.copy(defaultAccentColorHex = hex) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    modifier = Modifier.size(32.dp),
                                    shape = CircleShape,
                                    color = parsed,
                                    border = if (selected) BorderStroke(2.5.dp, MaterialTheme.colorScheme.onSurface) else null,
                                ) {}
                            }
                        }
                    }

                    OutlinedTextField(
                        value = draft.defaultBgColorHex,
                        onValueChange = { draft = draft.copy(defaultBgColorHex = it) },
                        label = { Text("Background Hex (#RRGGBB)") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    SettingSwitchRow("Auto-Fix & Generate Missing Files", draft.defaultAutoFix) { draft = draft.copy(defaultAutoFix = it) }
                    SettingSwitchRow("Animated Splash Screen", draft.defaultShowSplash) { draft = draft.copy(defaultShowSplash = it) }
                    SettingSwitchRow("Floating Debug Console", draft.defaultDebugConsole) { draft = draft.copy(defaultDebugConsole = it) }
                    SettingSwitchRow("Double-Back Exit Confirm", draft.defaultConfirmExit) { draft = draft.copy(defaultConfirmExit = it) }
                    SettingSwitchRow("Fullscreen Immersive", draft.defaultFullscreen) { draft = draft.copy(defaultFullscreen = it) }
                    SettingSwitchRow("Enable JavaScript (WebView)", draft.defaultEnableJs) { draft = draft.copy(defaultEnableJs = it) }
                    SettingSwitchRow("Enable DOM Storage", draft.defaultEnableDomStorage) { draft = draft.copy(defaultEnableDomStorage = it) }
                    SettingSwitchRow("Allow Pinch Zoom", draft.defaultAllowZoom) { draft = draft.copy(defaultAllowZoom = it) }

                    OutlinedTextField(
                        value = draft.defaultCloudBranch,
                        onValueChange = { draft = draft.copy(defaultCloudBranch = it) },
                        label = { Text("Default Cloud Git Branch") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = draft.customGradleJvmArgs,
                        onValueChange = { draft = draft.copy(customGradleJvmArgs = it) },
                        label = { Text("Custom Gradle JVM Args") },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = draft.customProguardRules,
                        onValueChange = { draft = draft.copy(customProguardRules = it) },
                        label = { Text("Custom ProGuard Rules (appended)") },
                        placeholder = { Text("-keep class com.example.** { *; }") },
                        minLines = 2,
                        maxLines = 4,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    SettingSwitchRow("Apply Immediately to Active Project", applyToCurrent) { applyToCurrent = it }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { onReset(); onDismiss() },
                        modifier = Modifier.testTag("reset_settings_button"),
                    ) {
                        Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reset")
                    }
                    OutlinedButton(
                        onClick = { StudioActions.copyText(context, "Studio Settings JSON", draft.toJson()) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.testTag("export_settings_button"),
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy settings JSON", modifier = Modifier.size(16.dp))
                    }
                    Button(
                        onClick = {
                            val clean = draft.copy(
                                defaultBgColorHex = StudioSettings.sanitizeHex(draft.defaultBgColorHex, "#0E1116"),
                                defaultAccentColorHex = StudioSettings.sanitizeHex(draft.defaultAccentColorHex, "#00E5A0"),
                            )
                            onSave(clean, applyToCurrent)
                        },
                        modifier = Modifier.weight(1f).testTag("save_settings_button"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save Settings")
                    }
                }
            }
        }
    }
}

@Composable
fun AiAssistantDialog(
    state: ApkForgeUiState,
    onDismiss: () -> Unit,
    onModeChange: (AiTaskMode) -> Unit,
    onRunPrompt: (String) -> Unit,
) {
    val context = LocalContext.current
    BackHandler { onDismiss() }

    var promptText by remember(state.aiMode) { mutableStateOf("") }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 640.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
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
                            Icons.Filled.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "AI Studio",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(8.dp))
                        StatusPill(
                            text = if (state.isLiveGeminiEnabled) "GEMINI LIVE" else "SAMPLE",
                            color = if (state.isLiveGeminiEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                        )
                        Spacer(Modifier.width(6.dp))
                        StatusPill(
                            text = AppLanguage.fromCode(state.studioSettings.appLanguage).nativeLabel,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_ai_button"),
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close AI Studio")
                    }
                }

                // Transparent notice when Firebase AI Logic is not enabled
                if (!state.isLiveGeminiEnabled) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(18.dp))
                            Text(
                                text = AiResponse.FIREBASE_REQUIRED_NOTICE,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    AiTaskMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.aiMode == mode,
                            onClick = { onModeChange(mode) },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("ai_mode_${mode.name.lowercase()}"),
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    label = {
                        Text(
                            when (state.aiMode) {
                                AiTaskMode.AUDIT -> "Optional focus area for audit"
                                AiTaskMode.FIX_ERROR -> "Paste build error or stacktrace"
                                AiTaskMode.SCAFFOLD -> "Describe module / class to generate"
                                AiTaskMode.CHAT -> "Ask about your APK or build setup"
                            }
                        )
                    },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth().testTag("ai_prompt_input"),
                )

                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { onRunPrompt(promptText) },
                    enabled = !state.isAiBusy,
                    modifier = Modifier.fillMaxWidth().testTag("run_ai_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    if (state.isAiBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(8.dp))
                        Text("Streaming from Gemini…")
                    } else {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Run ${state.aiMode.label}")
                    }
                }

                state.aiResponse?.let { res ->
                    val isErr = res.notice == "error"
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isErr) MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.4f) else MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, if (isErr) MaterialTheme.colorScheme.error.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                    ) {
                        Column(
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    res.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isErr) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f),
                                )
                                IconButton(
                                    onClick = { StudioActions.copyText(context, "AI Output", res.body) },
                                    modifier = Modifier.testTag("copy_ai_response_button"),
                                ) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy AI output", modifier = Modifier.size(18.dp))
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = res.body,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = MonoFontFamily),
                                color = if (isErr) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(title, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
