package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private fun buildDarkColorScheme() = darkColorScheme(
    primary = Color(0xFF98B9E8),
    onPrimary = Color(0xFF06070B),
    primaryContainer = Color(0xFF1D2C44),
    onPrimaryContainer = Color(0xFFD6E2F5),
    secondary = Color(0xFFD6E2F5),
    onSecondary = Color(0xFF06070B),
    secondaryContainer = Color(0xFF181D2B),
    onSecondaryContainer = Color(0xFFF3F5FA),
    tertiary = Color(0xFF7FD1AE),
    onTertiary = Color(0xFF06070B),
    background = Color(0xFF06070B),
    onBackground = Color(0xFFF3F5FA),
    surface = Color(0xFF121622),
    onSurface = Color(0xFFF3F5FA),
    surfaceVariant = Color(0xFF181D2B),
    onSurfaceVariant = Color(0xFF9EA8BC),
    surfaceContainerLowest = Color(0xFF06070B),
    surfaceContainerLow = Color(0xFF0B0E16),
    surfaceContainer = Color(0xFF121622),
    surfaceContainerHigh = Color(0xFF181D2B),
    surfaceContainerHighest = Color(0xFF212738),
    outline = Color(0x33FFFFFF),
    outlineVariant = Color(0x1FFFFFFF),
    error = Color(0xFFE08B8B),
    onError = Color(0xFF06070B),
)

private fun buildLightColorScheme() = lightColorScheme(
    primary = Color(0xFF2B63B8),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE8FA),
    onPrimaryContainer = Color(0xFF143466),
    secondary = Color(0xFF1E3A5F),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8EFF9),
    onSecondaryContainer = Color(0xFF0E1726),
    tertiary = Color(0xFF15803D),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF3F6FB),
    onBackground = Color(0xFF0E1726),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0E1726),
    surfaceVariant = Color(0xFFEBF0F8),
    onSurfaceVariant = Color(0xFF475569),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F8FC),
    surfaceContainer = Color(0xFFF0F4FA),
    surfaceContainerHigh = Color(0xFFE9EFF8),
    surfaceContainerHighest = Color(0xFFE1E9F5),
    outline = Color(0x36142542),
    outlineVariant = Color(0x1F0F1C33),
    error = Color(0xFFB91C1C),
    onError = Color(0xFFFFFFFF),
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
    isLightMode: Boolean = false,
    content: @Composable () -> Unit,
) {
    if (isLightThemeActive != isLightMode) {
        isLightThemeActive = isLightMode
    }
    SideEffect {
        isLightThemeActive = isLightMode
    }
    MaterialTheme(
        colorScheme = if (isLightMode) buildLightColorScheme() else buildDarkColorScheme(),
        typography = AppTypography,
        shapes = LiquidGlassShapes,
        content = content,
    )
}
