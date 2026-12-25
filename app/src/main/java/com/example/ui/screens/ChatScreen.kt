package com.example.ui.screens

import android.Manifest
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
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
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.LinkOff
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.R
import com.example.data.RequestStatus
import com.example.data.db.ChatThreadEntity
import com.example.data.db.DeliveryState
import com.example.data.db.LinkType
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
import com.example.util.EmojiUtils
import com.example.util.MediaHelper
import com.example.util.VoiceNotePlayer
import com.example.util.VoiceNoteRecorder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    chat: ChatThreadEntity,
    messages: List<MessageEntity>,
    isUnlocked: Boolean,
    isPeerConnected: Boolean,
    isPeerConnecting: Boolean,
    isPeerTyping: Boolean = false,
    transferProgress: Map<String, TransferProgress> = emptyMap(),
    approvalStatus: RequestStatus? = null,
    onAcceptRequest: () -> Unit = {},
    onRejectRequest: () -> Unit = {},
    onSendRequest: () -> Unit = {},
    onComposerTextChanged: (String) -> Unit = {},
    onConnectPeer: () -> Unit,
    onDisconnectPeer: () -> Unit,
    onBack: () -> Unit,
    onVerifyPin: (String) -> Boolean,
    onBiometricUnlocked: () -> Unit,
    onSendText: (String) -> Unit,
    onSendImage: (Uri) -> Unit,
    onSendFile: (Uri) -> Unit,
    onSendVoiceNote: (String, String, Int) -> Unit,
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
    val listState = rememberLazyListState()
    var composerText by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
    var showAttachBar by remember { mutableStateOf(false) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var showLockDialog by remember { mutableStateOf(false) }
    var showSafetyDialog by remember { mutableStateOf(false) }
    var previewPhotoMessage by remember { mutableStateOf<MessageEntity?>(null) }

    val voiceRecorder = remember { VoiceNoteRecorder(context) }
    val voicePlayer = remember { VoiceNotePlayer() }
    var isRecording by remember { mutableStateOf(false) }
    var playingMessageId by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            voiceRecorder.stopAndDiscard()
            voicePlayer.stop()
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            onSendImage(uri)
            showAttachBar = false
        }
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onSendFile(uri)
            showAttachBar = false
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

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val quickEmojis = remember { listOf("👍", "🔥", "😂", "✨", "❤️", "🚀", "🌊") }
    val emojiPreview = remember(composerText) { EmojiUtils.analyze(composerText) }
    val isApproved = approvalStatus == RequestStatus.ACCEPTED
    val canCall = isPeerConnected && isApproved

    LaunchedEffect(isApproved) {
        if (!isApproved) showAttachBar = false
    }

    ObsidianGlassBackground(
        baseColor = palette.backgroundBase,
        glowColor = palette.ambientGlow,
    ) {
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
                        isPeerConnected && isPeerTyping -> "Typing…"
                        isPeerConnected && isApproved -> "Accepted • Direct Wi-Fi P2P • E2EE"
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
                            isPeerConnected && isPeerTyping -> palette.accent
                            isPeerConnected && isApproved -> StatusReady
                            isPeerConnecting -> StatusWarning
                            else -> StatusDanger
                        },
                        fontWeight = if (isPeerConnected && isPeerTyping) FontWeight.SemiBold else FontWeight.Normal,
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
                items(items = messages, key = { it.messageId }) { msg ->
                    MessageBubbleRow(
                        message = msg,
                        progress = transferProgress[msg.messageId],
                        palette = palette,
                        isPlayingVoice = playingMessageId == msg.messageId,
                        onOpenPhoto = { previewPhotoMessage = msg },
                        onDownloadPhoto = {
                            val uri = msg.mediaUri ?: return@MessageBubbleRow
                            val res = MediaHelper.saveImageToGallery(
                                context = context,
                                uriString = uri,
                                displayName = msg.mediaName ?: "photo_${msg.messageId.take(6)}.jpg",
                            )
                            onNotify(
                                res.getOrElse { "Could not save photo: ${it.message ?: "error"}" },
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
                            val res = MediaHelper.saveFileToDownloads(
                                context = context,
                                uriString = uri,
                                displayName = msg.mediaName ?: "file_${msg.messageId.take(6)}",
                            )
                            onNotify(
                                res.getOrElse { "Could not save file: ${it.message ?: "error"}" },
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
                if (isPeerConnected && isPeerTyping) {
                    item(key = "typing_indicator") {
                        TypingIndicatorBubble(palette = palette)
                    }
                }
            }

            // Expandable Attach / Quick Jumbo Emoji Bar
            AnimatedVisibility(visible = showAttachBar) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(palette.backgroundBase.copy(alpha = 0.92f))
                        .border(0.5.dp, GlassHairline)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AttachChip(
                            icon = Icons.Rounded.Image,
                            label = "Photo",
                            tint = palette.accent,
                            onClick = {
                                imagePicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                        )
                        AttachChip(
                            icon = Icons.AutoMirrored.Rounded.InsertDriveFile,
                            label = "File",
                            tint = palette.accent,
                            onClick = { filePicker.launch(arrayOf("*/*")) },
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
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(quickEmojis) { emoji ->
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0x14FFFFFF))
                                    .border(0.6.dp, GlassHairline, RoundedCornerShape(12.dp))
                                    .clickable {
                                        onSendText(emoji)
                                        showAttachBar = false
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(text = emoji, fontSize = 22.sp)
                            }
                        }
                    }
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
                                onSendText(text)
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
                                        onSendVoiceNote(
                                            saved.internalUri,
                                            saved.displayName,
                                            saved.sizeBytes.toInt().coerceAtLeast(1),
                                        )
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
                }
            }
        }
    }

    // Per-chat theme picker sheet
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
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Chat Theme", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
                Text(
                    "Stored independently for ${chat.peerName}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Spacer(modifier = Modifier.height(6.dp))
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

    // Full-screen zoomable Photo Viewer with Download & Open actions
    previewPhotoMessage?.let { photoMsg ->
        val photoUri = photoMsg.mediaUri
        if (!photoUri.isNullOrBlank()) {
            PhotoViewerDialog(
                title = photoMsg.mediaName ?: "Photo",
                mediaUri = photoUri,
                accentColor = palette.accent,
                onDismiss = { previewPhotoMessage = null },
                onDownload = {
                    val res = MediaHelper.saveImageToGallery(
                        context = context,
                        uriString = photoUri,
                        displayName = photoMsg.mediaName ?: "photo_${photoMsg.messageId.take(6)}.jpg",
                    )
                    onNotify(res.getOrElse { "Could not save photo: ${it.message ?: "error"}" })
                },
                onOpenExternal = {
                    val res = MediaHelper.openFileWithSystem(context, photoUri, photoMsg.mediaName)
                    res.onFailure { onNotify("No external gallery app available.") }
                },
            )
        }
    }
}

