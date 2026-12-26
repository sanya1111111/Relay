package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.AppThemeMode
import com.example.data.ChatPrefsStore
import com.example.data.ConnectionRequestItem
import com.example.p2p.RelayEngineHolder
import com.example.p2p.RelayMeshService
import com.example.ui.MainTab
import com.example.ui.RelayViewModel
import com.example.ui.components.ObsidianGlassBackground
import com.example.ui.screens.CallOverlayScreen
import com.example.ui.screens.ChatScreen
import com.example.ui.screens.ChatsListScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.RequestsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AccentIce
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.RelayTheme
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

class MainActivity : ComponentActivity() {

    private val viewModel: RelayViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleNotificationIntent(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isLightMode = when (themeMode) {
                AppThemeMode.SYSTEM -> !systemDark
                AppThemeMode.LIGHT -> true
                AppThemeMode.DARK -> false
            }
            LaunchedEffect(isLightMode) {
                enableEdgeToEdge(
                    statusBarStyle = if (isLightMode) {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isLightMode) {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    },
                )
            }
            RelayTheme(isLightMode = isLightMode) {
                RelayAppRoot(viewModel = viewModel, themeMode = themeMode)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        RelayEngineHolder.isAppInForeground = true
        RelayMeshService.cancelActiveAlertsOnForeground(this)
        if (viewModel.profile.value?.onboardingCompleted == true) {
            viewModel.resumeServiceIfStopped()
        }
    }

    override fun onStop() {
        RelayEngineHolder.isAppInForeground = false
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        RelayEngineHolder.isAppInForeground = true
        RelayMeshService.cancelActiveAlertsOnForeground(this)
        // Re-check Wi-Fi, Location, and runtime permissions cleanly whenever returning from Settings
        viewModel.refreshEnvironment()
    }

    private fun handleNotificationIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(RelayMeshService.EXTRA_OPEN_REQUESTS_TAB, false) == true) {
            RelayEngineHolder.openRequestsTabFromNotification.value = true
            intent.removeExtra(RelayMeshService.EXTRA_OPEN_REQUESTS_TAB)
        }
        val chatId = intent?.getStringExtra(RelayMeshService.EXTRA_OPEN_CHAT_ID)
        if (!chatId.isNullOrBlank()) {
            RelayEngineHolder.openChatIdFromNotification.value = chatId
            intent.removeExtra(RelayMeshService.EXTRA_OPEN_CHAT_ID)
        }
    }
}

