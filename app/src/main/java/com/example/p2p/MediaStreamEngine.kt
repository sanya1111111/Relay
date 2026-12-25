package com.example.p2p

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import androidx.camera.core.ImageProxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ultra-low-latency direct P2P UDP media streaming engine for Wi-Fi Direct calls:
 *  - Dedicated URGENT_AUDIO threads (zero coroutine-pool jitter).
 *  - 10ms 16kHz mono PCM frames (320 bytes) with minimal hardware buffers and DSCP EF (0xB8).
 *  - MODE_IN_COMMUNICATION audio routing for instant speaker/earpiece voice path.
 *  - Latest-frame-only JPEG video streaming (no frame queueing lag) over UDP port 47894.
 */
class MediaStreamEngine {

    private var scope: CoroutineScope? = null
    private var audioTxThread: Thread? = null
    private var audioRxThread: Thread? = null
    private var audioSendSocket: DatagramSocket? = null
    private var audioRecvSocket: DatagramSocket? = null
    private var videoSendSocket: DatagramSocket? = null
    private var videoRecvSocket: DatagramSocket? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var audioManager: AudioManager? = null
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerState: Boolean = false

    private val running = AtomicBoolean(false)
    private val encodingVideoFrame = AtomicBoolean(false)

    @Volatile
    private var muted: Boolean = false

    @Volatile
    private var speakerEnabled: Boolean = true

    @Volatile
    private var remoteHost: String? = null

    @Volatile
    private var lastFrameSentMillis: Long = 0L

    private val _remoteVideoFrame = MutableStateFlow<Bitmap?>(null)
    val remoteVideoFrame: StateFlow<Bitmap?> = _remoteVideoFrame.asStateFlow()

    fun setMuted(isMuted: Boolean) {
        muted = isMuted
    }

    fun setSpeakerEnabled(enabled: Boolean) {
        speakerEnabled = enabled
        applySpeakerRouting(enabled)
        runCatching {
            audioTrack?.setVolume(1.0f)
        }
    }

    @Suppress("DEPRECATION")
    private fun applySpeakerRouting(enabled: Boolean) {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (enabled) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val device = am.availableCommunicationDevices.firstOrNull { it.type == targetType }
                if (device != null) {
                    am.setCommunicationDevice(device)
                } else {
                    am.clearCommunicationDevice()
                }
            } else {
                am.isSpeakerphoneOn = enabled
            }
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun startCallMedia(
        peerHost: String,
        enableVideo: Boolean,
        localBindIp: String? = null,
        context: Context? = null,
    ) {
        stopAll()
        remoteHost = peerHost
        running.set(true)

        if (context != null) {
            val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            audioManager = am
            if (am != null) {
                runCatching {
                    previousAudioMode = am.mode
                    previousSpeakerState = am.isSpeakerphoneOn
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                }
                applySpeakerRouting(speakerEnabled)
            }
        }

        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope

        startAudioRxThread()
        startAudioTxThread(peerHost, localBindIp)

        if (enableVideo) {
            startVideoRx(newScope)
            runCatching {
                videoSendSocket = createBoundDatagramSocket(localBindIp).apply {
                    sendBufferSize = 48 * 1024
                    trafficClass = 0x88 // AF41 video priority
                }
            }
        }
    }

    private fun createBoundDatagramSocket(localBindIp: String?): DatagramSocket {
        if (!localBindIp.isNullOrBlank()) {
            val bound = runCatching {
                DatagramSocket(InetSocketAddress(localBindIp, 0))
            }.getOrNull()
            if (bound != null) return bound
        }
        return DatagramSocket()
    }

