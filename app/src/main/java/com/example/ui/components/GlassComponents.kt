package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.ui.theme.AccentIce
import com.example.ui.theme.GlassFillStrong
import com.example.ui.theme.GlassFillSubtle
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.isLightThemeActive

/**
 * High-performance GPU-friendly Liquid Glass atmospheric background (dark obsidian or light porcelain).
 * Avoids heavy nested BackdropFilter blur passes inside scroll lists to maintain 60/120fps.
 */
@Composable
fun ObsidianGlassBackground(
    modifier: Modifier = Modifier,
    baseColor: Color = ObsidianBg,
    glowColor: Color = if (isLightThemeActive) Color(0xFFC9DBF5) else Color(0xFF1A2233),
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawRect(color = baseColor)
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor.copy(alpha = 0.65f), Color.Transparent),
                        center = Offset(size.width * 0.85f, size.height * 0.06f),
                        radius = size.maxDimension * 0.72f,
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(glowColor.copy(alpha = 0.25f), Color.Transparent),
                        center = Offset(size.width * 0.1f, size.height * 0.92f),
                        radius = size.maxDimension * 0.6f,
                    ),
                )
            },
    ) {
        content()
    }
}

/**
 * Frosted Liquid Glass card using layered translucent fill + crisp specular hairline border.
 * Zero RenderEffect blur overhead — stays silky smooth inside LazyColumns.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(22.dp),
    borderColor: Color = GlassHairline,
    fillTop: Color = GlassFillStrong,
    fillBottom: Color = GlassFillSubtle,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val surfaceBrush = Brush.verticalGradient(listOf(fillTop, fillBottom))
    val borderStroke = BorderStroke(
        width = 0.75.dp,
        brush = Brush.verticalGradient(
            listOf(
                borderColor.copy(alpha = (borderColor.alpha * 1.4f).coerceAtMost(0.6f)),
                borderColor.copy(alpha = borderColor.alpha * 0.45f),
            ),
        ),
    )

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier,
            shape = shape,
            color = GlassSurface.copy(alpha = if (isLightThemeActive) 0.90f else 0.78f),
            border = borderStroke,
        ) {
            Column(
                modifier = Modifier
                    .background(surfaceBrush)
                    .padding(contentPadding),
                content = content,
            )
        }
    } else {
        Surface(
            modifier = modifier,
            shape = shape,
            color = GlassSurface.copy(alpha = if (isLightThemeActive) 0.90f else 0.78f),
            border = borderStroke,
        ) {
            Column(
                modifier = Modifier
                    .background(surfaceBrush)
                    .padding(contentPadding),
                content = content,
            )
        }
    }
}

@Composable
fun MonogramAvatar(
    name: String,
    avatarUri: String? = null,
    size: Dp = 46.dp,
    accentColor: Color = AccentIce,
    modifier: Modifier = Modifier,
) {
    val initial = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "R"
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        accentColor.copy(alpha = if (isLightThemeActive) 0.24f else 0.34f),
                        if (isLightThemeActive) Color(0xFFDCE6F4) else Color(0xFF1A2030),
                    ),
                ),
            )
            .border(
                width = 0.85.dp,
                color = if (isLightThemeActive) Color(0x28142542) else Color(0x33FFFFFF),
                shape = CircleShape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (!avatarUri.isNullOrBlank()) {
            AsyncImage(
                model = avatarUri,
                contentDescription = "Avatar for $name",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                text = initial,
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = (size.value * 0.40f).sp,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

@Composable
fun StatusPill(
    label: String,
    tint: Color,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(100.dp))
            .background(tint.copy(alpha = 0.14f))
            .border(0.7.dp, tint.copy(alpha = 0.32f), RoundedCornerShape(100.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(12.dp),
            )
            Spacer(modifier = Modifier.width(5.dp))
        }
        Text(
            text = label,
            color = tint,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        letterSpacing = 1.2.sp,
        modifier = modifier.padding(start = 4.dp, bottom = 8.dp),
    )
}

@Composable
fun DeveloperContactCard(
    onOpenFailed: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val url = androidx.compose.ui.res.stringResource(com.example.R.string.developer_contact_url)
    val title = androidx.compose.ui.res.stringResource(com.example.R.string.developer_contact_title)
    val subtitle = androidx.compose.ui.res.stringResource(com.example.R.string.developer_contact_subtitle)

    GlassCard(
        shape = RoundedCornerShape(20.dp),
        borderColor = AccentIce.copy(alpha = 0.28f),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        onClick = {
            val intent = android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse(url),
            ).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
                .onFailure { onOpenFailed() }
        },
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(AccentIce.copy(alpha = 0.16f))
                    .border(0.75.dp, AccentIce.copy(alpha = 0.32f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = androidx.compose.material.icons.Icons.Rounded.Public,
                    contentDescription = title,
                    tint = AccentIce,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = androidx.compose.material.icons.Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = "Open Facebook profile",
                tint = AccentIce,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

