package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.BuildCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.BuildCircle
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.AppLanguage
import com.example.engine.AppStrings
import com.example.ui.screens.AiAssistantDialog
import com.example.ui.screens.CloudScreen
import com.example.ui.screens.CustomSettingsDialog
import com.example.ui.screens.FilesScreen
import com.example.ui.screens.ForgeScreen
import com.example.ui.screens.KeysScreen
import com.example.ui.screens.LiveWebPreviewDialog
import com.example.ui.screens.SandboxPreviewDialog
import com.example.ui.screens.ToolsScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApkForgeApp(viewModel: ApkForgeViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val keystores by viewModel.keystores.collectAsStateWithLifecycle()
    val history by viewModel.buildHistory.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val appLang = remember(state.studioSettings.appLanguage) { AppLanguage.fromCode(state.studioSettings.appLanguage) }
    val strings = remember(appLang) { AppStrings.of(appLang) }

    CompositionLocalProvider(
        LocalLayoutDirection provides if (appLang.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    ) {

    LaunchedEffect(state.userMessage) {
        val msg = state.userMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearMessage()
        }
    }

    if (state.showCustomSettingsDialog) {
        CustomSettingsDialog(
            initial = state.studioSettings,
            onDismiss = { viewModel.closeCustomSettings() },
            onSave = { settings, applyNow -> viewModel.saveStudioSettings(settings, applyNow) },
            onReset = { viewModel.resetStudioSettings() },
        )
    }

    if (state.showAiDialog) {
        AiAssistantDialog(
            state = state,
            onDismiss = { viewModel.closeAiAssistant() },
            onModeChange = { viewModel.setAiMode(it) },
            onRunPrompt = { viewModel.runAiTask(it) },
        )
    }

    val previewPath = state.sandboxPreviewPath
    if (previewPath != null) {
        SandboxPreviewDialog(
            indexHtmlPath = previewPath,
            onDismiss = { viewModel.closeSandboxPreview() },
        )
    }

    if (state.showLiveWebPreview) {
        LiveWebPreviewDialog(
            project = state.scannedProject,
            onDismiss = { viewModel.closeLiveWebPreview() },
        )
    }

    if (state.activeTab != StudioTab.FORGE && state.editingFile == null) {
        BackHandler { viewModel.selectTab(StudioTab.FORGE) }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .background(
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                        RoundedCornerShape(8.dp),
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Bolt,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "ApkForge",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(
                                        color = if (state.isOnline) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary,
                                        shape = RoundedCornerShape(50),
                                    ),
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { viewModel.openAiAssistant() },
                            modifier = Modifier.testTag("open_ai_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = "Open AI Studio Assistant",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(
                            onClick = { viewModel.openCustomSettings() },
                            modifier = Modifier.testTag("open_settings_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Settings,
                                contentDescription = "Open full custom settings",
                            )
                        }
                        IconButton(
                            onClick = { viewModel.toggleTheme() },
                            modifier = Modifier.testTag("toggle_theme_button"),
                        ) {
                            Icon(
                                imageVector = if (state.darkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                                contentDescription = "Toggle light or dark theme",
                            )
                        }
                    },
                )
            },
            snackbarHost = {
                SnackbarHost(snackbarHostState) { data ->
                    Snackbar(
                        snackbarData = data,
                        containerColor = if (state.isErrorBanner) {
                            MaterialTheme.colorScheme.errorContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = if (state.isErrorBanner) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                }
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp,
                    ) {
                        StudioTab.entries.forEach { tab ->
                            val selected = state.activeTab == tab
                            val tabLabel = when (tab) {
                                StudioTab.FORGE -> strings.tabForge
                                StudioTab.FILES -> strings.tabFiles
                                StudioTab.CLOUD -> strings.tabCloud
                                StudioTab.KEYS -> strings.tabKeys
                                StudioTab.TOOLS -> strings.tabTools
                            }
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = tabLabel,
                                    )
                                },
                                label = { Text(tabLabel, maxLines = 1, softWrap = false) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                ),
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight(),
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        StudioTab.entries.forEach { tab ->
                            val selected = state.activeTab == tab
                            val tabLabel = when (tab) {
                                StudioTab.FORGE -> strings.tabForge
                                StudioTab.FILES -> strings.tabFiles
                                StudioTab.CLOUD -> strings.tabCloud
                                StudioTab.KEYS -> strings.tabKeys
                                StudioTab.TOOLS -> strings.tabTools
                            }
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = tabIcon(tab, selected),
                                        contentDescription = tabLabel,
                                    )
                                },
                                label = { Text(tabLabel, maxLines = 1, softWrap = false) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 680.dp)
                            .fillMaxHeight(),
                    ) {
                        Crossfade(targetState = state.activeTab, label = "tab_crossfade") { tab ->
                            when (tab) {
                                StudioTab.FORGE -> ForgeScreen(state, keystores, viewModel)
                                StudioTab.FILES -> FilesScreen(state, viewModel)
                                StudioTab.CLOUD -> CloudScreen(state, viewModel)
                                StudioTab.KEYS -> KeysScreen(state, keystores, viewModel)
                                StudioTab.TOOLS -> ToolsScreen(state, history, viewModel)
                            }
                        }
                    }
                }
            }
        }
    }
    }
}

private fun tabIcon(tab: StudioTab, selected: Boolean) = when (tab) {
    StudioTab.FORGE -> if (selected) Icons.Filled.Bolt else Icons.Outlined.Bolt
    StudioTab.FILES -> if (selected) Icons.Filled.FolderCopy else Icons.Outlined.FolderCopy
    StudioTab.CLOUD -> if (selected) Icons.Filled.CloudUpload else Icons.Outlined.CloudUpload
    StudioTab.KEYS -> if (selected) Icons.Filled.Key else Icons.Outlined.Key
    StudioTab.TOOLS -> if (selected) Icons.Filled.BuildCircle else Icons.Outlined.BuildCircle
}