@Composable
private fun PhotoViewerDialog(
    title: String,
    mediaUri: String,
    accentColor: Color,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onOpenExternal: () -> Unit,
) {
    var scale by remember { mutableStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF505070B))
                .pointerInput(Unit) {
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
        ) {
            AsyncImage(
                model = mediaUri,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = newScale
                            offset = if (newScale > 1f) {
                                Offset(offset.x + pan.x, offset.y + pan.y)
                            } else {
                                Offset.Zero
                            }
                        }
                    }
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offset.x,
                        translationY = offset.y,
                    ),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color(0xB3070A10))
                    .statusBarsPadding()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("photo_viewer_close"),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close photo viewer", tint = TextPrimary)
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onOpenExternal,
                    modifier = Modifier.testTag("photo_viewer_open_external"),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = "Open photo", tint = TextPrimary)
                }
                IconButton(
                    onClick = onDownload,
                    modifier = Modifier.testTag("photo_viewer_download"),
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = "Download photo", tint = accentColor)
                }
            }
        }
    }
}

@Composable
private fun MessageBubbleRow(
    message: MessageEntity,
    progress: TransferProgress?,
    palette: ChatThemePalette,
    isPlayingVoice: Boolean,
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
        message.type == MessageType.FILE ||
        message.type == MessageType.VOICE
    val isTransferring = isMediaMessage && (
        (progress != null && progress.percent < 100) ||
            message.deliveryState == DeliveryState.SENDING
        )
    val transferPercent = progress?.percent ?: 0
    val hasLocalMedia = !message.mediaUri.isNullOrBlank()

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = align,
    ) {
        when {
            message.type == MessageType.TEXT && message.isJumboEmoji -> {
                // Jumbo Emoji Rule: 1-5 emojis render large, frameless!
                Text(
                    text = message.textContent,
                    fontSize = 46.sp,
                    lineHeight = 54.sp,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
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
                        .clickable(enabled = hasLocalMedia && !isTransferring, onClick = onOpenPhoto)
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

            message.type == MessageType.FILE -> {
                GlassCard(
                    shape = RoundedCornerShape(18.dp),
                    borderColor = if (isOut) palette.outgoingBorder else palette.incomingBorder,
                    fillTop = if (isOut) palette.outgoingBubble else palette.incomingBubble,
                    fillBottom = if (isOut) palette.outgoingBubble.copy(alpha = 0.85f) else palette.incomingBubble,
                    contentPadding = PaddingValues(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    onClick = if (hasLocalMedia && !isTransferring) onOpenFile else null,
                    modifier = Modifier
                        .widthIn(min = 210.dp, max = 278.dp)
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
                            if (isTransferring) {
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
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.InsertDriveFile,
                                    contentDescription = null,
                                    tint = palette.accent,
                                    modifier = Modifier.size(21.dp),
                                )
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
                    onClick = if (hasLocalMedia && !isTransferring) onTogglePlayVoice else null,
                    modifier = Modifier.widthIn(min = 180.dp, max = 240.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(palette.accent),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isTransferring) {
                                CircularProgressIndicator(
                                    progress = { (transferPercent / 100f).coerceIn(0.05f, 1f) },
                                    strokeWidth = 2.5.dp,
                                    trackColor = Color(0x44000000),
                                    color = ObsidianBg,
                                    modifier = Modifier.size(26.dp),
                                )
                            } else {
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
                        Spacer(modifier = Modifier.width(10.dp))
                        Column {
                            Text(
                                text = if (isTransferring) "${if (isOut) "Sending" else "Receiving"} $transferPercent%" else "Voice note",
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
                Box(
                    modifier = Modifier
                        .widthIn(max = 285.dp)
                        .clip(bubbleShape)
                        .background(if (isOut) palette.outgoingBubble else palette.incomingBubble)
                        .border(
                            width = 0.75.dp,
                            color = if (isOut) palette.outgoingBorder else palette.incomingBorder,
                            shape = bubbleShape,
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = message.textContent,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (isOut) palette.outgoingText else TextPrimary,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(3.dp))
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
                    // For photos/files/voice: NO delivery tick until 100% transferred & ACKed!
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

                    message.deliveryState == DeliveryState.DELIVERED -> {
                        Icon(
                            imageVector = Icons.Rounded.DoneAll,
                            contentDescription = "Delivered 100%",
                            tint = StatusReady,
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
private fun TypingIndicatorBubble(palette: ChatThemePalette) {
    val transition = rememberInfiniteTransition(label = "typing_dots")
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
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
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

