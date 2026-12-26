package com.example.ui.screens

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.MessageMeta
import com.example.data.RequestStatus
import com.example.data.db.ChatThreadEntity
import com.example.data.db.DeliveryState
import com.example.data.db.MessageEntity
import com.example.data.db.MessageType
import com.example.p2p.EnvironmentMonitor
import com.example.p2p.TransferProgress
import com.example.ui.components.GlassCard
import com.example.ui.components.MonogramAvatar
import com.example.ui.components.ObsidianGlassBackground
import com.example.ui.components.StatusPill
import com.example.ui.theme.ChatThemePalette
import com.example.ui.theme.ChatThemes
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusReady
import com.example.ui.theme.StatusWarning
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.util.AlreadySavedException
import com.example.util.EmojiUtils
import com.example.util.MediaHelper
import com.example.util.VoiceNotePlayer
import com.example.util.VoiceNoteRecorder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private sealed class ChatListItem {
    abstract val key: String

    data class SingleMessage(val message: MessageEntity) : ChatListItem() {
        override val key: String = "msg_${message.messageId}"
    }

    data class PhotoAlbum(val albumId: String, val photos: List<MessageEntity>) : ChatListItem() {
        override val key: String = "alb_${albumId}_${photos.first().messageId}"
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ChatScreen(
    chat: ChatThreadEntity,
    messages: List<MessageEntity>,
    isUnlocked: Boolean,
    isPeerConnected: Boolean,
    isPeerConnecting: Boolean,
    isPeerTyping: Boolean = false,
    peerActivity: String? = null,
    messageMeta: Map<String, MessageMeta> = emptyMap(),
    chatsForForward: List<ChatThreadEntity> = emptyList(),
    localNodeId: String = "",
    transferProgress: Map<String, TransferProgress> = emptyMap(),
    approvalStatus: RequestStatus? = null,
    wallpaperUri: String? = null,
    wallpaperBlurDp: Float = 0f,
    peerTransport: String? = null,
    quickLikeEmoji: String = "👍",
    isPeerBlocked: Boolean = false,
    onToggleBlock: () -> Unit = {},
    onPickWallpaper: (Uri) -> Unit = {},
    onWallpaperBlurChange: (Float) -> Unit = {},
    onClearWallpaper: () -> Unit = {},
    onSetQuickLikeEmoji: (String) -> Unit = {},
    onAcceptRequest: () -> Unit = {},
    onRejectRequest: () -> Unit = {},
    onSendRequest: () -> Unit = {},
    onComposerTextChanged: (String) -> Unit = {},
    onRecordingChanged: (Boolean) -> Unit = {},
    onConnectPeer: () -> Unit,
    onDisconnectPeer: () -> Unit,
    onBack: () -> Unit,
    onVerifyPin: (String) -> Boolean,
    onBiometricUnlocked: () -> Unit,
    onSendText: (String) -> Unit,
    onSendTextWithReply: (String, MessageEntity?) -> Unit = { txt, _ -> onSendText(txt) },
    onSendImage: (Uri) -> Unit,
    onSendFile: (Uri) -> Unit,
    onSendMediaBatch: (List<Uri>, MessageEntity?) -> Unit = { uris, _ -> uris.forEach(onSendImage) },
    onSendFilesBatch: (List<Uri>, MessageEntity?) -> Unit = { uris, _ -> uris.forEach(onSendFile) },
    onSendVoiceNote: (String, String, Int) -> Unit,
    onSendVoiceNoteWithReply: (String, String, Int, MessageEntity?) -> Unit = { u, n, d, _ -> onSendVoiceNote(u, n, d) },
    onToggleReaction: (messageId: String, emoji: String) -> Unit = { _, _ -> },
    onForwardMessage: (targetChatId: String, message: MessageEntity) -> Unit = { _, _ -> },
    onStartCall: (isVideo: Boolean) -> Unit,
    onSelectTheme: (String) -> Unit,
    onEnableLock: (pin: String, biometric: Boolean) -> Unit,
    onDisableLock: () -> Unit,
    onDeleteChat: () -> Unit,
    onNotify: (String) -> Unit,
) {
    BackHandler(onBack = onBack)

    val palette = ChatThemes.byId(chat.themeId)

    if (chat.lockEnabled && !isUnlocked) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            ChatLockOverlay(
                chatName = chat.peerName,
                palette = palette,
                biometricEnabled = chat.biometricEnabled,
                onVerifyPin = onVerifyPin,
                onBiometricSuccess = onBiometricUnlocked,
                onBack = onBack,
            )
        }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    var composerText by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    var showAttachBar by remember { mutableStateOf(false) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var showLockDialog by remember { mutableStateOf(false) }
    var showSafetyDialog by remember { mutableStateOf(false) }
    var showQuickEmojiPicker by remember { mutableStateOf(false) }

    var replyTarget by remember { mutableStateOf<MessageEntity?>(null) }
    var actionTargetMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var fullEmojiTargetMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var forwardTargetMessage by remember { mutableStateOf<MessageEntity?>(null) }
    var albumGalleryPhotos by remember { mutableStateOf<List<MessageEntity>?>(null) }
    var viewerState by remember { mutableStateOf<Pair<List<MessageEntity>, Int>?>(null) }

    val voiceRecorder = remember { VoiceNoteRecorder(context) }
    val voicePlayer = remember { VoiceNotePlayer() }
    var isRecording by remember { mutableStateOf(false) }
    var playingMessageId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            while (isRecording) {
                onRecordingChanged(true)
                delay(4_000L)
            }
        } else {
            onRecordingChanged(false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            onRecordingChanged(false)
            voiceRecorder.stopAndDiscard()
            voicePlayer.stop()
        }
    }

    val mediaBatchPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onSendMediaBatch(uris, replyTarget)
            replyTarget = null
            showAttachBar = false
        }
    }

    val fileBatchPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            onSendFilesBatch(uris, replyTarget)
            replyTarget = null
            showAttachBar = false
        }
    }

    val wallpaperPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onPickWallpaper(uri)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            voiceRecorder.start()
                .onSuccess { isRecording = true }
                .onFailure { onNotify("Microphone unavailable on this device.") }
        } else {
            onNotify("Microphone permission is required for voice notes.")
        }
    }

    // Group consecutive album photos into a single WhatsApp/Messenger collage item
    val chatItems = remember(messages, messageMeta) {
        val result = ArrayList<ChatListItem>(messages.size)
        var i = 0
        while (i < messages.size) {
            val msg = messages[i]
            val meta = messageMeta[msg.messageId]
            if (msg.type == MessageType.IMAGE && meta != null && meta.albumId.isNotBlank()) {
                val albumId = meta.albumId
                val group = mutableListOf(msg)
                var j = i + 1
                while (j < messages.size) {
                    val next = messages[j]
                    val nextMeta = messageMeta[next.messageId]
                    if (next.type == MessageType.IMAGE &&
                        nextMeta?.albumId == albumId &&
                        next.isOutgoing == msg.isOutgoing
                    ) {
                        group.add(next)
                        j++
                    } else {
                        break
                    }
                }
                if (group.size >= 2) {
                    group.sortBy { messageMeta[it.messageId]?.albumIndex ?: 0 }
                    result.add(ChatListItem.PhotoAlbum(albumId = albumId, photos = group))
                } else {
                    result.add(ChatListItem.SingleMessage(msg))
                }
                i = j
            } else {
                result.add(ChatListItem.SingleMessage(msg))
                i++
            }
        }
        result
    }

    val itemIndexByMessageId = remember(chatItems) {
        val map = HashMap<String, Int>()
        chatItems.forEachIndexed { idx, item ->
            when (item) {
                is ChatListItem.SingleMessage -> map[item.message.messageId] = idx
                is ChatListItem.PhotoAlbum -> item.photos.forEach { map[it.messageId] = idx }
            }
        }
        map
    }

    LaunchedEffect(chatItems.size) {
        if (chatItems.isNotEmpty()) {
            listState.animateScrollToItem(chatItems.lastIndex)
        }
    }

    val haptic = LocalHapticFeedback.current
    val emojiPreview = remember(composerText) { EmojiUtils.analyze(composerText) }
    val isApproved = approvalStatus == RequestStatus.ACCEPTED
    val canCall = isPeerConnected && isApproved && !isPeerBlocked
    val isPeerRecording = peerActivity == "RECORDING"
    val isPeerTypingNow = peerActivity == "TYPING" || (peerActivity == null && isPeerTyping)

    val scrollToMessage: (String) -> Unit = { targetId ->
        val idx = itemIndexByMessageId[targetId]
        if (idx != null) {
            scope.launch { listState.animateScrollToItem(idx) }
        }
    }

    val allChatPhotos = remember(messages) {
        messages.filter { it.type == MessageType.IMAGE && !it.mediaUri.isNullOrBlank() }
    }

    val openPhotoInViewer: (MessageEntity) -> Unit = { target ->
        val list = if (allChatPhotos.size >= 2) allChatPhotos else listOf(target)
        val idx = list.indexOfFirst { it.messageId == target.messageId }.coerceAtLeast(0)
        viewerState = Pair(list, idx)
    }

    val saveAllPhotos: (List<MessageEntity>) -> Unit = { photos ->
        var saved = 0
        var alreadySaved = 0
        photos.forEach { photo ->
            val uri = photo.mediaUri
            if (!uri.isNullOrBlank()) {
                val res = MediaHelper.saveImageToGallery(
                    context = context,
                    uriString = uri,
                    displayName = photo.mediaName ?: "photo_${photo.messageId.take(6)}.jpg",
                    messageId = photo.messageId,
                )
                if (res.isSuccess) {
                    saved++
                } else if (res.exceptionOrNull() is AlreadySavedException) {
                    alreadySaved++
                }
            }
        }
        val toastText = when {
            saved > 0 && alreadySaved > 0 -> "Saved $saved new photo(s) ($alreadySaved already saved)."
            saved > 0 -> "Saved $saved photo(s) to Pictures/OF Chat."
            alreadySaved > 0 -> "Already saved — these photos can only be saved once."
            else -> "No photos ready to save yet."
        }
        onNotify(toastText)
    }

    LaunchedEffect(isApproved) {
        if (!isApproved) showAttachBar = false
    }

    ObsidianGlassBackground(
        baseColor = palette.backgroundBase,
        glowColor = palette.ambientGlow,
    ) {
        if (!wallpaperUri.isNullOrBlank()) {
            val blurClamped = wallpaperBlurDp.coerceIn(0f, 25f)
            val wallpaperModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurClamped > 0.2f) {
                Modifier
                    .fillMaxSize()
                    .blur(radius = blurClamped.dp, edgeTreatment = BlurredEdgeTreatment.Rectangle)
            } else {
                Modifier.fillMaxSize()
            }
            AsyncImage(
                model = wallpaperUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = wallpaperModifier,
            )
            // Adaptive scrim keeps chat text crisp; adds soft frosted veil on API 24-30 where native blur is unavailable
            val scrimAlpha = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S && blurClamped > 0.2f) {
                (0.56f + (blurClamped / 25f) * 0.26f).coerceIn(0.56f, 0.84f)
            } else {
                0.56f
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.backgroundBase.copy(alpha = scrimAlpha)),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding(),
        ) {
            // Top glass bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.backgroundBase.copy(alpha = 0.72f))
                    .border(0.5.dp, GlassHairline)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("chat_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = TextPrimary,
                    )
                }

                MonogramAvatar(
                    name = chat.peerName,
                    avatarUri = chat.peerAvatarUri,
                    size = 38.dp,
                    accentColor = palette.accent,
                )
                Spacer(modifier = Modifier.width(10.dp))

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { showSafetyDialog = true },
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = chat.peerName,
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (chat.lockEnabled) {
                            Spacer(modifier = Modifier.width(5.dp))
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = stringResource(R.string.cd_lock_badge),
                                tint = StatusWarning,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                    }
                    val subtitle = when {
                        approvalStatus == RequestStatus.REJECTED -> "Request rejected"
                        approvalStatus == RequestStatus.PENDING_INCOMING -> "Connection request — accept to chat"
                        approvalStatus == RequestStatus.PENDING_OUTGOING -> "Pending approval…"
                        isPeerConnected && isPeerRecording -> "Recording voice…"
                        isPeerConnected && isPeerTypingNow -> "Typing…"
                        isPeerConnected && isApproved ->
                            if (peerTransport == "LAN") "Accepted • Same Wi-Fi (Router) • E2EE"
                            else "Accepted • Direct Wi-Fi P2P • E2EE"
                        isPeerConnected -> "Connected • Approval required"
                        isPeerConnecting -> "Connecting…"
                        else -> "Disconnected"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            approvalStatus == RequestStatus.REJECTED -> StatusDanger
                            approvalStatus == RequestStatus.PENDING_INCOMING ||
                                approvalStatus == RequestStatus.PENDING_OUTGOING -> StatusWarning
                            isPeerConnected && (isPeerRecording || isPeerTypingNow) -> palette.accent
                            isPeerConnected && isApproved -> StatusReady
                            isPeerConnecting -> StatusWarning
                            else -> StatusDanger
                        },
                        fontWeight = if (isPeerConnected && (isPeerRecording || isPeerTypingNow)) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(
                    onClick = { onStartCall(false) },
                    enabled = canCall,
                    modifier = Modifier.testTag("chat_audio_call_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Call,
                        contentDescription = stringResource(R.string.cd_audio_call),
                        tint = if (canCall) TextPrimary else TextTertiary,
                        modifier = Modifier.size(21.dp),
                    )
                }

                IconButton(
                    onClick = { onStartCall(true) },
                    enabled = canCall,
                    modifier = Modifier.testTag("chat_video_call_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Videocam,
                        contentDescription = stringResource(R.string.cd_video_call),
                        tint = if (canCall) TextPrimary else TextTertiary,
                        modifier = Modifier.size(22.dp),
                    )
                }

                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier.testTag("chat_options_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.cd_chat_menu),
                            tint = TextPrimary,
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        containerColor = GlassSurface,
                    ) {
                        DropdownMenuItem(
                            text = { Text("Chat Theme", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.Palette, null, tint = palette.accent) },
                            onClick = {
                                showMenu = false
                                showThemeSheet = true
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (chat.lockEnabled) "Manage Lock" else "Lock Chat (PIN / Bio)",
                                    color = TextPrimary,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (chat.lockEnabled) Icons.Rounded.LockOpen else Icons.Rounded.Lock,
                                    null,
                                    tint = StatusWarning,
                                )
                            },
                            onClick = {
                                showMenu = false
                                showLockDialog = true
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Safety Number & E2EE", color = TextPrimary) },
                            leadingIcon = { Icon(Icons.Rounded.Shield, null, tint = StatusReady) },
                            onClick = {
                                showMenu = false
                                showSafetyDialog = true
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (isPeerConnected || isPeerConnecting) "Disconnect" else "Reconnect",
                                    color = if (isPeerConnected || isPeerConnecting) StatusWarning else StatusReady,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (isPeerConnected || isPeerConnecting) Icons.Rounded.LinkOff else Icons.Rounded.Wifi,
                                    null,
                                    tint = if (isPeerConnected || isPeerConnecting) StatusWarning else StatusReady,
                                )
                            },
                            onClick = {
                                showMenu = false
                                if (isPeerConnected || isPeerConnecting) onDisconnectPeer() else onConnectPeer()
                            },
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (isPeerBlocked) "Unblock ${chat.peerName}" else "Block ${chat.peerName}",
                                    color = if (isPeerBlocked) StatusReady else StatusWarning,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Rounded.Block,
                                    null,
                                    tint = if (isPeerBlocked) StatusReady else StatusWarning,
                                )
                            },
                            onClick = {
                                showMenu = false
                                onToggleBlock()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Delete Chat", color = StatusDanger) },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = StatusDanger) },
                            onClick = {
                                showMenu = false
                                onDeleteChat()
                            },
                        )
                    }
                }
            }

            AnimatedVisibility(visible = isPeerBlocked) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StatusDanger.copy(alpha = 0.16f))
                        .border(0.5.dp, StatusDanger.copy(alpha = 0.35f))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                        .testTag("chat_blocked_banner"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Block,
                        contentDescription = null,
                        tint = StatusDanger,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "You blocked ${chat.peerName}. Incoming messages and calls are muted.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onToggleBlock,
                        modifier = Modifier.testTag("chat_unblock_button"),
                    ) {
                        Text("Unblock", color = StatusReady, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // In-chat Connection banner: Connected shows compact manual Disconnect bar? No, keep it in menu or compact chip;
            // Disconnected / Connecting shows prominent action banner with Reconnect / Disconnect!
            AnimatedVisibility(visible = !isPeerConnected) {
                val bannerTint = if (isPeerConnecting) StatusWarning else StatusDanger
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(bannerTint.copy(alpha = 0.14f))
                        .border(0.5.dp, bannerTint.copy(alpha = 0.35f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isPeerConnecting) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = StatusWarning,
                            modifier = Modifier.size(18.dp),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.WifiOff,
                            contentDescription = null,
                            tint = StatusDanger,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (isPeerConnecting) "Connecting…" else "Disconnected",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = if (isPeerConnecting) {
                                "কানেক্ট হচ্ছে…"
                            } else {
                                "ডিসকানেক্টেড • রিকানেক্ট করতে চাপুন"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    if (isPeerConnecting) {
                        TextButton(
                            onClick = onDisconnectPeer,
                            modifier = Modifier.testTag("chat_disconnect_peer_button"),
                        ) {
                            Text("Cancel", color = StatusWarning, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Button(
                            onClick = onConnectPeer,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = StatusReady,
                                contentColor = ObsidianBg,
                            ),
                            modifier = Modifier.testTag("chat_connect_peer_button"),
                        ) {
                            Icon(Icons.Rounded.Wifi, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reconnect", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            AnimatedVisibility(visible = isPeerConnected && isApproved) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StatusReady.copy(alpha = 0.08f))
                        .border(0.5.dp, StatusReady.copy(alpha = 0.22f))
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Wifi,
                        contentDescription = null,
                        tint = StatusReady,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Accepted • Connected directly",
                        style = MaterialTheme.typography.labelSmall,
                        color = StatusReady,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = onDisconnectPeer,
                        modifier = Modifier.testTag("chat_manual_disconnect_button"),
                    ) {
                        Icon(Icons.Rounded.LinkOff, null, tint = StatusWarning, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Disconnect", color = StatusWarning, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Approval Gate Banner (blocks chat/calls until Accepted)
            AnimatedVisibility(visible = !isApproved) {
                val bannerTint = when (approvalStatus) {
                    RequestStatus.REJECTED -> StatusDanger
                    RequestStatus.PENDING_INCOMING, RequestStatus.PENDING_OUTGOING -> StatusWarning
                    else -> palette.accent
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(bannerTint.copy(alpha = 0.14f))
                        .border(0.5.dp, bannerTint.copy(alpha = 0.35f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (approvalStatus == RequestStatus.PENDING_OUTGOING) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = StatusWarning,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = when (approvalStatus) {
                                    RequestStatus.PENDING_INCOMING -> "Connection Request"
                                    RequestStatus.PENDING_OUTGOING -> "Pending Approval"
                                    RequestStatus.REJECTED -> "Request Rejected"
                                    else -> "Approval Required"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                            )
                            Text(
                                text = when (approvalStatus) {
                                    RequestStatus.PENDING_INCOMING -> "${chat.peerName} wants to chat. Accept to unlock messages."
                                    RequestStatus.PENDING_OUTGOING -> "অ্যাকসেপ্ট না করা পর্যন্ত মেসেজ বা কল করা যাবে না"
                                    RequestStatus.REJECTED -> "রিকোয়েস্ট রিজেক্ট করা হয়েছে — নতুন করে রিকোয়েস্ট পাঠান"
                                    else -> "Send a connection request to start chatting."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                            )
                        }
                        if (approvalStatus == RequestStatus.REJECTED || approvalStatus == null) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Button(
                                onClick = onSendRequest,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.accent,
                                    contentColor = ObsidianBg,
                                ),
                                modifier = Modifier.testTag("chat_send_request_button"),
                            ) {
                                Text(
                                    text = if (approvalStatus == RequestStatus.REJECTED) "Send Again" else "Send Request",
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }

                    if (approvalStatus == RequestStatus.PENDING_INCOMING) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            TextButton(
                                onClick = onRejectRequest,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("chat_reject_request_button"),
                            ) {
                                Text("Reject", color = StatusDanger, fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = onAcceptRequest,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = StatusReady,
                                    contentColor = ObsidianBg,
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("chat_accept_request_button"),
                            ) {
                                Text("Accept", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // Messages list — zero blur inside items for locked 60/120fps scrolling
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(items = chatItems, key = { it.key }) { item ->
                    when (item) {
                        is ChatListItem.PhotoAlbum -> {
                            val firstMeta = messageMeta[item.photos.first().messageId]
                            SwipeToReplyContainer(
                                isOutgoing = item.photos.first().isOutgoing,
                                enabled = isApproved,
                                accentColor = palette.accent,
                                onSwipeReply = { replyTarget = item.photos.first() },
                            ) {
                                PhotoAlbumCard(
                                    photos = item.photos,
                                    firstMeta = firstMeta,
                                    messageMeta = messageMeta,
                                    transferProgress = transferProgress,
                                    palette = palette,
                                    localNodeId = localNodeId,
                                    onOpenPhotoAt = { idx ->
                                        val clicked = item.photos.getOrNull(idx)
                                        if (clicked != null) openPhotoInViewer(clicked)
                                    },
                                    onOpenGallery = { albumGalleryPhotos = item.photos },
                                    onLongPressPhoto = { photo -> actionTargetMessage = photo },
                                    onTapReplyQuote = scrollToMessage,
                                    onToggleReaction = { msgId, emoji -> onToggleReaction(msgId, emoji) },
                                )
                            }
                        }

                        is ChatListItem.SingleMessage -> {
                            val msg = item.message
                            val meta = messageMeta[msg.messageId]
                            val canSwipe = isApproved && msg.type != MessageType.SYSTEM
                            SwipeToReplyContainer(
                                isOutgoing = msg.isOutgoing,
                                enabled = canSwipe,
                                accentColor = palette.accent,
                                onSwipeReply = { replyTarget = msg },
                            ) {
                                MessageBubbleRow(
                                    message = msg,
                                    meta = meta,
                                    progress = transferProgress[msg.messageId],
                                    palette = palette,
                                    localNodeId = localNodeId,
                                    isPlayingVoice = playingMessageId == msg.messageId,
                                    onLongPress = {
                                        if (msg.type != MessageType.SYSTEM) {
                                            actionTargetMessage = msg
                                        }
                                    },
                                    onTapReplyQuote = scrollToMessage,
                                    onToggleReaction = { emoji -> onToggleReaction(msg.messageId, emoji) },
                                    onOpenPhoto = { openPhotoInViewer(msg) },
                                    onDownloadPhoto = {
                                        val uri = msg.mediaUri ?: return@MessageBubbleRow
                                        val res = MediaHelper.saveMediaToPublic(
                                            context = context,
                                            messageType = msg.type,
                                            uriString = uri,
                                            displayName = msg.mediaName ?: "photo_${msg.messageId.take(6)}.jpg",
                                            messageId = msg.messageId,
                                        )
                                        onNotify(
                                            res.getOrElse { err ->
                                                if (err is AlreadySavedException) err.message.orEmpty()
                                                else "Could not save media: ${err.message ?: "error"}"
                                            },
                                        )
                                    },
                                    onOpenFile = {
                                        val uri = msg.mediaUri ?: return@MessageBubbleRow
                                        val res = MediaHelper.openFileWithSystem(context, uri, msg.mediaName)
                                        res.onFailure {
                                            onNotify("No app found to open this file. Tap Download to save it.")
                                        }
                                    },
                                    onDownloadFile = {
                                        val uri = msg.mediaUri ?: return@MessageBubbleRow
                                        val res = MediaHelper.saveMediaToPublic(
                                            context = context,
                                            messageType = msg.type,
                                            uriString = uri,
                                            displayName = msg.mediaName ?: "file_${msg.messageId.take(6)}",
                                            messageId = msg.messageId,
                                        )
                                        onNotify(
                                            res.getOrElse { err ->
                                                if (err is AlreadySavedException) err.message.orEmpty()
                                                else "Could not save file: ${err.message ?: "error"}"
                                            },
                                        )
                                    },
                                    onTogglePlayVoice = {
                                        val uri = msg.mediaUri ?: return@MessageBubbleRow
                                        val nowPlaying = voicePlayer.toggle(msg.messageId, uri) {
                                            playingMessageId = null
                                        }
                                        playingMessageId = if (nowPlaying) msg.messageId else null
                                    },
                                )
                            }
                        }
                    }
                }
                if (isPeerConnected && (isPeerRecording || isPeerTypingNow)) {
                    item(key = "activity_indicator") {
                        ActivityIndicatorBubble(palette = palette, isRecording = isPeerRecording)
                    }
                }
            }

            // Expandable Attach Bar (Photos/Videos, Files, Theme)
            AnimatedVisibility(visible = showAttachBar) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.backgroundBase.copy(alpha = 0.92f))
                        .border(0.5.dp, GlassHairline)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    AttachChip(
                        icon = Icons.Rounded.Image,
                        label = "Photos/Videos",
                        tint = palette.accent,
                        onClick = {
                            mediaBatchPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo),
                            )
                        },
                    )
                    AttachChip(
                        icon = Icons.AutoMirrored.Rounded.InsertDriveFile,
                        label = "Files",
                        tint = palette.accent,
                        onClick = { fileBatchPicker.launch(arrayOf("*/*")) },
                    )
                    AttachChip(
                        icon = Icons.Rounded.Palette,
                        label = "Theme",
                        tint = palette.accent,
                        onClick = {
                            showAttachBar = false
                            showThemeSheet = true
                        },
                    )
                }
            }

            // Subtle jumbo emoji live hint when user types 1-5 vs >5 emojis
            if (emojiPreview.count > 0) {
                Text(
                    text = if (emojiPreview.isJumbo) {
                        "Jumbo emoji (${emojiPreview.count}/5)"
                    } else {
                        "Standard text (${emojiPreview.count} emojis — jumbo applies to 1–5)"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (emojiPreview.isJumbo) palette.accent else TextTertiary,
                    modifier = Modifier.padding(start = 18.dp, bottom = 4.dp),
                )
            }

            // Reply quote preview bar above composer
            AnimatedVisibility(visible = replyTarget != null) {
                replyTarget?.let { target ->
                    val senderLabel = if (target.isOutgoing) "You" else chat.peerName
                    val previewText = when (target.type) {
                        MessageType.IMAGE -> "Photo"
                        MessageType.VIDEO -> "Video"
                        MessageType.VOICE -> "Voice note"
                        MessageType.FILE -> target.mediaName ?: "File"
                        else -> target.textContent
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.backgroundBase.copy(alpha = 0.94f))
                            .border(0.5.dp, GlassHairline)
                            .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                            .testTag("reply_preview_bar"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .height(34.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(palette.accent),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Replying to $senderLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.accent,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = previewText,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(
                            onClick = { replyTarget = null },
                            modifier = Modifier.testTag("reply_preview_close"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Cancel reply",
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Composer bar (locked until connection request is Accepted)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(palette.backgroundBase.copy(alpha = 0.86f))
                    .border(0.5.dp, GlassHairline)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                IconButton(
                    onClick = { showAttachBar = !showAttachBar },
                    enabled = isApproved,
                    modifier = Modifier.testTag("chat_attach_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = stringResource(R.string.cd_attach),
                        tint = if (isApproved) palette.accent else TextTertiary,
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color(0x16FFFFFF))
                        .border(0.7.dp, GlassHairline, RoundedCornerShape(22.dp))
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    if (!isApproved) {
                        Text(
                            text = when (approvalStatus) {
                                RequestStatus.REJECTED -> "Request rejected — messaging locked"
                                RequestStatus.PENDING_INCOMING -> "Accept request above to reply"
                                else -> "Waiting for approval…"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else if (isRecording) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = StatusDanger,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Recording voice note… tap stop to send",
                                style = MaterialTheme.typography.bodyMedium,
                                color = StatusDanger,
                            )
                        }
                    } else {
                        if (composerText.isEmpty()) {
                            Text(
                                text = "Encrypted message…",
                                style = MaterialTheme.typography.bodyLarge,
                                color = TextTertiary,
                            )
                        }
                        BasicTextField(
                            value = composerText,
                            onValueChange = {
                                composerText = it
                                onComposerTextChanged(it)
                            },
                            enabled = isApproved,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(color = TextPrimary),
                            cursorBrush = SolidColor(palette.accent),
                            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                            maxLines = 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("chat_message_input"),
                        )
                    }
                }

                Spacer(modifier = Modifier.width(6.dp))

                if (composerText.isNotBlank() && !isRecording && isApproved) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(palette.accent)
                            .clickable {
                                val text = composerText
                                composerText = ""
                                onComposerTextChanged("")
                                onSendTextWithReply(text, replyTarget)
                                replyTarget = null
                            }
                            .testTag("chat_send_button"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = stringResource(R.string.cd_send),
                            tint = ObsidianBg,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Mic button positioned slightly inward beside the input field
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        !isApproved -> Color(0x0DFFFFFF)
                                        isRecording -> StatusDanger
                                        else -> Color(0x1EFFFFFF)
                                    },
                                )
                                .border(0.7.dp, GlassHairline, CircleShape)
                                .clickable(enabled = isApproved) {
                                    if (isRecording) {
                                        isRecording = false
                                        val saved = voiceRecorder.stopAndSave()
                                        if (saved != null) {
                                            onSendVoiceNoteWithReply(
                                                saved.internalUri,
                                                saved.displayName,
                                                saved.sizeBytes.toInt().coerceAtLeast(1),
                                                replyTarget,
                                            )
                                            replyTarget = null
                                        } else {
                                            onNotify("Voice note was too short or failed to record.")
                                        }
                                    } else {
                                        if (EnvironmentMonitor.hasAudioPermission(context)) {
                                            voiceRecorder.start()
                                                .onSuccess { isRecording = true }
                                                .onFailure { onNotify("Microphone unavailable on this device.") }
                                        } else {
                                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    }
                                }
                                .testTag("chat_mic_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (isRecording) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                contentDescription = stringResource(
                                    if (isRecording) R.string.cd_stop_voice else R.string.cd_record_voice,
                                ),
                                tint = when {
                                    !isApproved -> TextTertiary
                                    isRecording -> ObsidianBg
                                    else -> TextPrimary
                                },
                                modifier = Modifier.size(21.dp),
                            )
                        }

                        // Customizable Quick Like emoji button at far right edge (long-press to change emoji)
                        val quickEnabled = isApproved && !isRecording
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    if (quickEnabled) palette.accent.copy(alpha = 0.22f) else Color(0x0DFFFFFF),
                                )
                                .border(
                                    width = 0.8.dp,
                                    color = if (quickEnabled) palette.accent.copy(alpha = 0.55f) else GlassHairline,
                                    shape = CircleShape,
                                )
                                .combinedClickable(
                                    enabled = quickEnabled,
                                    onClick = {
                                        onSendTextWithReply(quickLikeEmoji, replyTarget)
                                        replyTarget = null
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        showQuickEmojiPicker = true
                                    },
                                )
                                .testTag("chat_quick_like_button"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = quickLikeEmoji,
                                fontSize = 22.sp,
                                modifier = Modifier.alpha(if (quickEnabled) 1f else 0.4f),
                            )
                        }
                    }
                }
            }
        }
    }

    // Per-chat theme & custom wallpaper picker sheet
    if (showThemeSheet) {
        ModalBottomSheet(
            onDismissRequest = { showThemeSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = GlassSurface,
            contentColor = TextPrimary,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Chat Theme & Wallpaper", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Text(
                    "Stored independently for ${chat.peerName}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Spacer(modifier = Modifier.height(4.dp))

                // Custom Photo Wallpaper controls (auto-cropped/zoomed to prevent stretching)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(palette.accent.copy(alpha = 0.14f))
                        .border(0.8.dp, palette.accent.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                        .clickable {
                            wallpaperPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("pick_chat_wallpaper_button"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Image,
                        contentDescription = null,
                        tint = palette.accent,
                        modifier = Modifier.size(24.dp),
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (wallpaperUri.isNullOrBlank()) "Choose Photo Wallpaper" else "Change Photo Wallpaper",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                        )
                        Text(
                            text = "Zooms cleanly to fit with zero stretching",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                    if (!wallpaperUri.isNullOrBlank()) {
                        AsyncImage(
                            model = wallpaperUri,
                            contentDescription = "Current wallpaper",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(0.8.dp, GlassHairline, RoundedCornerShape(10.dp)),
                        )
                    }
                }

                if (!wallpaperUri.isNullOrBlank()) {
                    val blurPercent = ((wallpaperBlurDp.coerceIn(0f, 25f) / 25f) * 100f).roundToInt()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0x12FFFFFF))
                            .border(0.7.dp, GlassHairline, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Background Blur",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "$blurPercent%",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.accent,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Slider(
                            value = wallpaperBlurDp.coerceIn(0f, 25f),
                            onValueChange = onWallpaperBlurChange,
                            valueRange = 0f..25f,
                            colors = SliderDefaults.colors(
                                thumbColor = palette.accent,
                                activeTrackColor = palette.accent,
                                inactiveTrackColor = GlassHairline,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wallpaper_blur_slider"),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(StatusDanger.copy(alpha = 0.12f))
                            .border(0.7.dp, StatusDanger.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                            .clickable {
                                onClearWallpaper()
                                showThemeSheet = false
                            }
                            .padding(horizontal = 14.dp, vertical = 11.dp)
                            .testTag("remove_chat_wallpaper_button"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = StatusDanger,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Remove Wallpaper Photo",
                            style = MaterialTheme.typography.titleSmall,
                            color = StatusDanger,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "COLOR THEMES",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary,
                )

                ChatThemes.all.forEach { option ->
                    val selected = option.id == chat.themeId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (selected) option.accent.copy(alpha = 0.14f) else Color(0x0DFFFFFF))
                            .border(
                                width = if (selected) 1.dp else 0.6.dp,
                                color = if (selected) option.accent else GlassHairline,
                                shape = RoundedCornerShape(16.dp),
                            )
                            .clickable {
                                onSelectTheme(option.id)
                                showThemeSheet = false
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(option.swatch)
                                .border(1.dp, Color(0x44FFFFFF), CircleShape),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(option.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                            Text(option.subtitle, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                        }
                        if (selected) {
                            Icon(Icons.Rounded.Check, null, tint = option.accent)
                        }
                    }
                }
            }
        }
    }

    // Per-chat lock dialog
    if (showLockDialog) {
        ChatLockConfigDialog(
            isLocked = chat.lockEnabled,
            initialBiometric = chat.biometricEnabled,
            accentColor = palette.accent,
            onDismiss = { showLockDialog = false },
            onSave = { pin, bio ->
                onEnableLock(pin, bio)
                showLockDialog = false
            },
            onDisable = {
                onDisableLock()
                showLockDialog = false
            },
        )
    }

    // Safety number & relay privacy dialog
    if (showSafetyDialog) {
        AlertDialog(
            onDismissRequest = { showSafetyDialog = false },
            containerColor = GlassSurface,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
            title = { Text("End-to-End Encryption") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Messages are sealed with ECDH P-256 + AES-256-GCM before leaving your device.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    GlassCard(contentPadding = PaddingValues(12.dp)) {
                        Text(
                            "SAFETY NUMBER",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiary,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            chat.safetyNumber.ifBlank { "Local identity key ready" },
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.accent,
                        )
                    }
                    Text(
                        "OF Chat connects directly phone-to-phone over Wi-Fi Direct. Messages are end-to-end encrypted on your device before transmission.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showSafetyDialog = false }) {
                    Text("Done", color = palette.accent)
                }
            },
        )
    }

    // Long-press message action menu (5 quick emojis + '+' + Reply / Copy / Forward)
    actionTargetMessage?.let { target ->
        val currentEmoji = messageMeta[target.messageId]?.reactions?.get(localNodeId).orEmpty()
        MessageActionDialog(
            message = target,
            currentReaction = currentEmoji,
            accentColor = palette.accent,
            onDismiss = { actionTargetMessage = null },
            onReact = { emoji ->
                onToggleReaction(target.messageId, emoji)
                actionTargetMessage = null
            },
            onOpenFullEmojiPicker = {
                fullEmojiTargetMessage = target
                actionTargetMessage = null
            },
            onReply = {
                replyTarget = target
                actionTargetMessage = null
            },
            onCopy = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("OF Chat", target.textContent))
                onNotify("Copied to clipboard.")
                actionTargetMessage = null
            },
            onForward = {
                forwardTargetMessage = target
                actionTargetMessage = null
            },
        )
    }

    // Full categorized emoji grid reaction picker
    fullEmojiTargetMessage?.let { target ->
        val currentEmoji = messageMeta[target.messageId]?.reactions?.get(localNodeId).orEmpty()
        FullEmojiPickerDialog(
            currentReaction = currentEmoji,
            accentColor = palette.accent,
            onDismiss = { fullEmojiTargetMessage = null },
            onPickEmoji = { emoji ->
                onToggleReaction(target.messageId, emoji)
                fullEmojiTargetMessage = null
            },
        )
    }

    // Customizable Quick Like emoji picker (opened by long-pressing the far-right quick emoji button)
    if (showQuickEmojiPicker) {
        FullEmojiPickerDialog(
            currentReaction = quickLikeEmoji,
            accentColor = palette.accent,
            title = "Customize Quick Button",
            onDismiss = { showQuickEmojiPicker = false },
            onPickEmoji = { emoji ->
                onSetQuickLikeEmoji(emoji)
                showQuickEmojiPicker = false
            },
        )
    }

    // Forward message to another chat picker
    forwardTargetMessage?.let { target ->
        ForwardMessageDialog(
            chats = chatsForForward,
            accentColor = palette.accent,
            onDismiss = { forwardTargetMessage = null },
            onSelectChat = { targetChatId ->
                onForwardMessage(targetChatId, target)
                forwardTargetMessage = null
            },
        )
    }

    // Album Gallery Grid Dialog with Save All
    albumGalleryPhotos?.let { photos ->
        AlbumGalleryDialog(
            photos = photos,
            accentColor = palette.accent,
            onDismiss = { albumGalleryPhotos = null },
            onOpenPhotoAt = { idx ->
                val clicked = photos.getOrNull(idx)
                if (clicked != null) openPhotoInViewer(clicked) else viewerState = Pair(photos, idx)
            },
            onSaveAll = { saveAllPhotos(photos) },
        )
    }

    // Full-screen swipeable HorizontalPager Photo Viewer with zoom, Save One, Save All & Open External
    viewerState?.let { (photos, initialIdx) ->
        if (photos.isNotEmpty()) {
            SwipeablePhotoViewerDialog(
                photos = photos,
                initialIndex = initialIdx,
                accentColor = palette.accent,
                onDismiss = { viewerState = null },
                onDownloadOne = { photoMsg ->
                    val uri = photoMsg.mediaUri ?: return@SwipeablePhotoViewerDialog
                    val res = MediaHelper.saveImageToGallery(
                        context = context,
                        uriString = uri,
                        displayName = photoMsg.mediaName ?: "photo_${photoMsg.messageId.take(6)}.jpg",
                        messageId = photoMsg.messageId,
                    )
                    onNotify(
                        res.getOrElse { err ->
                            if (err is AlreadySavedException) err.message.orEmpty()
                            else "Could not save photo: ${err.message ?: "error"}"
                        },
                    )
                },
                onDownloadAll = { saveAllPhotos(photos) },
                onOpenExternal = { photoMsg ->
                    val uri = photoMsg.mediaUri ?: return@SwipeablePhotoViewerDialog
                    val res = MediaHelper.openFileWithSystem(context, uri, photoMsg.mediaName)
                    res.onFailure { onNotify("No external gallery app available.") }
                },
            )
        }
    }
}

@Composable
private fun SwipeToReplyContainer(
    isOutgoing: Boolean,
    enabled: Boolean,
    accentColor: Color,
    onSwipeReply: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        content()
        return
    }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val thresholdPx = remember(density) { with(density) { 62.dp.toPx() } }
    val maxDragPx = remember(density) { with(density) { 88.dp.toPx() } }
    val offsetX = remember { Animatable(0f) }
    var triggered by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(isOutgoing) {
                detectHorizontalDragGestures(
                    onDragStart = { triggered = false },
                    onDragEnd = {
                        if (triggered) onSwipeReply()
                        triggered = false
                        scope.launch {
                            offsetX.animateTo(0f, animationSpec = spring(stiffness = Spring.StiffnessMediumLow))
                        }
                    },
                    onDragCancel = {
                        triggered = false
                        scope.launch { offsetX.animateTo(0f, animationSpec = spring()) }
                    },
                    onHorizontalDrag = { change, dragAmount ->
                        val nextRaw = offsetX.value + dragAmount
                        val clamped = if (isOutgoing) {
                            nextRaw.coerceIn(-maxDragPx, 0f)
                        } else {
                            nextRaw.coerceIn(0f, maxDragPx)
                        }
                        if (clamped != offsetX.value) {
                            change.consume()
                            scope.launch { offsetX.snapTo(clamped) }
                            if (!triggered && abs(clamped) >= thresholdPx) {
                                triggered = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        }
                    },
                )
            },
    ) {
        val progress = (abs(offsetX.value) / thresholdPx).coerceIn(0f, 1f)
        if (progress > 0.08f) {
            Box(
                modifier = Modifier
                    .align(if (isOutgoing) Alignment.CenterEnd else Alignment.CenterStart)
                    .padding(horizontal = 10.dp)
                    .size(34.dp)
                    .alpha(progress)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = if (progress >= 1f) 0.28f else 0.14f))
                    .border(0.7.dp, accentColor.copy(alpha = 0.6f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.Reply,
                    contentDescription = "Reply",
                    tint = accentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) },
        ) {
            content()
        }
    }
}

@Composable
private fun ReplyQuoteSnippet(
    senderName: String,
    preview: String,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x28000000))
            .border(0.5.dp, Color(0x26FFFFFF), RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(2.5.dp)
                .height(26.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(accentColor),
        )
        Spacer(modifier = Modifier.width(7.dp))
        Column {
            Text(
                text = senderName.ifBlank { "Message" },
                style = MaterialTheme.typography.labelSmall,
                color = accentColor,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = preview,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ReactionPillsRow(
    reactions: Map<String, String>,
    localNodeId: String,
    accentColor: Color,
    onToggleReaction: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (reactions.isEmpty()) return
    val grouped = remember(reactions) {
        reactions.values.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }
    }
    val myReaction = reactions[localNodeId]
    Row(
        modifier = modifier.offset(y = (-6).dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        grouped.forEach { (emoji, count) ->
            val mine = myReaction == emoji
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (mine) accentColor.copy(alpha = 0.24f) else GlassSurface)
                    .border(
                        width = 0.8.dp,
                        color = if (mine) accentColor else GlassHairline,
                        shape = RoundedCornerShape(14.dp),
                    )
                    .clickable { onToggleReaction(emoji) }
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(text = emoji, fontSize = 13.sp)
                if (count > 1) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 11.sp,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoAlbumCard(
    photos: List<MessageEntity>,
    firstMeta: MessageMeta?,
    messageMeta: Map<String, MessageMeta>,
    transferProgress: Map<String, TransferProgress>,
    palette: ChatThemePalette,
    localNodeId: String,
    onOpenPhotoAt: (Int) -> Unit,
    onOpenGallery: () -> Unit,
    onLongPressPhoto: (MessageEntity) -> Unit,
    onTapReplyQuote: (String) -> Unit,
    onToggleReaction: (messageId: String, emoji: String) -> Unit,
) {
    val isOut = photos.first().isOutgoing
    val align = if (isOut) Alignment.End else Alignment.Start
    val allSeen = photos.all { it.deliveryState == DeliveryState.SEEN }
    val allDelivered = photos.all {
        it.deliveryState == DeliveryState.DELIVERED || it.deliveryState == DeliveryState.SEEN
    }
    val anyQueued = photos.any { it.deliveryState == DeliveryState.QUEUED }
    val activeTransfer = photos.firstNotNullOfOrNull { msg ->
        transferProgress[msg.messageId]?.takeIf { it.percent < 100 }
    }
    val combinedReactions = remember(photos, messageMeta) {
        val merged = linkedMapOf<String, String>()
        photos.forEach { p -> messageMeta[p.messageId]?.reactions?.let { merged.putAll(it) } }
        merged
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = align,
    ) {
        if (firstMeta?.hasReply == true) {
            ReplyQuoteSnippet(
                senderName = firstMeta.replyToSenderName,
                preview = firstMeta.replyToPreview,
                accentColor = palette.accent,
                onClick = { if (firstMeta.replyToMessageId.isNotBlank()) onTapReplyQuote(firstMeta.replyToMessageId) },
                modifier = Modifier
                    .widthIn(max = 256.dp)
                    .padding(bottom = 4.dp),
            )
        }

        Column(
            modifier = Modifier
                .width(256.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Color(0xFF0E131D))
                .border(0.8.dp, if (isOut) palette.outgoingBorder else palette.incomingBorder, RoundedCornerShape(20.dp))
                .padding(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            when (photos.size) {
                2 -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        photos.forEachIndexed { idx, photo ->
                            AlbumPhotoTile(
                                message = photo,
                                progress = transferProgress[photo.messageId],
                                palette = palette,
                                overflowCount = 0,
                                onClick = { onOpenPhotoAt(idx) },
                                onLongClick = { onLongPressPhoto(photo) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(148.dp),
                            )
                        }
                    }
                }

                3 -> {
                    AlbumPhotoTile(
                        message = photos[0],
                        progress = transferProgress[photos[0].messageId],
                        palette = palette,
                        overflowCount = 0,
                        onClick = { onOpenPhotoAt(0) },
                        onLongClick = { onLongPressPhoto(photos[0]) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(142.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        for (idx in 1..2) {
                            AlbumPhotoTile(
                                message = photos[idx],
                                progress = transferProgress[photos[idx].messageId],
                                palette = palette,
                                overflowCount = 0,
                                onClick = { onOpenPhotoAt(idx) },
                                onLongClick = { onLongPressPhoto(photos[idx]) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(112.dp),
                            )
                        }
                    }
                }

                else -> {
                    // 4+ photos: first 3 large + 4th square showing '+N'
                    val extraCount = (photos.size - 3).coerceAtLeast(1)
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        AlbumPhotoTile(
                            message = photos[0],
                            progress = transferProgress[photos[0].messageId],
                            palette = palette,
                            overflowCount = 0,
                            onClick = { onOpenPhotoAt(0) },
                            onLongClick = { onLongPressPhoto(photos[0]) },
                            modifier = Modifier
                                .weight(1f)
                                .height(126.dp),
                        )
                        AlbumPhotoTile(
                            message = photos[1],
                            progress = transferProgress[photos[1].messageId],
                            palette = palette,
                            overflowCount = 0,
                            onClick = { onOpenPhotoAt(1) },
                            onLongClick = { onLongPressPhoto(photos[1]) },
                            modifier = Modifier
                                .weight(1f)
                                .height(126.dp),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        AlbumPhotoTile(
                            message = photos[2],
                            progress = transferProgress[photos[2].messageId],
                            palette = palette,
                            overflowCount = 0,
                            onClick = { onOpenPhotoAt(2) },
                            onLongClick = { onLongPressPhoto(photos[2]) },
                            modifier = Modifier
                                .weight(1f)
                                .height(126.dp),
                        )
                        AlbumPhotoTile(
                            message = photos[3],
                            progress = transferProgress[photos[3].messageId],
                            palette = palette,
                            overflowCount = extraCount,
                            onClick = onOpenGallery,
                            onLongClick = { onLongPressPhoto(photos[3]) },
                            modifier = Modifier
                                .weight(1f)
                                .height(126.dp),
                        )
                    }
                }
            }
        }

        if (combinedReactions.isNotEmpty()) {
            ReactionPillsRow(
                reactions = combinedReactions,
                localNodeId = localNodeId,
                accentColor = palette.accent,
                onToggleReaction = { emoji -> onToggleReaction(photos.first().messageId, emoji) },
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
        ) {
            Text(
                text = "${photos.size} photos • ${MediaHelper.formatTime(photos.last().timestampMillis)}",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary,
            )
            if (isOut) {
                when {
                    activeTransfer != null -> {
                        CircularProgressIndicator(
                            progress = { (activeTransfer.percent / 100f).coerceIn(0.05f, 0.99f) },
                            strokeWidth = 1.6.dp,
                            trackColor = Color(0x33FFFFFF),
                            color = palette.accent,
                            modifier = Modifier.size(11.dp),
                        )
                        Text(
                            text = "${activeTransfer.percent}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.accent,
                            fontSize = 10.sp,
                        )
                    }

                    anyQueued -> {
                        CircularProgressIndicator(
                            strokeWidth = 1.6.dp,
                            color = TextSecondary,
                            modifier = Modifier.size(10.dp),
                        )
                        Text(
                            text = "Queued",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            fontSize = 10.sp,
                        )
                    }

                    allSeen -> {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = "Seen",
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(14.dp),
                        )
                    }

                    allDelivered -> {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = "Delivered",
                            tint = TextSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }

                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.Done,
                            contentDescription = "Sent",
                            tint = TextSecondary,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumPhotoTile(
    message: MessageEntity,
    progress: TransferProgress?,
    palette: ChatThemePalette,
    overflowCount: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasMedia = !message.mediaUri.isNullOrBlank()
    val isQueued = message.deliveryState == DeliveryState.QUEUED
    val isSending = (progress != null && progress.percent < 100) || message.deliveryState == DeliveryState.SENDING
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF141A26))
            .combinedClickable(
                enabled = hasMedia || overflowCount > 0,
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (hasMedia) {
            AsyncImage(
                model = message.mediaUri,
                contentDescription = message.mediaName ?: "Album photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(Icons.Rounded.Image, contentDescription = null, tint = TextTertiary, modifier = Modifier.size(28.dp))
        }

        if (isSending) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x8806080E)),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    progress = { ((progress?.percent ?: 2) / 100f).coerceIn(0.05f, 1f) },
                    strokeWidth = 2.5.dp,
                    trackColor = Color(0x44FFFFFF),
                    color = palette.accent,
                    modifier = Modifier.size(30.dp),
                )
            }
        } else if (isQueued) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x7006080E)),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    strokeWidth = 2.2.dp,
                    color = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        if (overflowCount > 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x9E05070B)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "+$overflowCount",
                    style = MaterialTheme.typography.headlineSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageBubbleRow(
    message: MessageEntity,
    meta: MessageMeta?,
    progress: TransferProgress?,
    palette: ChatThemePalette,
    localNodeId: String,
    isPlayingVoice: Boolean,
    onLongPress: () -> Unit,
    onTapReplyQuote: (String) -> Unit,
    onToggleReaction: (String) -> Unit,
    onOpenPhoto: () -> Unit,
    onDownloadPhoto: () -> Unit,
    onOpenFile: () -> Unit,
    onDownloadFile: () -> Unit,
    onTogglePlayVoice: () -> Unit,
) {
    if (message.type == MessageType.SYSTEM) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            GlassCard(
                shape = RoundedCornerShape(16.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                modifier = Modifier.widthIn(max = 310.dp),
            ) {
                Text(
                    text = message.textContent,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
        }
        return
    }

    val isOut = message.isOutgoing
    val align = if (isOut) Alignment.End else Alignment.Start
    val isMediaMessage = message.type == MessageType.IMAGE ||
        message.type == MessageType.VIDEO ||
        message.type == MessageType.FILE ||
        message.type == MessageType.VOICE
    val isQueued = message.deliveryState == DeliveryState.QUEUED
    val isTransferring = isMediaMessage && !isQueued && (
        (progress != null && progress.percent < 100) ||
            message.deliveryState == DeliveryState.SENDING
        )
    val transferPercent = progress?.percent ?: 0
    val hasLocalMedia = !message.mediaUri.isNullOrBlank()

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = align,
    ) {
        // Reply quote inside/above non-text bubbles
        if (meta?.hasReply == true && message.type != MessageType.TEXT) {
            ReplyQuoteSnippet(
                senderName = meta.replyToSenderName,
                preview = meta.replyToPreview,
                accentColor = palette.accent,
                onClick = { if (meta.replyToMessageId.isNotBlank()) onTapReplyQuote(meta.replyToMessageId) },
                modifier = Modifier
                    .widthIn(max = 260.dp)
                    .padding(bottom = 4.dp),
            )
        }

        when {
            message.type == MessageType.TEXT && message.isJumboEmoji -> {
                Text(
                    text = message.textContent,
                    fontSize = 46.sp,
                    lineHeight = 54.sp,
                    modifier = Modifier
                        .combinedClickable(onClick = {}, onLongClick = onLongPress)
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }

            message.type == MessageType.IMAGE -> {
                Box(
                    modifier = Modifier
                        .widthIn(min = 190.dp, max = 248.dp)
                        .aspectRatio(4f / 3f)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xFF101520))
                        .border(0.8.dp, if (isOut) palette.outgoingBorder else palette.incomingBorder, RoundedCornerShape(20.dp))
                        .combinedClickable(
                            onClick = { if (hasLocalMedia && !isTransferring) onOpenPhoto() },
                            onLongClick = onLongPress,
                        )
                        .testTag("photo_bubble_${message.messageId}"),
                ) {
                    if (hasLocalMedia) {
                        AsyncImage(
                            model = message.mediaUri,
                            contentDescription = message.mediaName ?: "Photo message",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Image,
                                contentDescription = null,
                                tint = TextTertiary,
                                modifier = Modifier.size(40.dp),
                            )
                        }
                    }

                    if (isTransferring) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x9906080E)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Box(
                                    modifier = Modifier.size(58.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(
                                        progress = { (transferPercent / 100f).coerceIn(0.03f, 1f) },
                                        strokeWidth = 3.5.dp,
                                        trackColor = Color(0x44FFFFFF),
                                        color = palette.accent,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    Text(
                                        text = "$transferPercent%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                Text(
                                    text = if (isOut) "Sending…" else "Receiving…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                )
                            }
                        }
                    } else if (isQueued) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0x7006080E)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                CircularProgressIndicator(
                                    strokeWidth = 2.8.dp,
                                    color = Color.White,
                                    modifier = Modifier.size(34.dp),
                                )
                                Text(
                                    text = "Queued",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                )
                            }
                        }
                    } else if (hasLocalMedia) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .size(48.dp)
                                .clickable(onClick = onDownloadPhoto)
                                .testTag("photo_download_${message.messageId}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xB8090C14))
                                    .border(0.7.dp, Color(0x55FFFFFF), CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = "Save photo to gallery",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            message.type == MessageType.VIDEO -> {
                GlassCard(
                    shape = RoundedCornerShape(18.dp),
                    borderColor = if (isOut) palette.outgoingBorder else palette.incomingBorder,
                    fillTop = if (isOut) palette.outgoingBubble else palette.incomingBubble,
                    fillBottom = if (isOut) palette.outgoingBubble.copy(alpha = 0.85f) else palette.incomingBubble,
                    contentPadding = PaddingValues(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    modifier = Modifier
                        .widthIn(min = 216.dp, max = 278.dp)
                        .combinedClickable(
                            onClick = { if (hasLocalMedia && !isTransferring) onOpenFile() },
                            onLongClick = onLongPress,
                        )
                        .testTag("video_bubble_${message.messageId}"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(palette.accent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                isTransferring -> {
                                    CircularProgressIndicator(
                                        progress = { (transferPercent / 100f).coerceIn(0.03f, 1f) },
                                        strokeWidth = 3.dp,
                                        trackColor = Color(0x33FFFFFF),
                                        color = palette.accent,
                                        modifier = Modifier.size(34.dp),
                                    )
                                    Text(
                                        text = "$transferPercent%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp,
                                    )
                                }

                                isQueued -> {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.4.dp,
                                        color = palette.accent,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }

                                else -> {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Play video",
                                        tint = palette.accent,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = message.mediaName ?: "Video",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = when {
                                    isTransferring -> "${if (isOut) "Sending" else "Receiving"} $transferPercent% • ${MediaHelper.formatBytes(message.mediaSizeBytes)}"
                                    isQueued -> "Queued • ${MediaHelper.formatBytes(message.mediaSizeBytes)}"
                                    hasLocalMedia -> "Video • ${MediaHelper.formatBytes(message.mediaSizeBytes)} • Tap to play"
                                    else -> "Video • ${MediaHelper.formatBytes(message.mediaSizeBytes)}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (hasLocalMedia && !isTransferring) {
                            IconButton(
                                onClick = onDownloadFile,
                                modifier = Modifier.testTag("video_download_${message.messageId}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = "Save video to gallery",
                                    tint = palette.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            message.type == MessageType.FILE -> {
                GlassCard(
                    shape = RoundedCornerShape(18.dp),
                    borderColor = if (isOut) palette.outgoingBorder else palette.incomingBorder,
                    fillTop = if (isOut) palette.outgoingBubble else palette.incomingBubble,
                    fillBottom = if (isOut) palette.outgoingBubble.copy(alpha = 0.85f) else palette.incomingBubble,
                    contentPadding = PaddingValues(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    modifier = Modifier
                        .widthIn(min = 210.dp, max = 278.dp)
                        .combinedClickable(
                            onClick = { if (hasLocalMedia && !isTransferring) onOpenFile() },
                            onLongClick = onLongPress,
                        )
                        .testTag("file_bubble_${message.messageId}"),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(13.dp))
                                .background(palette.accent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                isTransferring -> {
                                    CircularProgressIndicator(
                                        progress = { (transferPercent / 100f).coerceIn(0.03f, 1f) },
                                        strokeWidth = 3.dp,
                                        trackColor = Color(0x33FFFFFF),
                                        color = palette.accent,
                                        modifier = Modifier.size(34.dp),
                                    )
                                    Text(
                                        text = "$transferPercent%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp,
                                    )
                                }

                                isQueued -> {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.4.dp,
                                        color = palette.accent,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }

                                else -> {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.InsertDriveFile,
                                        contentDescription = null,
                                        tint = palette.accent,
                                        modifier = Modifier.size(21.dp),
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = message.mediaName ?: "Attachment",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = when {
                                    isTransferring ->
                                        "${if (isOut) "Sending" else "Receiving"} $transferPercent% • ${MediaHelper.formatBytes(message.mediaSizeBytes)}"
                                    isQueued ->
                                        "Queued • ${MediaHelper.formatBytes(message.mediaSizeBytes)}"
                                    message.deliveryState == DeliveryState.FAILED ->
                                        "Transfer failed • ${MediaHelper.formatBytes(message.mediaSizeBytes)}"
                                    hasLocalMedia ->
                                        "${MediaHelper.formatBytes(message.mediaSizeBytes)} • Tap to open"
                                    else ->
                                        MediaHelper.formatBytes(message.mediaSizeBytes)
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (message.deliveryState == DeliveryState.FAILED) StatusDanger else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (hasLocalMedia && !isTransferring) {
                            IconButton(
                                onClick = onDownloadFile,
                                modifier = Modifier.testTag("file_download_${message.messageId}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = "Save file to Downloads",
                                    tint = palette.accent,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }

            message.type == MessageType.VOICE -> {
                GlassCard(
                    shape = RoundedCornerShape(18.dp),
                    borderColor = if (isOut) palette.outgoingBorder else palette.incomingBorder,
                    fillTop = if (isOut) palette.outgoingBubble else palette.incomingBubble,
                    fillBottom = if (isOut) palette.outgoingBubble.copy(alpha = 0.85f) else palette.incomingBubble,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    modifier = Modifier
                        .widthIn(min = 180.dp, max = 240.dp)
                        .combinedClickable(
                            onClick = { if (hasLocalMedia && !isTransferring) onTogglePlayVoice() },
                            onLongClick = onLongPress,
                        ),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(palette.accent),
                            contentAlignment = Alignment.Center,
                        ) {
                            when {
                                isTransferring -> {
                                    CircularProgressIndicator(
                                        progress = { (transferPercent / 100f).coerceIn(0.05f, 1f) },
                                        strokeWidth = 2.5.dp,
                                        trackColor = Color(0x44000000),
                                        color = ObsidianBg,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }

                                isQueued -> {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.2.dp,
                                        color = ObsidianBg,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }

                                else -> {
                                    Icon(
                                        imageVector = if (isPlayingVoice) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = stringResource(
                                            if (isPlayingVoice) R.string.cd_pause_audio else R.string.cd_play_audio,
                                        ),
                                        tint = ObsidianBg,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = when {
                                    isTransferring -> "${if (isOut) "Sending" else "Receiving"} $transferPercent%"
                                    isQueued -> "Voice note • Queued"
                                    else -> "Voice note"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                            )
                            Text(
                                text = MediaHelper.formatDuration(message.audioDurationSec),
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                            )
                        }
                    }
                }
            }

            message.type == MessageType.CALL_AUDIO || message.type == MessageType.CALL_VIDEO -> {
                StatusPill(
                    label = message.textContent,
                    tint = palette.accent,
                    icon = if (message.type == MessageType.CALL_VIDEO) Icons.Rounded.Videocam else Icons.Rounded.Call,
                )
            }

            else -> {
                val bubbleShape = RoundedCornerShape(
                    topStart = 20.dp,
                    topEnd = 20.dp,
                    bottomStart = if (isOut) 20.dp else 6.dp,
                    bottomEnd = if (isOut) 6.dp else 20.dp,
                )
                Column(
                    modifier = Modifier
                        .widthIn(max = 285.dp)
                        .clip(bubbleShape)
                        .background(if (isOut) palette.outgoingBubble else palette.incomingBubble)
                        .border(
                            width = 0.75.dp,
                            color = if (isOut) palette.outgoingBorder else palette.incomingBorder,
                            shape = bubbleShape,
                        )
                        .combinedClickable(onClick = {}, onLongClick = onLongPress)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    if (meta?.hasReply == true) {
                        ReplyQuoteSnippet(
                            senderName = meta.replyToSenderName,
                            preview = meta.replyToPreview,
                            accentColor = palette.accent,
                            onClick = { if (meta.replyToMessageId.isNotBlank()) onTapReplyQuote(meta.replyToMessageId) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp),
                        )
                    }
                    Text(
                        text = message.textContent,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (isOut) palette.outgoingText else TextPrimary,
                    )
                }
            }
        }

        if (meta != null && meta.reactions.isNotEmpty()) {
            ReactionPillsRow(
                reactions = meta.reactions,
                localNodeId = localNodeId,
                accentColor = palette.accent,
                onToggleReaction = onToggleReaction,
                modifier = Modifier.padding(horizontal = 6.dp),
            )
        } else {
            Spacer(modifier = Modifier.height(3.dp))
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 4.dp),
        ) {
            Text(
                text = MediaHelper.formatTime(message.timestampMillis),
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary,
            )
            if (isOut) {
                when {
                    // Offline queued outbox message: calm spinning indicator (NO tick, NO error)
                    isQueued -> {
                        CircularProgressIndicator(
                            strokeWidth = 1.6.dp,
                            color = TextSecondary,
                            modifier = Modifier.size(10.dp),
                        )
                        Text(
                            text = "Queued",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            fontSize = 10.sp,
                        )
                    }

                    // For photos/videos/files/voice: NO delivery tick until 100% transferred & ACKed!
                    isMediaMessage && (isTransferring || message.deliveryState == DeliveryState.SENT) -> {
                        CircularProgressIndicator(
                            progress = { (transferPercent / 100f).coerceIn(0.05f, 0.99f) },
                            strokeWidth = 1.6.dp,
                            trackColor = Color(0x33FFFFFF),
                            color = palette.accent,
                            modifier = Modifier.size(11.dp),
                        )
                        Text(
                            text = "${transferPercent.coerceIn(0, 99)}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.accent,
                            fontSize = 10.sp,
                        )
                    }

                    message.deliveryState == DeliveryState.FAILED -> {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = "Failed",
                            tint = StatusDanger,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "Failed",
                            style = MaterialTheme.typography.labelSmall,
                            color = StatusDanger,
                            fontSize = 10.sp,
                        )
                    }

                    message.deliveryState == DeliveryState.SENDING -> {
                        CircularProgressIndicator(
                            strokeWidth = 1.5.dp,
                            color = TextSecondary,
                            modifier = Modifier.size(10.dp),
                        )
                    }

                    message.deliveryState == DeliveryState.SEEN -> {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = "Seen",
                            tint = Color(0xFF38BDF8),
                            modifier = Modifier.size(14.dp),
                        )
                    }

                    message.deliveryState == DeliveryState.DELIVERED -> {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = "Delivered",
                            tint = TextSecondary,
                            modifier = Modifier.size(14.dp),
                        )
                    }

                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.Done,
                            contentDescription = message.deliveryState,
                            tint = TextSecondary,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AttachChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(tint.copy(alpha = 0.14f))
            .border(0.7.dp, tint.copy(alpha = 0.3f), RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = TextPrimary)
    }
}

@Composable
private fun ChatLockConfigDialog(
    isLocked: Boolean,
    initialBiometric: Boolean,
    accentColor: Color,
    onDismiss: () -> Unit,
    onSave: (pin: String, biometric: Boolean) -> Unit,
    onDisable: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var biometric by remember { mutableStateOf(initialBiometric) }
    val supportsBio = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GlassSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text(if (isLocked) "Manage Chat Lock" else "Enable Per-Chat Lock") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Set a 4-digit PIN (stored as a salted SHA-256 hash). Leaving this chat automatically re-locks it.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { next ->
                        if (next.length <= 4 && next.all { it.isDigit() }) pin = next
                    },
                    label = { Text("4-digit PIN") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    colors = glassTextFieldColors(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lock_pin_input"),
                )
                if (supportsBio) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Allow biometric unlock",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(
                            checked = biometric,
                            onCheckedChange = { biometric = it },
                            colors = SwitchDefaults.colors(checkedThumbColor = ObsidianBg, checkedTrackColor = accentColor),
                        )
                    }
                }
            }
        },
        dismissButton = {
            if (isLocked) {
                TextButton(onClick = onDisable) {
                    Text("Remove Lock", color = StatusDanger)
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Cancel", color = TextSecondary)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(pin, biometric) },
                enabled = pin.length == 4,
                colors = ButtonDefaults.buttonColors(containerColor = accentColor, contentColor = ObsidianBg),
                modifier = Modifier.testTag("lock_save_button"),
            ) {
                Text("Save Lock", fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

@Composable
private fun ActivityIndicatorBubble(palette: ChatThemePalette, isRecording: Boolean) {
    val transition = rememberInfiniteTransition(label = "activity_dots")
    val pulse by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
        label = "pulse",
    )
    val dot1 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
        label = "d1",
    )
    val dot2 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(520, delayMillis = 160), RepeatMode.Reverse),
        label = "d2",
    )
    val dot3 by transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(520, delayMillis = 320), RepeatMode.Reverse),
        label = "d3",
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
    ) {
        val bubbleShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 6.dp, bottomEnd = 20.dp)
        Row(
            modifier = Modifier
                .clip(bubbleShape)
                .background(palette.incomingBubble)
                .border(0.75.dp, palette.incomingBorder, bubbleShape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isRecording) {
                Icon(
                    imageVector = Icons.Rounded.Mic,
                    contentDescription = "Recording voice",
                    tint = palette.accent.copy(alpha = pulse),
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = "Recording voice…",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.accent,
                    fontWeight = FontWeight.SemiBold,
                )
            } else {
                listOf(dot1, dot2, dot3).forEach { alpha ->
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = alpha)),
                    )
                }
            }
        }
    }
}
