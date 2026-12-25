package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LiquidGlassDarkColorScheme = darkColorScheme(
    primary = AccentIce,
    onPrimary = ObsidianBg,
    primaryContainer = AccentIceContainer,
    onPrimaryContainer = AccentSilver,
    secondary = AccentSilver,
    onSecondary = ObsidianBg,
    secondaryContainer = GlassSurfaceElevated,
    onSecondaryContainer = TextPrimary,
    tertiary = StatusReady,
    onTertiary = ObsidianBg,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = GlassSurface,
    onSurface = TextPrimary,
    surfaceVariant = GlassSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = ObsidianDeep,
    surfaceContainer = GlassSurface,
    surfaceContainerHigh = GlassSurfaceElevated,
    surfaceContainerHighest = GlassSurfaceHighest,
    outline = GlassHairlineBright,
    outlineVariant = GlassHairline,
    error = StatusDanger,
    onError = ObsidianBg,
)

private val LiquidGlassShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun RelayTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = LiquidGlassDarkColorScheme,
        typography = AppTypography,
        shapes = LiquidGlassShapes,
        content = content,
    )
}
