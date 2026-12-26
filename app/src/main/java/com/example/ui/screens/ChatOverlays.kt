package com.example.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Forward
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.data.db.ChatThreadEntity
import com.example.data.db.MessageEntity
import com.example.data.db.MessageType
import com.example.ui.components.GlassCard
import com.example.ui.components.MonogramAvatar
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

val QuickReactionEmojis = listOf("❤️", "👍", "😂", "😮", "😢")

private val FullReactionEmojis = listOf(
    "❤️", "👍", "😂", "😮", "😢", "🔥", "🎉", "🙏",
    "😍", "🥰", "😘", "😊", "😁", "🤣", "😅", "😉",
    "😎", "🤩", "🥳", "🤔", "🤗", "🤭", "😌", "😴",
    "😔", "😭", "😤", "😡", "🤯", "😱", "😳", "🥺",
    "😇", "😏", "😬", "🙄", "😑", "😐", "🤝", "👏",
    "🙌", "👌", "✌️", "🤞", "🫶", "💪", "🤙", "🫡",
    "👎", "👀", "💯", "✨", "⭐", "🌟", "💫", "💥",
    "💖", "💗", "💓", "💞", "💕", "💔", "🧡", "💛",
    "💚", "💙", "💜", "🖤", "🤍", "🤎", "🌹", "🌸",
    "🚀", "⚡", "🌈", "☀️", "🌙", "☕", "🍕", "🎵",
    "🎯", "🏆", "💎", "👑", "🎁", "🎈", "🎊", "📸",
)

