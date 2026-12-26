package com.example.ui.screens

import android.Manifest
import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.p2p.EnvironmentMonitor
import com.example.ui.ActiveCallSession
import com.example.ui.CallPhase
import com.example.ui.components.GlassCard
import com.example.ui.components.MonogramAvatar
import com.example.ui.components.ObsidianGlassBackground
import com.example.ui.components.StatusPill
import com.example.ui.theme.AccentIce
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.StatusDanger
import com.example.ui.theme.StatusReady
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.util.MediaHelper
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

@Composable
fun CallOverlayScreen(
    call: ActiveCallSession,
    remoteVideoFrame: Bitmap?,
    onAcceptCall: () -> Unit,
    onDeclineCall: () -> Unit,
    onEndCall: () -> Unit,
    onMuteChange: (Boolean) -> Unit,
    onSpeakerChange: (Boolean) -> Unit,
    onLocalVideoFrame: (ImageProxy, Boolean) -> Unit,
) {
    BackHandler(
        onBack = {
            if (call.phase == CallPhase.INCOMING_RINGING) onDeclineCall() else onEndCall()
        },
    )

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var muted by remember { mutableStateOf(false) }
    var speakerOn by remember { mutableStateOf(true) }
    var cameraEnabled by remember { mutableStateOf(call.isVideo) }
    var useFrontCamera by remember { mutableStateOf(true) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var permissionsReady by remember {
        mutableStateOf(
            EnvironmentMonitor.hasAudioPermission(context) &&
                (!call.isVideo || EnvironmentMonitor.hasCameraPermission(context)),
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        val mic = result[Manifest.permission.RECORD_AUDIO] ?: EnvironmentMonitor.hasAudioPermission(context)
        val cam = !call.isVideo || (result[Manifest.permission.CAMERA] ?: EnvironmentMonitor.hasCameraPermission(context))
        permissionsReady = mic && cam
    }

    LaunchedEffect(Unit) {
        if (!permissionsReady) {
            val perms = if (call.isVideo) {
                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
            } else {
                arrayOf(Manifest.permission.RECORD_AUDIO)
            }
            permLauncher.launch(perms)
        }
    }

    // Timer ONLY counts after the remote peer ACTUALLY accepts the call!
    LaunchedEffect(call.phase, call.connectedAtMillis) {
        if (call.phase == CallPhase.CONNECTED && call.connectedAtMillis > 0L) {
            while (true) {
                elapsedSec = ((System.currentTimeMillis() - call.connectedAtMillis) / 1000L).toInt().coerceAtLeast(0)
                delay(500L)
            }
        } else {
            elapsedSec = 0
        }
    }

    val latestPhase by rememberUpdatedState(call.phase)
    val latestUseFront by rememberUpdatedState(useFrontCamera)
    val latestOnFrame by rememberUpdatedState(onLocalVideoFrame)

    // CameraX preview + HD low-latency analyzer executor
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val activeProviderRef = remember { arrayOfNulls<ProcessCameraProvider>(1) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { activeProviderRef[0]?.unbindAll() }
            activeProviderRef[0] = null
            runCatching { analysisExecutor.shutdown() }
        }
    }

    LaunchedEffect(call.isVideo, cameraEnabled, useFrontCamera, permissionsReady) {
        if (!call.isVideo || !permissionsReady || !cameraEnabled) {
            runCatching { activeProviderRef[0]?.unbindAll() }
            return@LaunchedEffect
        }
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener(
            {
                runCatching {
                    val provider = cameraProviderFuture.get()
                    activeProviderRef[0] = provider
                    provider.unbindAll()

                    val selector = if (useFrontCamera) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }

                    val hdResolutionSelector = ResolutionSelector.Builder()
                        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                Size(1280, 720),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            ),
                        )
                        .build()

                    val preview = Preview.Builder()
                        .setResolutionSelector(hdResolutionSelector)
                        .build()
                        .also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }

                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(hdResolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { analyzer ->
                            analyzer.setAnalyzer(analysisExecutor) { image ->
                                try {
                                    if (latestPhase == CallPhase.CONNECTED) {
                                        latestOnFrame(image, latestUseFront)
                                    }
                                } finally {
                                    image.close()
                                }
                            }
                        }

                    provider.bindToLifecycle(lifecycleOwner, selector, preview, analysis)
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    val pulseTransition = rememberInfiniteTransition(label = "ring_pulse")
    val ringScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 1.24f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "ring_scale",
    )

    ObsidianGlassBackground(glowColor = Color(0xFF1A283A)) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Remote video background when video call is connected & frames arrive
            if (call.isVideo && call.phase == CallPhase.CONNECTED && remoteVideoFrame != null) {
                val remoteImage = remember(remoteVideoFrame) { remoteVideoFrame.asImageBitmap() }
                Image(
                    bitmap = remoteImage,
                    contentDescription = "Remote peer video",
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.High,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x33000000)),
                )
            } else if (call.isVideo && permissionsReady && cameraEnabled && call.phase == CallPhase.OUTGOING_RINGING) {
                // Show user's own camera immediately while waiting for answer!
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x6606070B)),
                )
            }

            // Local CameraX PiP preview when connected to a video call
            if (call.isVideo && call.phase == CallPhase.CONNECTED && permissionsReady && cameraEnabled) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(top = 18.dp, end = 16.dp)
                        .size(width = 112.dp, height = 154.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .border(1.dp, Color(0x55FFFFFF), RoundedCornerShape(18.dp))
                        .clickable { useFrontCamera = !useFrontCamera }
                        .testTag("local_camera_pip"),
                ) {
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                // Top Call Status & Identity
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val badge = when (call.phase) {
                        CallPhase.INCOMING_RINGING ->
                            if (call.isVideo) "INCOMING VIDEO CALL" else "INCOMING AUDIO CALL"
                        CallPhase.OUTGOING_RINGING ->
                            if (call.isVideo) "CALLING • VIDEO" else "CALLING • AUDIO"
                        CallPhase.CONNECTED ->
                            if (call.isVideo) "LIVE VIDEO • HD 720p" else "LIVE AUDIO • 1 HOP"
                    }
                    StatusPill(
                        label = badge,
                        tint = if (call.phase == CallPhase.CONNECTED) StatusReady else AccentIce,
                        icon = Icons.Rounded.Shield,
                    )

                    Spacer(modifier = Modifier.height(if (call.isVideo && call.phase == CallPhase.CONNECTED) 14.dp else 44.dp))

                    if (!(call.isVideo && call.phase == CallPhase.CONNECTED && remoteVideoFrame != null)) {
                        Box(contentAlignment = Alignment.Center) {
                            if (call.phase != CallPhase.CONNECTED) {
                                Box(
                                    modifier = Modifier
                                        .size(116.dp)
                                        .graphicsLayer {
                                            scaleX = ringScale
                                            scaleY = ringScale
                                            alpha = 0.28f
                                        }
                                        .clip(CircleShape)
                                        .border(2.dp, AccentIce, CircleShape),
                                )
                            }
                            MonogramAvatar(
                                name = call.peerName,
                                size = 110.dp,
                                accentColor = AccentIce,
                            )
                        }
                        Spacer(modifier = Modifier.height(20.dp))
                    }

                    Text(
                        text = call.peerName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = TextPrimary,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = when (call.phase) {
                            CallPhase.OUTGOING_RINGING -> "Ringing… waiting for answer"
                            CallPhase.INCOMING_RINGING -> "Tap Accept to connect"
                            CallPhase.CONNECTED -> MediaHelper.formatDuration(elapsedSec)
                        },
                        style = MaterialTheme.typography.titleMedium,
                        color = if (call.phase == CallPhase.CONNECTED) StatusReady else TextSecondary,
                        fontWeight = FontWeight.Medium,
                    )

                    if (!permissionsReady) {
                        Spacer(modifier = Modifier.height(14.dp))
                        GlassCard(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
                            Text(
                                text = "Grant microphone${if (call.isVideo) " & camera" else ""} permission for live calls.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                    }
                }

                // Bottom Call Controls
                if (call.phase == CallPhase.INCOMING_RINGING) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(StatusDanger)
                                    .clickable(onClick = onDeclineCall)
                                    .testTag("decline_call_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CallEnd,
                                    contentDescription = "Decline call",
                                    tint = ObsidianBg,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Decline", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                        }

                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(StatusReady)
                                    .clickable(onClick = onAcceptCall)
                                    .testTag("accept_call_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (call.isVideo) Icons.Rounded.Videocam else Icons.Rounded.Call,
                                    contentDescription = "Accept call",
                                    tint = ObsidianBg,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text("Accept", style = MaterialTheme.typography.labelMedium, color = TextPrimary)
                        }
                    }
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CallControlButton(
                            icon = if (muted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                            label = if (muted) "Muted" else "Mic",
                            active = muted,
                            onClick = {
                                muted = !muted
                                onMuteChange(muted)
                            },
                        )
                        if (call.isVideo) {
                            CallControlButton(
                                icon = Icons.Rounded.Cameraswitch,
                                label = if (useFrontCamera) "Front" else "Back",
                                active = false,
                                onClick = { useFrontCamera = !useFrontCamera },
                            )
                            CallControlButton(
                                icon = if (cameraEnabled) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                                label = "Cam",
                                active = !cameraEnabled,
                                onClick = { cameraEnabled = !cameraEnabled },
                            )
                        }
                        CallControlButton(
                            icon = Icons.AutoMirrored.Rounded.VolumeUp,
                            label = "Speaker",
                            active = speakerOn,
                            onClick = {
                                speakerOn = !speakerOn
                                onSpeakerChange(speakerOn)
                            },
                        )
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(62.dp)
                                    .clip(CircleShape)
                                    .background(StatusDanger)
                                    .clickable(onClick = onEndCall)
                                    .testTag("end_call_button"),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CallEnd,
                                    contentDescription = "End call",
                                    tint = ObsidianBg,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text("End", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CallControlButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(if (active) AccentIce else Color(0x33101520))
                .border(0.75.dp, GlassHairline, CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) ObsidianBg else TextPrimary,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}