    @SuppressLint("MissingPermission")
    private fun startAudioTxThread(peerHost: String, localBindIp: String?) {
        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            runCatching {
                val sampleRate = 16_000
                val frameBytes = 320 // 10ms @ 16kHz 16-bit mono for ultra-low latency
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(frameBytes)
                // Keep buffer tight so speech leaves immediately without queuing
                val recBufBytes = ((minBuf + frameBytes - 1) / frameBytes) * frameBytes

                val rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    recBufBytes,
                )
                audioRecord = rec

                val sock = createBoundDatagramSocket(localBindIp).apply {
                    sendBufferSize = 8 * 1024
                    trafficClass = 0xB8 // DSCP EF (Expedited Forwarding) for voice
                }
                audioSendSocket = sock
                val targetAddr = InetAddress.getByName(peerHost)

                val buf = ByteArray(frameBytes)
                rec.startRecording()
                while (running.get() && rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    val read = rec.read(buf, 0, frameBytes)
                    if (read > 0 && !muted) {
                        val packet = DatagramPacket(
                            buf,
                            read,
                            targetAddr,
                            WifiDirectRelayEngine.AUDIO_PORT,
                        )
                        runCatching { sock.send(packet) }
                    }
                }
            }
        }, "OFChat-AudioTX").apply {
            isDaemon = true
            start()
        }
        audioTxThread = thread
    }

    private fun startAudioRxThread() {
        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            runCatching {
                val sampleRate = 16_000
                val frameBytes = 320 // 10ms frame
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(frameBytes)
                // Tight minimum buffer eliminates ~100-200ms playback lag
                val trackBufBytes = ((minBuf + frameBytes - 1) / frameBytes) * frameBytes

                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val fmt = AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                val trackBuilder = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(trackBufBytes)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                }
                val track = trackBuilder.build()
                audioTrack = track
                track.setVolume(1.0f)
                track.play()

                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    receiveBufferSize = 8 * 1024 // Drop stale packets rather than delaying live speech
                    trafficClass = 0xB8
                    bind(InetSocketAddress(WifiDirectRelayEngine.AUDIO_PORT))
                }
                audioRecvSocket = sock

                val recvBuf = ByteArray(1400)
                while (running.get() && !sock.isClosed) {
                    val pkt = DatagramPacket(recvBuf, recvBuf.size)
                    sock.receive(pkt)
                    if (pkt.length > 0) {
                        track.write(pkt.data, pkt.offset, pkt.length, AudioTrack.WRITE_BLOCKING)
                    }
                }
            }
        }, "OFChat-AudioRX").apply {
            isDaemon = true
            start()
        }
        audioRxThread = thread
    }

    private fun startVideoRx(cs: CoroutineScope) {
        cs.launch {
            runCatching {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    receiveBufferSize = 96 * 1024
                    bind(InetSocketAddress(WifiDirectRelayEngine.VIDEO_PORT))
                }
                videoRecvSocket = sock
                val recvBuf = ByteArray(60 * 1024)
                while (running.get() && !sock.isClosed) {
                    val pkt = DatagramPacket(recvBuf, recvBuf.size)
                    sock.receive(pkt)
                    if (pkt.length > 0) {
                        val bmp = BitmapFactory.decodeByteArray(pkt.data, pkt.offset, pkt.length)
                        if (bmp != null) {
                            _remoteVideoFrame.value = bmp
                        }
                    }
                }
            }
        }
    }

    /**
     * Encodes a CameraX [ImageProxy] (YUV_420_888) into a compact rotated JPEG (~15fps target).
     * Drops overlapping frames via [encodingVideoFrame] so the peer always sees the freshest frame.
     */
    fun sendCameraFrame(image: ImageProxy, mirrorFrontCamera: Boolean) {
        val host = remoteHost ?: return
        val sock = videoSendSocket ?: return
        val cs = scope ?: return
        val now = System.currentTimeMillis()
        if (now - lastFrameSentMillis < 66L) return
        if (!encodingVideoFrame.compareAndSet(false, true)) return
        lastFrameSentMillis = now

        val nv21 = yuv420ToNv21(image)
        if (nv21 == null) {
            encodingVideoFrame.set(false)
            return
        }
        val width = image.width
        val height = image.height
        val rotation = image.imageInfo.rotationDegrees

        cs.launch {
            try {
                runCatching {
                    val yuv = YuvImage(nv21, ImageFormat.NV21, width, height, null)
                    val rawOut = ByteArrayOutputStream()
                    yuv.compressToJpeg(Rect(0, 0, width, height), 48, rawOut)
                    val rawBytes = rawOut.toByteArray()
                    val rawBmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return@runCatching

                    val maxSide = maxOf(rawBmp.width, rawBmp.height).coerceAtLeast(1)
                    val scale = (288f / maxSide).coerceAtMost(1f)
                    val matrix = Matrix().apply {
                        postScale(scale, scale)
                        if (rotation != 0) postRotate(rotation.toFloat())
                        if (mirrorFrontCamera) postScale(-1f, 1f)
                    }
                    val finalBmp = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, matrix, true)
                    val finalOut = ByteArrayOutputStream()
                    finalBmp.compress(Bitmap.CompressFormat.JPEG, 40, finalOut)
                    val jpegBytes = finalOut.toByteArray()
                    rawBmp.recycle()
                    finalBmp.recycle()

                    if (jpegBytes.size <= 50_000) {
                        val addr = InetAddress.getByName(host)
                        val pkt = DatagramPacket(
                            jpegBytes,
                            jpegBytes.size,
                            addr,
                            WifiDirectRelayEngine.VIDEO_PORT,
                        )
                        sock.send(pkt)
                    }
                }
            } finally {
                encodingVideoFrame.set(false)
            }
        }
    }

    private fun yuv420ToNv21(image: ImageProxy): ByteArray? {
        return runCatching {
            val yPlane = image.planes[0]
            val uPlane = image.planes[1]
            val vPlane = image.planes[2]

            val width = image.width
            val height = image.height
            val nv21 = ByteArray(width * height * 3 / 2)

            val yBuffer = yPlane.buffer
            val yRowStride = yPlane.rowStride
            var pos = 0
            for (row in 0 until height) {
                yBuffer.position(row * yRowStride)
                yBuffer.get(nv21, pos, width)
                pos += width
            }

            val vBuffer = vPlane.buffer
            val uBuffer = uPlane.buffer
            val chromaRowStride = vPlane.rowStride
            val chromaPixelStride = vPlane.pixelStride
            val halfH = height / 2
            val halfW = width / 2
            for (row in 0 until halfH) {
                for (col in 0 until halfW) {
                    val index = row * chromaRowStride + col * chromaPixelStride
                    nv21[pos++] = vBuffer.get(index)
                    nv21[pos++] = uBuffer.get(index)
                }
            }
            nv21
        }.getOrNull()
    }

    @Suppress("DEPRECATION")
    fun stopAll() {
        running.set(false)
        encodingVideoFrame.set(false)
        remoteHost = null
        _remoteVideoFrame.value = null

        runCatching { audioSendSocket?.close() }
        audioSendSocket = null
        runCatching { audioRecvSocket?.close() }
        audioRecvSocket = null
        runCatching { videoSendSocket?.close() }
        videoSendSocket = null
        runCatching { videoRecvSocket?.close() }
        videoRecvSocket = null

        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null

        audioTxThread?.interrupt()
        audioTxThread = null
        audioRxThread?.interrupt()
        audioRxThread = null

        audioManager?.let { am ->
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    am.clearCommunicationDevice()
                } else {
                    am.isSpeakerphoneOn = previousSpeakerState
                }
                am.mode = previousAudioMode
            }
        }
        audioManager = null

        scope?.cancel()
        scope = null
    }
}
