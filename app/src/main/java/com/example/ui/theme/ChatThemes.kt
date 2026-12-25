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
        backgroundBase = Color(0xFF06070B),
        ambientGlow = Color(0xFF1A2233),
        outgoingBubble = Color(0xFF1D293E),
        outgoingBorder = Color(0x3898B9E8),
        outgoingText = Color(0xFFF3F6FC),
        incomingBubble = Color(0xFF121622),
        incomingBorder = Color(0x1EFFFFFF),
        accent = Color(0xFF98B9E8),
        swatch = Color(0xFF6B8BB8),
    )

    val DeepFjord = ChatThemePalette(
        id = "deep_fjord",
        name = "Deep Fjord",
        subtitle = "Muted steel teal",
        backgroundBase = Color(0xFF05080A),
        ambientGlow = Color(0xFF11262D),
        outgoingBubble = Color(0xFF143138),
        outgoingBorder = Color(0x3D7AC4C9),
        outgoingText = Color(0xFFF1F8F9),
        incomingBubble = Color(0xFF0F181C),
        incomingBorder = Color(0x1EFFFFFF),
        accent = Color(0xFF7AC4C9),
        swatch = Color(0xFF4F9BA1),
    )

    val MidnightPlum = ChatThemePalette(
        id = "midnight_plum",
        name = "Midnight Plum",
        subtitle = "Smoked amethyst",
        backgroundBase = Color(0xFF07060A),
        ambientGlow = Color(0xFF21182E),
        outgoingBubble = Color(0xFF2B1F3B),
        outgoingBorder = Color(0x3DC2A3E0),
        outgoingText = Color(0xFFF6F2FA),
        incomingBubble = Color(0xFF14111B),
        incomingBorder = Color(0x1EFFFFFF),
        accent = Color(0xFFC2A3E0),
        swatch = Color(0xFF8C6FB0),
    )

    val GraphiteAmber = ChatThemePalette(
        id = "graphite_amber",
        name = "Graphite Amber",
        subtitle = "Warm stone glass",
        backgroundBase = Color(0xFF080706),
        ambientGlow = Color(0xFF261E14),
        outgoingBubble = Color(0xFF312617),
        outgoingBorder = Color(0x3DE0BA7A),
        outgoingText = Color(0xFFFAF6EE),
        incomingBubble = Color(0xFF171410),
        incomingBorder = Color(0x1EFFFFFF),
        accent = Color(0xFFE0BA7A),
        swatch = Color(0xFFB38E52),
    )

    val PineMist = ChatThemePalette(
        id = "pine_mist",
        name = "Pine Mist",
        subtitle = "Deep sage slate",
        backgroundBase = Color(0xFF050807),
        ambientGlow = Color(0xFF13261E),
        outgoingBubble = Color(0xFF173126),
        outgoingBorder = Color(0x3D7FD1AE),
        outgoingText = Color(0xFFF0F8F4),
        incomingBubble = Color(0xFF101814),
        incomingBorder = Color(0x1EFFFFFF),
        accent = Color(0xFF7FD1AE),
        swatch = Color(0xFF4F9E7D),
    )

    val CrimsonAsh = ChatThemePalette(
        id = "crimson_ash",
        name = "Crimson Ash",
        subtitle = "Muted dark iron",
        backgroundBase = Color(0xFF090607),
        ambientGlow = Color(0xFF29161A),
        outgoingBubble = Color(0xFF361C22),
        outgoingBorder = Color(0x3DE08B9A),
        outgoingText = Color(0xFFFAF2F3),
        incomingBubble = Color(0xFF191113),
        incomingBorder = Color(0x1EFFFFFF),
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

    fun byId(id: String?): ChatThemePalette =
        all.firstOrNull { it.id == id } ?: ObsidianSlate
}
