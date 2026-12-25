package com.example.p2p

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import androidx.camera.core.ImageProxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * Ultra-low-latency direct P2P UDP media streaming engine for 1-hop Wi-Fi Direct calls:
 *  - Full-duplex 16kHz mono PCM voice audio over UDP port 47893 (~20ms frame size).
 *  - Live low-latency rotated JPEG video frames over UDP port 47894 (<= 38KB single datagram).
 */
class MediaStreamEngine {

    private var scope: CoroutineScope? = null
    private var audioSendSocket: DatagramSocket? = null
    private var audioRecvSocket: DatagramSocket? = null
    private var videoSendSocket: DatagramSocket? = null
    private var videoRecvSocket: DatagramSocket? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null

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
        val track = audioTrack ?: return
        runCatching {
            val vol = if (enabled) 1.0f else 0.35f
            track.setVolume(vol)
        }
    }

    @SuppressLint("MissingPermission")
    fun startCallMedia(peerHost: String, enableVideo: Boolean, localBindIp: String? = null) {
        stopAll()
        remoteHost = peerHost
        val newScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = newScope

        startAudioRx(newScope)
        startAudioTx(newScope, peerHost, localBindIp)
        if (enableVideo) {
            startVideoRx(newScope)
            runCatching {
                videoSendSocket = createBoundDatagramSocket(localBindIp).apply {
                    sendBufferSize = 64 * 1024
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
    private fun startAudioTx(cs: CoroutineScope, peerHost: String, localBindIp: String?) {
        cs.launch {
            runCatching {
                val sampleRate = 16_000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(640)

                val rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf * 2,
                )
                audioRecord = rec
                val sock = createBoundDatagramSocket(localBindIp)
                audioSendSocket = sock
                val targetAddr = InetAddress.getByName(peerHost)

                val frameBytes = ByteArray(640) // 20ms @ 16kHz 16-bit mono
                rec.startRecording()
                while (isActive && rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    val read = rec.read(frameBytes, 0, frameBytes.size)
                    if (read > 0 && !muted) {
                        val packet = DatagramPacket(
                            frameBytes,
                            read,
                            targetAddr,
                            WifiDirectRelayEngine.AUDIO_PORT,
                        )
                        runCatching { sock.send(packet) }
                    }
                }
            }
        }
    }

    private fun startAudioRx(cs: CoroutineScope) {
        cs.launch {
            runCatching {
                val sampleRate = 16_000
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(640)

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
                    .setBufferSizeInBytes(minBuf * 2)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                }
                val track = trackBuilder.build()
                audioTrack = track
                track.setVolume(if (speakerEnabled) 1.0f else 0.35f)
                track.play()

                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(WifiDirectRelayEngine.AUDIO_PORT))
                }
                audioRecvSocket = sock

                val recvBuf = ByteArray(1400)
                while (isActive && !sock.isClosed) {
                    val pkt = DatagramPacket(recvBuf, recvBuf.size)
                    sock.receive(pkt)
                    if (pkt.length > 0) {
                        track.write(pkt.data, pkt.offset, pkt.length)
                    }
                }
            }
        }
    }

    private fun startVideoRx(cs: CoroutineScope) {
        cs.launch {
            runCatching {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    receiveBufferSize = 128 * 1024
                    bind(InetSocketAddress(WifiDirectRelayEngine.VIDEO_PORT))
                }
                videoRecvSocket = sock
                val recvBuf = ByteArray(60 * 1024)
                while (isActive && !sock.isClosed) {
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
     * Encodes a CameraX [ImageProxy] (YUV_420_888) into a compact rotated JPEG (~15fps target)
     * and dispatches it immediately over UDP for ultra-low-latency direct P2P video calls.
     */
    fun sendCameraFrame(image: ImageProxy, mirrorFrontCamera: Boolean) {
        val host = remoteHost ?: return
        val sock = videoSendSocket ?: return
        val cs = scope ?: return
        val now = System.currentTimeMillis()
        // Throttle to ~15 FPS so Wi-Fi Direct radio stays cool & audio stays zero-jitter
        if (now - lastFrameSentMillis < 66L) return
        lastFrameSentMillis = now

        val nv21 = yuv420ToNv21(image) ?: return
        val width = image.width
        val height = image.height
        val rotation = image.imageInfo.rotationDegrees

        cs.launch {
            runCatching {
                val yuv = YuvImage(nv21, ImageFormat.NV21, width, height, null)
                val rawOut = ByteArrayOutputStream()
                yuv.compressToJpeg(Rect(0, 0, width, height), 50, rawOut)
                val rawBytes = rawOut.toByteArray()
                val rawBmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return@launch

                // Scale down to <= 320px long side + rotate accurately so single UDP packet fits safely
                val maxSide = maxOf(rawBmp.width, rawBmp.height).coerceAtLeast(1)
                val scale = (300f / maxSide).coerceAtMost(1f)
                val matrix = Matrix().apply {
                    postScale(scale, scale)
                    if (rotation != 0) postRotate(rotation.toFloat())
                    if (mirrorFrontCamera) postScale(-1f, 1f)
                }
                val finalBmp = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, matrix, true)
                val finalOut = ByteArrayOutputStream()
                finalBmp.compress(Bitmap.CompressFormat.JPEG, 42, finalOut)
                val jpegBytes = finalOut.toByteArray()
                rawBmp.recycle()
                finalBmp.recycle()

                if (jpegBytes.size <= 52_000) {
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

    fun stopAll() {
        remoteHost = null
        _remoteVideoFrame.value = null
        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null
        runCatching { audioSendSocket?.close() }
        audioSendSocket = null
        runCatching { audioRecvSocket?.close() }
        audioRecvSocket = null
        runCatching { videoSendSocket?.close() }
        videoSendSocket = null
        runCatching { videoRecvSocket?.close() }
        videoRecvSocket = null
        scope?.cancel()
        scope = null
    }
}