@Composable
fun MessageActionDialog(
    message: MessageEntity,
    currentReaction: String,
    accentColor: Color,
    onDismiss: () -> Unit,
    onReact: (String) -> Unit,
    onOpenFullEmojiPicker: () -> Unit,
    onReply: () -> Unit,
    onCopy: () -> Unit,
    onForward: () -> Unit,
) {
    val canCopy = message.type == MessageType.TEXT && message.textContent.isNotBlank()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x99030408))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .padding(horizontal = 24.dp)
                    .clickable(enabled = false, onClick = {}),
            ) {
                // Highlighted preview of the exact message being acted on
                SelectedMessagePreviewCard(
                    message = message,
                    accentColor = accentColor,
                )

                // Quick 5 emojis + '+' button bar
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(28.dp))
                        .background(GlassSurface)
                        .border(0.8.dp, GlassHairline, RoundedCornerShape(28.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QuickReactionEmojis.forEach { emoji ->
                        val selected = currentReaction == emoji
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(if (selected) accentColor.copy(alpha = 0.25f) else Color.Transparent)
                                .border(
                                    width = if (selected) 1.dp else 0.dp,
                                    color = if (selected) accentColor else Color.Transparent,
                                    shape = CircleShape,
                                )
                                .clickable { onReact(emoji) }
                                .testTag("quick_react_$emoji"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = emoji, fontSize = 24.sp)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(Color(0x1CFFFFFF))
                            .border(0.7.dp, GlassHairline, CircleShape)
                            .clickable(onClick = onOpenFullEmojiPicker)
                            .testTag("react_more_emoji_button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "More emoji reactions",
                            tint = TextPrimary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }

                // Action menu card: Reply, Copy, Forward
                GlassCard(
                    shape = RoundedCornerShape(22.dp),
                    borderColor = GlassHairline,
                    contentPadding = PaddingValues(vertical = 6.dp),
                    modifier = Modifier.width(236.dp),
                ) {
                    ActionDialogRow(
                        icon = Icons.AutoMirrored.Rounded.Reply,
                        label = "Reply",
                        tint = accentColor,
                        testTag = "msg_action_reply",
                        onClick = onReply,
                    )
                    if (canCopy) {
                        HorizontalDivider(color = GlassHairline, thickness = 0.5.dp)
                        ActionDialogRow(
                            icon = Icons.Rounded.ContentCopy,
                            label = "Copy",
                            tint = TextPrimary,
                            testTag = "msg_action_copy",
                            onClick = onCopy,
                        )
                    }
                    HorizontalDivider(color = GlassHairline, thickness = 0.5.dp)
                    ActionDialogRow(
                        icon = Icons.AutoMirrored.Rounded.Forward,
                        label = "Forward",
                        tint = TextPrimary,
                        testTag = "msg_action_forward",
                        onClick = onForward,
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionDialogRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    testTag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = TextPrimary,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun SelectedMessagePreviewCard(
    message: MessageEntity,
    accentColor: Color,
) {
    GlassCard(
        shape = RoundedCornerShape(20.dp),
        borderColor = accentColor.copy(alpha = 0.45f),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = Modifier
            .widthIn(min = 180.dp, max = 290.dp)
            .testTag("selected_message_preview"),
    ) {
        Text(
            text = if (message.isOutgoing) "Your message" else "Selected message",
            style = MaterialTheme.typography.labelSmall,
            color = accentColor,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(modifier = Modifier.height(6.dp))
        when (message.type) {
            MessageType.IMAGE -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (!message.mediaUri.isNullOrBlank()) {
                        AsyncImage(
                            model = message.mediaUri,
                            contentDescription = message.mediaName ?: "Photo preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                    } else {
                        Icon(Icons.Rounded.Image, null, tint = accentColor, modifier = Modifier.size(30.dp))
                    }
                    Text(
                        text = message.mediaName ?: "Photo",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            MessageType.VIDEO -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = accentColor, modifier = Modifier.size(22.dp))
                    Text(
                        text = message.mediaName ?: "Video",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            MessageType.FILE -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.InsertDriveFile,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = message.mediaName ?: "File",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            MessageType.VOICE -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Rounded.Mic, null, tint = accentColor, modifier = Modifier.size(20.dp))
                    Text(
                        text = "Voice note • ${com.example.util.MediaHelper.formatDuration(message.audioDurationSec)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                }
            }

            else -> {
                Text(
                    text = message.textContent,
                    style = if (message.isJumboEmoji) {
                        MaterialTheme.typography.headlineLarge
                    } else {
                        MaterialTheme.typography.bodyMedium
                    },
                    color = TextPrimary,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
fun FullEmojiPickerDialog(
    currentReaction: String,
    accentColor: Color,
    title: String = "Choose Reaction",
    onDismiss: () -> Unit,
    onPickEmoji: (String) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xA6030408))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(GlassSurface)
                    .border(0.8.dp, GlassHairline, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .navigationBarsPadding()
                    .clickable(enabled = false, onClick = {})
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close emoji picker", tint = TextSecondary)
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 48.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(FullReactionEmojis) { emoji ->
                        val selected = emoji == currentReaction
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) accentColor.copy(alpha = 0.25f) else Color.Transparent)
                                .border(
                                    width = if (selected) 1.dp else 0.dp,
                                    color = if (selected) accentColor else Color.Transparent,
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .clickable { onPickEmoji(emoji) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(text = emoji, fontSize = 26.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ForwardMessageDialog(
    chats: List<ChatThreadEntity>,
    accentColor: Color,
    onDismiss: () -> Unit,
    onSelectChat: (String) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        GlassCard(
            shape = RoundedCornerShape(24.dp),
            borderColor = GlassHairline,
            contentPadding = PaddingValues(18.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Forward to…",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close forward dialog", tint = TextSecondary)
                }
            }
            if (chats.isEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "No chats available to forward to.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(chats, key = { it.chatId }) { target ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0x12FFFFFF))
                                .border(0.6.dp, GlassHairline, RoundedCornerShape(16.dp))
                                .clickable { onSelectChat(target.chatId) }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .testTag("forward_target_${target.chatId}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            MonogramAvatar(
                                name = target.peerName,
                                avatarUri = target.peerAvatarUri,
                                size = 40.dp,
                                accentColor = accentColor,
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = target.peerName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "Tap to forward",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextTertiary,
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Forward,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AlbumGalleryDialog(
    photos: List<MessageEntity>,
    accentColor: Color,
    onDismiss: () -> Unit,
    onOpenPhotoAt: (Int) -> Unit,
    onSaveAll: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF507090F))
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xB8090C14))
                    .border(0.5.dp, GlassHairline)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("album_gallery_close"),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close album gallery", tint = TextPrimary)
                }
                Text(
                    text = "${photos.size} Photos",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = onSaveAll,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accentColor,
                        contentColor = ObsidianBg,
                    ),
                    modifier = Modifier.testTag("album_save_all_button"),
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save All", fontWeight = FontWeight.SemiBold)
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(photos, key = { _, msg -> msg.messageId }) { idx, msg ->
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF101520))
                            .border(0.6.dp, GlassHairline, RoundedCornerShape(12.dp))
                            .clickable(enabled = !msg.mediaUri.isNullOrBlank()) {
                                onOpenPhotoAt(idx)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!msg.mediaUri.isNullOrBlank()) {
                            AsyncImage(
                                model = msg.mediaUri,
                                contentDescription = msg.mediaName ?: "Photo ${idx + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = null,
                                tint = TextTertiary,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SwipeablePhotoViewerDialog(
    photos: List<MessageEntity>,
    initialIndex: Int,
    accentColor: Color,
    onDismiss: () -> Unit,
    onDownloadOne: (MessageEntity) -> Unit,
    onDownloadAll: () -> Unit,
    onOpenExternal: (MessageEntity) -> Unit,
) {
    val safeInitial = initialIndex.coerceIn(0, (photos.size - 1).coerceAtLeast(0))
    val pagerState = rememberPagerState(initialPage = safeInitial) { photos.size }
    var currentPageZoomed by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState.currentPage) {
        currentPageZoomed = false
    }

    val currentMsg = photos.getOrNull(pagerState.currentPage) ?: return

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF805070B)),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = !currentPageZoomed,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val item = photos[page]
                val uri = item.mediaUri
                var scale by remember(page) { mutableFloatStateOf(1f) }
                var offset by remember(page) { mutableStateOf(Offset.Zero) }

                LaunchedEffect(scale, pagerState.currentPage) {
                    if (page == pagerState.currentPage) {
                        currentPageZoomed = scale > 1.05f
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(page) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.05f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (!uri.isNullOrBlank()) {
                        AsyncImage(
                            model = uri,
                            contentDescription = item.mediaName ?: "Photo ${page + 1}",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .then(
                                    if (scale > 1.05f) {
                                        Modifier.pointerInput(page, true) {
                                            detectTransformGestures { _, pan, zoom, _ ->
                                                val newScale = (scale * zoom).coerceIn(1f, 4f)
                                                scale = newScale
                                                offset = if (newScale > 1.05f) {
                                                    Offset(offset.x + pan.x, offset.y + pan.y)
                                                } else {
                                                    Offset.Zero
                                                }
                                            }
                                        }
                                    } else {
                                        Modifier
                                    },
                                )
                                .graphicsLayer(
                                    scaleX = scale,
                                    scaleY = scale,
                                    translationX = offset.x,
                                    translationY = offset.y,
                                ),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(56.dp),
                        )
                    }
                }
            }

            // Top overlay bar (always crisp white on dark cinema backdrop)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color(0xC2070A10))
                    .statusBarsPadding()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("photo_viewer_close"),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close photo viewer", tint = Color.White)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentMsg.mediaName ?: "Photo",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (photos.size > 1) {
                        Text(
                            text = "${pagerState.currentPage + 1} / ${photos.size} • Swipe to browse",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFCBD5E1),
                        )
                    }
                }
                if (photos.size > 1) {
                    TextButton(
                        onClick = onDownloadAll,
                        modifier = Modifier.testTag("photo_viewer_save_all"),
                    ) {
                        Text("Save All", color = accentColor, fontWeight = FontWeight.SemiBold)
                    }
                }
                IconButton(
                    onClick = { onOpenExternal(currentMsg) },
                    modifier = Modifier.testTag("photo_viewer_open_external"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open photo", tint = Color.White)
                }
                IconButton(
                    onClick = { onDownloadOne(currentMsg) },
                    modifier = Modifier.testTag("photo_viewer_download"),
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = "Save this photo", tint = accentColor)
                }
            }
        }
    }
}
