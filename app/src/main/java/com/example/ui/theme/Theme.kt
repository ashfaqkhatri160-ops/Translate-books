package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val ApkForgeDarkColors = darkColorScheme(
    primary = EmeraldMint,
    onPrimary = ObsidianBg,
    primaryContainer = EmeraldContainer,
    onPrimaryContainer = EmeraldOnContainer,
    secondary = ElectricCyan,
    onSecondary = ObsidianBg,
    secondaryContainer = CyanContainer,
    onSecondaryContainer = CyanOnContainer,
    tertiary = ForgeAmber,
    onTertiary = ObsidianBg,
    tertiaryContainer = AmberContainer,
    onTertiaryContainer = AmberOnContainer,
    error = ForgeCoral,
    onError = ObsidianBg,
    errorContainer = CoralContainer,
    onErrorContainer = CoralOnContainer,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = SlateSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateSurfaceHigh,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = SlateSurface,
    surfaceContainer = SlateSurfaceHigh,
    surfaceContainerHigh = SlateSurfaceHighest,
    surfaceContainerHighest = ColorBridge.SurfaceTop,
    outline = SlateOutline,
    outlineVariant = SlateOutlineSubtle,
)

private object ColorBridge {
    val SurfaceTop = androidx.compose.ui.graphics.Color(0xFF2C3647)
}

private val ApkForgeLightColors = lightColorScheme(
    primary = LightEmerald,
    onPrimary = LightSurface,
    primaryContainer = LightEmeraldContainer,
    onPrimaryContainer = LightOnEmeraldContainer,
    secondary = ElectricCyan,
    onSecondary = ObsidianBg,
    secondaryContainer = CyanOnContainer,
    onSecondaryContainer = CyanContainer,
    tertiary = ForgeAmber,
    onTertiary = ObsidianBg,
    tertiaryContainer = AmberOnContainer,
    onTertiaryContainer = AmberContainer,
    error = ForgeCoral,
    onError = LightSurface,
    errorContainer = CoralOnContainer,
    onErrorContainer = CoralContainer,
    background = LightBg,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightBg,
    surfaceContainer = LightSurfaceHigh,
    surfaceContainerHigh = LightSurfaceHighest,
    surfaceContainerHighest = LightOutline,
    outline = LightOutline,
    outlineVariant = LightSurfaceHighest,
)

val ApkForgeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp),
)

@Composable
fun ApkForgeTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) ApkForgeDarkColors else ApkForgeLightColors
    MaterialTheme(
        colorScheme = colors,
        typography = Typography,
        shapes = ApkForgeShapes,
        content = content,
    )
}