@Composable
private fun RelayAppRoot(viewModel: RelayViewModel, themeMode: AppThemeMode) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val chats by viewModel.chats.collectAsStateWithLifecycle()
    val gate by viewModel.environmentGate.collectAsStateWithLifecycle()
    val p2pState by viewModel.p2pState.collectAsStateWithLifecycle()
    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val openChat by viewModel.openChat.collectAsStateWithLifecycle()
    val openChatMessages by viewModel.openChatMessages.collectAsStateWithLifecycle()
    val unlockedChatIds by viewModel.unlockedChatIds.collectAsStateWithLifecycle()
    val activeCall by viewModel.activeCall.collectAsStateWithLifecycle()
    val remoteVideoFrame by viewModel.remoteVideoFrame.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val typingPeerIds by viewModel.typingPeerIds.collectAsStateWithLifecycle()
    val peerActivities by viewModel.peerActivities.collectAsStateWithLifecycle()
    val messageMeta by viewModel.messageMeta.collectAsStateWithLifecycle()
    val connectionRequests by viewModel.connectionRequests.collectAsStateWithLifecycle()
    val pendingRequestCount by viewModel.pendingRequestCount.collectAsStateWithLifecycle()
    val transferProgress by viewModel.transferProgress.collectAsStateWithLifecycle()
    val blockedPeerKeys by viewModel.blockedPeerKeys.collectAsStateWithLifecycle()
    val chatWallpapers by viewModel.chatWallpapers.collectAsStateWithLifecycle()
    val wallpaperBlurs by viewModel.wallpaperBlurs.collectAsStateWithLifecycle()
    val quickLikeEmojis by viewModel.quickLikeEmojis.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    val localFingerprint = remember { viewModel.getLocalFingerprint() }

    LaunchedEffect(currentTab, openChat) {
        RelayEngineHolder.isRequestsTabVisible = (currentTab == MainTab.REQUESTS && openChat == null)
    }

    LaunchedEffect(Unit) {
        viewModel.toastMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Loading state while DataStore resolves initial profile
    val loadedProfile = profile
    if (loadedProfile == null) {
        ObsidianGlassBackground {
            Box(modifier = Modifier.fillMaxSize())
        }
        return
    }

    val context = LocalContext.current
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { }

    LaunchedEffect(loadedProfile.onboardingCompleted) {
        if (loadedProfile.onboardingCompleted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(openChat?.chatId) {
        val cid = openChat?.chatId
        RelayEngineHolder.activeOpenChatId = cid
        cid?.let { RelayMeshService.cancelMessageNotification(context, it) }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            !loadedProfile.onboardingCompleted -> {
                OnboardingScreen(
                    onComplete = { name, bio, avatar ->
                        viewModel.completeOnboarding(name, bio, avatar)
                    },
                )
            }

            activeCall != null -> {
                val call = activeCall!!
                CallOverlayScreen(
                    call = call,
                    remoteVideoFrame = remoteVideoFrame,
                    onAcceptCall = { viewModel.acceptIncomingCall() },
                    onDeclineCall = { viewModel.declineIncomingCall() },
                    onEndCall = { viewModel.endCall() },
                    onMuteChange = { viewModel.setCallMuted(it) },
                    onSpeakerChange = { viewModel.setCallSpeaker(it) },
                    onLocalVideoFrame = { img, mirror -> viewModel.sendLocalVideoFrame(img, mirror) },
                )
            }

            openChat != null -> {
                val chat = openChat!!
                val peerConnected = remember(chat, p2pState) { viewModel.isChatPeerConnected(chat) }
                val peerConnecting = remember(chat, p2pState) { viewModel.isChatPeerConnecting(chat) }
                val approvalStatus = remember(chat, connectionRequests) { viewModel.getChatApprovalStatus(chat) }
                val peerBlocked = remember(chat, blockedPeerKeys) { viewModel.isChatBlocked(chat) }
                val wallpaperUri = chatWallpapers[chat.chatId]
                val wallpaperBlurDp = wallpaperBlurs[chat.chatId] ?: 0f
                val peerTransport = remember(chat, p2pState) { viewModel.getChatTransport(chat) }
                val quickLikeEmoji = quickLikeEmojis[chat.chatId] ?: ChatPrefsStore.DEFAULT_LIKE_EMOJI
                val peerTyping = chat.peerId in typingPeerIds
                val peerActivity = peerActivities[chat.peerId]
                val forwardTargets = remember(chats, chat.chatId) {
                    chats.filter { it.chatId != chat.chatId }
                }
                ChatScreen(
                    chat = chat,
                    messages = openChatMessages,
                    isUnlocked = chat.chatId in unlockedChatIds,
                    isPeerConnected = peerConnected,
                    isPeerConnecting = peerConnecting,
                    isPeerTyping = peerTyping,
                    peerActivity = peerActivity,
                    messageMeta = messageMeta,
                    chatsForForward = forwardTargets,
                    localNodeId = loadedProfile.nodeId,
                    transferProgress = transferProgress,
                    approvalStatus = approvalStatus,
                    wallpaperUri = wallpaperUri,
                    wallpaperBlurDp = wallpaperBlurDp,
                    peerTransport = peerTransport,
                    quickLikeEmoji = quickLikeEmoji,
                    isPeerBlocked = peerBlocked,
                    onToggleBlock = { viewModel.toggleBlockChat(chat) },
                    onPickWallpaper = { uri -> viewModel.setChatWallpaper(chat.chatId, uri) },
                    onWallpaperBlurChange = { blur -> viewModel.setChatWallpaperBlur(chat.chatId, blur) },
                    onClearWallpaper = { viewModel.clearChatWallpaper(chat.chatId) },
                    onSetQuickLikeEmoji = { emoji -> viewModel.setQuickLikeEmoji(chat.chatId, emoji) },
                    onAcceptRequest = { viewModel.acceptChatRequest(chat) },
                    onRejectRequest = { viewModel.rejectChatRequest(chat) },
                    onSendRequest = {
                        viewModel.sendConnectionRequestForPeer(
                            peerId = chat.peerId,
                            peerName = chat.peerName,
                            deviceAddress = chat.deviceAddress,
                            publicKeyBase64 = chat.peerPublicKeyBase64,
                        )
                    },
                    onComposerTextChanged = { viewModel.onComposerTextChanged(it) },
                    onRecordingChanged = { viewModel.setLocalRecording(it) },
                    onConnectPeer = { viewModel.connectToChatPeer(chat) },
                    onDisconnectPeer = { viewModel.disconnectPeer(chat.peerId) },
                    onBack = { viewModel.closeChat() },
                    onVerifyPin = { pin -> viewModel.unlockChatWithPin(chat, pin) },
                    onBiometricUnlocked = { viewModel.unlockChatBiometric(chat.chatId) },
                    onSendText = { viewModel.sendText(it) },
                    onSendTextWithReply = { txt, reply -> viewModel.sendText(txt, reply) },
                    onSendImage = { viewModel.sendPickedImage(it) },
                    onSendFile = { viewModel.sendPickedFile(it) },
                    onSendMediaBatch = { uris, reply -> viewModel.sendPickedMediaBatch(uris, reply) },
                    onSendFilesBatch = { uris, reply -> viewModel.sendPickedFilesBatch(uris, reply) },
                    onSendVoiceNote = { uri, name, dur -> viewModel.sendVoiceNote(uri, name, dur) },
                    onSendVoiceNoteWithReply = { uri, name, dur, reply -> viewModel.sendVoiceNote(uri, name, dur, reply) },
                    onToggleReaction = { msgId, emoji -> viewModel.toggleReaction(chat.chatId, msgId, emoji) },
                    onForwardMessage = { targetChatId, msg -> viewModel.forwardMessage(targetChatId, msg) },
                    onStartCall = { isVideo -> viewModel.startCall(chat, isVideo) },
                    onSelectTheme = { themeId -> viewModel.setChatTheme(chat.chatId, themeId) },
                    onEnableLock = { pin, bio -> viewModel.enableChatLock(chat.chatId, pin, bio) },
                    onDisableLock = { viewModel.disableChatLock(chat.chatId) },
                    onDeleteChat = { viewModel.deleteChat(chat.chatId) },
                    onNotify = { viewModel.showMessage(it) },
                )
            }

            else -> {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val useRail = maxWidth >= 600.dp

                    ObsidianGlassBackground {
                        if (useRail) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .statusBarsPadding()
                                    .navigationBarsPadding(),
                            ) {
                                NavigationRail(
                                    containerColor = GlassSurface.copy(alpha = 0.72f),
                                    contentColor = TextPrimary,
                                    modifier = Modifier.fillMaxHeight(),
                                ) {
                                    Spacer(modifier = Modifier.weight(1f))
                                    MainTab.entries.forEach { tab ->
                                        val selected = tab == currentTab
                                        NavigationRailItem(
                                            selected = selected,
                                            onClick = { viewModel.selectTab(tab) },
                                            icon = { TabIcon(tab, selected, pendingRequestCount) },
                                            label = { Text(tabLabel(tab)) },
                                            colors = NavigationRailItemDefaults.colors(
                                                selectedIconColor = ObsidianBg,
                                                selectedTextColor = TextPrimary,
                                                indicatorColor = AccentIce,
                                                unselectedIconColor = TextSecondary,
                                                unselectedTextColor = TextSecondary,
                                            ),
                                            modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                                        )
                                    }
                                    Spacer(modifier = Modifier.weight(1f))
                                }

                                Box(modifier = Modifier.weight(1f)) {
                                    MainTabContent(
                                        currentTab = currentTab,
                                        profile = loadedProfile,
                                        chats = chats,
                                        connectionRequests = connectionRequests,
                                        searchQuery = searchQuery,
                                        gate = gate,
                                        p2pState = p2pState,
                                        typingPeerIds = typingPeerIds,
                                        peerActivities = peerActivities,
                                        blockedPeerKeys = blockedPeerKeys,
                                        themeMode = themeMode,
                                        localFingerprint = localFingerprint,
                                        viewModel = viewModel,
                                    )
                                }
                            }
                        } else {
                            Scaffold(
                                containerColor = Color.Transparent,
                                snackbarHost = { SnackbarHost(snackbarHostState) },
                                bottomBar = {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .navigationBarsPadding()
                                            .padding(horizontal = 16.dp, vertical = 10.dp),
                                    ) {
                                        NavigationBar(
                                            containerColor = GlassSurface.copy(alpha = 0.88f),
                                            tonalElevation = 0.dp,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(26.dp))
                                                .border(0.75.dp, GlassHairline, RoundedCornerShape(26.dp)),
                                        ) {
                                            MainTab.entries.forEach { tab ->
                                                val selected = tab == currentTab
                                                NavigationBarItem(
                                                    selected = selected,
                                                    onClick = { viewModel.selectTab(tab) },
                                                    icon = { TabIcon(tab, selected, pendingRequestCount) },
                                                    label = {
                                                        Text(
                                                            text = tabLabel(tab),
                                                            style = MaterialTheme.typography.labelMedium,
                                                        )
                                                    },
                                                    colors = NavigationBarItemDefaults.colors(
                                                        selectedIconColor = ObsidianBg,
                                                        selectedTextColor = TextPrimary,
                                                        indicatorColor = AccentIce,
                                                        unselectedIconColor = TextSecondary,
                                                        unselectedTextColor = TextSecondary,
                                                    ),
                                                    modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                                                )
                                            }
                                        }
                                    }
                                },
                            ) { innerPadding ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .statusBarsPadding()
                                        .padding(top = innerPadding.calculateTopPadding()),
                                ) {
                                    MainTabContent(
                                        currentTab = currentTab,
                                        profile = loadedProfile,
                                        chats = chats,
                                        connectionRequests = connectionRequests,
                                        searchQuery = searchQuery,
                                        gate = gate,
                                        p2pState = p2pState,
                                        typingPeerIds = typingPeerIds,
                                        peerActivities = peerActivities,
                                        blockedPeerKeys = blockedPeerKeys,
                                        themeMode = themeMode,
                                        localFingerprint = localFingerprint,
                                        viewModel = viewModel,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Global snackbar for onboarding/chat/call screens
        if (openChat != null || !loadedProfile.onboardingCompleted || activeCall != null) {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 80.dp, start = 16.dp, end = 16.dp),
            )
        }
    }
}

@Composable
private fun MainTabContent(
    currentTab: MainTab,
    profile: com.example.data.prefs.LocalProfile,
    chats: List<com.example.data.db.ChatThreadEntity>,
    connectionRequests: List<ConnectionRequestItem>,
    searchQuery: String,
    gate: com.example.p2p.EnvironmentGateState,
    p2pState: com.example.p2p.P2pEngineState,
    typingPeerIds: Set<String>,
    peerActivities: Map<String, String>,
    blockedPeerKeys: Set<String>,
    themeMode: AppThemeMode,
    localFingerprint: String,
    viewModel: RelayViewModel,
) {
    AnimatedContent(
        targetState = currentTab,
        transitionSpec = { fadeIn() togetherWith fadeOut() },
        label = "main_tab_transition",
    ) { tab ->
        when (tab) {
            MainTab.CHATS -> ChatsListScreen(
                profile = profile,
                chats = chats,
                searchQuery = searchQuery,
                gate = gate,
                p2pState = p2pState,
                connectionRequests = connectionRequests,
                onSearchChange = { viewModel.updateSearchQuery(it) },
                onRefreshEnvironment = { viewModel.refreshEnvironment() },
                onOpenChat = { viewModel.openChat(it) },
                onAddPeer = { viewModel.addAndConnectPeer(it) },
                onOpenDiscover = { viewModel.selectTab(MainTab.REQUESTS) },
                typingPeerIds = typingPeerIds,
                peerActivities = peerActivities,
                blockedPeerKeys = blockedPeerKeys,
                themeMode = themeMode,
                onCycleThemeMode = { viewModel.cycleThemeMode() },
                onUpdateProfile = { name, bio, avatar, keep ->
                    viewModel.updateProfile(name, bio, avatar, keep)
                },
                onToggleBlockChat = { viewModel.toggleBlockChat(it) },
                onEnableLockChat = { chatId, pin, bio -> viewModel.enableChatLock(chatId, pin, bio) },
                onDisableLockChat = { chatId -> viewModel.disableChatLock(chatId) },
                onDeleteChat = { chatId -> viewModel.deleteChat(chatId) },
            )

            MainTab.REQUESTS -> RequestsScreen(
                requests = connectionRequests,
                gate = gate,
                p2pState = p2pState,
                onRefreshEnvironment = { viewModel.refreshEnvironment() },
                onFindPeers = { viewModel.discoverPeers() },
                onAcceptRequest = { viewModel.acceptConnectionRequest(it) },
                onRejectRequest = { viewModel.rejectConnectionRequest(it) },
                onOpenAcceptedChat = { viewModel.openChatForRequest(it) },
                onRetryRequest = {
                    viewModel.sendConnectionRequestForPeer(
                        peerId = it.peerId,
                        peerName = it.peerName,
                        deviceAddress = it.deviceAddress,
                        publicKeyBase64 = it.publicKeyBase64,
                    )
                },
                onRemoveRequest = { viewModel.removeRequest(it) },
                onSendRequestToPeer = { viewModel.addAndConnectPeer(it) },
                onDisconnect = { viewModel.disconnectPeer() },
            )

            MainTab.SETTINGS -> SettingsScreen(
                profile = profile,
                localFingerprint = localFingerprint,
                themeMode = themeMode,
                onCycleThemeMode = { viewModel.cycleThemeMode() },
                onUpdateProfile = { name, bio, avatar, keep ->
                    viewModel.updateProfile(name, bio, avatar, keep)
                },
                onExportBackup = { viewModel.exportBackup(it) },
                onImportBackup = { viewModel.importBackup(it) },
                onNotify = { viewModel.showMessage(it) },
            )
        }
    }
}

@Composable
private fun TabIcon(tab: MainTab, selected: Boolean, pendingRequestCount: Int) {
    val icon = when (tab) {
        MainTab.CHATS -> if (selected) Icons.Rounded.ChatBubble else Icons.Outlined.ChatBubbleOutline
        MainTab.REQUESTS -> if (selected) Icons.Rounded.Notifications else Icons.Outlined.Notifications
        MainTab.SETTINGS -> if (selected) Icons.Rounded.Settings else Icons.Outlined.Settings
    }
    if (tab == MainTab.REQUESTS && pendingRequestCount > 0) {
        BadgedBox(
            badge = {
                Badge(
                    containerColor = Color(0xFFE53935),
                    contentColor = Color.White,
                    modifier = Modifier.testTag("requests_badge_count"),
                ) {
                    Text(
                        text = if (pendingRequestCount > 9) "9+" else pendingRequestCount.toString(),
                        fontWeight = FontWeight.Bold,
                    )
                }
            },
        ) {
            Icon(imageVector = icon, contentDescription = tabLabel(tab), modifier = Modifier.size(22.dp))
        }
    } else {
        Icon(imageVector = icon, contentDescription = tabLabel(tab), modifier = Modifier.size(22.dp))
    }
}

private fun tabLabel(tab: MainTab): String = when (tab) {
    MainTab.CHATS -> "Chats"
    MainTab.REQUESTS -> "Requests"
    MainTab.SETTINGS -> "Settings"
}
