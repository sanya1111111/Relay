package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class ChatThemePalette(
    val id: String,
    val name: String,
    val subtitle: String,
    val backgroundBase: Color,
    val ambientGlow: Color,
    val outgoingBubble: Color,
    val outgoingBorder: Color,
    val outgoingText: Color,
    val incomingBubble: Color,
    val incomingBorder: Color,
    val accent: Color,
    val swatch: Color,
)

object ChatThemes {
    val ObsidianSlate = ChatThemePalette(
        id = "obsidian_slate",
        name = "Obsidian Slate",
        subtitle = "Cool smoked glass",
        backgroundBase = Color(0xFF0A101B),
        ambientGlow = Color(0xFF263B5E),
        outgoingBubble = Color(0xFF1F3250),
        outgoingBorder = Color(0x4798B9E8),
        outgoingText = Color(0xFFF3F6FC),
        incomingBubble = Color(0xFF141B29),
        incomingBorder = Color(0x24FFFFFF),
        accent = Color(0xFF98B9E8),
        swatch = Color(0xFF6B8BB8),
    )

    val DeepFjord = ChatThemePalette(
        id = "deep_fjord",
        name = "Deep Fjord",
        subtitle = "Muted steel teal",
        backgroundBase = Color(0xFF07171B),
        ambientGlow = Color(0xFF164752),
        outgoingBubble = Color(0xFF153E47),
        outgoingBorder = Color(0x477AC4C9),
        outgoingText = Color(0xFFF1F8F9),
        incomingBubble = Color(0xFF10242A),
        incomingBorder = Color(0x24FFFFFF),
        accent = Color(0xFF7AC4C9),
        swatch = Color(0xFF4F9BA1),
    )

    val MidnightPlum = ChatThemePalette(
        id = "midnight_plum",
        name = "Midnight Plum",
        subtitle = "Smoked amethyst",
        backgroundBase = Color(0xFF130C1C),
        ambientGlow = Color(0xFF3E245C),
        outgoingBubble = Color(0xFF36224D),
        outgoingBorder = Color(0x47C2A3E0),
        outgoingText = Color(0xFFF6F2FA),
        incomingBubble = Color(0xFF1D1429),
        incomingBorder = Color(0x24FFFFFF),
        accent = Color(0xFFC2A3E0),
        swatch = Color(0xFF8C6FB0),
    )

    val GraphiteAmber = ChatThemePalette(
        id = "graphite_amber",
        name = "Graphite Amber",
        subtitle = "Warm stone glass",
        backgroundBase = Color(0xFF16110A),
        ambientGlow = Color(0xFF4A3519),
        outgoingBubble = Color(0xFF3D2E18),
        outgoingBorder = Color(0x47E0BA7A),
        outgoingText = Color(0xFFFAF6EE),
        incomingBubble = Color(0xFF211A10),
        incomingBorder = Color(0x24FFFFFF),
        accent = Color(0xFFE0BA7A),
        swatch = Color(0xFFB38E52),
    )

    val PineMist = ChatThemePalette(
        id = "pine_mist",
        name = "Pine Mist",
        subtitle = "Deep sage slate",
        backgroundBase = Color(0xFF081711),
        ambientGlow = Color(0xFF1A4735),
        outgoingBubble = Color(0xFF183D2E),
        outgoingBorder = Color(0x477FD1AE),
        outgoingText = Color(0xFFF0F8F4),
        incomingBubble = Color(0xFF10241C),
        incomingBorder = Color(0x24FFFFFF),
        accent = Color(0xFF7FD1AE),
        swatch = Color(0xFF4F9E7D),
    )

    val CrimsonAsh = ChatThemePalette(
        id = "crimson_ash",
        name = "Crimson Ash",
        subtitle = "Muted dark iron",
        backgroundBase = Color(0xFF190B0E),
        ambientGlow = Color(0xFF4D1E28),
        outgoingBubble = Color(0xFF421F27),
        outgoingBorder = Color(0x47E08B9A),
        outgoingText = Color(0xFFFAF2F3),
        incomingBubble = Color(0xFF241317),
        incomingBorder = Color(0x24FFFFFF),
        accent = Color(0xFFE08B9A),
        swatch = Color(0xFFA85B69),
    )

    val all: List<ChatThemePalette> = listOf(
        ObsidianSlate,
        DeepFjord,
        MidnightPlum,
        GraphiteAmber,
        PineMist,
        CrimsonAsh,
    )

    fun byId(id: String?): ChatThemePalette {
        val base = all.firstOrNull { it.id == id } ?: ObsidianSlate
        if (!isLightThemeActive) return base
        return when (base.id) {
            DeepFjord.id -> base.copy(
                backgroundBase = Color(0xFFECF6F7),
                ambientGlow = Color(0xFFC2E4E7),
                outgoingBubble = Color(0xFFCCEAEF),
                outgoingBorder = Color(0x66156973),
                outgoingText = Color(0xFF0A2A2F),
                incomingBubble = Color(0xFFFFFFFF),
                incomingBorder = Color(0x1F0F1C33),
                accent = Color(0xFF0E7490),
            )
            MidnightPlum.id -> base.copy(
                backgroundBase = Color(0xFFF5EFFB),
                ambientGlow = Color(0xFFE0CCF4),
                outgoingBubble = Color(0xFFE6D6F7),
                outgoingBorder = Color(0x666D28D9),
                outgoingText = Color(0xFF281140),
                incomingBubble = Color(0xFFFFFFFF),
                incomingBorder = Color(0x1F0F1C33),
                accent = Color(0xFF7C3AED),
            )
            GraphiteAmber.id -> base.copy(
                backgroundBase = Color(0xFFFAF4EB),
                ambientGlow = Color(0xFFF0DFC2),
                outgoingBubble = Color(0xFFF2E2C4),
                outgoingBorder = Color(0x66B45309),
                outgoingText = Color(0xFF332009),
                incomingBubble = Color(0xFFFFFFFF),
                incomingBorder = Color(0x1F0F1C33),
                accent = Color(0xFFB45309),
            )
            PineMist.id -> base.copy(
                backgroundBase = Color(0xFFEDF7F2),
                ambientGlow = Color(0xFFC6E8D8),
                outgoingBubble = Color(0xFFCDEBD9),
                outgoingBorder = Color(0x6615803D),
                outgoingText = Color(0xFF0B2E1B),
                incomingBubble = Color(0xFFFFFFFF),
                incomingBorder = Color(0x1F0F1C33),
                accent = Color(0xFF15803D),
            )
            CrimsonAsh.id -> base.copy(
                backgroundBase = Color(0xFFFAF0F2),
                ambientGlow = Color(0xFFF2CDD4),
                outgoingBubble = Color(0xFFF4D4DA),
                outgoingBorder = Color(0x66BE123C),
                outgoingText = Color(0xFF3B0D18),
                incomingBubble = Color(0xFFFFFFFF),
                incomingBorder = Color(0x1F0F1C33),
                accent = Color(0xFFBE123C),
            )
            else -> base.copy(
                backgroundBase = Color(0xFFF0F5FC),
                ambientGlow = Color(0xFFCFE0F8),
                outgoingBubble = Color(0xFFD5E5FB),
                outgoingBorder = Color(0x662B63B8),
                outgoingText = Color(0xFF0E1E38),
                incomingBubble = Color(0xFFFFFFFF),
                incomingBorder = Color(0x1F0F1C33),
                accent = Color(0xFF2B63B8),
            )
        }
    }
}
