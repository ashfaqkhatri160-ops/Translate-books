package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.BuildHistoryEntity
import com.example.engine.ApkForgeBuilder
import com.example.engine.AppStrings
import com.example.engine.AssetGeneratorEngine
import com.example.engine.CustomIconSpec
import com.example.engine.IconShapeMask
import com.example.engine.ReleasePlayChecklist
import com.example.ui.ApkForgeUiState
import com.example.ui.components.MetricTile
import com.example.ui.components.SectionHeader
import com.example.ui.components.StatusPill
import com.example.ui.components.StudioActions
import com.example.ui.components.StudioCard
import com.example.ui.theme.MonoFontFamily

@Composable
fun BuildAnalyticsCard(
    history: List<BuildHistoryEntity>,
    appLanguageCode: String,
) {
    val strings = AppStrings.of(appLanguageCode)
    val totalBuilds = history.size
    val onlineCount = remember(history) {
        history.count { it.sourceZipName.contains("Cloud CI", ignoreCase = true) }
    }
    val offlineCount = totalBuilds - onlineCount
    val totalBytes = remember(history) { history.sumOf { it.apkSizeBytes } }
    val avgBytes = if (totalBuilds > 0) totalBytes / totalBuilds else 0L
    val totalFixes = remember(history) { history.sumOf { it.issuesFixed } }
    val recent = remember(history) { history.take(8).reversed() }
    val maxSize = remember(recent) { recent.maxOfOrNull { it.apkSizeBytes }?.coerceAtLeast(1L) ?: 1L }

    val primaryColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.secondary
    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)

    StudioCard {
        SectionHeader(
            title = strings.analyticsTitle,
            icon = Icons.Filled.Analytics,
            trailing = { StatusPill("$totalBuilds APKs", primaryColor) },
        )
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricTile(
                value = "$offlineCount",
                label = strings.offlineLabel,
                accent = primaryColor,
                modifier = Modifier.weight(1f),
            )
            MetricTile(
                value = "$onlineCount",
                label = strings.onlineLabel,
                accent = secondaryColor,
                modifier = Modifier.weight(1f),
            )
            MetricTile(
                value = if (avgBytes > 0) ApkForgeBuilder.formatBytes(avgBytes) else "0 B",
                label = "Avg Size",
                accent = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "Total output: ${ApkForgeBuilder.formatBytes(totalBytes)} · Auto-fixes applied: $totalFixes",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (recent.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Recent APK Size Breakdown (${recent.size} builds)",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(6.dp))
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(88.dp),
            ) {
                val count = recent.size
                val gap = 10.dp.toPx()
                val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(8f)
                recent.forEachIndexed { idx, rec ->
                    val frac = (rec.apkSizeBytes.toFloat() / maxSize.toFloat()).coerceIn(0.08f, 1f)
                    val isCloud = rec.sourceZipName.contains("Cloud CI", ignoreCase = true)
                    val x = idx * (barW + gap)
                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(x, 0f),
                        size = Size(barW, size.height),
                        cornerRadius = CornerRadius(6.dp.toPx()),
                    )
                    val bh = size.height * frac
                    drawRoundRect(
                        color = if (isCloud) secondaryColor else primaryColor,
                        topLeft = Offset(x, size.height - bh),
                        size = Size(barW, bh),
                        cornerRadius = CornerRadius(6.dp.toPx()),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(8.dp).background(primaryColor, CircleShape))
                    Text("Offline Builds", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Box(Modifier.size(8.dp).background(secondaryColor, CircleShape))
                    Text("Online Cloud CI", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun IconSplashStudioCard(
    spec: CustomIconSpec,
    hasAppliedIcon: Boolean,
    appName: String,
    appLanguageCode: String,
    onSpecChange: ((CustomIconSpec) -> CustomIconSpec) -> Unit,
    onGenerateAndApply: () -> Unit,
) {
    val context = LocalContext.current
    val strings = AppStrings.of(appLanguageCode)
    val startColor = remember(spec.startColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(spec.startColorHex)) }.getOrDefault(Color(0xFF0E2A2F))
    }
    val endColor = remember(spec.endColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(spec.endColorHex)) }.getOrDefault(Color(0xFF00C896))
    }
    val fgColor = remember(spec.fgColorHex) {
        runCatching { Color(android.graphics.Color.parseColor(spec.fgColorHex)) }.getOrDefault(Color.White)
    }
    val previewShape = when (spec.shape) {
        IconShapeMask.CIRCLE -> CircleShape
        IconShapeMask.ROUNDED -> RoundedCornerShape(18.dp)
        IconShapeMask.SQUIRCLE -> RoundedCornerShape(28.dp)
        IconShapeMask.SQUARE -> RoundedCornerShape(4.dp)
    }

    StudioCard {
        SectionHeader(
            title = strings.iconSplashStudioTitle,
            icon = Icons.Filled.Palette,
            trailing = {
                if (hasAppliedIcon) {
                    StatusPill("APPLIED", MaterialTheme.colorScheme.primary, Icons.Filled.CheckCircle)
                }
            },
        )
        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(previewShape)
                    .background(Brush.linearGradient(listOf(startColor, endColor))),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = spec.monogram.trim().take(3).ifBlank { "A" },
                    color = fgColor,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = spec.monogram,
                    onValueChange = { raw -> onSpecChange { it.copy(monogram = raw.take(3)) } },
                    label = { Text("Monogram / Emoji (max 3)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("icon_monogram_input"),
                )
                Text(
                    text = "Splash subtitle: ${spec.splashSubtitle}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Text("Gradient Palette", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            AssetGeneratorEngine.PRESET_PALETTES.forEach { (sHex, eHex) ->
                val sc = remember(sHex) { Color(android.graphics.Color.parseColor(sHex)) }
                val ec = remember(eHex) { Color(android.graphics.Color.parseColor(eHex)) }
                val selected = spec.startColorHex.equals(sHex, true) && spec.endColorHex.equals(eHex, true)
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { onSpecChange { it.copy(startColorHex = sHex, endColorHex = eHex) } },
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier.size(34.dp),
                        shape = CircleShape,
                        border = if (selected) BorderStroke(2.5.dp, MaterialTheme.colorScheme.onSurface) else null,
                        color = Color.Transparent,
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Brush.linearGradient(listOf(sc, ec))),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconShapeMask.entries.forEach { mask ->
                FilterChip(
                    selected = spec.shape == mask,
                    onClick = { onSpecChange { it.copy(shape = mask) } },
                    label = { Text(mask.label) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("icon_shape_${mask.name.lowercase()}"),
                )
            }
        }

        OutlinedTextField(
            value = spec.splashSubtitle,
            onValueChange = { raw -> onSpecChange { it.copy(splashSubtitle = raw.take(48)) } },
            label = { Text("Splash Screen Subtitle") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Gloss Border Ring", style = MaterialTheme.typography.bodySmall)
            Switch(
                checked = spec.showGlossBorder,
                onCheckedChange = { checked -> onSpecChange { it.copy(showGlossBorder = checked) } },
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onGenerateAndApply,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("apply_generated_icon_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Generate & Apply Icon", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = {
                    val json = AssetGeneratorEngine.generateSplashConfigJson(appName.ifBlank { "ApkForgeApp" }, spec)
                    StudioActions.copyText(context, "Splash Config JSON", json)
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("copy_splash_json_button"),
                shape = RoundedCornerShape(12.dp),
            ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy splash JSON", modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
fun PlayChecklistReleaseCard(
    state: ApkForgeUiState,
    onNotesChange: (String) -> Unit,
) {
    val context = LocalContext.current
    val strings = AppStrings.of(state.studioSettings.appLanguage)
    val report = remember(state.scannedProject, state.config, state.inspectedReport) {
        ReleasePlayChecklist.evaluate(state.scannedProject, state.config, state.inspectedReport)
    }
    val appName = state.config.appName.ifBlank { state.scannedProject?.detectedAppName ?: "ApkForgeApp" }
    val markdown = remember(appName, state.config, state.releaseNotesDraft, report) {
        ReleasePlayChecklist.exportMarkdown(
            appName = appName,
            packageName = state.config.packageName,
            versionName = state.config.versionName,
            versionCode = state.config.versionCode,
            releaseNotes = state.releaseNotesDraft,
            report = report,
        )
    }

    StudioCard {
        SectionHeader(
            title = strings.playChecklistTitle,
            icon = Icons.Filled.FactCheck,
            trailing = {
                StatusPill(
                    text = "${report.readinessPercent}%",
                    color = if (report.readinessPercent >= 85) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                )
            },
        )
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { report.readinessPercent / 100f },
            modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
        )
        Spacer(Modifier.height(8.dp))

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            report.items.forEach { item ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (item.passed) Icons.Filled.CheckCircle else Icons.Filled.WarningAmber,
                        contentDescription = if (item.passed) "Passed" else "Needs attention",
                        tint = if (item.passed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = item.detail,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = MonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = state.releaseNotesDraft,
            onValueChange = onNotesChange,
            label = { Text("Release Notes (Markdown)") },
            minLines = 2,
            maxLines = 5,
            modifier = Modifier.fillMaxWidth().testTag("release_notes_input"),
        )
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = { StudioActions.copyText(context, "Release Checklist", markdown) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("copy_release_checklist_button"),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.copyLabel, maxLines = 1)
            }
            Button(
                onClick = { StudioActions.shareText(context, "$appName Release Checklist", markdown) },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("share_release_checklist_button"),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(strings.shareLabel, maxLines = 1)
            }
        }
    }
}
