package com.example.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/**
 * Global Compose-observable light/dark switch so all Liquid Glass screens transition smoothly
 * and immediately when toggled from the top bar.
 */
var isLightThemeActive: Boolean by mutableStateOf(false)

// Liquid Glass Dark & Light semantic colors (zero neon clutter)
val ObsidianBg: Color
    get() = if (isLightThemeActive) Color(0xFFF3F6FB) else Color(0xFF06070B)

val ObsidianDeep: Color
    get() = if (isLightThemeActive) Color(0xFFE9EFF8) else Color(0xFF0B0E16)

val GlassSurface: Color
    get() = if (isLightThemeActive) Color(0xFFFFFFFF) else Color(0xFF121622)

val GlassSurfaceElevated: Color
    get() = if (isLightThemeActive) Color(0xFFF4F7FC) else Color(0xFF181D2B)

val GlassSurfaceHighest: Color
    get() = if (isLightThemeActive) Color(0xFFE4ECF7) else Color(0xFF212738)

val GlassFill: Color
    get() = if (isLightThemeActive) Color(0xCCFFFFFF) else Color(0x14FFFFFF)

val GlassFillStrong: Color
    get() = if (isLightThemeActive) Color(0xF2FFFFFF) else Color(0x21FFFFFF)

val GlassFillSubtle: Color
    get() = if (isLightThemeActive) Color(0x99F1F5FC) else Color(0x0AFFFFFF)

val GlassHairline: Color
    get() = if (isLightThemeActive) Color(0x1F0F1C33) else Color(0x1FFFFFFF)

val GlassHairlineBright: Color
    get() = if (isLightThemeActive) Color(0x36142542) else Color(0x33FFFFFF)

val TextPrimary: Color
    get() = if (isLightThemeActive) Color(0xFF0E1726) else Color(0xFFF3F5FA)

val TextSecondary: Color
    get() = if (isLightThemeActive) Color(0xFF475569) else Color(0xFF9EA8BC)

val TextTertiary: Color
    get() = if (isLightThemeActive) Color(0xFF6B7B93) else Color(0xFF6B7487)

val AccentSilver: Color
    get() = if (isLightThemeActive) Color(0xFF1E3A5F) else Color(0xFFD6E2F5)

val AccentIce: Color
    get() = if (isLightThemeActive) Color(0xFF2B63B8) else Color(0xFF98B9E8)

val AccentIceContainer: Color
    get() = if (isLightThemeActive) Color(0xFFDCE8FA) else Color(0xFF1D2C44)

val StatusReady: Color
    get() = if (isLightThemeActive) Color(0xFF15803D) else Color(0xFF7FD1AE)

val StatusWarning: Color
    get() = if (isLightThemeActive) Color(0xFFB45309) else Color(0xFFE0BA7A)

val StatusDanger: Color
    get() = if (isLightThemeActive) Color(0xFFB91C1C) else Color(0xFFE08B8B)

val StatusRelay: Color
    get() = if (isLightThemeActive) Color(0xFF2563EB) else Color(0xFF9EB5E5)
